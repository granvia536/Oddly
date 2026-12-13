package com.granvia536.oddly

import com.granvia536.oddly.data.rss.DefaultSources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DefaultSourcesTest {

    @Test
    fun requestedInterestFeedsHaveTheExpectedDefaultState() {
        val sources = DefaultSources.all.associateBy { it.id }
        val requestedIds = setOf(
            "engadget",
            "the_verge",
            "gizmodo",
            "techcrunch",
            "wired",
            "cnet",
            "digital_trends",
            "techradar",
            "the_gadgeteer",
            "xataka",
            "xiaomi_time",
            "xiaomi_today",
            "xiaomi_corporation",
            "barcelona_ajuntament",
            "shbarcelona",
            "barcelona_navigator",
            "el_mundo_spain",
            "elpais_main",
            "el_confidencial_spain",
            "efe_english",
            "serious_eats",
            "skinnytaste",
            "bon_appetit",
            "budget_bytes",
            "the_kitchn",
            "love_and_lemons",
            "cafe_delites",
            "epicurious",
            "eater",
            "tasting_table"
        )

        assertTrue("Every requested feed must exist", sources.keys.containsAll(requestedIds))
        requestedIds.forEach { id ->
            assertTrue("$id should be enabled before full-article validation", sources.getValue(id).enabled)
        }

        // These general-news feeds were deliberately disabled because they repeatedly
        // surfaced political stories, contrary to the user's politics-free feed.
        listOf("elpuntavui_barcelona", "lavanguardia_catalunya", "eldiario", "the_local_spain")
            .forEach { id ->
                assertTrue("$id must remain disabled by default", sources.getValue(id).enabled.not())
            }
    }

    @Test
    fun newFeedsHaveTheExpectedCategoryHints() {
        val sources = DefaultSources.all.associateBy { it.id }

        assertEquals("Xiaomi & HyperOS", sources.getValue("xiaomi_time").categoryHint)
        assertEquals("Xiaomi & HyperOS", sources.getValue("xiaomi_today").categoryHint)
        assertEquals("Barcelona", sources.getValue("barcelona_ajuntament").categoryHint)
        assertEquals("Spain", sources.getValue("eldiario").categoryHint)
        assertEquals("Cooking & Food", sources.getValue("serious_eats").categoryHint)
    }

    @Test
    fun paywalledDiveMagazineRemainsDisabledByDefault() {
        assertTrue(DefaultSources.all.first { it.id == "dive_magazine" }.enabled.not())
    }
}
