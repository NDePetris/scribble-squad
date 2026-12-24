package com.ndepetris.coloring.core

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.StandardOpenOption.READ

/** A saved file that doesn't hold what it should. */
class DamagedException(message: String) : IOException(message)

/** Every change to storage goes through here, so that tests can make any single one fail. */
open class Disk {
    open fun write(file: RandomAccessFile, bytes: ByteArray) = file.write(bytes)

    /** Returns once the bytes are on the storage chip, not only with Android. */
    open fun sync(file: RandomAccessFile) = file.fd.sync()

    open fun cut(file: RandomAccessFile, length: Long) = file.setLength(length)

    open fun rename(from: File, to: File) {
        Files.move(from.toPath(), to.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
    }

    open fun delete(file: File) {
        file.delete()
    }

    /** Makes new names in a folder last. Not every device allows it, and renaming is safe against a crash without it. */
    open fun syncFolder(folder: File) {
        try {
            FileChannel.open(folder.toPath(), READ).use { it.force(true) }
        } catch (_: IOException) {
        }
    }

    /** Writes a whole file. A crash leaves the old file or the new one, never a part. */
    fun replace(file: File, write: (RandomAccessFile) -> Unit) {
        val folder = file.parentFile!!
        if (!folder.isDirectory) {
            if (!folder.mkdirs()) throw IOException("Can't make $folder")
            syncFolder(folder.parentFile!!)
        }
        val unfinished = File(folder, file.name + UNFINISHED)
        RandomAccessFile(unfinished, "rw").use {
            cut(it, 0)
            write(it)
            sync(it)
        }
        rename(unfinished, file)
        syncFolder(folder)
    }

    companion object {
        const val UNFINISHED = ".tmp"
    }
}
