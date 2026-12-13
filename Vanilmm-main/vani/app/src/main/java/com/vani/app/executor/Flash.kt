package com.vani.app.executor

import android.content.Context
import android.util.Log
import com.vani.app.assistant.LocalControls
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Flash mode: one master switch that puts every local path (typed or spoken controls, saved controls, saved actions)
 * on the shortest route. While it is on:
 *  - speech is handed over the moment it stops changing (no silence timer, no fallback delay),
 *  - direct framework controls (volume, media, DND, brightness, torch, rotation, ringer) and global actions
 *    (home, back, recents, lock, shade...) are called straight away with no "did the screen change?" verification,
 *  - the confirmation is a beep, never a spoken sentence (answers such as battery / time and failures are still spoken),
 *  - saved actions run on the fast lane,
 *  - logging, history and overlay work happen after the action, off the critical path.
 * The cost is honesty about results: a command is reported as "sent", not "proven". Turn Flash off for that.
 * The flag lives in its own SharedPreferences file (like No wait) so "Reset controls" does not clear it.
 */
object Flash {
    /** Read from hot paths (including code that has no Context), so it is a plain volatile field. */
    @Volatile var on: Boolean = false
        private set

    /** Digits or number words at the end of a command ("volume to 5" may become "50"): wait this long for more. */
    const val NUMBER_WAIT_MS = 220

    /** Background scope for work that must not delay the action (verification retries, history, logs). */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private const val FILE = "vani_speech"
    private const val KEY = "flash"

    fun load(ctx: Context) {
        on = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean(KEY, false)
        if (on) prewarm(ctx)
    }

    fun set(ctx: Context, v: Boolean) {
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putBoolean(KEY, v).apply()
        on = v
        if (v) prewarm(ctx)
    }

    /**
     * Pays every one-time cost now: the ~100 control patterns, the system service handles and the torch id,
     * so the first command after turning Flash on is as fast as the hundredth.
     */
    fun prewarm(ctx: Context) {
        val app = ctx.applicationContext
        scope.launch {
            runCatching { LocalControls.match("volume up") }
            runCatching { LocalControls.match("turn off wifi") }
            runCatching { app.getSystemService(android.media.AudioManager::class.java) }
            runCatching { app.getSystemService(android.app.NotificationManager::class.java) }
            runCatching { app.getSystemService(android.os.PowerManager::class.java) }
            runCatching { SystemControl.warmTorch(app) }
        }
    }

    /** Starts the clock for one action; read it with [ms]. */
    fun now(): Long = System.nanoTime()

    /** Milliseconds since [t0] with one decimal, e.g. "7.4". */
    fun ms(t0: Long): String = "%.1f".format((System.nanoTime() - t0) / 1_000_000.0)

    fun log(what: String, t0: Long) {
        Log.i("VaniFlash", "$what took ${ms(t0)} ms")
    }
}
