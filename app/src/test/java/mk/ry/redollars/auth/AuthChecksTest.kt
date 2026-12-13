package mk.ry.redollars.auth

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class AuthChecksTest {
    @Test fun concurrentTriggersShareOneValidation() = runBlocking {
        val checks = AuthChecks(this)
        val response = CompletableDeferred<Boolean>()
        val initial = checks.run { response.await() }
        val foreground = checks.run { error("duplicate request") }
        assertSame(initial, foreground)
        response.complete(true)
        assertTrue(foreground.await())
        assertFalse(checks.run { false }.await())
    }

    @Test fun accountChangeCancelsPreviousValidation() = runBlocking {
        val checks = AuthChecks(this)
        val old = checks.run { CompletableDeferred<Boolean>().await() }
        checks.reset()
        assertTrue(old.isCancelled)
        assertTrue(checks.run { true }.await())
    }

    @Test fun backoffIsBoundedAndResetsAfterSuccess() = runBlocking {
        val checks = AuthChecks(this)
        assertEquals(5000L, checks.nextDelay())
        assertEquals(10000L, checks.nextDelay())
        repeat(20) { checks.nextDelay() }
        assertEquals(300000L, checks.nextDelay())
        checks.success()
        assertEquals(5000L, checks.nextDelay())
    }
}
