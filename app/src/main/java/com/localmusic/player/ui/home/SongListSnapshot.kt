package com.localmusic.player.ui.home

/** Select already loaded artwork candidates from a single immutable list generation. */
internal fun <T : Any> artworkWindowItems(
    snapshot: List<T?>,
    visibleIndices: List<Int>
): List<T> {
    if (snapshot.isEmpty()) return emptyList()
    val first = (visibleIndices.firstOrNull() ?: 0).coerceAtLeast(0)
    val last = ((visibleIndices.lastOrNull() ?: 0).toLong() + 8)
        .coerceAtMost(snapshot.lastIndex.toLong()).toInt()
    return (first..last).mapNotNull { snapshot[it] }
}

/** A lazy layout may briefly request an index from the previous Paging generation. */
internal inline fun <T> itemAtOrNull(index: Int, currentItemCount: Int, itemAt: (Int) -> T?): T? =
    if (index >= 0 && index < currentItemCount) itemAt(index) else null
