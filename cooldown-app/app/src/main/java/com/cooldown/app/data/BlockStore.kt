package com.cooldown.app.data

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import android.provider.Settings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * One locked app.
 * [endAt] is the unlock time on the wall clock; [endElapsed] is the same moment on the
 * uptime clock of the boot it was set in ([bootCount]). See [LockTiming].
 */
data class Block(
    val packageName: String,
    val label: String,
    val startAt: Long,
    val endAt: Long,
    val endElapsed: Long,
    val bootCount: Int,
)

/**
 * Single source of truth for locks, shared by the UI and the blocking service (same process).
 *
 *  - Locks can be added or made longer, never shortened or removed by hand.
 *  - A lock ends by itself as soon as its time is up; expired locks are deleted.
 *  - Everything is stored inside the app only, so uninstalling Cooldown removes every lock.
 */
object BlockStore {
    private const val PREFS = "cooldown"
    private const val KEY_BLOCKS = "blocks"
    private const val KEY_GUARD = "tamper_guard"

    private lateinit var appContext: Context
    private lateinit var prefs: SharedPreferences
    private val lock = Any()

    private val _blocks = MutableStateFlow<List<Block>>(emptyList())
    /** Locks that are still running. */
    val blocks: StateFlow<List<Block>> = _blocks.asStateFlow()

    private val _tamperGuard = MutableStateFlow(true)
    val tamperGuard: StateFlow<Boolean> = _tamperGuard.asStateFlow()

    fun init(context: Context) {
        synchronized(lock) {
            if (::prefs.isInitialized) return
            appContext = context.applicationContext
            prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            _blocks.value = read()
            _tamperGuard.value = prefs.getBoolean(KEY_GUARD, true)
        }
        refresh()
    }

    // --- time ----------------------------------------------------------------------

    // A reboot always restarts this process, so the boot count is read once.
    private val cachedBootCount: Int by lazy {
        try {
            Settings.Global.getInt(appContext.contentResolver, Settings.Global.BOOT_COUNT)
        } catch (e: Exception) {
            LockTiming.UNKNOWN_BOOT
        }
    }

    private fun bootCount(): Int = cachedBootCount

    private fun autoTime(): Boolean =
        Settings.Global.getInt(appContext.contentResolver, Settings.Global.AUTO_TIME, 1) == 1

    /** Milliseconds left on [block]; 0 means it is unlocked. */
    fun remaining(block: Block): Long = LockTiming.remaining(
        block,
        wallNow = System.currentTimeMillis(),
        elapsedNow = SystemClock.elapsedRealtime(),
        bootCount = bootCount(),
        autoTime = autoTime(),
    )

    /** When the lock ends, as a time of day for display. */
    fun unlockTime(block: Block): Long = System.currentTimeMillis() + remaining(block)

    fun progress(block: Block): Float {
        val total = (block.endAt - block.startAt).coerceAtLeast(1L)
        return (1f - remaining(block).toFloat() / total).coerceIn(0f, 1f)
    }

    // --- locks ---------------------------------------------------------------------

    /** Deletes locks whose time is up. Cheap: called every second and on every app switch. */
    fun refresh() {
        synchronized(lock) {
            val current = _blocks.value
            val active = current.filter { remaining(it) > 0L }
            if (active.size != current.size) {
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

    /** Locks the apps until [endAt]. If an app is already locked for longer, the longer lock stays. */
    fun lock(apps: List<Pair<String, String>>, endAt: Long) {
        synchronized(lock) {
            val wallNow = System.currentTimeMillis()
            val duration = endAt - wallNow
            if (duration <= 0L) return
            val elapsedNow = SystemClock.elapsedRealtime()
            val boot = bootCount()
            val byPkg = _blocks.value.associateBy { it.packageName }.toMutableMap()
            for ((pkg, label) in apps) {
                val existing = byPkg[pkg]
                if (existing != null && remaining(existing) >= duration) continue
                byPkg[pkg] = Block(
                    packageName = pkg,
                    label = label,
                    startAt = existing?.startAt ?: wallNow,
                    endAt = endAt,
                    endElapsed = elapsedNow + duration,
                    bootCount = boot,
                )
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

    // --- storage -------------------------------------------------------------------

    private fun read(): List<Block> {
        val raw = prefs.getString(KEY_BLOCKS, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map {
                val o = arr.getJSONObject(it)
                Block(
                    packageName = o.getString("pkg"),
                    label = o.getString("label"),
                    startAt = o.getLong("start"),
                    endAt = o.getLong("end"),
                    endElapsed = o.optLong("endElapsed", 0L),
                    bootCount = o.optInt("boot", LockTiming.UNKNOWN_BOOT),
                )
            }
        } catch (e: Exception) {
            // Unreadable data never keeps anything locked.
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
                    .put("endElapsed", it.endElapsed)
                    .put("boot", it.bootCount)
            )
        }
        // commit() rather than apply(): a new lock must survive an immediate reboot.
        prefs.edit().putString(KEY_BLOCKS, arr.toString()).commit()
    }
}
