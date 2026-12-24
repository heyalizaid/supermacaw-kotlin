package com.supermacaw.sdk

import java.io.File
import java.io.IOException
import java.util.UUID

internal class Installation(val id: String, val consumedPlay: Boolean)

// Keep only a scoped random UUID and a completion marker. The noBackup root
// is resolved lazily after consent. Atomic renames also survive a killed app.
internal class InstallationStore(private val directory: () -> File) {
    private companion object {
        val lock = Any()
    }

    fun read(scope: String, markConsumed: Boolean = false): Installation = synchronized(lock) {
        try {
            val root = File(directory(), "supermacaw")
            if (!root.isDirectory && !root.mkdirs() && !root.isDirectory) throw IOException()
            val file = File(root, scope)
            val saved = if (file.exists()) {
                if (file.length() !in 1L..40L) throw IOException()
                val parts = file.readText().split('\n')
                if (parts.size != 2 || !uuid.matches(parts[0]) || parts[1] !in listOf("0", "1")) throw IOException()
                Installation(parts[0], parts[1] == "1")
            } else null
            if (saved != null && (!markConsumed || saved.consumedPlay)) return@synchronized saved
            val id = saved?.id ?: UUID.randomUUID().toString()
            val temp = File(root, "$scope.tmp")
            temp.outputStream().use { output ->
                output.write((id + "\n" + if (markConsumed) "1" else "0").toByteArray())
                output.fd.sync()
            }
            if (!temp.renameTo(file)) throw IOException()
            Installation(id, markConsumed)
        } catch (_: IOException) {
            throw SuperMacawException(ErrorCode.STORAGE)
        } catch (_: SecurityException) {
            throw SuperMacawException(ErrorCode.STORAGE)
        }
    }
}
