package cavesurvey.app

import android.Manifest
import android.bluetooth.BluetoothAdapter
import cavesurvey.app.backup.SafCardFolder
import cavesurvey.app.instrument.BluetoothAsker
import cavesurvey.core.formats.AppName
import android.content.ActivityNotFoundException
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.provider.Settings
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.KeyboardShortcutGroup
import android.view.KeyboardShortcutInfo
import android.view.Menu
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

class MainActivity : ComponentActivity() {

    private val model get() = (application as CaveSurveyApp).model
    private val app get() = application as CaveSurveyApp

    /** Upright by default; sideways too once the person allows it on the Surveys screen. */
    private var allowSideways by mutableStateOf(false)

    private fun applyOrientation() {
        // A Chromebook's window is any shape; holding it upright there only leaves black sides.
        val pc = packageManager.hasSystemFeature("android.hardware.type.pc")
        requestedOrientation = when {
            pc -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            allowSideways -> ActivityInfo.SCREEN_ORIENTATION_FULL_USER
            else -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
    }

    /** The look chosen on the Surveys screen; the build's own until one is. */
    private var look by mutableStateOf(Looks.START)

    /** Keys nothing on the screen used, from a real keyboard. */
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val key = Shortcut.of(keyCode, event.isCtrlPressed, event.isShiftPressed)
        if (key != null && event.repeatCount == 0 && Shortcuts.send(key)) return true
        return super.onKeyDown(keyCode, event)
    }

    private val wet by lazy { WetTouches(model.lock) }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean = wet.takes(event) || super.dispatchKeyEvent(event)

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (wet.takes(ev)) return true
        val plain = plainPen(ev) ?: return super.dispatchTouchEvent(ev)
        try { return super.dispatchTouchEvent(plain) } finally { plain.recycle() }
    }

    /** Android's own list of an app's keys (Search and / on a Chromebook, Meta and / elsewhere). */
    override fun onProvideKeyboardShortcuts(data: MutableList<KeyboardShortcutGroup>?, menu: Menu?, deviceId: Int) {
        super.onProvideKeyboardShortcuts(data, menu, deviceId)
        data?.add(KeyboardShortcutGroup(AppName.NAME, Shortcut.entries.map {
            KeyboardShortcutInfo(it.label, it.key, if (it.ctrl) KeyEvent.META_CTRL_ON else 0)
        }))
    }

    /** The SD card backup's folder picker. The app keeps write access to what is picked. */
    private val pickCard = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null) return@registerForActivityResult
        try {
            contentResolver.takePersistableUriPermission(uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        } catch (_: SecurityException) {
            model.notice = "Android didn't let the app keep using that folder. Try picking the SD card again."
            return@registerForActivityResult
        }
        model.card.choose(uri.toString())
    }

    private fun openCardPicker() {
        try {
            pickCard.launch(SafCardFolder.cardStartUri(this))
        } catch (_: ActivityNotFoundException) {
            model.notice = "This tablet has no folder picker, so the SD card backup can't be set up."
        }
    }

    private val askStorage = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) model.start() else model.needPermission()
    }

    // Bluetooth: permission prompts and the turn-on dialog, for the instrument link.
    private var bluetoothPermissionDone: ((Boolean) -> Unit)? = null
    private val askBluetooth = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
        bluetoothPermissionDone?.invoke(results.isNotEmpty() && results.values.all { it })
        bluetoothPermissionDone = null
    }
    private var bluetoothOnDone: ((Boolean) -> Unit)? = null
    private val askBluetoothOn = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        bluetoothOnDone?.invoke(result.resultCode == RESULT_OK)
        bluetoothOnDone = null
    }
    private val bluetoothAsker = object : BluetoothAsker {
        override fun askPermissions(permissions: Array<String>, done: (Boolean) -> Unit) {
            bluetoothPermissionDone = done
            askBluetooth.launch(permissions)
        }

        override fun askToTurnOnBluetooth(done: (Boolean) -> Unit) {
            bluetoothOnDone = done
            try {
                askBluetoothOn.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
            } catch (_: Exception) {
                bluetoothOnDone = null
                done(false)
            }
        }

        override fun openLocationSettings() {
            try { startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) } catch (_: ActivityNotFoundException) { }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        model.instrument.asker = bluetoothAsker
        // The volume keys set how loud a saved shot sounds.
        volumeControlStream = AudioManager.STREAM_MUSIC
        allowSideways = app.allowSideways
        look = app.look
        Field.look = look
        applyOrientation()
        setContent {
            UseLook(look)
            // Dark letters in Android's own bars over a light look, and light ones over a dark one.
            val light = Field.look.light
            val page = Field.background.toArgb()
            SideEffect {
                @Suppress("DEPRECATION")   // Android 15 and later draw the app's page behind the bars instead.
                run { window.statusBarColor = page; window.navigationBarColor = page }
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = light
                    isAppearanceLightNavigationBars = light
                }
            }
            // Locked, Android's own bars go away too: a drip can pull them down as well as a finger.
            val locked = model.lock.on
            DisposableEffect(locked) {
                val bars = WindowCompat.getInsetsController(window, window.decorView)
                if (locked) {
                    bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    bars.hide(WindowInsetsCompat.Type.systemBars())
                }
                onDispose { if (locked) bars.show(WindowInsetsCompat.Type.systemBars()) }
            }
            FieldTheme {
                Box(Modifier.fillMaxSize().background(Field.background).safeDrawingPadding()) {
                    AppRoot(model, onAskPermission = { askStorage.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE) },
                        HomeActions(
                            allowAccess = { openAccessSettings() },
                            sideways = allowSideways,
                            setSideways = { allowSideways = it; app.allowSideways = it; applyOrientation() },
                            pickCard = { openCardPicker() },
                            setLook = { look = it; app.look = it },
                        ))
                }
            }
        }
        if (needsStart(savedInstanceState == null)) {
            if (needsStoragePermission()) model.needPermission() else model.start()
        }
    }

    /**
     * Whether to check the folders and show the survey list. Not when a survey is open: an instrument keeps the app
     * running after its window is swiped away, and opening the window again must come back to that survey. Starting over
     * would open its files a second time while shots still go into the first.
     */
    private fun needsStart(fresh: Boolean) = model.survey == null && (fresh || model.screen == Screen.Loading)

    override fun onDestroy() {
        if (model.instrument.asker === bluetoothAsker) model.instrument.asker = null
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        model.onResumed()
    }

    override fun onStop() {
        model.onStopped()
        super.onStop()
    }

    /** Opens Android's All files access page for this app (Android 11 and later). */
    private fun openAccessSettings() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        model.awaitAccess()
        try {
            startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")))
        } catch (_: ActivityNotFoundException) {
            try {
                startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            } catch (_: ActivityNotFoundException) {
                model.notice = "This phone has no All files access page. Look for Special access in Android settings."
            }
        }
    }

    /** Android 8 to 10 need permission to write in Documents/; later versions do not. */
    private fun needsStoragePermission() =
        Build.VERSION.SDK_INT <= Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
            PackageManager.PERMISSION_GRANTED
}
