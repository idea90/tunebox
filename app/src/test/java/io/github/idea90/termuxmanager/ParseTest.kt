package io.github.idea90.termuxmanager

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ParseTest {
    private fun stat(pid: Int, name: String, parent: Int, group: Int, tty: Int, front: Int, cpu: Int = 5, start: Int = 1) =
        "$pid ($name) S $parent $group $group $tty $front 0 0 0 0 0 $cpu 1 0 0 20 0 1 0 $start 1000 250 0 0 0 0 0"

    private val output = listOf(
        "@self 900",
        "@tmux",
        "$0<|>1<|>0<|>1798024480<|>bash<|>a:b.c <|> d",
        "$3<|>2<|>1<|>1798024481<|>vim<|>work",
        "@stat",
        stat(100, "com.termux", 1, 100, 0, -1),
        stat(200, "zsh", 100, 200, 34816, 210),
        stat(210, "my (odd) name", 200, 210, 34816, 210),
        stat(300, "zsh", 100, 300, 34817, 300, start = 9),
        stat(400, "bash", 100, 400, 0, -1),
        stat(500, "bash", 499, 500, 34818, 500),
        stat(900, "bash", 100, 900, 0, -1),
        stat(901, "cat", 900, 900, 0, -1),
        "@args",
        "  100 com.termux",
        "  200 /data/data/com.termux/files/usr/bin/zsh -l",
        "  210 vim notes.txt",
    ).joinToString("\n")

    @Test
    fun readsTmuxSessionsWithAnyName() {
        val sessions = Parse.snapshot(output).sessions!!
        assertEquals(listOf("a:b.c <|> d", "work"), sessions.map { it.name })
        assertEquals("$3", sessions[1].id)
        assertTrue(sessions[1].attached)
        assertEquals(2, sessions[1].windows)
    }

    @Test
    fun tellsMissingTmuxFromNoSessions() {
        assertNull(Parse.snapshot("@self 1\n@stat\n@args\n").sessions)
        assertEquals(emptyList<TmuxSession>(), Parse.snapshot("@self 1\n@tmux\n@stat\n@args\n").sessions)
    }

    @Test
    fun findsTermuxTabsAndWhatRunsInThem() {
        val tabs = Parse.snapshot(output).tabs
        assertEquals(listOf(200, 300), tabs.map { it.shell.pid })
        assertEquals("my (odd) name", tabs[0].running.name)
        assertEquals("vim notes.txt", tabs[0].running.args)
        assertEquals(300, tabs[1].running.pid)
    }

    @Test
    fun leavesOutItsOwnCommands() {
        assertTrue(Parse.snapshot(output).processes.none { it.pid >= 900 })
    }

    @Test
    fun measuresCpuAndIgnoresReusedPids() {
        fun read(vararg lines: String) = Parse.snapshot("@self 999\n@stat\n${lines.joinToString("\n")}\n@args\n").processes
        val before = read(stat(10, "a", 1, 10, 0, -1, cpu = 5), stat(11, "b", 1, 11, 0, -1, cpu = 50, start = 1))
        val after = read(stat(10, "a", 1, 10, 0, -1, cpu = 35), stat(11, "c", 1, 11, 0, -1, cpu = 2, start = 7))
        assertEquals(mapOf(10 to 30L), Parse.ticksUsed(before, after))
    }

    @Test
    fun readsPackages() {
        val packages = Parse.packages(
            "ii \tvim\t9.1\t2048\nrc \told\t1\t5\nii \tapt\t2.8\t900\n@manual\nvim\n@upgrades\napt",
        )
        assertEquals(listOf(Package("apt", "2.8", 900, false, true), Package("vim", "9.1", 2048, true, false)), packages)
    }

    @Test
    fun putsTheBestSearchResultFirst() {
        val found = Parse.search("a - uses git\ngit-lfs - Large files\nlazygit - UI - for git\ngit - Version control\n", "git")
        assertEquals(listOf("git", "git-lfs", "lazygit", "a"), found.map { it.name })
        assertEquals("UI - for git", found[2].description)
    }

    @Test
    fun keepsScriptsIntact() {
        val scripts = listOf(SavedScript(1, "Back up", "tar czf \"a b.tgz\" ~/x\necho 'done'", RunIn.Tmux))
        assertEquals(scripts, Store.decodeScripts(Store.encodeScripts(scripts)))
    }
}
