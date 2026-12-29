package cavesurvey.app.instrument

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import cavesurvey.app.CaveSurveyApp
import cavesurvey.app.MainActivity
import cavesurvey.app.R
import cavesurvey.core.instrument.LinkState

/**
 * Keeps the app running while an instrument is linked, so shots are taken and saved with the screen off
 * or another app in front. Android freezes an app a few minutes after it leaves the screen; one with
 * a notification that says what it is doing is left alone, which is what this is.
 *
 * It saves nothing itself. The link and the saving are where they always were
 * ([InstrumentController]), and they go on without this when it can't run.
 */
class InstrumentService : Service() {
    /** Keeps the processor awake with the screen off: a shot has to reach the disk, and a lost link has to be tried again. */
    private var awake: PowerManager.WakeLock? = null
    private var linked: Boolean? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val controller = (application as CaveSurveyApp).model.instrument
        if (intent?.action == DISCONNECT) { controller.disconnect(); return START_NOT_STICKY }
        val now = controller.linkNote
        // Android made it again after stopping the app, or the link has ended meanwhile: nothing to keep going.
        if (now == null) { stopSelf(); return START_NOT_STICKY }
        try {
            val note = notification(this, now)
            if (Build.VERSION.SDK_INT >= 29) startForeground(ID, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
            else startForeground(ID, note)
            stayAwake(now.connected)
        } catch (_: Exception) {
            // Android said no (the Nearby devices permission was taken away, say). Shots still work with the app open.
            stopSelf()
        }
        return START_NOT_STICKY
    }

    /** All the while an instrument is connected; for one out of range only as long as someone may still be coming back to it. */
    private fun stayAwake(connected: Boolean) {
        if (linked == connected) return
        linked = connected
        val lock = awake ?: (getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "sabacon:instrument").also { it.setReferenceCounted(false); awake = it }
        if (connected) lock.acquire(LONGEST_DAY_MS) else lock.acquire(OUT_OF_RANGE_MS)
    }

    override fun onDestroy() {
        awake?.let { if (it.isHeld) it.release() }
        awake = null
        super.onDestroy()
    }

    companion object {
        const val ID = 1
        const val CHANNEL = "instrument"
        const val DISCONNECT = "cavesurvey.app.DISCONNECT"
        private const val OUT_OF_RANGE_MS = 20 * 60_000L
        private const val LONGEST_DAY_MS = 24 * 60 * 60_000L

        /** Starts it, or brings its notification up to date. Called with the app on the screen the first time. */
        fun show(context: Context) {
            // An ordinary start: the app is on the screen when a link is made, and it needs no deadline to keep.
            runCatching { context.startService(Intent(context, InstrumentService::class.java)) }
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, InstrumentService::class.java)) }
        }

        fun notification(context: Context, note: LinkNote): Notification {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            // Quiet: the shot's own buzz and sound are the app's (ShotAlert).
            manager.createNotificationChannel(NotificationChannel(CHANNEL, "Instrument connected", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Shows while an instrument is linked, so shots are saved with the screen off."
                setShowBadge(false)
            })
            val open = PendingIntent.getActivity(context, 0,
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_IMMUTABLE)
            val end = PendingIntent.getService(context, 1, Intent(context, InstrumentService::class.java).setAction(DISCONNECT), PendingIntent.FLAG_IMMUTABLE)
            return Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_instrument)
                .setContentTitle(note.title).setContentText(note.text)
                .setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true).setShowWhen(false)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .addAction(Notification.Action.Builder(null, "Disconnect", end).build())
                .build()
        }
    }
}

/** What the notification says: the instrument and the survey, then the last shot. */
data class LinkNote(val title: String, val text: String, val connected: Boolean) {
    companion object {
        fun of(state: LinkState, survey: String, last: String?): LinkNote? = when (state) {
            is LinkState.Connected -> LinkNote("${state.device} · $survey", last ?: "Connected. Shots are saved with the screen off too.", true)
            is LinkState.Connecting -> LinkNote("${state.device} · $survey", "Connecting…", false)
            is LinkState.Reconnecting -> LinkNote("${state.device} · $survey", "Out of touch, trying again." + (last?.let { " Last: $it" } ?: ""), false)
            LinkState.Off, is LinkState.Failed -> null
        }
    }
}
