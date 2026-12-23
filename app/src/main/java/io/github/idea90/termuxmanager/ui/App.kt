package io.github.idea90.termuxmanager.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.github.idea90.termuxmanager.Link
import io.github.idea90.termuxmanager.MainViewModel
import io.github.idea90.termuxmanager.Output
import io.github.idea90.termuxmanager.R
import io.github.idea90.termuxmanager.SavedScript
import io.github.idea90.termuxmanager.ThemeChoice
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

enum class Screen(val title: String, @DrawableRes val icon: Int) {
    Sessions("Sessions", R.drawable.ic_terminal),
    Packages("Packages", R.drawable.ic_deployed_code),
    Scripts("Scripts", R.drawable.ic_code),
    Monitor("Monitor", R.drawable.ic_monitor_heart),
}

@Composable
fun App(model: MainViewModel) {
    var screen by rememberSaveable { mutableStateOf(Screen.Sessions) }
    var pickingTheme by rememberSaveable { mutableStateOf(false) }
    var creatingSession by rememberSaveable { mutableStateOf(false) }
    var editingScript by remember { mutableStateOf<SavedScript?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val lifecycle = LocalLifecycleOwner.current

    LaunchedEffect(Unit) {
        model.messages.collectLatest { snackbar.showSnackbar(it) }
    }
    // Only while the app is on screen: every reading starts a command in Termux.
    LaunchedEffect(screen, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            model.refresh()
            while (true) {
                delay(if (screen == Screen.Monitor) 3_000 else 10_000)
                // Termux posts an error notification for every blocked command, so then only check on request.
                if (model.link != Link.Blocked) model.refresh()
            }
        }
    }
    BackHandler(screen != Screen.Sessions) { screen = Screen.Sessions }

    // A fresh app bar per screen, so a scrolled list does not leave the next one collapsed.
    val scroll = key(screen) { TopAppBarDefaults.exitUntilCollapsedScrollBehavior() }
    val ready = model.link == Link.Ready

    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(if (ready) screen.title else "Termux Manager") },
                subtitle = { Text(if (ready) subtitle(screen, model) else "Manage your Termux sessions and tools") },
                actions = {
                    if (ready) {
                        IconButton(onClick = model::openTermux, shapes = IconButtonDefaults.shapes()) {
                            Symbol(R.drawable.ic_open_in_new, "Open Termux")
                        }
                    }
                    IconButton(onClick = { pickingTheme = true }, shapes = IconButtonDefaults.shapes()) {
                        Symbol(R.drawable.ic_settings, "Theme")
                    }
                },
                scrollBehavior = scroll,
            )
        },
        bottomBar = {
            if (ready) {
                ShortNavigationBar {
                    Screen.entries.forEach {
                        ShortNavigationBarItem(
                            selected = it == screen,
                            onClick = { screen = it },
                            icon = { Symbol(it.icon) },
                            label = { Text(it.title) },
                        )
                    }
                }
            }
        },
        floatingActionButton = {
            when {
                !ready -> Unit
                screen == Screen.Sessions && model.snapshot?.sessions != null ->
                    NewFab("New session") { creatingSession = true }
                screen == Screen.Scripts -> NewFab("New script") { editingScript = newScript() }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        when {
            model.link == Link.Checking -> Box(Modifier.fillMaxWidth(), Alignment.Center) { Loading() }
            !ready -> SetupScreen(model, padding)
            else -> when (screen) {
                Screen.Sessions -> SessionsScreen(model, padding)
                Screen.Packages -> PackagesScreen(model, padding)
                Screen.Scripts -> ScriptsScreen(model, padding, onEdit = { editingScript = it })
                Screen.Monitor -> MonitorScreen(model, padding)
            }
        }
    }

    if (pickingTheme) ThemeSheet(model) { pickingTheme = false }
    if (creatingSession) NewSessionSheet(model) { creatingSession = false }
    editingScript?.let { ScriptSheet(model, it) { editingScript = null } }
    model.output?.let { OutputSheet(it) { model.output = null } }
}

private fun subtitle(screen: Screen, model: MainViewModel): String = when (screen) {
    Screen.Sessions -> {
        val tabs = model.snapshot?.tabs?.size ?: 0
        val sessions = model.snapshot?.sessions?.size
        count(tabs, "open tab") + if (sessions == null) "" else ", " + count(sessions, "tmux session")
    }
    Screen.Packages -> model.packages?.let { count(it.size, "package") + " installed" } ?: "Install, remove and upgrade"
    Screen.Scripts -> "Your commands, one tap away"
    Screen.Monitor -> count(model.snapshot?.processes?.size ?: 0, "process", "processes") + " in Termux"
}

fun count(n: Int, one: String, many: String = one + "s") = "$n ${if (n == 1) one else many}"

@Composable
private fun ThemeSheet(model: MainViewModel, onClose: () -> Unit) {
    Sheet("Theme", onClose) {
        Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
            ThemeChoice.entries.forEachIndexed { i, choice ->
                SegmentedListItem(
                    selected = model.theme == choice,
                    onClick = { model.pickTheme(choice) },
                    shapes = ListItemDefaults.segmentedShapes(i, ThemeChoice.entries.size),
                    colors = rowColors(),
                    supportingContent = if (choice == ThemeChoice.Wallpaper) {
                        { Text("Colours from your phone, light or dark") }
                    } else {
                        null
                    },
                ) { Text(choice.label) }
            }
        }
        Text(
            "The last four come from Tunebox.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun OutputSheet(output: Output, onClose: () -> Unit) {
    Sheet(output.title, onClose) {
        val result = output.result
        if (result == null) {
            Box(Modifier.fillMaxWidth(), Alignment.Center) { LoadingIndicator(Modifier.size(64.dp)) }
            Text("Running. You can close this; you will see a message when it is done.")
        } else {
            Text(
                if (result.error == null) "Finished with exit code ${result.exitCode}" else "Could not run",
                color = if (result.ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.labelLargeEmphasized,
            )
            val text = listOfNotNull(result.stdout, result.stderr, result.error)
                .map { it.trimEnd() }.filter { it.isNotEmpty() }.joinToString("\n")
            TerminalText(text.ifEmpty { "No output" }, maxHeight = 480.dp)
        }
    }
}
