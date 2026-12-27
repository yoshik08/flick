package dev.flick

import org.junit.Assert.assertEquals
import org.junit.Test

/** SPEC acceptance 3: 40 real app names, 20 queries, expected top 3 (expectations derived from the SPEC rules). */
class MatcherTest {
    private val names = listOf(
        "Amazon", "Amazon Music", "Apple Music", "Calculator", "Calendar", "Camera", "Chrome", "Clock",
        "Contacts", "Drive", "Files", "Gallery", "Gmail", "Google", "Google Maps", "Google Pay",
        "Instagram", "Keep Notes", "LinkedIn", "Meet", "Messages", "Messenger", "Netflix", "Notes",
        "Phone", "Photos", "Play Store", "Reddit", "Settings", "Signal", "Slack", "Snapchat",
        "Spotify", "Telegram", "Uber", "WhatsApp", "YouTube", "YouTube Music", "Zomato", "Pokémon GO",
    )
    private val keys = names.associateWith { MatchKey.of(it) }

    private fun top3(q: String, frecency: Map<String, Double> = emptyMap()) =
        Matcher.rank(q, names, { keys.getValue(it) }, { frecency[it] ?: 0.0 }, 3)

    private val table = listOf(
        "ma" to listOf("Google Maps", "Amazon", "Amazon Music"), // the SPEC's own example: word-start beats subsequence
        "gm" to listOf("Gmail", "Google Maps", "Instagram"),       // prefix > initials > subsequence
        "yt" to listOf("YouTube", "YouTube Music", "Play Store"),  // camelCase initials
        "mus" to listOf("Amazon Music", "Apple Music", "YouTube Music"),
        "set" to listOf("Settings"),
        "cal" to listOf("Calculator", "Calendar"),
        "pho" to listOf("Phone", "Photos"),
        "pokemon" to listOf("Pokémon GO"),                         // diacritic-insensitive
        "go" to listOf("Google", "Google Maps", "Google Pay"),
        "gp" to listOf("Google Pay", "Google Maps"),
        "wa" to listOf("WhatsApp"),
        "tel" to listOf("Telegram"),
        "ins" to listOf("Instagram", "Settings"),
        "sp" to listOf("Spotify", "Snapchat", "WhatsApp"),
        "keep" to listOf("Keep Notes"),
        "notes" to listOf("Notes", "Keep Notes"),
        "mess" to listOf("Messages", "Messenger"),
        "cam" to listOf("Camera"),
        "uber" to listOf("Uber"),
        "ps" to listOf("Play Store", "Apple Music", "Google Maps"),
    )

    @Test fun fixtureHas40NamesAnd20Queries() {
        assertEquals(40, names.size)
        assertEquals(20, table.size)
    }

    @Test fun rankingTable() {
        val failures = table.mapNotNull { (q, expected) ->
            val got = top3(q)
            if (got == expected) null else "\"$q\": expected $expected, got $got"
        }
        assertEquals("ranking mismatches:\n" + failures.joinToString("\n"), emptyList<String>(), failures)
    }

    @Test fun caseAndDiacriticsInsensitive() {
        assertEquals(listOf("Pokémon GO"), top3("POKÉMON"))
        assertEquals(listOf("Gmail", "Google Maps", "Instagram"), top3("GM"))
    }

    @Test fun frecencyBreaksTiesWithinATier() {
        assertEquals(listOf("Messenger", "Messages"), top3("mess", mapOf("Messenger" to 3.0)))
    }

    @Test fun frecencyNeverBeatsABetterTier() {
        // Instagram is only a subsequence match for "gm"; no amount of use lifts it over prefix/initials.
        assertEquals(listOf("Gmail", "Google Maps", "Instagram"), top3("gm", mapOf("Instagram" to 100.0)))
    }

    @Test fun blankAndNoMatch() {
        assertEquals(emptyList<String>(), top3("   "))
        assertEquals(emptyList<String>(), top3("zz"))
    }

    @Test fun matchKeyWordsAndInitials() {
        val k = MatchKey.of("YouTube Music")
        assertEquals("youtube music", k.norm)
        assertEquals("ytm", k.initials)
        assertEquals(listOf(0, 3, 8), k.wordStarts.toList())
    }

    /** People split names the label joins: "whats app", "you tube". That used to be "No apps match". */
    @Test fun spacesInTheQuery_stillFindJoinedNames() {
        val names = listOf("WhatsApp", "YouTube", "YouTube Music", "Google Maps", "Clash Royale")
        fun find(q: String) = Matcher.rank(q, names, { MatchKey.of(it) }, { 0.0 }, 5)
        assertEquals(listOf("WhatsApp"), find("whats app"))
        assertEquals("YouTube", find("you tube").first())
        assertEquals("a real space still matches as typed", listOf("Clash Royale"), find("clash roy"))
        assertEquals("a question is not an app name", emptyList<String>(), find("go to maps"))
    }
}
