package dev.safekin.link

import android.content.Context
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

class Destination(val address: String, val label: String)

interface Routes : Route {
    suspend fun devices(): List<Destination>
}

internal class DataLayerRoutes(private val context: Context) : Routes {
    // A transport timeout is a retryable failure. Cancellation by our caller still propagates.
    override suspend fun devices(): List<Destination> = checkNotNull(
        withTimeoutOrNull(10_000) {
            Wearable.getCapabilityClient(context)
                .getCapability(PHONE_CAPABILITY, CapabilityClient.FILTER_REACHABLE)
                .await()
                .nodes
                .filter { isWearNode(it.id) }
                .map {
                    val name = it.displayName.filterNot(Char::isISOControl).take(60)
                    Destination(it.id, name.ifBlank { "Phone" })
                }
        }
    )

    override suspend fun request(destination: String, bytes: ByteArray): ByteArray {
        require(isWearRequest(destination, RPC_PATH, bytes))
        val reply = withTimeoutOrNull(10_000) {
            Wearable.getMessageClient(context).sendRequest(destination, RPC_PATH, bytes).await()
        }
        return checkNotNull(reply).also { require(it.size in 1..MAX_PACKET) }
    }
}
