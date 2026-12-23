package mk.ry.redollars.auth

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async

/** Called on Main. Publish the job before starting it, even for an immediate result. */
internal class AuthChecks(private val scope: CoroutineScope) {
    private var active: Deferred<Boolean>? = null
    private var waitMs = 5000L

    fun run(block: suspend () -> Boolean): Deferred<Boolean> {
        active?.takeIf { it.isActive }?.let { return it }
        return scope.async(start = CoroutineStart.LAZY) { block() }
            .also { active = it; it.start() }
    }

    fun nextDelay() = waitMs.also { waitMs = (it * 2).coerceAtMost(300_000L) }

    fun success() { waitMs = 5000L }

    fun reset() {
        active?.cancel()
        active = null
        success()
    }
}
