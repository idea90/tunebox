package io.github.idea90.termuxmanager

import android.app.ActivityManager
import android.app.Application
import android.os.Environment
import android.os.StatFs
import android.os.SystemClock
import android.system.Os
import android.system.OsConstants
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Whether the app can reach Termux, and if not, what is in the way. */
enum class Link { Checking, NotInstalled, NoPermission, Blocked, NoAnswer, Ready }

data class SystemStats(
    val memoryUsed: Long,
    val memoryTotal: Long,
    val storageUsed: Long,
    val storageTotal: Long,
)

/** Output of a command run quietly. [result] is null while it is still running. */
class Output(val title: String, val result: TermuxResult? = null)

class MainViewModel(private val app: Application) : AndroidViewModel(app) {
    private val termux = Termux(app)
    private val store = Store(app)

    var link by mutableStateOf(Link.Checking)
        private set
    var linkError by mutableStateOf<String?>(null)
        private set
    var snapshot by mutableStateOf<Snapshot?>(null)
        private set

    /** Share of one CPU core per process, in percent, and of the whole phone's CPU, from 0 to 1. */
    var cpuByPid by mutableStateOf<Map<Int, Float>>(emptyMap())
        private set
    var cpuTotal by mutableStateOf<Float?>(null)
        private set
    var stats by mutableStateOf<SystemStats?>(null)
        private set

    var packages by mutableStateOf<List<Package>?>(null)
        private set
    var found by mutableStateOf<List<FoundPackage>?>(null)
        private set
    var busy by mutableStateOf(false)
        private set

    var scripts by mutableStateOf(store.scripts)
        private set
    var theme by mutableStateOf(store.theme)
        private set
    var output by mutableStateOf<Output?>(null)

    private val messageChannel = Channel<String>(Channel.BUFFERED)
    val messages = messageChannel.receiveAsFlow()

    private val snapshotLock = Mutex()
    private var snapshotTime = 0L
    private val ticksPerSecond = Os.sysconf(OsConstants._SC_CLK_TCK).toFloat()
    private val pageSize = Os.sysconf(OsConstants._SC_PAGESIZE)
    private val cores = Runtime.getRuntime().availableProcessors()

    fun memoryOf(process: Process) = process.memoryPages * pageSize

    // Sessions, processes and connection

    suspend fun refresh() = snapshotLock.withLock {
        stats = readStats()
        if (!termux.isInstalled) {
            link = Link.NotInstalled
            return@withLock
        }
        if (!termux.hasPermission) {
            link = Link.NoPermission
            return@withLock
        }
        val result = termux.run(Shell.SNAPSHOT)
        when {
            result == null -> {
                link = Link.NoAnswer
                linkError = null
            }
            result.error?.contains("allow-external-apps") == true -> link = Link.Blocked
            !result.ok -> {
                link = Link.NoAnswer
                linkError = result.problem
            }
            else -> {
                update(Parse.snapshot(result.stdout))
                link = Link.Ready
            }
        }
    }

    private fun update(new: Snapshot) {
        val now = SystemClock.elapsedRealtime()
        val seconds = (now - snapshotTime) / 1000f
        val old = snapshot
        // Readings further apart than this say little about what is happening now.
        if (old != null && seconds in 0.5f..30f) {
            val ticks = Parse.ticksUsed(old.processes, new.processes)
            cpuByPid = ticks.mapValues { it.value / ticksPerSecond / seconds * 100 }
            cpuTotal = (ticks.values.sum() / ticksPerSecond / seconds / cores).coerceIn(0f, 1f)
        } else {
            cpuByPid = emptyMap()
            cpuTotal = null
        }
        snapshot = new
        snapshotTime = now
    }

    private fun readStats(): SystemStats {
        val memory = ActivityManager.MemoryInfo()
        app.getSystemService(ActivityManager::class.java).getMemoryInfo(memory)
        val disk = StatFs(Environment.getDataDirectory().path)
        return SystemStats(
            memoryUsed = memory.totalMem - memory.availMem,
            memoryTotal = memory.totalMem,
            storageUsed = disk.totalBytes - disk.availableBytes,
            storageTotal = disk.totalBytes,
        )
    }

    fun openTermux() {
        if (!termux.openApp()) say("Termux is not installed")
    }

    fun createSession(name: String, command: String, open: Boolean) = action {
        val result = termux.run(Shell.TMUX_NEW, name.trim(), command.trim())
        if (check(result) && open) openTab(Shell.TMUX_ATTACH, result!!.stdout.trim())
    }

