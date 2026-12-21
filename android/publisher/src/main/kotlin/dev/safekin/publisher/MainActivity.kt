package dev.safekin.publisher

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PersistableBundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.material3.Text
import androidx.core.content.IntentSanitizer
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import java.net.URI

class MainActivity : ComponentActivity() {
    private val model by
        viewModels<SenderModel> {
            val app = application
            viewModelFactory {
                initializer {
                    SenderModel {
                        SenderKeys.create(app.noBackupFilesDir, SenderBuild.source(app))
                    }
                }
            }
        }
    private val emulator = Build.HARDWARE == "ranchu" && Build.PRODUCT.startsWith("sdk_gphone")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val launch = intent
        setIntent(Intent(this, MainActivity::class.java))
        if (emulator && savedInstanceState == null) consume(launch)
        setContent {
            if (emulator) {
                SenderScreen(
                    model,
                    model.state.collectAsStateWithLifecycle().value,
                    ::openBrowser,
                    ::copyCode
                )
            } else {
                Text(SenderBuild.REFUSED)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        // Retain no callback data across rotation or a second activation of this singleTask.
        val clean = Intent(this, MainActivity::class.java)
        setIntent(clean)
        super.onNewIntent(clean)
        if (emulator) consume(intent)
    }

    private fun consume(source: Intent) {
        callbackUri(source, componentName)?.let(model::redirect)
    }

    private fun openBrowser(uri: URI) {
        require(
            uri.toASCIIString()
                .startsWith("http://localhost:18880/realms/safekin/protocol/openid-connect/auth?")
        )
        val target =
            Intent(Intent.ACTION_VIEW, Uri.parse(uri.toASCIIString()))
                .addCategory(Intent.CATEGORY_BROWSABLE)
                .setPackage("com.android.chrome")
        val chrome =
            packageManager
                .resolveActivity(
                    target,
                    PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong())
                )
                ?.activityInfo ?: error("No system browser")
        val system = ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP
        require(
            chrome.packageName == "com.android.chrome" &&
                chrome.applicationInfo.flags and system != 0 &&
                chrome.exported
        )
        startActivity(target.setClassName(chrome.packageName, chrome.name))
    }

    private fun copyCode(code: String) {
        require(code.matches(Regex("[A-Za-z0-9_-]{43}")))
        val clip = ClipData.newPlainText("One-time SafeKin test invitation", code)
        clip.description.extras =
            PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
        getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
    }
}

/** Extract a URI only. No caller-supplied intent, clip, extras or grants are forwarded. */
internal fun callbackUri(source: Intent, target: ComponentName): URI? {
    val grants =
        Intent.FLAG_GRANT_READ_URI_PERMISSION or
            Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
            Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
            Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
    return try {
        if (
            source.action != Intent.ACTION_VIEW ||
            source.flags and grants != 0 ||
            source.selector != null ||
            source.clipData != null ||
            source.component != target ||
            source.type != null
        ) {
            return null
        }
        val value =
            IntentSanitizer.Builder()
                .allowComponent(target)
                .allowAction(Intent.ACTION_VIEW)
                .allowCategory(Intent.CATEGORY_BROWSABLE)
                .allowData { uri ->
                    uri.scheme == "dev.safekin.publisher" &&
                        uri.authority == null &&
                        uri.encodedPath == "/authorize" &&
                        !uri.encodedQuery.isNullOrBlank() &&
                        uri.fragment == null &&
                        uri.toString().length <= 3104
                }
                .build()
                .sanitizeByFiltering(source)
                .data ?: return null
        URI.create(value.toString())
    } catch (_: RuntimeException) {
        // A malformed URI or parcel must not terminate the pending sign-in.
        null
    }
}
