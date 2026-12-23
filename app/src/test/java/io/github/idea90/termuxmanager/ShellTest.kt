package io.github.idea90.termuxmanager

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** Runs the real scripts in a real bash, with a private tmux server. */
class ShellTest {
    private val tmuxDir: File = Files.createTempDirectory("tm").toFile()

    private fun bash(script: String, vararg args: String): TermuxResult {
        val process = ProcessBuilder("bash", "-c", script, "test", *args)
            .apply { environment()["TMUX_TMPDIR"] = tmuxDir.path; environment().remove("TMUX") }
            .redirectInput(File("/dev/null"))
            .redirectError(File(tmuxDir, "stderr"))
            .start()
        val out = process.inputStream.bufferedReader().readText()
        return TermuxResult(out, File(tmuxDir, "stderr").readText(), process.waitFor())
    }

    private fun sessions() = Parse.snapshot(bash(Shell.SNAPSHOT).stdout).sessions!!

    @Before
    fun needsBash() = assumeTrue(runCatching { bash("ps -eo pid=,args=").ok }.getOrDefault(false))

    @After
    fun cleanUp() {
        bash("tmux kill-server")
        tmuxDir.deleteRecursively()
    }

    @Test
    fun snapshotSeesThisProcess() {
        val snapshot = Parse.snapshot(bash(Shell.SNAPSHOT).stdout)
        val own = snapshot.processes.find { it.pid.toLong() == ProcessHandle.current().pid() }!!
        assertTrue(own.memoryPages > 0 && own.cpuTicks > 0)
        assertTrue(own.args, own.args.contains("java"))
    }

    @Test
    fun tmuxSessionsFromStartToEnd() {
        assumeTrue(bash("command -v tmux").ok)
        val oddName = "it's \"odd\"; \$HOME"
        val made = bash(Shell.TMUX_NEW, oddName, "echo \"it's \$((40+2))\"; # -x")
        assertTrue(made.stderr, made.ok)
        val id = made.stdout.trim()
        assertEquals(oddName, sessions().single().name)
        assertEquals(id, sessions().single().id)

        assertTrue(bash(Shell.TMUX_SEND, id, "-n; echo second").ok)
        val screen = generateSequence { Thread.sleep(200); bash(Shell.TMUX_PEEK, id).stdout }
            .take(25).find { "\nsecond" in it }
        assertTrue("screen: $screen", screen != null && "it's 42" in screen)

        assertTrue(bash(Shell.TMUX_RENAME, id, "-new name").ok)
        assertEquals("-new name", sessions().single().name)

        assertTrue(bash(Shell.TMUX_NEW, "", "").ok)
        assertEquals(2, sessions().size)
        assertTrue(bash(Shell.TMUX_KILL, id).ok)
        assertFalse(sessions().any { it.id == id })
    }

    @Test
    fun userCommandsArriveUnchanged() {
        assertEquals("a \"b\" 'c' \$x\n", bash(Shell.USER_COMMAND, "printf '%s\\n' \"a \\\"b\\\" 'c' \\\$x\"").stdout)
        assertEquals(7, bash(Shell.USER_COMMAND, "exit 7").exitCode)
        assertTrue("[exit code 7]" in bash(Shell.USER_COMMAND_TAB, "exit 7").stdout)
    }

    @Test
    fun idleTimerTurnsOnAndOff() {
        val home = File(tmuxDir, "home").apply { mkdirs() }
        val prefix = File(tmuxDir, "usr")
        // setsid is replaced so the test never starts a real timer, which could close the Termux it runs in.
        val setUp = "HOME='$home'; PREFIX='$prefix'; setsid() { :; }\n"
        fun apply(timer: IdleTimer) = IdleTimer.apply(timer).let { bash(setUp + it.first(), *it.drop(1).toTypedArray()) }
        fun read() = Parse.snapshot(bash(setUp + Shell.SNAPSHOT).stdout).idleTimer

        assertEquals(0, read().minutes)
        assertTrue(apply(IdleTimer(30, keepBusy = false)).ok)
        assertEquals(IdleTimer(30, keepBusy = false), read())
        File(home, ".termux-manager/closed").writeText("1798028480\n")
        assertEquals(1798028480L, read().lastClosed)
        assertTrue(bash("bash -n '$home/.termux-manager/idle.sh' && sh -n '$prefix/etc/profile.d/termux-manager-idle.sh'").ok)
        assertTrue(apply(IdleTimer(0)).ok)
        assertEquals(0, read().minutes)
        assertFalse(File(prefix, "etc/profile.d/termux-manager-idle.sh").exists())
    }

    @Test
    fun allowSettingReplacesOldValues() {
        val home = File(tmuxDir, "home")
        File(home, ".termux").mkdirs()
        val file = File(home, ".termux/termux.properties")
        file.writeText("a = 1\n# allow-external-apps = true\nallow-external-apps=false\nb = 2\n")
        assertTrue(bash("HOME='$home'; termux-reload-settings() { :; }; ${Shell.ALLOW_EXTERNAL_APPS}").ok)
        assertEquals("a = 1\nb = 2\nallow-external-apps = true\n", file.readText())
    }
}
