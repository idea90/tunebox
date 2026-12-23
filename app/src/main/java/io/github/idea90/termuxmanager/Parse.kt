package io.github.idea90.termuxmanager

/** A tmux session. [id] looks like "$3" and stays the same when the session is renamed. */
data class TmuxSession(
    val id: String,
    val name: String,
    val windows: Int,
    val attached: Boolean,
    val createdSeconds: Long,
    val command: String,
)

/** One process owned by Termux. CPU time and start time are in clock ticks. */
data class Process(
    val pid: Int,
    val parent: Int,
    val name: String,
    val args: String,
    val processGroup: Int,
    val terminal: Int,
    val foregroundGroup: Int,
    val cpuTicks: Long,
    val startTicks: Long,
    val memoryPages: Long,
) {
    /** Linux gives pseudo terminals the device majors 136 to 143. */
    val hasTerminal get() = (terminal shr 8) and 0xfff in 136..143
}

/** A tab in the Termux app: its shell, and whatever is running in front of it. */
data class TermuxTab(val shell: Process, val running: Process)

data class Snapshot(
    /** Null when tmux is not installed. */
    val sessions: List<TmuxSession>?,
    val processes: List<Process>,
    val idleTimer: IdleTimer = IdleTimer(),
) {
    /** The Termux app itself. Stopping it ends everything, so it is never offered for stopping. */
    val app = processes.find { it.args == Termux.PACKAGE }

    val tabs: List<TermuxTab> = processes
        .filter { it.parent == app?.pid && it.hasTerminal }
        .sortedBy { it.startTicks }
        .map { shell ->
            val front = processes.filter { it.terminal == shell.terminal && it.processGroup == shell.foregroundGroup }
            // The group leader is the command the user typed; the rest are its children.
            TermuxTab(shell, front.find { it.pid == shell.foregroundGroup } ?: front.firstOrNull() ?: shell)
        }
}

data class Package(
    val name: String,
    val version: String,
    val sizeKb: Long,
    /** Installed on request, not pulled in by another package. */
    val manual: Boolean,
    val upgradable: Boolean,
)

data class FoundPackage(val name: String, val description: String)

object Parse {

    fun snapshot(output: String): Snapshot {
        val self = output.lineSequence().firstOrNull()?.removePrefix("@self ")?.trim()?.toIntOrNull()
        val beforeStat = output.substringBefore("\n@stat\n", "")
        val stat = output.substringAfter("\n@stat\n", "").substringBefore("\n@args\n")
        val args = output.substringAfter("\n@args\n", "").lineSequence()
            .map { it.trim() }
            .filter { it.firstOrNull()?.isDigit() == true }
            .associate { it.substringBefore(' ').toIntOrNull() to it.substringAfter(' ', "").trim() }

        return Snapshot(
            sessions = beforeStat.lines().takeIf { "@tmux" in it }?.mapNotNull(::tmuxSession),
            processes = stat.lineSequence()
                .mapNotNull { process(it, args) }
                // Leave out the commands that took this snapshot.
                .filter { it.pid != self && it.parent != self }
                .toList(),
            idleTimer = beforeStat.lineSequence().find { it.startsWith("@idle ") }?.let(IdleTimer::parse) ?: IdleTimer(),
        )
    }

    private fun tmuxSession(line: String): TmuxSession? {
        val fields = line.split(Shell.FIELD, limit = 6)
        if (fields.size < 6) return null
        return TmuxSession(
            id = fields[0],
            windows = fields[1].toIntOrNull() ?: 1,
            attached = fields[2] != "0",
            createdSeconds = fields[3].toLongOrNull() ?: 0,
            command = fields[4],
            name = fields[5],
        )
    }

    /** Parses /proc/PID/stat. The name is in brackets and may itself hold spaces and brackets. */
    private fun process(line: String, args: Map<Int?, String>): Process? {
        val open = line.indexOf('(')
        val close = line.lastIndexOf(')')
        if (open < 0 || close < open) return null
        val pid = line.substring(0, open).trim().toIntOrNull() ?: return null
        // From field 3 (state) on, so index = field number in proc(5) minus 3.
        val rest = line.substring(close + 1).trim().split(' ')
        if (rest.size < 22 || rest[0] == "Z") return null
        val name = line.substring(open + 1, close)
        return Process(
            pid = pid,
            parent = rest[1].toIntOrNull() ?: return null,
            name = name,
            args = args[pid]?.ifEmpty { null } ?: name,
            processGroup = rest[2].toIntOrNull() ?: return null,
            terminal = rest[4].toIntOrNull() ?: return null,
            foregroundGroup = rest[5].toIntOrNull() ?: return null,
            cpuTicks = (rest[11].toLongOrNull() ?: 0) + (rest[12].toLongOrNull() ?: 0),
            startTicks = rest[19].toLongOrNull() ?: 0,
            memoryPages = rest[21].toLongOrNull() ?: 0,
        )
    }

    /** CPU ticks each process used between two snapshots, by pid. Processes without an earlier reading are left out. */
    fun ticksUsed(before: List<Process>, after: List<Process>): Map<Int, Long> {
        val earlier = before.associate { (it.pid to it.startTicks) to it.cpuTicks }
        return after.mapNotNull { now ->
            earlier[now.pid to now.startTicks]?.let { now.pid to (now.cpuTicks - it).coerceAtLeast(0) }
        }.toMap()
    }

    fun packages(output: String): List<Package> {
        val manual = output.substringAfter("\n@manual\n", "").substringBefore("\n@upgrades").lines().toSet()
        val upgrades = output.substringAfter("\n@upgrades\n", "").lines().toSet()
        return output.substringBefore("\n@manual").lineSequence().mapNotNull { line ->
            val fields = line.split('\t')
            // "ii": wanted and installed. Removed packages with leftover config files are "rc".
            if (fields.size < 4 || !fields[0].startsWith("ii")) return@mapNotNull null
            Package(fields[1], fields[2], fields[3].toLongOrNull() ?: 0, fields[1] in manual, fields[1] in upgrades)
        }.sortedBy { it.name }.toList()
    }

    /** Exact name first, then names that start with the query, then the rest. */
    fun search(output: String, query: String): List<FoundPackage> = output.lineSequence()
        .filter { " - " in it }
        .map { FoundPackage(it.substringBefore(" - "), it.substringAfter(" - ")) }
        .sortedWith(
            compareBy(
                { !it.name.equals(query, ignoreCase = true) },
                { !it.name.startsWith(query, ignoreCase = true) },
                { !it.name.contains(query, ignoreCase = true) },
                { it.name },
            ),
        ).toList()
}
