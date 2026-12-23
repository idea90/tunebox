package io.github.idea90.termuxmanager.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.github.idea90.termuxmanager.MainViewModel
import io.github.idea90.termuxmanager.R
import kotlinx.coroutines.delay
import java.util.Locale

private enum class Filter(val label: String) { Mine("Mine"), All("All"), Upgrades("Upgrades") }

@Composable
fun PackagesScreen(model: MainViewModel, padding: PaddingValues) {
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(Filter.Mine) }
    val lifecycle = LocalLifecycleOwner.current

    // Reads the list again on return from Termux, where installs and removals happen.
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { model.loadPackages() }
    }
    LaunchedEffect(query) {
        delay(400)
        model.search(query)
    }

    val installed = model.packages
    RefreshableList(padding, onRefresh = { model.loadPackages() }) {
        item {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search packages to install") },
                leadingIcon = { Symbol(R.drawable.ic_search) },
                trailingIcon = if (query.isEmpty()) {
                    null
                } else {
                    {
                        IconButton(onClick = { query = "" }, shapes = IconButtonDefaults.shapes()) {
                            Symbol(R.drawable.ic_close, "Clear search")
                        }
                    }
                },
                singleLine = true,
                keyboardOptions = commandKeyboard,
                shape = MaterialTheme.shapes.extraLarge,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        if (query.isNotBlank()) {
            val found = model.found
            if (found == null) {
                item { Loading() }
                return@RefreshableList
            }
            item { SectionTitle(if (found.isEmpty()) "Nothing found" else "Results") }
            val installedNames = installed.orEmpty().map { it.name }.toSet()
            itemsIndexed(found, key = { _, it -> it.name }) { i, item ->
                SegmentedListItem(
                    shapes = ListItemDefaults.segmentedShapes(i, found.size),
                    colors = rowColors(),
                    supportingContent = { Text(item.description, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    trailingContent = {
                        if (item.name in installedNames) {
                            Text("Installed", color = MaterialTheme.colorScheme.primary)
                        } else {
                            IconButton(onClick = { model.install(item.name) }, shapes = IconButtonDefaults.shapes()) {
                                Symbol(R.drawable.ic_download, "Install ${item.name}")
                            }
                        }
                    },
                ) { Text(item.name) }
            }
            return@RefreshableList
        }

        if (installed == null) {
            item { Loading() }
            return@RefreshableList
        }
        val upgrades = installed.filter { it.upgradable }
        item {
            Column(Modifier.padding(vertical = 12.dp)) {
                Picker(
                    Filter.entries,
                    filter,
                    { if (it == Filter.Upgrades && upgrades.isNotEmpty()) "Upgrades ${upgrades.size}" else it.label },
                ) { filter = it }
            }
        }
        if (filter == Filter.Upgrades) {
            item {
                MessageCard(
                    R.drawable.ic_upgrade,
                    if (upgrades.isEmpty()) "No upgrades known" else count(upgrades.size, "upgrade") + " ready",
                    if (upgrades.isEmpty()) {
                        "Check for updates to get the newest package lists."
                    } else {
                        "Upgrading opens Termux, which lists the changes and asks before it starts."
                    },
                ) {
                    if (model.busy) LinearWavyProgressIndicator()
                    if (upgrades.isNotEmpty()) {
                        MainButton("Upgrade all", R.drawable.ic_upgrade, onClick = model::upgradeAll)
                    }
                    MainButton(
                        "Check for updates",
                        R.drawable.ic_refresh,
                        enabled = !model.busy,
                        onClick = model::checkForUpdates,
                    )
                }
            }
        }
        val shown = when (filter) {
            Filter.Mine -> installed.filter { it.manual }
            Filter.All -> installed
            Filter.Upgrades -> upgrades
        }
        itemsIndexed(shown, key = { _, it -> it.name }) { i, item ->
            SegmentedListItem(
                shapes = ListItemDefaults.segmentedShapes(i, shown.size),
                colors = rowColors(),
                supportingContent = {
                    Text(
                        "${item.version} · ${size(item.sizeKb * 1024)}",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                trailingContent = {
                    // Termux lists what else would go and asks first, so no second question here.
                    IconButton(onClick = { model.remove(item.name) }, shapes = IconButtonDefaults.shapes()) {
                        Symbol(R.drawable.ic_delete, "Remove ${item.name}")
                    }
                },
                modifier = Modifier.animateItem(),
            ) { Text(item.name) }
        }
    }
}

fun size(bytes: Long): String {
    val units = listOf("B", "KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var unit = 0
    while (value >= 1000 && unit < units.lastIndex) {
        value /= 1024
        unit++
    }
    val digits = if (value < 10 && unit > 0) 1 else 0
    return String.format(Locale.getDefault(), "%.${digits}f %s", value, units[unit])
}
