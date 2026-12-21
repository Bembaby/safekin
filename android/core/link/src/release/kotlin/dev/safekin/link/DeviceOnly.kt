package dev.safekin.link

import android.content.Context

fun deviceRoutes(context: Context): Routes = DataLayerRoutes(context)

// The release library has no emulator transport or local server socket.
fun virtualLab(context: Context): Boolean = false

suspend fun listenInLab(context: Context, server: LinkServer): Unit = error("Unavailable")
