package com.cooldown.app.data

import android.content.Context
import android.content.Intent
import android.graphics.drawable.Drawable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

data class AppEntry(val packageName: String, val label: String)

/** Lists apps that have a launcher icon, and caches their icons. */
object InstalledApps {
    private val iconCache = ConcurrentHashMap<String, ImageBitmap>()

    suspend fun load(context: Context): List<AppEntry> = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        pm.queryIntentActivities(intent, 0)
            .asSequence()
            .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
            .filter { (pkg, _) -> pkg != context.packageName }
            .distinctBy { it.first }
            .map { (pkg, label) -> AppEntry(pkg, label) }
            .sortedBy { it.label.lowercase() }
            .toList()
    }

    fun icon(context: Context, packageName: String): ImageBitmap? {
        iconCache[packageName]?.let { return it }
        return try {
            val d: Drawable = context.packageManager.getApplicationIcon(packageName)
            d.toBitmap(96, 96).asImageBitmap().also { iconCache[packageName] = it }
        } catch (e: Exception) {
            null
        }
    }
}
