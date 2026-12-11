package com.cooldown.app.data

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

/** One locked app. It is released automatically once the clock passes [endAt]. */
data class Block(
    val packageName: String,
    val label: String,
    val startAt: Long,
    val endAt: Long,
) {
    fun isActive(now: Long = System.currentTimeMillis()) = now < endAt
    fun progress(now: Long = System.currentTimeMillis()): Float {
        val total = (endAt - startAt).coerceAtLeast(1L)
        return ((now - startAt).toFloat() / total).coerceIn(0f, 1f)
    }
}

/**
 * Single source of truth for locks. It is shared by the UI and the accessibility
 * service, which run in the same process.
 *
 * Rules:
 *  - Locks can be added or extended, never shortened or removed by hand.
 *  - A lock ends on its own when its end time passes (expired locks are dropped).
 *  - Changing the phone's clock does not end a lock early: wall-clock jumps are
 *    detected against the monotonic clock and the end times move with them.
 */
object BlockStore {
    private const val PREFS = "cooldown"
    private const val KEY_BLOCKS = "blocks"
    private const val KEY_GUARD = "tamper_guard"
    private const val KEY_LAST_WALL = "last_wall"
    private const val KEY_LAST_ELAPSED = "last_elapsed"

    /** Clock jumps smaller than this are ordinary network time corrections. */
    private const val CLOCK_JUMP_THRESHOLD_MS = 30_000L

    private lateinit var prefs: SharedPreferences
    private val lock = Any()

    private val _blocks = MutableStateFlow<List<Block>>(emptyList())
    val blocks: StateFlow<List<Block>> = _blocks.asStateFlow()

    private val _tamperGuard = MutableStateFlow(true)
    val tamperGuard: StateFlow<Boolean> = _tamperGuard.asStateFlow()

    fun init(context: Context) {
        synchronized(lock) {
            if (::prefs.isInitialized) return
            prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            _blocks.value = read()
            _tamperGuard.value = prefs.getBoolean(KEY_GUARD, true)
            if (!prefs.contains(KEY_LAST_WALL)) saveClockBaseline()
        }
        refresh()
    }

    /** Corrects for clock changes and drops expired locks. Cheap: call it often. */
    fun refresh() {
        synchronized(lock) {
            var list = _blocks.value
            val shift = consumeClockJump()
            if (shift != 0L && list.isNotEmpty()) {
                list = list.map { it.copy(startAt = it.startAt + shift, endAt = it.endAt + shift) }
            }
            val now = System.currentTimeMillis()
            val active = list.filter { it.isActive(now) }
            if (active != _blocks.value) {
                _blocks.value = active
                write(active)
            }
        }
    }

    fun activeBlockFor(packageName: String): Block? {
        refresh()
        return _blocks.value.firstOrNull { it.packageName == packageName }
    }

    fun hasActiveBlocks(): Boolean {
        refresh()
        return _blocks.value.isNotEmpty()
    }

    /** Locks the apps until [endAt]. If an app is already locked longer, the longer lock wins. */
    fun lock(apps: List<Pair<String, String>>, endAt: Long) {
        synchronized(lock) {
            val now = System.currentTimeMillis()
            if (endAt <= now) return
            val byPkg = _blocks.value.associateBy { it.packageName }.toMutableMap()
            for ((pkg, label) in apps) {
                val existing = byPkg[pkg]
                byPkg[pkg] = when {
                    existing == null -> Block(pkg, label, now, endAt)
                    existing.endAt >= endAt -> existing
                    else -> existing.copy(endAt = endAt)
                }
            }
            val updated = byPkg.values.sortedBy { it.endAt }
            _blocks.value = updated
            write(updated)
        }
    }

    /** Tamper protection can only be switched off while nothing is locked. */
    fun setTamperGuard(enabled: Boolean): Boolean {
        synchronized(lock) {
            if (!enabled && hasActiveBlocks()) return false
            _tamperGuard.value = enabled
            prefs.edit().putBoolean(KEY_GUARD, enabled).apply()
            return true
        }
    }

    // --- clock-change detection -------------------------------------------------

    /**
     * Returns how far the wall clock moved relative to real elapsed time since the
     * last check (positive = clock moved forward), and resets the baseline.
     * After a reboot the monotonic clock restarts, so the baseline is just reset.
     */
    private fun consumeClockJump(): Long {
        val wall = System.currentTimeMillis()
        val elapsed = SystemClock.elapsedRealtime()
        val lastWall = prefs.getLong(KEY_LAST_WALL, wall)
        val lastElapsed = prefs.getLong(KEY_LAST_ELAPSED, elapsed)
        if (elapsed < lastElapsed) { // rebooted
            saveClockBaseline()
            return 0L
        }
        val jump = (wall - lastWall) - (elapsed - lastElapsed)
        // Only write the baseline back now and then to avoid constant disk writes.
        if (abs(jump) >= CLOCK_JUMP_THRESHOLD_MS || elapsed - lastElapsed > 60_000L) {
            saveClockBaseline()
        }
        return if (abs(jump) >= CLOCK_JUMP_THRESHOLD_MS) jump else 0L
    }

    private fun saveClockBaseline() {
        prefs.edit()
            .putLong(KEY_LAST_WALL, System.currentTimeMillis())
            .putLong(KEY_LAST_ELAPSED, SystemClock.elapsedRealtime())
            .apply()
    }

    // --- persistence ----------------------------------------------------------------

    private fun read(): List<Block> {
        val raw = prefs.getString(KEY_BLOCKS, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map {
                val o = arr.getJSONObject(it)
                Block(o.getString("pkg"), o.getString("label"), o.getLong("start"), o.getLong("end"))
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun write(list: List<Block>) {
        val arr = JSONArray()
        list.forEach {
            arr.put(
                JSONObject()
                    .put("pkg", it.packageName)
                    .put("label", it.label)
                    .put("start", it.startAt)
                    .put("end", it.endAt)
            )
        }
        // commit() rather than apply(): a lock must survive an immediate reboot.
        prefs.edit().putString(KEY_BLOCKS, arr.toString()).commit()
    }
}
