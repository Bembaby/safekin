package dev.safekin.security

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileNotFoundException
import java.io.OutputStream
import java.util.UUID

/**
 * Open the read end separately and unlink before writing any sensitive bytes. The anonymous file
 * lasts only as long as the returned read-only descriptor. It stays seekable for PDF readers.
 */
fun readOnlyCopy(context: Context, write: (OutputStream) -> Unit): ParcelFileDescriptor {
    val file = File.createTempFile("page-", ".tmp", context.cacheDir)
    val read = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    try {
        file.outputStream().use { out ->
            check(file.delete())
            write(out)
        }
        return read
    } catch (error: Throwable) {
        read.close()
        throw error
    } finally {
        file.delete()
    }
}

/** Only the example build registers this provider. No report bytes live under the shared path. */
class VisitProvider : FileProvider() {
    private val app
        get() = requireNotNull(context).applicationContext

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw FileNotFoundException()
        return Copies.withValid(uri) { grant -> readOnlyCopy(app) { it.write(grant.bytes) } }
    }

    override fun getType(uri: Uri): String = Copies.withValid(uri) { it.mime }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor = Copies.withValid(uri) { grant ->
        val fields =
            listOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE).filter {
                projection == null || it in projection
            }
        MatrixCursor(fields.toTypedArray(), 1).apply {
            if (fields.isNotEmpty()) {
                addRow(
                    fields.map {
                        if (it == OpenableColumns.DISPLAY_NAME) grant.name else grant.bytes.size
                    }
                )
            }
        }
    }

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int =
        throw SecurityException()
}

object Copies {
    private const val LIFETIME = 120_000L

    internal class Grant(
        val uri: Uri,
        val bytes: ByteArray,
        val mime: String,
        val name: String,
        val deadline: Long
    )

    private var current: Grant? = null

    @Synchronized
    internal fun <T> withValid(uri: Uri, block: (Grant) -> T): T {
        val grant = current ?: throw FileNotFoundException()
        if (grant.uri != uri || SystemClock.elapsedRealtime() >= grant.deadline) {
            throw FileNotFoundException()
        }
        return block(grant)
    }

    @Synchronized
    fun revoke(context: Context) {
        val grant = current ?: return
        current = null
        grant.bytes.fill(0)
        runCatching {
            context.revokeUriPermission(grant.uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    /** The caller transfers ownership of the array. A new request expires the previous URI. */
    @Synchronized
    fun issue(context: Context, bytes: ByteArray, name: String, mime: String): Intent {
        require(context.packageName == "dev.safekin.trial")
        require(bytes.size in 1..(8 * 1024 * 1024))
        requireVisitFile(name, mime)
        val app = context.applicationContext
        revoke(app)
        val marker = File(File(app.cacheDir, "visit-grants"), UUID.randomUUID().toString())
        val uri = FileProvider.getUriForFile(app, app.packageName + ".visit", marker)
        val grant = Grant(uri, bytes, mime, name, SystemClock.elapsedRealtime() + LIFETIME)
        current = grant
        Handler(Looper.getMainLooper())
            .postDelayed(
                {
                    synchronized(this) { if (current === grant) revoke(app) }
                },
                LIFETIME
            )
        val send =
            Intent(Intent.ACTION_SEND).apply {
                type = mime
                putExtra(Intent.EXTRA_STREAM, uri)
                clipData = ClipData.newUri(app.contentResolver, name, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        return Intent.createChooser(send, "Share a copy")
    }
}
