package com.cooldown.app.service

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.SystemClock
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.cooldown.app.BlockedActivity
import com.cooldown.app.R
import com.cooldown.app.data.BlockStore

/**
 * Watches which app comes to the front. If it is locked, it sends the user home and
 * shows the lock screen. While anything is locked and tamper protection is on, it also
 * closes the system screens that could switch Cooldown off or uninstall it.
 */
class BlockerService : AccessibilityService() {

    private var lastKickPkg: String? = null
    private var lastKickAt = 0L
    private var lastGuardScanAt = 0L
    private var launcherPkg: String? = null
    private lateinit var appLabel: String

    override fun onServiceConnected() {
        super.onServiceConnected()
        BlockStore.init(this)
        appLabel = getString(R.string.app_name)
        launcherPkg = packageManager
            .resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY)
            ?.activityInfo?.packageName
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        val pkg = event.packageName?.toString() ?: return
        if (pkg == packageName) return

        val isStateChange = event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        val isContentChange = event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
        if (!isStateChange && !isContentChange) return

        // 1) Locked app in front -> kick it out.
        val block = BlockStore.activeBlockFor(pkg)
        if (block != null) {
            // Content changes also arrive from background windows; only act on the front one.
            if (isContentChange && rootInActiveWindow?.packageName?.toString() != pkg) return
            kick(pkg) {
                BlockedActivity.intent(this, BlockedActivity.MODE_APP, block.label, block.endAt)
            }
            return
        }

        // 2) Tamper protection: block the screens that could disable or remove Cooldown.
        if (!BlockStore.tamperGuard.value || !BlockStore.hasActiveBlocks()) return
        if (!isTamperCandidate(pkg)) return
        val now = SystemClock.uptimeMillis()
        if (isContentChange && now - lastGuardScanAt < 400) return
        lastGuardScanAt = now

        if (showsCooldownControls(pkg, event)) {
            performGlobalAction(GLOBAL_ACTION_BACK)
            val endAt = BlockStore.blocks.value.maxOfOrNull { it.endAt } ?: return
            kick(pkg) {
                BlockedActivity.intent(this, BlockedActivity.MODE_GUARD, appLabel, endAt)
            }
        }
    }

    private fun kick(pkg: String, screen: () -> Intent) {
        val now = SystemClock.uptimeMillis()
        if (pkg == lastKickPkg && now - lastKickAt < 1500) return
        lastKickPkg = pkg
        lastKickAt = now
        performGlobalAction(GLOBAL_ACTION_HOME)
        startActivity(screen())
    }

    private fun isTamperCandidate(pkg: String): Boolean =
        pkg.contains("settings") ||
            pkg.contains("packageinstaller") ||
            pkg.contains("permissioncontroller") ||
            pkg == launcherPkg

    /**
     * Settings / installer screens: any item labelled exactly "Cooldown" (app info,
     * accessibility list, uninstall dialog). Launchers: an uninstall prompt naming Cooldown.
     */
    private fun showsCooldownControls(pkg: String, event: AccessibilityEvent): Boolean {
        val isLauncher = pkg == launcherPkg
        fun matches(text: CharSequence?): Boolean {
            val t = text?.toString()?.trim() ?: return false
            return if (isLauncher) {
                t.contains(appLabel, ignoreCase = true) && t.contains("uninstall", ignoreCase = true)
            } else {
                t.equals(appLabel, ignoreCase = true)
            }
        }
        if (event.text.any { matches(it) }) return true
        val root = rootInActiveWindow ?: return false
        if (root.packageName?.toString() != pkg) return false
        val hits: List<AccessibilityNodeInfo> = root.findAccessibilityNodeInfosByText(appLabel)
        return hits.any { matches(it.text) || matches(it.contentDescription) }
    }

    override fun onInterrupt() = Unit

    companion object {
        fun isEnabled(context: Context): Boolean {
            val enabled = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            ) ?: return false
            val me = ComponentName(context, BlockerService::class.java)
            return enabled.split(':').any {
                ComponentName.unflattenFromString(it) == me
            }
        }
    }
}
