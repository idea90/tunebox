package io.github.idea90.termuxmanager

import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/** What a command returned. [error] is set when Termux could not run it at all. */
data class TermuxResult(
    val stdout: String = "",
    val stderr: String = "",
    val exitCode: Int = -1,
    val error: String? = null,
) {
    val ok get() = error == null && exitCode == 0

    /** The most useful single line to show when something failed. */
    val problem get() = error ?: stderr.trim().ifEmpty { "Failed with exit code $exitCode" }
}

/**
 * Runs commands inside Termux through its RUN_COMMAND intent.
 * See https://github.com/termux/termux-app/wiki/RUN_COMMAND-Intent
 */
class Termux(private val context: Context) {

    val isInstalled
        get() = try {
            context.packageManager.getPackageInfo(PACKAGE, 0)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }

    val hasPermission get() = context.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED

    /**
     * Runs a bash [script] in the background. [args] become $1, $2, … so they never need quoting.
     * Returns null when Termux gives no answer within [timeoutMs]; a null timeout waits for as long as it takes.
     */
    suspend fun run(script: String, vararg args: String, timeoutMs: Long? = 15_000): TermuxResult? {
        val id = nextId.incrementAndGet()
        val answer = CompletableDeferred<TermuxResult>()
        pending[id] = answer
        try {
            val callback = PendingIntent.getBroadcast(
                context,
                id,
                Intent(context, ResultReceiver::class.java)
                    .addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
                    .putExtra(ResultReceiver.EXTRA_ID, id),
                // Termux adds the result to this intent, so it has to be mutable.
                PendingIntent.FLAG_ONE_SHOT or
                    if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0,
            )
            send(script, args, background = true) { putExtra("$PACKAGE.RUN_COMMAND_PENDING_INTENT", callback) }
                ?.let { return TermuxResult(error = it) }
            return if (timeoutMs == null) answer.await() else withTimeoutOrNull(timeoutMs) { answer.await() }
        } finally {
            pending.remove(id)
        }
    }

    /** Runs a bash [script] in a new Termux tab and brings Termux to the front. Returns an error, or null. */
    fun openTab(script: String, vararg args: String): String? =
        send(script, args, background = false) {
            // 2: switch to the new tab but let us open Termux, which avoids needing its "draw over apps" permission.
            putExtra("$PACKAGE.RUN_COMMAND_SESSION_ACTION", "2")
        } ?: if (openApp()) null else "Could not open Termux"

    fun openApp(): Boolean {
        val launch = context.packageManager.getLaunchIntentForPackage(PACKAGE) ?: return false
        context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return true
    }

    private fun send(
        script: String,
        args: Array<out String>,
        background: Boolean,
        extras: Intent.() -> Unit,
    ): String? {
        val intent = Intent("$PACKAGE.RUN_COMMAND")
            .setClassName(PACKAGE, "$PACKAGE.app.RunCommandService")
            .putExtra("$PACKAGE.RUN_COMMAND_PATH", "$PREFIX/bin/bash")
            .putExtra("$PACKAGE.RUN_COMMAND_ARGUMENTS", arrayOf("-c", script, "termux-manager", *args))
            .putExtra("$PACKAGE.RUN_COMMAND_WORKDIR", HOME)
            .putExtra("$PACKAGE.RUN_COMMAND_BACKGROUND", background)
            .apply(extras)
        return try {
            if (context.startService(intent) == null) "Termux is not installed" else null
        } catch (_: SecurityException) {
            "Permission to run commands in Termux is missing"
        } catch (_: IllegalStateException) {
            "Android blocked the command because the app is in the background"
        }
    }

    companion object {
        const val PACKAGE = "com.termux"
        const val PERMISSION = "com.termux.permission.RUN_COMMAND"
        private const val PREFIX = "/data/data/com.termux/files/usr"
        private const val HOME = "/data/data/com.termux/files/home"

        // Starts at the clock so ids from a previous app process are not reused.
        private val nextId = AtomicInteger((System.currentTimeMillis() / 100).toInt())
        internal val pending = ConcurrentHashMap<Int, CompletableDeferred<TermuxResult>>()
    }
}

/** Receives command results from Termux. */
class ResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val answer = Termux.pending[intent.getIntExtra(EXTRA_ID, 0)] ?: return
        val result = intent.getBundleExtra("result")
        answer.complete(
            if (result == null) {
                TermuxResult(error = "Termux sent an empty result")
            } else {
                TermuxResult(
                    stdout = result.getString("stdout").orEmpty(),
                    stderr = result.getString("stderr").orEmpty(),
                    exitCode = result.getInt("exitCode", -1),
                    error = result.getString("errmsg")
                        ?.takeIf { result.getInt("err", Activity.RESULT_OK) != Activity.RESULT_OK },
                )
            },
        )
    }

    companion object {
        const val EXTRA_ID = "id"
    }
}
