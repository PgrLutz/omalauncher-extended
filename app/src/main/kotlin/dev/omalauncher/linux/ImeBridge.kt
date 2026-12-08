package dev.omalauncher.linux

import android.os.ParcelFileDescriptor
import android.system.Os
import android.util.Log
import dev.omalauncher.wayland.Native
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import kotlin.concurrent.thread

private const val TAG = "ime-bridge"

class ImeBridge(
    private val proot: Proot,
) {
    private val socketFile = File(proot.runtimeDir, "ime.sock")
    private val sendLock = Any()

    @Volatile private var started = false

    @Volatile private var listenFd = -1

    @Volatile private var clientPfd: ParcelFileDescriptor? = null

    @Volatile private var clientOut: OutputStream? = null

    val connected: Boolean
        get() = clientOut != null

    fun start() {
        if (started) return
        started = true
        thread(name = "ime-bridge-accept", isDaemon = true) { acceptLoop() }
    }

    fun preedit(text: String): Boolean = send("{\"op\":\"preedit\",\"text\":${jsonString(text)}}\n")

    fun commit(text: String): Boolean = send("{\"op\":\"commit\",\"text\":${jsonString(text)}}\n")

    fun paste(text: String): Boolean = send("{\"op\":\"paste\",\"text\":${jsonString(text)}}\n")

    fun deleteSurrounding(
        beforeBytes: Int,
        beforeChars: Int = beforeBytes,
    ): Boolean {
        if (beforeBytes <= 0 && beforeChars <= 0) return true
        return send("{\"op\":\"delete\",\"before\":$beforeBytes,\"chars\":$beforeChars}\n")
    }

    private fun acceptLoop() {
        socketFile.parentFile?.mkdirs()
        val fd = Native.listen(socketFile.path)
        if (fd < 0) {
            Log.w(TAG, "listen failed on ${socketFile.path}: ${-fd}")
            return
        }
        listenFd = fd
        runCatching { Os.chmod(socketFile.path, "600".toInt(8)) }
        while (true) {
            val cfd = Native.accept(fd)
            if (cfd < 0) {
                Log.w(TAG, "accept failed: ${-cfd}")
                Thread.sleep(200)
                continue
            }
            serveClient(cfd)
        }
    }

    private fun serveClient(cfd: Int) {
        val pfd = ParcelFileDescriptor.adoptFd(cfd)
        val out = FileOutputStream(pfd.fileDescriptor)
        val inp = FileInputStream(pfd.fileDescriptor)
        synchronized(sendLock) {
            closeClientLocked()
            clientPfd = pfd
            clientOut = out
        }
        thread(name = "ime-bridge-client", isDaemon = true) {
            val buf = ByteArray(256)
            try {
                while (inp.read(buf) >= 0) {
                }
            } catch (_: IOException) {
            } finally {
                synchronized(sendLock) {
                    if (clientPfd === pfd) {
                        clientOut = null
                        clientPfd = null
                    }
                }
                runCatching { pfd.close() }
            }
        }
    }

    private fun closeClientLocked() {
        clientOut = null
        val prev = clientPfd ?: return
        clientPfd = null
        runCatching { Native.shutdown(prev.fd) }
        runCatching { prev.close() }
    }

    private fun send(line: String): Boolean {
        val bytes = line.toByteArray(Charsets.UTF_8)
        synchronized(sendLock) {
            val out = clientOut ?: return false
            return try {
                out.write(bytes)
                out.flush()
                true
            } catch (e: IOException) {
                Log.w(TAG, "write failed: ${e.message}")
                closeClientLocked()
                false
            }
        }
    }

    companion object {
        internal fun jsonString(value: String): String =
            buildString(value.length + 2) {
                append('"')
                for (ch in value) {
                    when (ch) {
                        '\\' -> append("\\\\")
                        '"' -> append("\\\"")
                        '\n' -> append("\\n")
                        '\r' -> append("\\r")
                        '\t' -> append("\\t")
                        '\b' -> append("\\b")
                        '\u000c' -> append("\\f")
                        else ->
                            if (ch.code < 0x20) {
                                append("\\u%04x".format(ch.code))
                            } else {
                                append(ch)
                            }
                    }
                }
                append('"')
            }
    }
}
