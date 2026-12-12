package com.granvia536.oddly

import com.granvia536.oddly.data.rss.DefaultSources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DefaultSourcesTest {

    @Test
    fun requestedInterestFeedsArePresentAndEnabledByDefault() {
        val sources = DefaultSources.all.associateBy { it.id }
        val requestedIds = setOf(
            "engadget",
            "the_verge",
            "xataka",
            "wired",
            "xiaomi_time",
            "xiaomi_today",
            "barcelona_ajuntament",
            "elpuntavui_barcelona",
            "lavanguardia_catalunya",
            "eldiario",
            "the_local_spain",
            "serious_eats",
            "skinnytaste",
            "bon_appetit",
            "budget_bytes"
        )

        assertTrue("Every requested feed must exist", sources.keys.containsAll(requestedIds))
        requestedIds.forEach { id ->
            assertTrue("$id should be enabled for a fresh installation", sources.getValue(id).enabled)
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
