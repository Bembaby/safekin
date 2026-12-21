package dev.safekin.phone

import dev.safekin.domain.Access
import dev.safekin.domain.LocalProfile
import dev.safekin.domain.Metric
import java.time.ZoneOffset
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PrivatePhoneTest {
    private val enabled =
        LocalProfile(
            zone = ZoneOffset.UTC,
            revision = 1,
            imports = setOf(Metric.STEPS),
            appointment = null,
            writer = null,
            scenario = 0,
            history = false,
            background = true,
            retention = emptyMap(),
            saved = null,
            onboarded = true
        )
    private val granted =
        Access(true, setOf(Metric.STEPS), backgroundSupported = true, background = true)

    @Test
    fun scheduleRequiresTheWearersChoiceAndCurrentAndroidAccess() {
        assertTrue(enabled.permitsBackground(granted))
        assertFalse(enabled.copy(background = false).permitsBackground(granted))
        assertFalse(enabled.copy(imports = emptySet()).permitsBackground(granted))
        assertFalse(enabled.permitsBackground(granted.copy(available = false)))
        assertFalse(enabled.permitsBackground(granted.copy(backgroundSupported = false)))
        assertFalse(enabled.permitsBackground(granted.copy(background = false)))
        assertFalse(enabled.permitsBackground(granted.copy(granted = setOf(Metric.SLEEP))))
        val older = enabled.copy(history = true)
        assertFalse(older.permitsBackground(granted))
        assertTrue(older.permitsBackground(granted.copy(historySupported = true, history = true)))
    }

    @Test
    fun savedFilePermissionExpiresAndCannotBeReusedOrMovedToAnEqualPreview() {
        val reviewed = listOf(1, 2)
        val request = PendingSave(reviewed, 1_000L)
        assertSame(reviewed, request.take(reviewed, 120_999L))
        assertNull(request.take(reviewed, 120_999L))
        assertNull(PendingSave(reviewed, 1_000L).take(reviewed, 121_000L))
        assertNull(PendingSave(reviewed, 1_000L).take(reviewed, 999L))
        val stale = PendingSave(reviewed, 1_000L)
        assertNull(stale.take(listOf(1, 2), 1_001L))
        assertNull(stale.take(reviewed, 1_002L))
    }
}
