package dev.flick

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The one rule behind the highlighted row and Go (vNext step 3). */
class PrimaryTest {
    private fun choose(calc: String? = null, app: String? = null, opt: String? = null, pending: Boolean = false, ai: String? = null) =
        Primary.choose(calc, app, opt, pending, ai)

    @Test fun priority_calcThenAppThenOptionalThenAi() {
        assertEquals(Primary.Calc("84"), choose(calc = "84", app = "Maps", opt = "web", ai = "ChatGPT"))
        assertEquals(Primary.App("Maps"), choose(app = "Maps", opt = "web", ai = "ChatGPT"))
        assertEquals(Primary.Optional("web"), choose(opt = "web", ai = "ChatGPT"))
        assertEquals(Primary.Ask("ChatGPT"), choose(ai = "ChatGPT"))
        assertEquals(Primary.None, choose())
    }

    @Test fun appsAreImmediate_evenWhilePluginsRun() {
        assertEquals(Primary.App("Maps"), choose(app = "Maps", pending = true, ai = "ChatGPT"))
        assertEquals(Primary.Calc("2"), choose(calc = "2", pending = true))
    }

    @Test fun noAppMatch_pluginsRunning_isPending_notAiAndNotAnOldRow() {
        // Regression: the AI fallback used to appear and then be displaced by a late plugin result, and Go
        // could fall back to sections from an earlier query.
        assertEquals(Primary.Pending, choose(pending = true, ai = "ChatGPT"))
        assertEquals(Primary.Pending, choose(opt = "stale", pending = true, ai = "ChatGPT"))
    }

    @Test fun askAiCard_onlyForNonBlankTextWithTargets() {
        assertFalse(showAskAi("", targetsAvailable = true))
        assertFalse(showAskAi("   ", targetsAvailable = true))
        assertFalse(showAskAi("\t\n", targetsAvailable = true))
        assertFalse(showAskAi("ma", targetsAvailable = false))
        assertTrue(showAskAi("m", targetsAvailable = true))
        assertTrue(showAskAi("  m ", targetsAvailable = true))
    }
}
