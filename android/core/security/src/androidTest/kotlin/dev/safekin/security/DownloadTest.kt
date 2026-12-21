package dev.safekin.security

import android.provider.DocumentsContract
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DownloadTest {
    private val storage = "com.android.externalstorage.documents"
    private val downloads = "com.android.providers.downloads.documents"

    private fun allowed(provider: String, id: String, name: String = "visit.pdf") =
        matchesDownload(DocumentsContract.buildDocumentUri(provider, id), name, "visit.pdf")

    @Test
    fun acceptLocalDownloadsAndSystemDuplicateSuffixesOnly() {
        assertTrue(allowed(storage, "primary:Download/visit.pdf"))
        assertTrue(allowed(storage, "primary:Download/visit (1).pdf", "visit (1).pdf"))
        assertTrue(allowed(downloads, "123", "visit(1).pdf"))
        assertTrue(allowed(downloads, "msf:1234"))
        assertFalse(allowed(downloads, "raw:/other/location"))
        assertFalse(allowed(storage, "other:Download/visit.pdf"))
        assertFalse(allowed(storage, "primary:Download/../visit.pdf"))
        assertFalse(allowed(storage, "primary:Documents/visit.pdf"))
        assertFalse(allowed(storage, "primary:Download/visit.pdf", "visit.pdf.exe"))
        assertFalse(allowed(downloads, "123", "daily.csv"))
        assertFalse(allowed("dev.example.provider", "msf:1234"))
    }

    @Test
    fun acceptsOnlyTheObservedCsvAliasForACsvRequest() {
        assertTrue(matchesType("application/pdf", "application/pdf"))
        assertTrue(matchesType("text/csv", "text/csv"))
        assertTrue(matchesType("text/csv", "text/comma-separated-values"))
        assertFalse(matchesType("application/pdf", "text/comma-separated-values"))
        assertFalse(matchesType("text/csv", "text/plain"))
        assertFalse(matchesType("text/csv", null))
        assertFalse(matchesType("application/octet-stream", "application/octet-stream"))
    }

    @Test
    fun aNonLabCallerCannotReleaseEvenAWellFormedFile() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        assertThrows(IllegalArgumentException::class.java) {
            createDocument(app, "visit.pdf", "application/pdf")
        }
        assertThrows(IllegalArgumentException::class.java) {
            Copies.issue(app, byteArrayOf(1), "daily.csv", "text/csv")
        }
    }
}
