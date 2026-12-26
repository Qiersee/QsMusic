package app.qsmusic.core.designsystem.component

fun dispatchIfEnabled(enabled: Boolean, action: () -> Unit): Boolean {
    if (!enabled) return false
    action()
    return true
}

data class ControlDispatchOutcome(
    val executed: Boolean,
    val hapticFired: Boolean,
)

fun dispatchControlActivation(
    enabled: Boolean,
    fromTouch: Boolean,
    onActivate: () -> Unit,
    onHaptic: () -> Unit = {},
): ControlDispatchOutcome {
    if (!enabled) return ControlDispatchOutcome(executed = false, hapticFired = false)
    if (fromTouch) onHaptic()
    onActivate()
    return ControlDispatchOutcome(executed = true, hapticFired = fromTouch)
}
