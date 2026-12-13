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

        // Disabled sources are removed from the default catalogue entirely.
        assertTrue(
            "Every source remaining in the default catalogue must be enabled",
            sources.values.all { it.enabled }
        )
    }

    @Test
    fun newFeedsHaveTheExpectedCategoryHints() {
        val sources = DefaultSources.all.associateBy { it.id }

        assertEquals("Xiaomi & HyperOS", sources.getValue("xiaomi_time").categoryHint)
        assertEquals("Xiaomi & HyperOS", sources.getValue("xiaomi_today").categoryHint)
        assertEquals("Barcelona", sources.getValue("barcelona_ajuntament").categoryHint)
        assertEquals("Cooking & Food", sources.getValue("serious_eats").categoryHint)
    }

    @Test
    fun previouslyDisabledSourcesAreRemovedFromTheDefaultCatalogue() {
        val ids = DefaultSources.all.map { it.id }.toSet()
        assertTrue("DIVE Magazine must not be in the default catalogue", "dive_magazine" !in ids)
        assertTrue("All remaining default sources must be enabled", DefaultSources.all.all { it.enabled })
    }
}
