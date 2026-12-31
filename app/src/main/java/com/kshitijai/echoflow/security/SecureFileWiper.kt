package com.kshitijai.echoflow.security

import java.io.File
import java.io.RandomAccessFile

object SecureFileWiper {
    /**
     * Overwrites local sensitive capture files with zeros before unlinking.
     * Invoked only after confirmed 200 OK ACK from EchoLog.
     */
    fun secureDelete(file: File): Boolean {
        if (!file.exists()) return true
        return runCatching {
            val length = file.length()
            if (length > 0L) {
                RandomAccessFile(file, "rws").use { raf ->
                    val zeros = ByteArray(8192)
                    var remaining = length
                    raf.seek(0L)
                    while (remaining > 0L) {
                        val toWrite = minOf(remaining, zeros.size.toLong()).toInt()
                        raf.write(zeros, 0, toWrite)
                        remaining -= toWrite
                    }
                    raf.fd.sync()
                }
            }
            file.delete()
        }.getOrElse {
            file.delete()
        }
    }
}
