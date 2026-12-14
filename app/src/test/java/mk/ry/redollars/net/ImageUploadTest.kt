package mk.ry.redollars.net

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.*
import org.junit.Test

class ImageUploadTest {
    @Test fun uploadViaHttpWithoutPlayServices() = runBlocking {
        val requests = mutableListOf<Request>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            requests.add(request)
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK")
                .body("""{"url":"https://example.com/photo.jpg"}""".toResponseBody()).build()
        }.build()
        val result = UploadApi(client).uploadImage("sample".toRequestBody(), "photo.jpg", "test-token")
        val request = requests.single()
        assertEquals(Config.UPLOAD_API_URL, request.url.toString())
        assertEquals("Bearer test-token", request.header("Authorization"))
        val buffer = Buffer()
        request.body!!.writeTo(buffer)
        assertTrue(buffer.readUtf8().contains("photo.jpg"))
        assertEquals("https://example.com/photo.jpg", result.url)
    }
}
