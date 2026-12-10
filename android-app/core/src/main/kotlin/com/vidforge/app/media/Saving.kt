package com.vidforge.app.media

/** Where finished files go. */
sealed interface SaveTarget {
    /** Next to the original file, when Android reveals its folder; otherwise the VidForge folder. */
    data object Original : SaveTarget

    /** Movies/VidForge, Music/VidForge or Pictures/VidForge, depending on the output type. */
    data object AppFolder : SaveTarget

    /** A folder the user picked once with the system folder picker. */
    data class Folder(val treeUri: String, val label: String) : SaveTarget

    fun encode(): String = when (this) {
        Original -> "original"
        AppFolder -> "app"
        is Folder -> "folder\n$label\n$treeUri"
    }

    companion object {
        fun decode(s: String?): SaveTarget = when {
            s == null || s == "original" -> Original
            s == "app" -> AppFolder
            s.startsWith("folder\n") -> s.split('\n', limit = 3).let { if (it.size == 3) Folder(it[2], it[1]) else Original }
            else -> Original
        }
    }
}

/**
 * Output file names: the original name with the new extension, and " (1)", " (2)"… added when
 * that name is already taken in the destination folder or by another file in the same batch.
 */
object OutputNaming {
    private val illegal = Regex("[\\\\/:*?\"<>|\\u0000-\\u001F]")

    /** File name without its extension, made safe for every file system. */
    fun stem(displayName: String): String {
        val dot = displayName.lastIndexOf('.')
        val raw = if (dot >= 0) displayName.substring(0, dot) else displayName
        return raw.replace(illegal, "_").trim().trimEnd('.').take(120).ifEmpty { "video" }
    }

    fun extensionOf(displayName: String): String =
        displayName.substringAfterLast('.', "").lowercase()

    fun candidate(stem: String, ext: String, n: Int): String = if (n == 0) "$stem.$ext" else "$stem ($n).$ext"

    /** First free name. [taken] is case-insensitive, like Android's shared storage. */
    fun unique(stem: String, ext: String, taken: (String) -> Boolean): String {
        var n = 0
        while (true) {
            val name = candidate(stem, ext, n)
            if (!taken(name)) return name
            n++
        }
    }

    /**
     * Predicts names for a batch, in order. [folderOf] says which folder each file lands in;
     * [existing] lists names already known to be in each folder (e.g. the originals themselves).
     */
    fun planBatch(
        sources: List<String>,
        outputExt: (Int) -> String,
        folderOf: (Int) -> String,
        existing: (String) -> Set<String>,
    ): List<String> {
        val used = HashMap<String, MutableSet<String>>()
        return sources.mapIndexed { i, src ->
            val folder = folderOf(i)
            val taken = used.getOrPut(folder) { existing(folder).mapTo(HashSet()) { it.lowercase() } }
            val name = unique(stem(src), outputExt(i)) { it.lowercase() in taken }
            taken += name.lowercase()
            name
        }
    }
}
