package io.github.idea90.termuxmanager.ui

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.idea90.termuxmanager.MainViewModel
import io.github.idea90.termuxmanager.R
import io.github.idea90.termuxmanager.TermuxTab
import io.github.idea90.termuxmanager.TmuxSession
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** For commands and names: no capitals, no spelling corrections. */
val commandKeyboard = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false)

@Composable
fun SessionsScreen(model: MainViewModel, padding: PaddingValues) {
    val snapshot = model.snapshot ?: return
    var openId by rememberSaveable { mutableStateOf<String?>(null) }
    var closing by remember { mutableStateOf<TermuxTab?>(null) }

    RefreshableList(padding, onRefresh = { model.refresh() }) {
        val sessions = snapshot.sessions
        item { SectionTitle("tmux sessions") }
        if (sessions == null) {
            item {
                MessageCard(
                    R.drawable.ic_terminal,
                    "Get full session control",
                    "With tmux, sessions keep running after you close the tab, and you can create, open, rename, " +
                        "watch and end them from here.",
                ) { MainButton("Install tmux", R.drawable.ic_download, onClick = model::installTmux) }
            }
        } else if (sessions.isEmpty()) {
            item {
                MessageCard(
                    R.drawable.ic_terminal,
                    "No sessions yet",
                    "Start one with New session. It keeps running in the background until you end it.",
                )
            }
        } else {
            itemsIndexed(sessions, key = { _, it -> it.id }) { i, session ->
                SegmentedListItem(
                    onClick = { openId = session.id },
                    shapes = ListItemDefaults.segmentedShapes(i, sessions.size),
                    colors = rowColors(),
                    leadingContent = {
                        if (session.attached) {
                            Badge(R.drawable.ic_terminal)
                        } else {
                            Badge(
                                R.drawable.ic_terminal,
                                MaterialTheme.colorScheme.surfaceContainerHighest,
                                MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                    supportingContent = { Text(describe(session), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    trailingContent = {
                        IconButton(onClick = { model.openSession(session) }, shapes = IconButtonDefaults.shapes()) {
                            Symbol(R.drawable.ic_open_in_new, "Open ${session.name} in Termux")
                        }
                    },
                    modifier = Modifier.animateItem(),
                ) { Text(session.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
        }

        item { SectionTitle("Tabs in Termux") }
        val tabs = snapshot.tabs
        if (tabs.isEmpty()) {
            item { MessageCard(R.drawable.ic_open_in_new, "No open tabs", "Tabs you open in Termux show up here.") }
        }
        itemsIndexed(tabs, key = { _, it -> it.shell.pid }) { i, tab ->
            SegmentedListItem(
                shapes = ListItemDefaults.segmentedShapes(i, tabs.size),
                colors = rowColors(),
                leadingContent = {
                    Badge(
                        R.drawable.ic_terminal,
                        MaterialTheme.colorScheme.tertiaryContainer,
                        MaterialTheme.colorScheme.onTertiaryContainer,
                    )
                },
                supportingContent = {
                    Text(
                        if (tab.running.pid == tab.shell.pid) "Waiting for a command" else shortArgs(tab.running.args),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                trailingContent = {
                    IconButton(onClick = { closing = tab }, shapes = IconButtonDefaults.shapes()) {
                        Symbol(R.drawable.ic_close, "End ${tab.running.name}")
                    }
                },
                modifier = Modifier.animateItem(),
            ) { Text(tab.running.name) }
        }
    }

    // Looked up each time so the sheet follows renames, and closes when the session is gone.
    snapshot.sessions?.find { it.id == openId }?.let { SessionSheet(model, it) { openId = null } }
    closing?.let { tab ->
        Confirm(
            "End this tab?",
            "This hangs up ${tab.running.name} and its shell. Unsaved work in it is lost. " +
                "Termux may keep the finished tab until you press Enter in it.",
            "End",
            onClose = { closing = null },
        ) { model.closeTab(tab) }
    }
}

private fun describe(session: TmuxSession): String {
    val started = DateUtils.getRelativeTimeSpanString(
        session.createdSeconds * 1000, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS,
    )
    return listOfNotNull(
        session.command,
        count(session.windows, "window").takeIf { session.windows > 1 },
        "open now".takeIf { session.attached },
        started,
    ).joinToString(" · ")
}

/** Drops the long Termux path in front of a command. */
fun shortArgs(args: String) = args.replace("/data/data/com.termux/files/usr/bin/", "")
    .replace("/data/data/com.termux/files/home", "~")

@Composable
private fun SessionSheet(model: MainViewModel, session: TmuxSession, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var screen by remember { mutableStateOf<String?>(null) }
    var text by rememberSaveable { mutableStateOf("") }
    var renaming by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf(session.name) }
    var ending by remember { mutableStateOf(false) }

    LaunchedEffect(session.id) {
        while (true) {
            model.peek(session)?.let { screen = it }
            delay(3_000)
        }
    }
    fun send() {
        val command = text
        text = ""
        scope.launch {
            model.type(session, command)
            delay(300)
            model.peek(session)?.let { screen = it }
        }
    }

    Sheet(session.name, onClose) {
        screen?.let { TerminalText(it.ifBlank { "The screen is empty" }) } ?: Loading()
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            label = { Text("Type into this session") },
            singleLine = true,
            keyboardOptions = commandKeyboard.copy(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { send() }),
            trailingIcon = {
                IconButton(onClick = ::send, shapes = IconButtonDefaults.shapes()) {
                    Symbol(R.drawable.ic_send, "Send")
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )
        if (renaming) {
            fun save() {
                if (name.isNotBlank() && name != session.name) model.renameSession(session, name)
                renaming = false
            }
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Session name") },
                singleLine = true,
                keyboardOptions = commandKeyboard.copy(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { save() }),
                modifier = Modifier.fillMaxWidth(),
            )
            MainButton("Save name", R.drawable.ic_edit, enabled = name.isNotBlank(), onClick = ::save)
        }
        MainButton("Open in Termux", R.drawable.ic_open_in_new) { model.openSession(session) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = { renaming = !renaming }, shapes = ButtonDefaults.shapes()) { Text("Rename") }
            FilledTonalButton(
                onClick = { ending = true },
                shapes = ButtonDefaults.shapes(),
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                ),
            ) { Text("End session") }
        }
    }
    if (ending) {
        Confirm(
            "End ${session.name}?",
            "Everything running in this session stops. Unsaved work in it is lost.",
            "End",
            onClose = { ending = false },
        ) { model.endSession(session) }
    }
}

@Composable
fun NewSessionSheet(model: MainViewModel, onClose: () -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var command by rememberSaveable { mutableStateOf("") }
    fun create(open: Boolean) {
        model.createSession(name, command, open)
        onClose()
    }
    Sheet("New session", onClose) {
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text("Name (optional)") },
            singleLine = true,
            keyboardOptions = commandKeyboard,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = command,
            onValueChange = { command = it },
            label = { Text("Command to start (optional)") },
            singleLine = true,
            keyboardOptions = commandKeyboard,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MainButton("Create and open", R.drawable.ic_open_in_new) { create(open = true) }
            FilledTonalButton(onClick = { create(open = false) }, shapes = ButtonDefaults.shapes()) { Text("Create") }
        }
    }
}
