package io.github.idea90.termuxmanager.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.idea90.termuxmanager.MainViewModel
import io.github.idea90.termuxmanager.R
import io.github.idea90.termuxmanager.RunIn
import io.github.idea90.termuxmanager.SavedScript

fun newScript() = SavedScript(System.currentTimeMillis(), "", "", RunIn.Tab)

@Composable
fun ScriptsScreen(model: MainViewModel, padding: PaddingValues, onEdit: (SavedScript) -> Unit) {
    val scripts = model.scripts
    RefreshableList(padding, onRefresh = { model.refresh() }) {
        if (scripts.isEmpty()) {
            item {
                MessageCard(
                    R.drawable.ic_code,
                    "No scripts yet",
                    "Save a command you use often, such as a backup or starting a server, and run it with one tap.",
                )
            }
        }
        itemsIndexed(scripts, key = { _, it -> it.id }) { i, script ->
            SegmentedListItem(
                onClick = { onEdit(script) },
                shapes = ListItemDefaults.segmentedShapes(i, scripts.size),
                colors = rowColors(),
                leadingContent = { Badge(R.drawable.ic_code) },
                supportingContent = {
                    Text(
                        script.command,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        fontFamily = FontFamily.Monospace,
                    )
                },
                trailingContent = {
                    FilledTonalIconButton(
                        onClick = { model.runScript(script) },
                        shapes = IconButtonDefaults.shapes(),
                    ) { Symbol(R.drawable.ic_play_arrow, "Run ${script.name}") }
                },
                modifier = Modifier.animateItem(),
            ) { Text(script.name) }
        }
    }
}

@Composable
fun ScriptSheet(model: MainViewModel, script: SavedScript, onClose: () -> Unit) {
    val isNew = model.scripts.none { it.id == script.id }
    var name by remember { mutableStateOf(script.name) }
    var command by remember { mutableStateOf(script.command) }
    var runIn by remember { mutableStateOf(script.runIn) }
    var deleting by remember { mutableStateOf(false) }

    Sheet(if (isNew) "New script" else "Edit script", onClose) {
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text("Name") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = command,
            onValueChange = { command = it },
            label = { Text("Command") },
            minLines = 3,
            maxLines = 10,
            textStyle = TextStyle(fontFamily = FontFamily.Monospace),
            keyboardOptions = commandKeyboard,
            modifier = Modifier.fillMaxWidth(),
        )
        Text("Run in", style = MaterialTheme.typography.titleSmallEmphasized)
        Picker(RunIn.entries, runIn, { it.label }) { runIn = it }
        Text(
            when (runIn) {
                RunIn.Tab -> "Opens a Termux tab, for commands that ask questions."
                RunIn.Tmux -> "Starts a tmux session that keeps running after you leave it. Needs tmux."
                RunIn.Background -> "Runs out of sight and shows the output here."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MainButton("Save", R.drawable.ic_edit, enabled = name.isNotBlank() && command.isNotBlank()) {
                model.saveScript(script.copy(name = name.trim(), command = command.trim(), runIn = runIn))
                onClose()
            }
            if (!isNew) {
                FilledTonalButton(onClick = { deleting = true }, shapes = ButtonDefaults.shapes()) { Text("Delete") }
            }
        }
    }
    if (deleting) {
        Confirm("Delete ${script.name}?", "This cannot be undone.", "Delete", onClose = { deleting = false }) {
            model.deleteScript(script)
            onClose()
        }
    }
}
