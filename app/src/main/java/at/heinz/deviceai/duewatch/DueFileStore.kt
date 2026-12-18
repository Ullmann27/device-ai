package at.heinz.deviceai.duewatch

import java.io.File
import java.io.IOException

/**
 * The book in the app's private files: `duewatch/book.json` under [dir] (normally `filesDir`; `allowBackup="false"`,
 * so no cloud backup). Written atomically: first `book.json.tmp`, then renamed over the old file, so a crash leaves
 * either the old or the new book, never half of one.
 */
internal class DueFileStore(dir: File) : DueStore {
    private val folder = File(dir, FOLDER)
    val file = File(folder, NAME)
    private val temp = File(folder, "$NAME.tmp")

    override fun read(): String? {
        if (!file.exists()) return null
        if (file.length() > MAX_BYTES) throw IOException("book too large")
        return file.readText(Charsets.UTF_8)
    }

    override fun write(text: String) {
        if (!folder.isDirectory && !folder.mkdirs()) throw IOException("no folder")
        temp.writeText(text, Charsets.UTF_8)
        if (!temp.renameTo(file)) {
            temp.delete()
            throw IOException("rename failed")
        }
    }

    /** Deletes the book; a book that is still there afterwards is an [IOException] – „Gelöscht“ is said only when it is gone. */
    override fun delete() {
        temp.delete()
        if (!file.delete() && file.exists()) throw IOException("book not deleted")
    }

    companion object {
        const val FOLDER = "duewatch"
        const val NAME = "book.json"
        /** A book is a few kilobytes; anything far larger is not read (it counts as broken and is left alone). */
        const val MAX_BYTES = 512L * 1024
    }
}
