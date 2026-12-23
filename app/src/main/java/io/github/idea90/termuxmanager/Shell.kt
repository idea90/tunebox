package io.github.idea90.termuxmanager

/** Every bash script the app runs. Arguments arrive as $1, $2, … and are never pasted into the script. */
object Shell {

    /** Turns on access for other apps; the user pastes this into Termux once. */
    const val ALLOW_EXTERNAL_APPS =
        "mkdir -p ~/.termux && touch ~/.termux/termux.properties && " +
            "sed -i '/^[# ]*allow-external-apps/d' ~/.termux/termux.properties && " +
            "echo 'allow-external-apps = true' >> ~/.termux/termux.properties && termux-reload-settings"

    /** Separates tmux fields. tmux allows almost any character in a session name, including ':'. */
    const val FIELD = "<|>"

    /** tmux sessions plus every process Termux owns, in one go. */
    val SNAPSHOT = "echo \"@self $$\"\n" + IdleTimer.READ + "\n" + $$$"""
        if command -v tmux >/dev/null; then
          echo "@tmux"
          tmux -u list-sessions -F '#{session_id}<|>#{session_windows}<|>#{session_attached}<|>#{session_created}<|>#{pane_current_command}<|>#{session_name}' 2>/dev/null
        fi
        echo "@stat"
        cat /proc/[0-9]*/stat 2>/dev/null | cut -d' ' -f1-30
        echo "@args"
        ps -eo pid=,args= | cut -c1-120
        exit 0
    """.trimIndent()

    // Commands sent by other apps have no login shell set, so tmux would not start the user's own one.
    private val USER_SHELL = $$$"""
        if [ -x ~/.termux/shell ]; then SHELL=$(readlink -f ~/.termux/shell); else SHELL=$(command -v bash); fi
        export SHELL
    """.trimIndent()

    /** $1 name (may be empty), $2 command to type into it (may be empty). Prints the session id. */
    val TMUX_NEW = USER_SHELL + "\n" + $$$"""
        id=$(tmux -u new-session -d -P -F '#{session_id}' -c ~ ${1:+-s "$1"}) || exit 1
        if [ -n "$2" ]; then
          tmux send-keys -t "$id:" -l -- "$2" && tmux send-keys -t "$id:" Enter || exit 1
        fi
        echo "$id"
    """.trimIndent()

    const val TMUX_ATTACH = "exec tmux -u attach-session -t \"$1\""
    const val TMUX_RENAME = "tmux rename-session -t \"$1\" -- \"$2\""
    const val TMUX_KILL = "tmux kill-session -t \"$1\""
    const val TMUX_PEEK = "tmux -u capture-pane -p -J -S -200 -t \"$1:\""
    const val TMUX_SEND = "tmux send-keys -t \"$1:\" -l -- \"$2\" && tmux send-keys -t \"$1:\" Enter"

    const val HANG_UP = "kill -HUP \"$1\""
    const val STOP = "kill -TERM \"$1\""
    const val FORCE_STOP = "kill -KILL \"$1\""

    val PACKAGES = $$$"""
        dpkg-query -W -f='${db:Status-Abbrev}\t${Package}\t${Version}\t${Installed-Size}\n' || exit 1
        echo "@manual"
        apt-mark showmanual
        echo "@upgrades"
        apt list --upgradable 2>/dev/null | grep -F '[upgradable' | cut -d/ -f1
        exit 0
    """.trimIndent()
    const val PACKAGE_SEARCH = "apt-cache search -- \"$1\" | head -n 300"
    const val PACKAGE_UPDATE = "pkg update"

    // These run in a tab, so pkg can show what it will change and ask before doing it.
    private const val PAUSE = "echo; read -n 1 -s -r -p 'Press any key to close'"
    const val PACKAGE_INSTALL = "pkg install \"$1\"; $PAUSE"
    const val PACKAGE_REMOVE = "pkg uninstall \"$1\"; $PAUSE"
    const val PACKAGE_UPGRADE_ALL = "pkg upgrade; $PAUSE"
    const val TMUX_INSTALL = "pkg install tmux; $PAUSE"

    /** Runs the user's own command $1 and keeps the tab open to read the output. */
    const val USER_COMMAND_TAB = "bash -c \"$1\"; code=$?; echo; echo \"[exit code \$code]\"; $PAUSE"
    const val USER_COMMAND = "exec bash -c \"$1\""
}
