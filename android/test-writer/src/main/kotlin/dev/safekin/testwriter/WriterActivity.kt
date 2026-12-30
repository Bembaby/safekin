package dev.safekin.testwriter

import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.metadata.Metadata
import androidx.lifecycle.lifecycleScope
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

class HealthPrivacyActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(
            TextView(this).apply {
                setText(R.string.privacy)
                setPadding(44, 140, 44, 44)
            }
        )
    }
}

/** A test-only application. No dependency edge from either of the phone variants. */
class WriterActivity : ComponentActivity() {
    private val types =
        listOf(StepsRecord::class, HeartRateRecord::class, SleepSessionRecord::class)
    private val ids = listOf("synthetic-steps", "synthetic-pulse", "synthetic-session")
    private val service by lazy { HealthConnectClient.getOrCreate(this) }
    private lateinit var state: TextView
    private val request =
        registerForActivityResult(PermissionController.createRequestPermissionResultContract()) {
            state.text = getString(R.string.permissions, it.size)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.HARDWARE != "ranchu" || !Build.MODEL.contains("sdk", ignoreCase = true)) {
            finish()
            return
        }
        state =
            TextView(this).apply {
                setText(R.string.intro)
                textSize = 19f
            }
        val layout =
            LinearLayout(this).apply {
                setPadding(42, 140, 42, 40)
                orientation = LinearLayout.VERTICAL
                addView(state)
            }
        fun action(label: Int, handler: suspend () -> Unit) {
            layout.addView(
                Button(this).apply {
                    setText(label)
                    isAllCaps = false
                    setOnClickListener {
                        lifecycleScope.launch {
                            try {
                                handler()
                            } catch (cancel: CancellationException) {
                                throw cancel
                            } catch (failure: Exception) {
                                state.text =
                                    getString(R.string.failure, failure.javaClass.simpleName)
                            }
                        }
                    }
                }
            )
        }
        action(R.string.allow) {
            request.launch(types.map { HealthPermission.getWritePermission(it) }.toSet())
        }
        action(R.string.insert) { insert(false) }
        action(R.string.correct) { insert(true) }
        action(R.string.remove_step) {
            service.deleteRecords(StepsRecord::class, emptyList(), listOf(ids.first()))
            state.setText(R.string.removed_step)
        }
        action(R.string.remove_all) {
            types.forEachIndexed { i, type ->
                service.deleteRecords(type, emptyList(), listOf(ids[i]))
            }
            state.setText(R.string.removed_all)
        }
        setContentView(ScrollView(this).apply { addView(layout) })
    }

    private suspend fun insert(correct: Boolean) {
        val zone = ZoneId.systemDefault()
        val day = LocalDate.now(zone).minusDays(1)
        fun at(hour: Int) = day.atStartOfDay(zone).plusHours(hour.toLong()).toInstant()
        fun meta(i: Int) = Metadata.autoRecorded(
            device = Device(Device.TYPE_WATCH, "Synthetic", "Test watch"),
            clientRecordId = ids[i],
            clientRecordVersion = System.currentTimeMillis()
        )
        val result =
            service.insertRecords(
                listOf<androidx.health.connect.client.records.Record>(
                    StepsRecord(
                        at(8),
                        at(8).atZone(zone).offset,
                        at(10),
                        at(10).atZone(zone).offset,
                        if (correct) 4570L else 3210L,
                        meta(0)
                    ),
                    HeartRateRecord(
                        at(11),
                        at(11).atZone(zone).offset,
                        at(14),
                        at(14).atZone(zone).offset,
                        listOf(72L, 88L, 76L).mapIndexed { i, bpm ->
                            HeartRateRecord.Sample(at(11 + i), bpm)
                        },
                        meta(1)
                    ),
                    SleepSessionRecord(
                        at(-1),
                        at(-1).atZone(zone).offset,
                        at(6),
                        at(6).atZone(zone).offset,
                        meta(2),
                        stages =
                            listOf(
                                SleepSessionRecord.Stage(
                                    at(0),
                                    at(2),
                                    SleepSessionRecord.STAGE_TYPE_LIGHT
                                ),
                                SleepSessionRecord.Stage(
                                    at(2),
                                    at(4),
                                    SleepSessionRecord.STAGE_TYPE_DEEP
                                ),
                                SleepSessionRecord.Stage(
                                    at(4),
                                    at(5),
                                    SleepSessionRecord.STAGE_TYPE_REM
                                ),
                                SleepSessionRecord.Stage(
                                    at(5),
                                    at(5).plusSeconds(600),
                                    SleepSessionRecord.STAGE_TYPE_AWAKE
                                )
                            )
                    )
                )
            )
        state.text =
            if (correct) {
                getString(R.string.corrected)
            } else {
                resources.getQuantityString(
                    R.plurals.inserted,
                    result.recordIdsList.size,
                    result.recordIdsList.size
                )
            }
    }
}
