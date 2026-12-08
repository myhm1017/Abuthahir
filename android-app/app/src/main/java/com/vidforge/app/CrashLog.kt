package com.vidforge.app

import android.app.Application
import android.content.Context
import android.os.Build
import android.util.Log
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * On-device crash diary. Nothing ever leaves the phone: if the app crashes, the details are
 * saved to private storage and shown on the next launch so the user can copy them if they
 * choose to report the problem.
 */
object CrashLog {
    private const val CRASH = "last_crash.txt"
    private const val DIAG = "diagnostics.txt"
    private const val DIAG_MAX = 24 * 1024

    fun install(app: Application) {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                val text = header(app) + "Thread: ${thread.name}\n\n" + stack(error) + recentDiagnostics(app)
                File(app.filesDir, CRASH).writeText(text)
            }
            previous?.uncaughtException(thread, error)
        }
    }

    /** Notes a handled problem. Kept quietly and only shown alongside a later crash report. */
    fun record(context: Context, what: String, error: Throwable) {
        Log.w("VidForge", what, error)
        runCatching {
            val f = File(context.filesDir, DIAG)
            val old = if (f.exists()) f.readText().takeLast(DIAG_MAX) else ""
            f.writeText(old + "\n--- ${stamp()} · $what\n" + stack(error).lineSequence().take(25).joinToString("\n"))
        }
    }

    /** The report from the last crash, if the app crashed since it was last shown. */
    fun pending(context: Context): String? =
        runCatching { File(context.filesDir, CRASH).takeIf { it.exists() }?.readText() }.getOrNull()

    fun clear(context: Context) { runCatching { File(context.filesDir, CRASH).delete() } }

    private fun recentDiagnostics(context: Context): String {
        val f = File(context.filesDir, DIAG)
        return if (f.exists()) "\n\nEarlier notes:\n" + f.readText().takeLast(6 * 1024) else ""
    }

    private fun header(context: Context): String {
        val version = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull()
        return "VidForge $version crash report · ${stamp()}\n" +
            "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · ${Build.MANUFACTURER} ${Build.MODEL}\n"
    }

    private fun stamp() = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())

    private fun stack(t: Throwable) = StringWriter().also { t.printStackTrace(PrintWriter(it)) }.toString()
}

class VidForgeApp : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
    }
}
