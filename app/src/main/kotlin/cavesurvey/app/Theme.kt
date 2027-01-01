package cavesurvey.app

import android.content.res.Configuration
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp

/**
 * The colours and sizes every screen draws with: those of the [look] now chosen. Changing the
 * look redraws everything that reads them.
 *
 * Buttons are drawn [button] tall, but every tap target is at least [touch] (48 dp, Material's
 * minimum, in the classic look): Material pads each button's tap area out even where it looks
 * smaller. That keeps them usable with thin gloves or the Tab Active2's Glove Touch mode. Long
 * presses are unreliable through gloves, so nothing everyday needs one: the only long press
 * is on the instrument button, for the remote buttons the user asked to keep out of the way (the
 * BRIC4's own button does the same job). Icon buttons show their name when held, but that is
 * only a reminder; a tap always does the job.
 */
object Field {
    var look: Look by mutableStateOf(Looks.CLASSIC)

    val background get() = look.background
    val surface get() = look.surface
    val panel get() = look.panel
    val raised get() = look.raised
    val line get() = look.line
    val text get() = look.text
    val muted get() = look.muted
    val accent get() = look.accent
    val onAccent get() = look.onAccent
    val good get() = look.good
    val info get() = look.info
    val warnBg get() = look.warnBg
    val warnText get() = look.warnText
    val danger get() = look.danger
    /** Row behind a backsight more than 2° off its foresight. */
    val backsight get() = look.backsight
    /** Row behind a backsight that agrees. */
    val backsightGood get() = look.backsightGood
    val backsightNote get() = look.backsightNote

    val touch get() = look.touch
    val button get() = look.button
    /** A shot list row. The whole width is the tap target, so a low row is still easy to hit. */
    val row get() = look.row
    /** Splays come in bunches and are tapped less, so their rows are a little shorter. */
    val splayRow get() = look.splayRow
    val corner get() = look.corner
}

/** "1 survey", "3 surveys". */
fun plural(n: Int, one: String, many: String = one + "s") = "$n ${if (n == 1) one else many}"

/** The app's text sizes, scaled for a look. */
private fun typography(k: Float) = Typography(
    bodyLarge = TextStyle(fontSize = 17.sp * k),
    bodyMedium = TextStyle(fontSize = 15.sp * k),
    bodySmall = TextStyle(fontSize = 13.sp * k),
    titleLarge = TextStyle(fontSize = 21.sp * k, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 17.sp * k, fontWeight = FontWeight.SemiBold),
    labelLarge = TextStyle(fontSize = 15.sp * k, fontWeight = FontWeight.SemiBold),
    labelMedium = TextStyle(fontSize = 12.sp * k, fontWeight = FontWeight.SemiBold),
)

/** Material's own parts (dialogs, menus, text boxes) in the look now chosen. */
@Composable
fun FieldTheme(content: @Composable () -> Unit) {
    val look = Field.look
    val base = if (look.light) lightColorScheme() else darkColorScheme()
    MaterialTheme(
        colorScheme = base.copy(
            primary = look.accent, onPrimary = look.onAccent,
            background = look.background, onBackground = look.text,
            surface = look.surface, onSurface = look.text,
            surfaceVariant = look.panel, onSurfaceVariant = look.muted,
            error = look.danger, outline = look.muted,
            // Tooltips: the other way round, so they stand out.
            inverseSurface = look.text, inverseOnSurface = look.background,
            secondaryContainer = look.raised, onSecondaryContainer = look.text,
        ),
        typography = remember(look) { typography(look.textScale) },
        content = content,
    )
}

/** Puts [chosen] on the screen, or its dark twin when Android is set to dark. */
@Composable
fun UseLook(chosen: Look) {
    val now = if (chosen.dark != null && isSystemInDarkTheme()) chosen.dark else chosen
    if (Field.look !== now) SideEffect { Field.look = now }
}

/** Whether the window is taller than it is wide, as Android says: the keyboard coming up doesn't change it. */
@Composable
fun upright(): Boolean = LocalConfiguration.current.orientation == Configuration.ORIENTATION_PORTRAIT

/**
 * The widest a toolbar icon may be here, when a row has to fit a narrow screen (big buttons on a
 * small phone); unspecified for the look's own size.
 */
val LocalToolWidth = compositionLocalOf { Dp.Unspecified }

/**
 * The app's button: drawn [Field.button] tall with a 48 dp tap area. [primary] gives the amber
 * fill for the main action on a screen. (The name is older than the compact look; other
 * branches still call it, so it stays.)
 */
@Composable
fun BigButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    danger: Boolean = false,
    enabled: Boolean = true,
) {
    val outlined = Field.look.oneHue
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = Field.button).defaultMinSize(minWidth = Field.touch),
        shape = RoundedCornerShape(Field.corner),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
        // In one hue a filled Delete would look the same as Save, so there it is an outline.
        border = if (danger && outlined) BorderStroke(1.5.dp, Field.danger) else null,
        colors = ButtonDefaults.buttonColors(
            containerColor = when { primary -> Field.accent; danger && !outlined -> Field.danger; else -> Field.raised },
            contentColor = when { primary -> Field.onAccent; danger && outlined -> Field.danger; danger -> if (Field.danger.luminance() > 0.4f) Color.Black else Color.White; else -> Field.text },
            disabledContainerColor = Field.raised.copy(alpha = 0.45f),
            disabledContentColor = Field.muted.copy(alpha = 0.6f),
        ),
    ) {
        // One line always: a label that wraps makes the button hard to read at a glance.
        Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false)
    }
}

/**
 * A toolbar button: a short label on a flat background, amber when [on]. Toolbars are rows of
 * these along the top of a screen. [solid] fills amber when on (a choice, like Plan or
 * Profile); otherwise an on button shows an amber edge and text (a switch, like Splays).
 */
