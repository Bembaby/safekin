package dev.safekin.phone

import dev.safekin.domain.HealthPort
import dev.safekin.domain.Metric

/**
 * Play allows only three foreground categories. A steps grant can also authorize cadence
 * on Android. SafeKin still limits the selection to the three declared categories.
 */
internal class ForegroundPort(private val port: HealthPort) : HealthPort by port {
    override suspend fun access() = port.access().let { access ->
        access.copy(
            granted = access.granted.intersect(Metric.standard),
            historySupported = false,
            history = false,
            backgroundSupported = false,
            background = false
        )
    }
}
