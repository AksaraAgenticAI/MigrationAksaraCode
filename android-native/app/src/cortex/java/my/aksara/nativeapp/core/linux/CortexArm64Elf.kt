package my.aksara.nativeapp.core.linux

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Reject malformed bootstrap candidates before passing them to cortex-exec.
 * The kernel and upstream runner still decide whether the program can execute. */
internal object CortexArm64Elf {
    fun valid(file: File, loader: Boolean = false): Boolean {
        if (!file.isFile) return false
        return try {
            RandomAccessFile(file, "r").use { input ->
                val length = input.length()
                fun block(offset: Long, size: Int): ByteBuffer {
                    val bytes = ByteArray(size)
                    input.seek(offset)
                    input.readFully(bytes)
                    return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
                }
                val header = block(0, 64)
                if (header.getInt(0) != 0x464c457f || header.get(4).toInt() != 2 ||
                    header.get(5).toInt() != 1 || header.get(6).toInt() != 1 ||
                    header.getShort(18).toInt() != 183 || header.getInt(20) != 1) return false
                val type = header.getShort(16).toInt()
                if (type != 3 && (loader || type != 2)) return false
                val entry = header.getLong(24)
                val table = header.getLong(32)
                val count = header.getShort(56).toInt() and 65535
                // The pinned cortex-exec.c (v1.29.1 through v1.30.11) uses a fixed 64-entry MAX_PHDRS table for the mapped loader.
                if (loader && count > 64) return false
                if (header.getShort(52).toInt() != 64 || header.getShort(54).toInt() != 56 ||
                    count == 0 || table < 64 || table > length - 56L * count) return false
                var executableEntry = false
                val programs = block(table, 56 * count)
                for (index in 0 until count) {
                    val base = index * 56
                    if (programs.getInt(base) != 1) continue
                    val offset = programs.getLong(base + 8)
                    val address = programs.getLong(base + 16)
                    val bytes = programs.getLong(base + 32)
                    val memory = programs.getLong(base + 40)
                    if (offset < 0 || address < 0 || bytes < 0 || memory < bytes ||
                        (bytes > 0 && offset > length - bytes) || address > Long.MAX_VALUE - memory) return false
                    if ((programs.getInt(base + 4) and 1) != 0 &&
                        entry >= address && entry - address < bytes) executableEntry = true
                }
                executableEntry
            }
        } catch (_: java.io.IOException) {
            false
        }
    }
}
