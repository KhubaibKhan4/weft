package dev.weft.core

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

/** Whether the device can reach the internet. Every platform module has an implementation. */
public interface Connectivity {
    /** Emits the current value first, then every change. */
    public val online: Flow<Boolean>
}

/** For platforms that do not announce network changes: asks [probe] every [everyMs]. */
public class PollingConnectivity(private val everyMs: Long = 5_000, private val probe: suspend () -> Boolean) : Connectivity {
    override val online: Flow<Boolean> = flow { while (true) { emit(probe()); delay(everyMs.coerceAtLeast(250)) } }.distinctUntilChanged()
}

/**
 * Sends queued requests whenever the network returns, and retries with backoff while the server is the problem.
 * Cancel the returned job, or its [scope], to stop.
 */
public fun OfflineQueue.autoFlush(
    scope: CoroutineScope,
    connectivity: Connectivity,
    retryMs: Long = 15_000,
    maxRetryMs: Long = 300_000,
    onProblem: (Exception) -> Unit = {},
    onResult: (FlushResult) -> Unit = {},
): Job = scope.launch {
    connectivity.online.distinctUntilChanged().collectLatest { online ->
        var wait = retryMs
        while (online) {
            val result = try { flush() } catch (e: CancellationException) { throw e } catch (e: Exception) { onProblem(e); null }
            if (result != null && (result.sent > 0 || result.rejected.isNotEmpty())) onResult(result)
            wait = if (result == null || (result.sent == 0 && result.remaining > 0)) (wait * 2).coerceAtMost(maxRetryMs) else retryMs
            delay(wait)
        }
    }
}

/** A file name that is valid everywhere, for a key the server may have chosen. */
internal fun storageFileName(key: String): String =
    Ed25519.sha512(key.encodeToByteArray()).take(24).joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') } + ".weft"
