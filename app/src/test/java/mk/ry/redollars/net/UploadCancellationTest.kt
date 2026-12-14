package mk.ry.redollars.net

import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.Assert.assertTrue
import org.junit.Test

class UploadCancellationTest {
    @Test fun cancellingUploadCancelsHttpCall() = runBlocking {
        val started = CompletableDeferred<Call>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val call = chain.call()
            started.complete(call)
            val deadline = System.nanoTime() + 5_000_000_000L
            while (!call.isCanceled() && System.nanoTime() < deadline) Thread.sleep(5)
            throw IOException("Mock transport stopped")
        }.build()
        val job = launch { UploadApi(client).uploadFile("x".toRequestBody(), "file.txt") }
        val call = withTimeout(5000) { started.await() }
        job.cancelAndJoin()
        assertTrue(call.isCanceled())
    }
}
