package dev.safekin.publisher

import android.content.ClipData
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CallbackTest {
    private val target =
        ComponentName(
            InstrumentationRegistry.getInstrumentation().targetContext,
            MainActivity::class.java
        )
    private val address = "dev.safekin.publisher:/authorize?state=fictional&code=example-only"

    private fun incoming(value: String = address) = Intent(Intent.ACTION_VIEW, Uri.parse(value))
        .addCategory(Intent.CATEGORY_BROWSABLE)
        .setComponent(target)

    @Test
    fun extractsOnlyUriAndForwardsNoOtherIntentData() {
        val source = incoming().putExtra(Intent.EXTRA_INTENT, Intent(Intent.ACTION_SEND))
        assertEquals(address, callbackUri(source, target)?.toASCIIString())
        assertNull(callbackUri(incoming().setAction(Intent.ACTION_SEND), target))
        assertNull(
            callbackUri(incoming().setComponent(ComponentName("dev.example", "Other")), target)
        )
        assertNull(callbackUri(incoming().apply { selector = Intent(Intent.ACTION_VIEW) }, target))
        assertNull(
            callbackUri(
                incoming().apply { clipData = ClipData.newPlainText("sample", "no") },
                target
            )
        )
        for (
        flag in
        listOf(
            Intent.FLAG_GRANT_READ_URI_PERMISSION,
            Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION,
            Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
        )
        ) {
            assertNull(callbackUri(incoming().addFlags(flag), target))
        }
    }

    @Test
    fun rejectsUnrelatedOrMalformedUrlsBeforeTheLoginCheck() {
        for (
        value in
        listOf(
            "https://example.test/authorize?state=a",
            "dev.safekin.publisher://other/authorize?state=a",
            "dev.safekin.publisher:/authorize",
            "dev.safekin.publisher:/authorize/?state=a",
            "dev.safekin.publisher:/%61uthorize?state=a",
            "$address#addition",
            address + "a".repeat(3105),
            "$address%xx",
            "$address raw"
        )
        ) {
            assertNull(callbackUri(incoming(value), target))
        }
        assertNull(callbackUri(Intent(Intent.ACTION_VIEW).setComponent(target), target))
    }
}
