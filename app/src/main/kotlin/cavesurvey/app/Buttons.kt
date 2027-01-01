package cavesurvey.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The button every button of the app is drawn with: Material's sizes, tap area, ripple and what a screen reader
 * hears, without its shadow. Material's own sets up an animation for the shadow in each one, and with twenty or
 * more buttons on a screen that was a good part of the wait for the next screen. This is one box.
 */
@Composable
internal fun Button(
    onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    shape: Shape, colors: ButtonColors, border: BorderStroke? = null,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding, content: @Composable RowScope.() -> Unit,
) {
    CompositionLocalProvider(
        LocalContentColor provides if (enabled) colors.contentColor else colors.disabledContentColor,
        LocalTextStyle provides MaterialTheme.typography.labelLarge,
    ) {
        Row(
            modifier.minimumInteractiveComponentSize()
                .then(if (border != null) Modifier.border(border, shape) else Modifier)
                .background(if (enabled) colors.containerColor else colors.disabledContainerColor, shape).clip(shape)
                .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
                .defaultMinSize(ButtonDefaults.MinWidth, ButtonDefaults.MinHeight).padding(contentPadding),
            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically, content = content,
        )
    }
}

/** Sets [shown] when it is held (then the tap does nothing) or a mouse rests on it. Goes on the button; [NameTip] goes inside it. */
internal fun Modifier.namedWhenHeld(shown: MutableState<Boolean>) = pointerInput(shown) {
    coroutineScope {
        launch {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                if (down.type == PointerType.Mouse) return@awaitEachGesture
                try {
                    withTimeout(viewConfiguration.longPressTimeoutMillis) { waitForUpOrCancellation(PointerEventPass.Initial) }
                } catch (_: PointerEventTimeoutCancellationException) {
                    shown.value = true
                    awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                }
            }
        }
        launch {
            awaitPointerEventScope {
                while (true) {
                    val e = awaitPointerEvent(PointerEventPass.Initial)
                    if (e.changes.firstOrNull()?.type != PointerType.Mouse) continue
                    if (e.type == PointerEventType.Enter) shown.value = true else if (e.type == PointerEventType.Exit) shown.value = false
                }
            }
        }
    }
}

/** What a picture button is called, over it for a moment. Made only when it is asked for. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NameTip(label: String, shown: MutableState<Boolean>) {
    if (!shown.value) return
    LaunchedEffect(shown) { delay(1500); shown.value = false }
    Popup(TooltipDefaults.rememberPlainTooltipPositionProvider(), onDismissRequest = { shown.value = false }) {
        Text(label, Modifier.sizeIn(minWidth = 40.dp, maxWidth = 200.dp, minHeight = 24.dp)
            .background(MaterialTheme.colorScheme.inverseSurface, RoundedCornerShape(4.dp)).padding(horizontal = 8.dp, vertical = 4.dp),
            color = MaterialTheme.colorScheme.inverseOnSurface, style = MaterialTheme.typography.bodySmall)
    }
}
