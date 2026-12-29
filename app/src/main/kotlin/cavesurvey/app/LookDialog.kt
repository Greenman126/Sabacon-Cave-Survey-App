package cavesurvey.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog

/** Picks the app's look. It changes at once, behind the dialog, so each can be seen before closing. */
@Composable
fun LookDialog(onPick: (Look) -> Unit, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) { LookPanel(onPick, onDismiss) }
}

@Composable
fun LookPanel(onPick: (Look) -> Unit, onDismiss: () -> Unit) {
    Column(
        Modifier.widthIn(max = 520.dp).fillMaxWidth().background(Field.surface, RoundedCornerShape(20.dp))
            .verticalScroll(rememberScrollState()).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("Look", style = MaterialTheme.typography.titleLarge, color = Field.text)
        for (look in Looks.all) {
            val on = Field.look.id == look.id
            Row(
                Modifier.fillMaxWidth().heightIn(min = Field.touch).background(Field.raised, RoundedCornerShape(Field.corner))
                    .border(2.dp, if (on) Field.accent else Field.raised, RoundedCornerShape(Field.corner))
                    .clickable { onPick(look) }.padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Its page, its writing and its main button.
                Row(Modifier.background(look.background, RoundedCornerShape(8.dp)).border(1.dp, Field.muted, RoundedCornerShape(8.dp)).padding(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (c in listOf(look.text, look.accent)) Box(Modifier.size(12.dp).background(c, RoundedCornerShape(3.dp)))
                }
                Spacer(Modifier.size(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(look.label + if (on) "  ✓" else "", style = MaterialTheme.typography.titleMedium, color = Field.text)
                    Text(look.about, style = MaterialTheme.typography.bodySmall, color = Field.muted)
                }
            }
        }
        BigButton("Close", onDismiss, Modifier.align(Alignment.End))
    }
}
