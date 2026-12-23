package io.github.idea90.termuxmanager.ui

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.idea90.termuxmanager.Link
import io.github.idea90.termuxmanager.MainViewModel
import io.github.idea90.termuxmanager.R
import io.github.idea90.termuxmanager.Shell
import io.github.idea90.termuxmanager.Termux
import kotlinx.coroutines.launch

/** Shown until Termux answers. Tells the user the one thing that is still missing. */
@Composable
fun SetupScreen(model: MainViewModel, padding: PaddingValues) {
    val context = LocalContext.current
    RefreshableList(padding, onRefresh = { model.refresh() }) {
        item {
            when (model.link) {
                Link.NotInstalled -> MessageCard(
                    R.drawable.ic_download,
                    "Install Termux",
                    "This app controls Termux, which is not on this phone. Get it from F-Droid or GitHub, open it once, " +
                        "then reinstall Termux Manager so Android offers the permission it needs.",
                ) {
                    MainButton("Get Termux", R.drawable.ic_open_in_new) {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/termux/termux-app#installation")),
                        )
                    }
                }
                Link.NoPermission -> PermissionCard(model)
                else -> AllowAppsCard(model)
            }
        }
    }
}

@Composable
private fun PermissionCard(model: MainViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var refused by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        refused = !granted
        scope.launch { model.refresh() }
    }
    MessageCard(
        R.drawable.ic_terminal,
        "Allow access to Termux",
        "Termux Manager needs permission to run commands in Termux. It uses it to list your sessions, " +
            "manage packages and run the scripts you save.",
    ) {
        MainButton("Allow", R.drawable.ic_play_arrow) { ask.launch(Termux.PERMISSION) }
        if (refused) {
            Text("No question appeared? Turn it on in the app settings under Permissions, Additional permissions.")
            TextButton(
                onClick = {
                    context.startActivity(
                        Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.fromParts("package", context.packageName, null),
                        ),
                    )
                },
                shapes = ButtonDefaults.shapes(),
            ) { Text("App settings") }
        }
    }
}

@Composable
private fun AllowAppsCard(model: MainViewModel) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val blocked = model.link == Link.Blocked
    MessageCard(
        if (blocked) R.drawable.ic_settings else R.drawable.ic_warning,
        if (blocked) "One setting left" else "Termux is not answering",
        if (blocked) {
            "Termux blocks other apps by default. Copy this command, paste it into Termux, press Enter and come back. " +
                "Apps still need the permission you just gave, so only those you allow can run commands."
        } else {
            "Open Termux once so it is running, then come back. If that does not help, run this command in Termux: " +
                "it lets apps you allowed run commands."
        },
    ) {
        model.linkError?.takeIf { !blocked }?.let { Text(it) }
        TerminalText(Shell.ALLOW_EXTERNAL_APPS, maxHeight = 120.dp)
        MainButton("Copy and open Termux", R.drawable.ic_content_copy) {
            scope.launch {
                clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("command", Shell.ALLOW_EXTERNAL_APPS)))
                model.openTermux()
            }
        }
        TextButton(onClick = { scope.launch { model.refresh() } }, shapes = ButtonDefaults.shapes()) {
            Text("Check again")
        }
    }
}
