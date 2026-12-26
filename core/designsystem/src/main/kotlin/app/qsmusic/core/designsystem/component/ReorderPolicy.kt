package app.qsmusic.core.designsystem.component

data class ReorderCapabilities(
    val canMoveEarlier: Boolean,
    val canMoveLater: Boolean,
) {
    val hasAnyMove: Boolean get() = canMoveEarlier || canMoveLater
}

fun reorderCapabilities(index: Int, count: Int): ReorderCapabilities {
    if (count <= 1 || index !in 0 until count) {
        return ReorderCapabilities(canMoveEarlier = false, canMoveLater = false)
    }
    return ReorderCapabilities(
        canMoveEarlier = index > 0,
        canMoveLater = index < count - 1,
    )
}

fun computeMoveTarget(index: Int, count: Int, delta: Int): Int? {
    if (count <= 1 || index !in 0 until count || delta == 0) return null
    val target = index + delta
    if (target !in 0 until count || target == index) return null
    return target
}

fun indexAfterSingleMove(trackedIndex: Int, from: Int, to: Int): Int = when {
    trackedIndex < 0 || from == to -> trackedIndex
    trackedIndex == from -> to
    from < trackedIndex && to >= trackedIndex -> trackedIndex - 1
    from > trackedIndex && to <= trackedIndex -> trackedIndex + 1
    else -> trackedIndex
}
