package mk.ry.redollars

import androidx.compose.runtime.mutableStateListOf

/** ViewModel-owned. Never overwrite a new draft or automatically repost a failed request. */
internal class SendRecovery {
    private val queue = mutableStateListOf<String>()
    val size get() = queue.size

    fun failed(body: String, free: Boolean): String? {
        if (body.isBlank()) return null
        if (free && queue.isEmpty()) return body
        queue.add(body)
        return null
    }

    fun restore(free: Boolean): String? =
        if (free && queue.isNotEmpty()) queue.removeAt(0) else null

    fun clear() = queue.clear()
}
