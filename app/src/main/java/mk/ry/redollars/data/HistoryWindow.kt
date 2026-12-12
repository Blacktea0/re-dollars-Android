package mk.ry.redollars.data

import mk.ry.redollars.net.MessageDto

internal fun historyWindow(
    target: Long,
    before: List<MessageDto>,
    after: List<MessageDto>,
    blocked: Set<Long>,
): List<MessageDto>? {
    val items = (after + before).distinctBy { it.id }.sortedBy { it.id }
    return items.takeIf { rows -> rows.any { it.id == target && it.uid !in blocked && !it.isDeleted } }
}
