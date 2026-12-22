package dev.weft.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/** One file per key in [directory]. A crash while writing leaves the previous value intact. Not encrypted. */
public class FileStorage(private val directory: File) : Storage {
    // Fair, so two quick writes to one key land in the order they were made.
    private val lock = Mutex()
    private fun file(key: String) = File(directory, storageFileName(key))

    override suspend fun read(key: String): String? = lock.withLock {
        withContext(Dispatchers.IO) { file(key).takeIf { it.isFile }?.readText() }
    }

    override suspend fun write(key: String, value: String?): Unit = lock.withLock {
        withContext(Dispatchers.IO) {
            val target = file(key)
            if (value == null) { target.delete(); return@withContext }
            directory.mkdirs()
            val temporary = File(directory, target.name + ".tmp")
            FileOutputStream(temporary).use { it.write(value.toByteArray()); it.fd.sync() }
            // Windows refuses to rename over an existing file.
            if (!temporary.renameTo(target)) { target.delete(); if (!temporary.renameTo(target)) throw WeftException("Could not write to $directory") }
        }
    }
}
