package dev.safekin.link

import android.content.Context
import android.content.pm.ApplicationInfo
import android.net.LocalServerSocket
import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.os.Build
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

private const val SOCKET = "safekin.trial.checkin.v1"

fun virtualLab(context: Context): Boolean =
    context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0 &&
        context.packageName == "dev.safekin.trial" &&
        Build.HARDWARE == "ranchu" &&
        Build.MODEL.contains("sdk", ignoreCase = true)

fun deviceRoutes(context: Context): Routes =
    if (virtualLab(context)) LabRoutes() else DataLayerRoutes(context)

private class LabRoutes : Routes {
    override suspend fun devices() = listOf(Destination(VIRTUAL_ROUTE, "Lab phone"))

    override suspend fun request(destination: String, bytes: ByteArray) =
        withContext(Dispatchers.IO) {
            require(bytes.size in 1..MAX_FRAME)
            check(destination == VIRTUAL_ROUTE)
            LocalSocket().use { socket ->
                socket.connect(LocalSocketAddress(SOCKET))
                socket.soTimeout = 6000
                socket.sendFrame(bytes)
                socket.readFrame()
            }
        }
}

/** ADB carries the same TLS records as the Data Layer between two named debug emulators. */
suspend fun listenInLab(context: Context, server: LinkServer) = withContext(Dispatchers.IO) {
    check(virtualLab(context))
    LocalServerSocket(SOCKET).use { receiver ->
        while (isActive) {
            val socket = receiver.accept()
            try {
                socket.use {
                    if (it.peerCredentials.uid in listOf(0, 2000, android.os.Process.myUid())) {
                        it.soTimeout = 6000
                        val response = server.handle(VIRTUAL_ROUTE, it.readFrame())
                        it.sendFrame(response)
                    }
                }
            } catch (_: IOException) {
                // A broken emulator link is retried by the watch, with the same event.
            }
        }
    }
}

private fun LocalSocket.readFrame(): ByteArray {
    val input = DataInputStream(inputStream)
    val length = input.readInt()
    if (length !in 0..MAX_FRAME) throw IOException()
    return ByteArray(length).also { input.readFully(it) }
}

private fun LocalSocket.sendFrame(bytes: ByteArray) {
    require(bytes.size <= MAX_FRAME)
    DataOutputStream(outputStream).apply {
        writeInt(bytes.size)
        write(bytes)
        flush()
    }
}
