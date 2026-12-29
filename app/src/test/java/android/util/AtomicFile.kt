package android.util

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** The SDK's stub throws from every method; this one reads and replaces the file as the real one does. */
class AtomicFile(private val file: File) {
    private val next = File(file.path + ".new")

    fun openRead() = FileInputStream(file).also { reads++ }
    fun startWrite() = FileOutputStream(next)
    fun failWrite(stream: FileOutputStream?) { stream?.close(); next.delete() }
    fun finishWrite(stream: FileOutputStream?) {
        stream?.close()
        Files.move(next.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
    }

    companion object {
        /** How often any file was opened for reading. */
        @Volatile var reads = 0
            private set
    }
}