@Composable
fun ToolButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    on: Boolean = false,
    solid: Boolean = true,
    enabled: Boolean = true,
    /** Room either side of the label. */
    pad: Dp = 10.dp,
) {
    val filled = on && solid
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = Field.button).defaultMinSize(minWidth = Field.touch),
        shape = RoundedCornerShape(Field.look.buttonCorner),
        contentPadding = PaddingValues(horizontal = pad, vertical = 4.dp),
        border = if (on && !solid) BorderStroke(1.5.dp, Field.accent) else null,
        colors = ButtonDefaults.buttonColors(
            containerColor = if (filled) Field.accent else Field.raised,
            contentColor = when { filled -> Field.onAccent; on -> Field.accent; !solid -> Field.muted; else -> Field.text },
            disabledContainerColor = Field.raised.copy(alpha = 0.45f),
            disabledContentColor = Field.muted.copy(alpha = 0.5f),
        ),
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false)
    }
}

/**
 * A size for a sign drawn as a letter (‹, +, −) in a button of fixed size: it stays the same
 * whatever text size Android is set to, as a picture would, since a larger one would be cut off.
 */
@Composable
fun fixed(dp: Int): TextUnit = with(LocalDensity.current) { dp.dp.toSp() }

/** The square back button at the top left of a screen. */
@Composable
fun BackButton(onClick: () -> Unit, description: String = "Back") {
    Button(
        onClick = onClick,
        modifier = Modifier.size(Field.button).semantics { contentDescription = description },
        shape = RoundedCornerShape(Field.look.buttonCorner),
        contentPadding = PaddingValues(0.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Field.raised, contentColor = Field.text),
    ) {
        Text("‹", style = MaterialTheme.typography.titleLarge.copy(fontSize = fixed(26)), maxLines = 1)
    }
}

/** Zoom in, zoom out and fit, stacked at the bottom right of a plot or sketch. */
@Composable
fun ZoomButtons(zoomIn: () -> Unit, zoomOut: () -> Unit, fit: () -> Unit, paper: (() -> Unit)? = null) {
    // Each is drawn 40 dp square; with Material's padding they sit 48 dp apart.
    // Paper, where given, zooms to true paper size at the drawing scale.
    @Composable
    fun gap() { if (Field.button >= Field.touch - 8.dp && Field.button >= 48.dp) Spacer(Modifier.size(6.dp)) }
    IconTool(null, "Zoom in", zoomIn, glyph = "+", floating = true)
    gap()
    IconTool(null, "Zoom out", zoomOut, glyph = "−", floating = true)
    gap()
    IconTool(SketchIcons.fit, "Fit the drawing", fit, floating = true)
    if (paper != null) gap()
    if (paper != null) IconTool(SketchIcons.paper, "Paper size", paper, floating = true)
}

@Composable
private fun toolWidth(): Dp = LocalToolWidth.current.let { if (it.isSpecified) minOf(it, Field.button) else Field.button }

/**
 * A square toolbar button with an icon (or a one-character [glyph]) in place of a word.
 * Holding it shows its [label]; screen readers read the label too. Drawn [Field.button]
 * square with a 48 dp tap area, so it still works with gloves. [on] fills it amber (a
 * choice, like Draw); with [solid] false an on button shows an amber edge and icon instead
 * (a switch). [badge] is a short number shown in the corner, such as the scrap number.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IconTool(
    icon: ImageVector?,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    on: Boolean = false,
    solid: Boolean = true,
    enabled: Boolean = true,
    glyph: String? = null,
    badge: String? = null,
    tint: Color? = null,
    floating: Boolean = false,
    width: Dp = toolWidth(),
    content: (@Composable () -> Unit)? = null,
) {
    val filled = on && solid
    TooltipBox(
        positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip = { PlainTooltip { Text(label) } },
        state = rememberTooltipState(),
    ) {
        Button(
            onClick = onClick,
            enabled = enabled,
            modifier = modifier.size(width = width, height = Field.button).semantics { contentDescription = label },
            shape = RoundedCornerShape(Field.look.buttonCorner),
            contentPadding = PaddingValues(0.dp),
            border = if (on && !solid) BorderStroke(1.5.dp, Field.accent) else null,
            colors = ButtonDefaults.buttonColors(
                containerColor = when { filled -> Field.accent; floating -> Field.raised.copy(alpha = 0.92f); else -> Field.raised },
                contentColor = tint ?: when { filled -> Field.onAccent; on -> Field.accent; else -> Field.text },
                disabledContainerColor = Field.raised.copy(alpha = 0.45f),
                disabledContentColor = Field.muted.copy(alpha = 0.45f),
            ),
        ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                when {
                    content != null -> content()
                    // With a badge the icon moves up and left a little, so the number has its corner.
                    icon != null && badge != null -> Icon(icon, contentDescription = null,
                        modifier = Modifier.align(Alignment.TopStart).padding(start = 6.dp, top = 5.dp).size(Field.look.icon - 3.dp))
                    icon != null -> Icon(icon, contentDescription = null, modifier = Modifier.size(Field.look.icon))
                    glyph != null -> Text(glyph, style = MaterialTheme.typography.labelLarge.copy(fontSize = fixed(22)), maxLines = 1)
                }
                if (badge != null) {
                    Text(badge, Modifier.align(Alignment.BottomEnd).padding(end = 3.dp, bottom = 1.dp),
                        style = MaterialTheme.typography.labelMedium.copy(fontSize = fixed(11), fontWeight = FontWeight.Bold), maxLines = 1)
                }
            }
        }
    }
}
