package mk.ry.redollars

import java.io.IOException
import okio.Buffer
import okio.BufferedSink
import okio.Source

/** Bound actual bytes even for providers returning a missing or inaccurate size. */
internal fun copyUpload(source: Source, sink: BufferedSink, limit: Long) {
    val chunk = Buffer()
    var remaining = limit
    while (true) {
        val count = source.read(chunk, minOf(8192L, remaining + 1))
        if (count == -1L) return
        if (count > remaining) throw IOException("File too large")
        sink.write(chunk, count)
        remaining -= count
    }
}
