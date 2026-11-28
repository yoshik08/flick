package dev.flick

/**
 * The one rule for "what does Go do, and which row is highlighted" (vNext: the old Go re-ranked apps and
 * fell back to plugin sections from an earlier query). Priority, explicit:
 *   1. a valid calculator result
 *   2. the best current app
 *   3. the best current optional (plugin) result: only once this query's plugins have answered
 *   4. the preferred installed AI app
 * While plugins for the current query are still running and nothing above applies, the answer is
 * [Pending]: nothing is highlighted and Go waits for that query's delivery (≤ the 150 ms deadline)
 * instead of picking a destination that isn't on screen.
 */
internal sealed interface Primary<out A, out H> {
    data class Calc(val result: String) : Primary<Nothing, Nothing>
    data class App<H>(val hit: H) : Primary<Nothing, H>
    data class Optional<H>(val hit: H) : Primary<Nothing, H>
    data class Ask<A>(val target: A) : Primary<A, Nothing>
    data object Pending : Primary<Nothing, Nothing>
    data object None : Primary<Nothing, Nothing>

    companion object {
        /**
         * [optionalHits] = the first hit of the first non-empty section for THIS query, or null;
         * [pluginsPending] = plugins are enabled and this query's delivery hasn't arrived.
         */
        fun <A, H> choose(calc: String?, topApp: H?, optionalHit: H?, pluginsPending: Boolean, ai: A?): Primary<A, H> = when {
            calc != null -> Calc(calc)
            topApp != null -> App(topApp)
            pluginsPending -> Pending
            optionalHit != null -> Optional(optionalHit)
            ai != null -> Ask(ai)
            else -> None
        }
    }
}

/** Ask AI card: shown only when the field has non-blank text and at least one enabled target exists. */
internal fun showAskAi(query: CharSequence, targetsAvailable: Boolean) = targetsAvailable && query.isNotBlank()
