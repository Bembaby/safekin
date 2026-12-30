package dev.safekin.security

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import java.io.IOException
import java.io.OutputStream

private val csvNames =
    setOf(
        "daily.csv",
        "heart_rate.csv",
        "blood_pressure.csv",
        "sleep_sessions.csv",
        "sleep_stages.csv",
        "wearable.csv",
        "activity.csv"
    )

internal fun requireVisitFile(name: String, mime: String) {
    require(
        (mime == "application/pdf" && name == "visit.pdf") ||
            (mime == "text/csv" && name in csvNames)
    )
}

private const val LOCAL_STORAGE = "com.android.externalstorage.documents"
private const val DOWNLOADS = "com.android.providers.downloads.documents"

/** Limit this rehearsal to the system picker. Verify the returned authority independently. */
fun createDocument(context: Context, name: String, mime: String): Intent {
    require(context.packageName == "dev.safekin.trial")
    requireVisitFile(name, mime)
    val request =
        Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = mime
            putExtra(Intent.EXTRA_TITLE, name)
            putExtra(Intent.EXTRA_LOCAL_ONLY, true)
            putExtra(
                DocumentsContract.EXTRA_INITIAL_URI,
                DocumentsContract.buildDocumentUri(LOCAL_STORAGE, "primary:Download")
            )
        }
    val system =
        checkNotNull(
            context.packageManager.resolveActivity(
                request,
                PackageManager.MATCH_DEFAULT_ONLY or PackageManager.MATCH_SYSTEM_ONLY
            )
        )
            .activityInfo
    require(system.exported && system.enabled)
    return request.setComponent(ComponentName(system.packageName, system.name))
}

internal fun destination(context: Context, result: Intent): Uri {
    require(context.packageName == "dev.safekin.trial")
    require(
        result.selector == null && result.flags and Intent.FLAG_GRANT_PREFIX_URI_PERMISSION == 0
    )
    val uri = requireNotNull(result.data)
    require(result.clipData == null && uri.scheme == "content")
    require(uri.userInfo == null && uri.fragment == null && uri.query == null)
    require(uri.encodedAuthority == LOCAL_STORAGE || uri.encodedAuthority == DOWNLOADS)
    require(uri.pathSegments.size == 2 && uri.pathSegments.first() == "document")
    require(result.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION != 0)
    require(result.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
    require(DocumentsContract.isDocumentUri(context, uri) && !DocumentsContract.isTreeUri(uri))
    val authority = requireNotNull(uri.authority)
    val provider =
        requireNotNull(
            context.packageManager.resolveContentProvider(
                authority,
                PackageManager.MATCH_SYSTEM_ONLY
            )
        )
    val expected =
        if (authority ==
            DOWNLOADS
        ) {
            "com.android.providers.downloads"
        } else {
            "com.android.externalstorage"
        }
    require(provider.packageName == expected && provider.enabled)
    require(
        context.checkUriPermission(
            uri,
            android.os.Process.myPid(),
            android.os.Process.myUid(),
            Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION
        ) == PackageManager.PERMISSION_GRANTED
    )
    return uri
}

class CopyMayRemain : IOException()

/** Accept Android's duplicate suffix. Reject renaming, other volumes and nested destinations. */
internal fun matchesDownload(uri: Uri, title: String, name: String): Boolean {
    val stem = Regex.escape(name.substringBeforeLast('.'))
    val extension = Regex.escape(name.substringAfterLast('.'))
    if (!Regex("""$stem( ?\([0-9]{1,6}\))?\.$extension""").matches(title)) return false
    val id = DocumentsContract.getDocumentId(uri)
    return when (uri.encodedAuthority) {
        LOCAL_STORAGE -> id == "primary:Download/$title"
        DOWNLOADS -> Regex("(msf:)?[0-9]{1,20}").matches(id)
        else -> false
    }
}

// Android's external storage provider may use its legacy .csv mapping on a new document.
internal fun matchesType(request: String, reported: String?): Boolean = when (request) {
    "application/pdf" -> reported == request
    "text/csv" -> reported == request || reported == "text/comma-separated-values"
    else -> false
}

private fun checkNewFile(context: Context, uri: Uri, name: String, mime: String) {
    val columns =
        arrayOf(Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE)
    val resolver = context.contentResolver
    requireNotNull(resolver.query(uri, columns, null, null, null)).use {
        require(it.count == 1 && it.moveToFirst())
        require(matchesDownload(uri, requireNotNull(it.getString(0)), name))
        require(matchesType(mime, it.getString(1)) && !it.isNull(2) && it.getLong(2) == 0L)
    }
}

suspend fun saveDocument(
    context: Context,
    result: Intent,
    name: String,
    mime: String,
    size: Int,
    verify: suspend () -> Unit,
    write: (OutputStream) -> Unit
) {
    requireVisitFile(name, mime)
    require(size in 1..(8 * 1024 * 1024))
    val uri = destination(context, result)
    checkNewFile(context, uri, name, mime)
    val resolver = context.contentResolver
    var started = false
    try {
        // Never truncate an existing file or follow a provider redirect. Only clean up a
        // verified, previously empty document once this request has begun writing to it.
        val descriptor = resolver.openFileDescriptor(uri, "rw") ?: throw IOException()
        ParcelFileDescriptor.AutoCloseOutputStream(descriptor).use { out ->
            require(descriptor.statSize == 0L)
            verify()
            started = true
            write(out)
            out.fd.sync()
            check(descriptor.statSize == size.toLong())
            verify()
        }
    } catch (error: Exception) {
        if (
            started &&
            !runCatching { DocumentsContract.deleteDocument(resolver, uri) }.getOrDefault(false)
        ) {
            throw CopyMayRemain()
        }
        throw error
    }
}
