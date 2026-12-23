package mk.ry.redollars

import java.io.IOException
import okio.Buffer
import org.junit.Assert.*
import org.junit.Test

class UploadStreamTest {
    @Test fun acceptsExactLimitAcrossChunks() {
        val bytes = ByteArray(16385) { it.toByte() }
        val output = Buffer()
        copyUpload(Buffer().write(bytes), output, bytes.size.toLong())
        assertArrayEquals(bytes, output.readByteArray())
    }

    @Test fun rejectsOversizeWithoutReadingEntireStream() {
        val input = Buffer().write(ByteArray(100000))
        val output = Buffer()
        assertThrows(IOException::class.java) { copyUpload(input, output, 8192) }
        assertEquals(8192L, output.size)
        assertEquals(100000L - 8193, input.size)
    }

    @Test fun differentLimitsForSamePayload() {
        assertThrows(IOException::class.java) { copyUpload(Buffer().writeUtf8("abcd"), Buffer(), 3) }
        copyUpload(Buffer().writeUtf8("abcd"), Buffer(), 12)
    }
}
