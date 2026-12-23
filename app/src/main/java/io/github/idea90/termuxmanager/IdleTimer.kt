package io.github.idea90.termuxmanager

/** Closes Termux after a time without activity. Runs inside Termux, so it works while this app is closed. */
data class IdleTimer(
    /** 0 when switched off. */
    val minutes: Int = 0,
    /** Output and CPU use count as activity too, not only typing. */
    val keepBusy: Boolean = true,
    /** When the timer last closed Termux, in seconds since 1970, or 0. */
    val lastClosed: Long = 0,
) {
    companion object {
        /** Watches for activity. $HOME/.termux-manager/idle.conf holds "minutes keepBusy"; without it the timer ends. */
        val SCRIPT = $$$"""
            #!/data/data/com.termux/files/usr/bin/bash
            # Written by Termux Manager. Closes Termux when nothing happened for a while.
            dir=~/.termux-manager
            exec 9> "$dir/idle.lock"
            flock -n 9 || exit 0

            # Prints "cpu typed printed": CPU time used so far by everything in Termux except the app itself, in 1/100
            # seconds, and when a terminal last got input and output (0 without terminals). All in one pass, because
            # starting a program per process would cost more battery than the timer saves.
            read_activity() {
              {
                cat /proc/[0-9]*/stat
                echo "@terminals"
                stat -L -c '%t %T %X %Y' /proc/[0-9]*/fd/0
              } 2>/dev/null | awk '
                $0 == "@terminals" { terminals = 1; next }
                !terminals {
                  name = $0; sub(/^[^(]*\(/, "", name); sub(/\)[^)]*$/, "", name)
                  sub(/^.*\) /, "")
                  if (name != "com.termux") cpu += $12 + $13
                  # tmux redraws its clock every minute. What runs inside it has a terminal of its own.
                  if (name ~ /^tmux/) tmux[sprintf("%x", $5 % 256 + int($5 / 1048576) * 256)] = 1
                  next
                }
                $1 == "88" {
                  if ($3 > typed) typed = $3
                  if (!($2 in tmux) && $4 > printed) printed = $4
                }
                END { print cpu + 0, typed + 0, printed + 0 }'
            }

            active=$(date +%s)
            read -r before _ <<< "$(read_activity)"
            checked=$active
            while sleep 60 9>&-; do
              read -r minutes keep 2>/dev/null < "$dir/idle.conf" || exit 0
              [ "$minutes" -gt 0 ] 2>/dev/null || exit 0
              read -r used typed printed <<< "$(read_activity)"
              # No terminals left: the next tab starts the timer again.
              [ "$typed" -gt 0 ] || exit 0
              now=$(date +%s)
              [ "$typed" -gt "$active" ] && active=$typed
              # Termux Manager touches this file while it is on screen.
              touched=$(stat -c %Y "$dir/active" 2>/dev/null || echo 0)
              [ "$touched" -gt "$active" ] && active=$touched
              if [ "$keep" = 1 ]; then
                [ "$printed" -gt "$active" ] && active=$printed
                # More than 5% of one core. Time asleep counts too, so a sleeping phone is not busy.
                [ $((used - before)) -gt $(((now - checked) * 5)) ] && active=$now
              fi
              before=$used
              checked=$now
              if [ $((now - active)) -ge $((minutes * 60)) ]; then
                echo "$now" > "$dir/closed"
                command -v tmux > /dev/null && tmux kill-server 2>/dev/null
                am startservice --user 0 -a com.termux.service_stop com.termux/com.termux.app.TermuxService 9>&- > /dev/null 2>&1
              fi
            done
        """.trimIndent() + "\n"

        /** Loaded by every bash and zsh tab. */
        private const val HOOK =
            "[ -f ~/.termux-manager/idle.conf ] && setsid -f bash ~/.termux-manager/idle.sh > /dev/null 2>&1 < /dev/null"

        /** $1 minutes, $2 1 to count output and CPU use, $3 [SCRIPT], $4 [HOOK]. */
        private val TURN_ON = $$$"""
            set -e
            mkdir -p ~/.termux-manager "$PREFIX/etc/profile.d"
            printf '%s' "$3" > ~/.termux-manager/idle.sh
            printf '%s\n' "$4" > "$PREFIX/etc/profile.d/termux-manager-idle.sh"
            touch ~/.termux-manager/active
            echo "$1 $2" > ~/.termux-manager/idle.conf
            setsid -f bash ~/.termux-manager/idle.sh > /dev/null 2>&1 < /dev/null
        """.trimIndent()

        /** A running timer notices the missing settings within a minute and ends. */
        const val TURN_OFF = "rm -f ~/.termux-manager/idle.conf \"\$PREFIX/etc/profile.d/termux-manager-idle.sh\""

        /** The script and its arguments that apply [timer]. */
        fun apply(timer: IdleTimer): Array<String> =
            if (timer.minutes == 0) {
                arrayOf(TURN_OFF)
            } else {
                arrayOf(TURN_ON, timer.minutes.toString(), if (timer.keepBusy) "1" else "0", SCRIPT, HOOK)
            }

        /** Part of [Shell.SNAPSHOT]: prints the settings and tells the timer the user is here. */
        val READ = $$$"""
            if [ -f ~/.termux-manager/idle.conf ]; then
              touch ~/.termux-manager/active
              echo "@idle $(cat ~/.termux-manager/idle.conf) $(cat ~/.termux-manager/closed 2>/dev/null)"
            fi
        """.trimIndent()

        fun parse(line: String): IdleTimer {
            val fields = line.trim().split(' ')
            return IdleTimer(
                minutes = fields.getOrNull(1)?.toIntOrNull() ?: 0,
                keepBusy = fields.getOrNull(2) != "0",
                lastClosed = fields.getOrNull(3)?.toLongOrNull() ?: 0,
            )
        }
    }
}
