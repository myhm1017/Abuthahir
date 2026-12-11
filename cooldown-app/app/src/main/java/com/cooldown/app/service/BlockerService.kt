package com.cooldown.app.service

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast
import com.cooldown.app.BlockedActivity
import com.cooldown.app.R
import com.cooldown.app.data.BlockStore

/**
 * Watches which app comes to the front. If that app is locked, it goes to the home
 * screen and shows the lock page. Nothing else on the phone is changed, so once a lock
 * ends — or Cooldown is uninstalled — every app opens normally again.
 *
 * Tamper protection (on by default) covers only the page that switches this service off
 * and the "Force stop?" confirmation for Cooldown. Uninstalling Cooldown is never
 * blocked: it is the emergency exit.
 */
class BlockerService : AccessibilityService() {

    private var lastKickPkg: String? = null
    private var lastKickAt = 0L
    private var lastGuardScanAt = 0L
    private lateinit var guardMarkers: List<String>
    private lateinit var appLabel: String

    override fun onServiceConnected() {
        super.onServiceConnected()
        BlockStore.init(this)
        appLabel = getString(R.string.app_name)
        guardMarkers = listOf(
            getString(R.string.accessibility_marker),            // our description text
            "Use " + getString(R.string.app_name),              // the on/off switch label
        )
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        val pkg = event.packageName?.toString() ?: return
        if (pkg == packageName) return

        val isStateChange = event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        val isContentChange = event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
        if (!isStateChange && !isContentChange) return

        // 1) A locked app came to the front: send it away.
        if (BlockStore.activeBlockFor(pkg) != null) {
            // Content changes also come from windows in the background; act only on the front one.
            if (isContentChange && rootInActiveWindow?.packageName?.toString() != pkg) return
            kick(pkg, BlockedActivity.forApp(this, pkg))
            return
        }

        // 2) Tamper protection: only Cooldown's own accessibility on/off page in Settings.
        if (!pkg.contains("settings")) return
        if (!BlockStore.tamperGuard.value) return
        val now = SystemClock.uptimeMillis()
        if (isContentChange && now - lastGuardScanAt < 400) return
        lastGuardScanAt = now
        guardScan(pkg, event.text.map { it.toString() }, pageChanged = isStateChange)
        // A new dialog is often reported before it becomes the active window: look again shortly.
        if (isStateChange) handler.postDelayed({ guardScan(pkg, emptyList(), pageChanged = false) }, 600)
    }

    private fun guardScan(pkg: String, eventText: List<String>, pageChanged: Boolean) {
        if (!BlockStore.tamperGuard.value || !BlockStore.hasActiveBlocks()) return
        // Every window Settings has open (page + any dialog on top of it).
        val roots = windows.mapNotNull { it.root }
            .filter { it.packageName?.toString() == pkg }
            .ifEmpty { listOfNotNull(rootInActiveWindow).filter { it.packageName?.toString() == pkg } }
        if (roots.isEmpty()) return

        if (roots.any { showsServiceSwitch(it) }) {
            performGlobalAction(GLOBAL_ACTION_BACK)
            kick(pkg, BlockedActivity.forGuard(this))
            return
        }

        // Force stop would switch this service off. Only the "Force stop?" confirmation for
        // Cooldown is closed; the App info page itself, and its Uninstall button, stay usable.
        val texts = roots.flatMap { r ->
            r.findAccessibilityNodeInfosByText("Force stop").mapNotNull { it.text?.toString()?.trim() }
        } + eventText.map { it.trim() }
        val hasForceStopButton = texts.any { it.equals("Force stop", ignoreCase = true) }
        val hasForceStopDialog = texts.any { it.startsWith("Force stop", ignoreCase = true) && it.endsWith("?") }
        // Remember whether the App info page underneath is Cooldown's. The title can be missing
        // from a scan taken mid-redraw, so a "yes" sticks until a real page change says otherwise.
        val showsCooldownTitle = roots.any { r ->
            r.findAccessibilityNodeInfosByText(appLabel)
                .any { it.text?.toString()?.trim().equals(appLabel, ignoreCase = true) }
        }
        if (hasForceStopButton && showsCooldownTitle) {
            cooldownInfoOpen = true
        } else if (pageChanged && !hasForceStopDialog) {
            cooldownInfoOpen = false
        }
        if (hasForceStopDialog && cooldownInfoOpen) {
            performGlobalAction(GLOBAL_ACTION_BACK)
            Toast.makeText(this, "Force stop is disabled while apps are locked", Toast.LENGTH_SHORT).show()
        }
    }


    /**
     * Covers the app with the lock page. (Pressing Home first would make Android hold back
     * the lock page for ~5 seconds.) If the app is somehow still in front shortly after,
     * fall back to pressing Home so it can never be used.
     */
    private fun kick(pkg: String, screen: android.content.Intent) {
        val now = SystemClock.uptimeMillis()
        if (pkg == lastKickPkg && now - lastKickAt < 1500) return
        lastKickPkg = pkg
        lastKickAt = now
        try {
            startActivity(screen)
        } catch (e: Exception) {
            performGlobalAction(GLOBAL_ACTION_HOME)
            return
        }
        handler.postDelayed({
            if (rootInActiveWindow?.packageName?.toString() == pkg) {
                performGlobalAction(GLOBAL_ACTION_HOME)
            }
        }, 2000)
    }

    private val handler = android.os.Handler(android.os.Looper.getMainLooper())

    private fun showsServiceSwitch(root: android.view.accessibility.AccessibilityNodeInfo): Boolean {
        return guardMarkers.any { marker ->
            root.findAccessibilityNodeInfosByText(marker).any { node ->
                val t = node.text?.toString() ?: return@any false
                if (marker.startsWith("Use ")) t.equals(marker, ignoreCase = true)
                else t.contains(marker, ignoreCase = true)
            }
        }
    }

    override fun onInterrupt() = Unit

    companion object {
        /**
         * Whether the App info page on screen is Cooldown's. Kept per process, not per service
         * instance, because Android can reconnect the service (for example when another
         * accessibility tool connects) between showing the page and its "Force stop?" dialog.
         */
        @Volatile private var cooldownInfoOpen = false

        fun isEnabled(context: Context): Boolean {
            val enabled = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            ) ?: return false
            val me = ComponentName(context, BlockerService::class.java)
            return enabled.split(':').any { ComponentName.unflattenFromString(it) == me }
        }
    }
}
