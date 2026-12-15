package org.pecha.app.core.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier

/**
 * A place in one feature's screen where another feature's content shows,
 * for example a plan's progress card on Home. Features never import each
 * other, so the slot is declared here, in core, with the parameters the
 * host passes ([P]); the host draws [SlotHost], and the feature that owns
 * the content contributes it from its Hilt module:
 *
 * ```
 * // :core:navigation
 * object AppSlots { val PlanProgress = Slot<String>("plan_progress") } // plan id
 *
 * // :feature:plans, in its @Module
 * @Provides @IntoMap @StringKey("plan_progress")
 * fun planProgress(): SlotContent<*> = PlanProgressCard()
 *
 * // :feature:home
 * SlotHost(AppSlots.PlanProgress, planId)
 * ```
 *
 * A slot nobody fills draws nothing, so a host works before (or without)
 * the feature that fills it.
 */
class Slot<P : Any>(val key: String) {
    override fun toString() = "Slot($key)"
}

/** What a feature draws in a [Slot]. */
interface SlotContent<P : Any> {
    @Composable
    fun Content(params: P, modifier: Modifier)
}

/** The slots' contents, from every feature's Hilt module (a map keyed by [Slot.key]). */
class Slots(private val contents: Map<String, SlotContent<*>>) {
    /** What fills [slot], or null when no feature does. */
    @Suppress("UNCHECKED_CAST")
    fun <P : Any> contentOf(slot: Slot<P>): SlotContent<P>? = contents[slot.key] as SlotContent<P>?

    fun isFilled(slot: Slot<*>) = slot.key in contents

    companion object {
        val Empty = Slots(emptyMap())
    }
}

val LocalSlots = staticCompositionLocalOf { Slots.Empty }

/** Draws what fills [slot] with [params], or nothing when no feature fills it. */
@Composable
fun <P : Any> SlotHost(slot: Slot<P>, params: P, modifier: Modifier = Modifier) {
    LocalSlots.current.contentOf(slot)?.Content(params, modifier)
}

/**
 * Every slot of the app. Declared here, filled by features. Empty until the
 * first feature port needs one.
 */
object AppSlots
