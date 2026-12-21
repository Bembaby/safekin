package dev.safekin.phone

import dev.safekin.domain.HealthPort

/**
 * The Play release declares neither optional read. Android still reports the features as available,
 * so hide them here instead of offering a request that cannot succeed.
 */
internal class ForegroundPort(private val port: HealthPort) : HealthPort by port {
    override suspend fun access() = port.access().copy(
        historySupported = false,
        history = false,
        backgroundSupported = false,
        background = false
    )
}
