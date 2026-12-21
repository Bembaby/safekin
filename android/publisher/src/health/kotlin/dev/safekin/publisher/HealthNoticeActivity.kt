package dev.safekin.publisher

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

internal val healthNotice =
    listOf(
        "SafeKin Health Sender is a development build for the dedicated Android emulator. Use it only with fictional records from the SafeKin test writer. It is not for a personal phone.",
        "It asks to read steps and sleep sessions. It never writes to Health Connect and requests no heart rate, earlier history or background access.",
        "The app computes daily step totals and sleep session time in its own encrypted store on this emulator. You review each day before an invitation exists.",
        "After you compare the pairing code and approve one caregiver browser, it encrypts the reviewed days for that browser and sends them to the local family trial. The service can see the categories, dates and relationship. It cannot read the values.",
        "A day without a usable value is never sent. Revoke caregiver access or stop and remove records in this app. Remove the Android permissions in Health Connect."
    )

/** Health Connect opens this screen when someone asks why the app wants access. */
class HealthNoticeActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxSize()) {
                    Column(
                        Modifier.safeDrawingPadding()
                            .verticalScroll(rememberScrollState())
                            .padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(18.dp)
                    ) {
                        Text(
                            "Health data in this test",
                            style = MaterialTheme.typography.headlineMedium
                        )
                        healthNotice.forEach {
                            Text(it, style = MaterialTheme.typography.bodyLarge)
                        }
                        Button(onClick = { finish() }) { Text("Close") }
                    }
                }
            }
        }
    }
}
