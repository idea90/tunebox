package io.github.idea90.termuxmanager.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.idea90.termuxmanager.MainViewModel
import io.github.idea90.termuxmanager.Process
import io.github.idea90.termuxmanager.R
import kotlin.math.roundToInt

private enum class SortBy(val label: String) { Cpu("CPU"), Memory("Memory") }

@Composable
fun MonitorScreen(model: MainViewModel, padding: PaddingValues) {
    val snapshot = model.snapshot ?: return
    var sortBy by rememberSaveable { mutableStateOf(SortBy.Memory) }
    var openPid by rememberSaveable { mutableStateOf<Int?>(null) }

    RefreshableList(padding, onRefresh = { model.refresh() }) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val cpu = model.cpuTotal
                Gauge(
                    R.drawable.ic_monitor_heart,
                    "CPU used by Termux",
                    if (cpu == null) "Measuring" else "${(cpu * 100).roundToInt()}%",
                    cpu ?: 0f,
                )
                model.stats?.let {
                    Gauge(
                        R.drawable.ic_memory,
                        "Phone memory",
                        "${size(it.memoryUsed)} of ${size(it.memoryTotal)}",
                        it.memoryUsed.toFloat() / it.memoryTotal,
                    )
                    Gauge(
                        R.drawable.ic_hard_drive,
                        "Storage",
                        "${size(it.storageUsed)} of ${size(it.storageTotal)}",
                        it.storageUsed.toFloat() / it.storageTotal,
                    )
                }
            }
        }
        item { SectionTitle("Processes") }
        item {
            Column(Modifier.padding(bottom = 12.dp)) { Picker(SortBy.entries, sortBy, { it.label }) { sortBy = it } }
        }
        val processes = when (sortBy) {
            SortBy.Memory -> snapshot.processes.sortedByDescending { it.memoryPages }
            SortBy.Cpu -> snapshot.processes.sortedByDescending { model.cpuByPid[it.pid] ?: 0f }
        }
        itemsIndexed(processes, key = { _, it -> it.pid }) { i, process ->
            SegmentedListItem(
                onClick = { openPid = process.pid },
                shapes = ListItemDefaults.segmentedShapes(i, processes.size),
                colors = rowColors(),
                supportingContent = {
                    Text(shortArgs(process.args), maxLines = 1, overflow = TextOverflow.Ellipsis)
                },
                trailingContent = {
                    Column(horizontalAlignment = Alignment.End) {
                        Text(size(model.memoryOf(process)))
                        model.cpuByPid[process.pid]?.let { Text("${it.roundToInt()}%") }
                    }
                },
            ) { Text(process.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }

    snapshot.processes.find { it.pid == openPid }?.let { process ->
        ProcessSheet(model, process, isApp = process.pid == snapshot.app?.pid) { openPid = null }
    }
}

@Composable
private fun Gauge(@DrawableRes icon: Int, title: String, value: String, level: Float) {
    val shown by animateFloatAsState(level, MaterialTheme.motionScheme.slowSpatialSpec(), label = title)
    Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Symbol(icon, modifier = Modifier.size(24.dp))
                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Text(value, style = MaterialTheme.typography.titleMediumEmphasized)
            }
            LinearWavyProgressIndicator(progress = { shown.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun ProcessSheet(model: MainViewModel, process: Process, isApp: Boolean, onClose: () -> Unit) {
    Sheet(process.name, onClose) {
        TerminalText(shortArgs(process.args), maxHeight = 160.dp)
        Text(
            "Process ${process.pid}, started by ${process.parent}, using ${size(model.memoryOf(process))}",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (isApp) {
            Text("This is the Termux app itself. Close it from Termux.")
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MainButton("Stop", R.drawable.ic_stop_circle) {
                    model.stop(process, force = false)
                    onClose()
                }
                FilledTonalButton(
                    onClick = {
                        model.stop(process, force = true)
                        onClose()
                    },
                    shapes = ButtonDefaults.shapes(),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    ),
                ) { Text("Force stop") }
            }
            Text(
                "Stop asks it to finish cleanly. Use Force stop only if that does not work: unsaved work is lost.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
