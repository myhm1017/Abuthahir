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
        if (!BlockStore.tamperGuard.value || !BlockStore.hasActiveBlocks()) return
        val now = SystemClock.uptimeMillis()
        if (isContentChange && now - lastGuardScanAt < 400) return
        lastGuardScanAt = now
        val root = rootInActiveWindow ?: return
        if (root.packageName?.toString() != pkg) return
        if (showsServiceSwitch(root)) {
            performGlobalAction(GLOBAL_ACTION_BACK)
            kick(pkg, BlockedActivity.forGuard(this))
            return
        }
        // Force stop would disconnect this service. Only the "Force stop?" confirmation for
        // Cooldown is closed; the App info page itself, and its Uninstall button, stay usable.
        val texts = root.findAccessibilityNodeInfosByText("Force stop").mapNotNull { it.text?.toString()?.trim() }
        val hasForceStopButton = texts.any { it.equals("Force stop", ignoreCase = true) }
        val hasForceStopDialog = texts.any { it.startsWith("Force stop", ignoreCase = true) && it.endsWith("?") }
        if (hasForceStopButton) {
            // An App info page: remember whether it is Cooldown's.
            cooldownInfoOpen = root.findAccessibilityNodeInfosByText(appLabel)
                .any { it.text?.toString()?.trim().equals(appLabel, ignoreCase = true) }
        } else if (hasForceStopDialog && cooldownInfoOpen) {
            performGlobalAction(GLOBAL_ACTION_BACK)
            Toast.makeText(this, "Force stop is disabled while apps are locked", Toast.LENGTH_SHORT).show()
        }
    }

    private var cooldownInfoOpen = false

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