    fun openSession(session: TmuxSession) = openTab(Shell.TMUX_ATTACH, session.id)

    fun renameSession(session: TmuxSession, name: String) =
        action { check(termux.run(Shell.TMUX_RENAME, session.id, name.trim())) }

    fun endSession(session: TmuxSession) = action { check(termux.run(Shell.TMUX_KILL, session.id)) }

    /** The last lines on the session's screen, or null when they could not be read. */
    suspend fun peek(session: TmuxSession): String? =
        termux.run(Shell.TMUX_PEEK, session.id)?.takeIf { it.ok }?.stdout?.trimEnd()

    suspend fun type(session: TmuxSession, text: String) {
        check(termux.run(Shell.TMUX_SEND, session.id, text))
    }

    fun setIdleTimer(timer: IdleTimer) = action {
        val command = IdleTimer.apply(timer)
        check(termux.run(command.first(), *command.drop(1).toTypedArray()))
    }

    fun installTmux() = openTab(Shell.TMUX_INSTALL)

    fun closeTab(tab: TermuxTab) = action { check(termux.run(Shell.HANG_UP, tab.shell.pid.toString())) }

    fun stop(process: Process, force: Boolean) = action {
        check(termux.run(if (force) Shell.FORCE_STOP else Shell.STOP, process.pid.toString()))
    }

    // Packages

    suspend fun loadPackages() {
        val result = termux.run(Shell.PACKAGES, timeoutMs = 60_000)
        if (check(result)) packages = Parse.packages(result!!.stdout)
    }

    suspend fun search(query: String) {
        if (query.isBlank()) {
            found = null
            return
        }
        val result = termux.run(Shell.PACKAGE_SEARCH, query.trim(), timeoutMs = 60_000)
        if (check(result)) found = Parse.search(result!!.stdout, query.trim())
    }

    fun checkForUpdates() {
        if (busy) return
        busy = true
        viewModelScope.launch {
            try {
                if (check(termux.run(Shell.PACKAGE_UPDATE, timeoutMs = 180_000))) {
                    loadPackages()
                    val count = packages.orEmpty().count { it.upgradable }
                    say(if (count == 0) "Everything is up to date" else "$count can be upgraded")
                }
            } finally {
                busy = false
            }
        }
    }

    fun install(name: String) = openTab(Shell.PACKAGE_INSTALL, name)
    fun remove(name: String) = openTab(Shell.PACKAGE_REMOVE, name)
    fun upgradeAll() = openTab(Shell.PACKAGE_UPGRADE_ALL)

    // Scripts

    fun saveScript(script: SavedScript) {
        scripts = if (scripts.any { it.id == script.id }) {
            scripts.map { if (it.id == script.id) script else it }
        } else {
            scripts + script
        }
        store.scripts = scripts
    }

    fun deleteScript(script: SavedScript) {
        scripts = scripts.filter { it.id != script.id }
        store.scripts = scripts
    }

    fun runScript(script: SavedScript) {
        when (script.runIn) {
            RunIn.Tab -> openTab(Shell.USER_COMMAND_TAB, script.command)
            RunIn.Tmux ->
                if (snapshot?.sessions == null) {
                    say("Install tmux from the Sessions screen first")
                } else {
                    createSession("", script.command, open = true)
                }
            RunIn.Background -> {
                val started = Output(script.name)
                output = started
                viewModelScope.launch {
                    val result = termux.run(Shell.USER_COMMAND, script.command, timeoutMs = null) ?: return@launch
                    // The sheet may have been closed, or be showing another script by now.
                    if (output === started) {
                        output = Output(script.name, result)
                    } else {
                        say(if (result.ok) "${script.name} finished" else "${script.name}: ${result.problem}")
                    }
                }
            }
        }
    }

    // Settings

    fun pickTheme(choice: ThemeChoice) {
        theme = choice
        store.theme = choice
    }

    // Helpers

    /** Runs [block], then reads the sessions again so the screen shows the effect. */
    private fun action(block: suspend () -> Unit) {
        viewModelScope.launch {
            block()
            refresh()
        }
    }

    private fun openTab(script: String, vararg args: String) {
        termux.openTab(script, *args)?.let(::say)
    }

    /** True when the command worked. Otherwise tells the user why not. */
    private fun check(result: TermuxResult?): Boolean {
        if (result?.ok == true) return true
        say(result?.problem ?: "Termux did not answer")
        return false
    }

    private fun say(message: String) {
        messageChannel.trySend(message)
    }
}
