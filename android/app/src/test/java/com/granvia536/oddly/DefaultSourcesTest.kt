package com.granvia536.oddly

import com.granvia536.oddly.data.rss.DefaultSources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DefaultSourcesTest {

    @Test
    fun requestedInterestFeedsHaveTheExpectedDefaultState() {
        val sources = DefaultSources.all.associateBy { it.id }
        val requestedIds = setOf(
            "engadget", "the_verge", "gizmodo", "techcrunch", "wired",
            "cnet", "digital_trends", "techradar", "xataka", "xiaomi_today",
            "el_mundo_spain", "elpais_main", "el_confidencial_spain",
            "serious_eats", "skinnytaste", "bon_appetit", "budget_bytes",
            "the_kitchn", "love_and_lemons", "cafe_delites", "epicurious",
            "eater", "tasting_table", "cracked"
        )

        assertTrue("Every retained feed must exist", sources.keys.containsAll(requestedIds))
        requestedIds.forEach { id ->
            assertTrue("$id should be enabled", sources.getValue(id).enabled)
        }
        assertTrue("Every default source must be enabled", sources.values.all { it.enabled })
    }

    @Test
    fun removedSourcesAreNotInTheDefaultCatalogue() {
        val ids = DefaultSources.all.map { it.id }.toSet()
        val removedIds = setOf(
            "barcelona_ajuntament", "barcelona_navigator", "efe_english",
            "padi_blog", "reefs_com", "shbarcelona", "the_gadgeteer",
            "xiaomi_corporation", "xiaomi_time"
        )
        removedIds.forEach { assertFalse("$it must be removed", it in ids) }
    }

    @Test
    fun crackedUsesTheRequestedFeedAndCategory() {
        val cracked = DefaultSources.all.single { it.id == "cracked" }
        assertEquals(
            "https://www.cracked.com/feeds/articles?limit=35&content_type%5b%5d=article&content_type%5b%5d=blog&content_type%5b%5d=personalexperience&content_type%5b%5d=photoshop&content_type%5b%5d=video&content_type%5b%5d=imageset&content_type%5b%5d=quickfix&full=false",
            cracked.feedUrl
        )
        assertEquals("Comedy & Curiosities", cracked.categoryHint)
        assertTrue(cracked.enabled)
    }

    @Test
    fun previouslyDisabledSourcesStayOutOfTheDefaultCatalogue() {
        val ids = DefaultSources.all.map { it.id }.toSet()
        assertTrue("DIVE Magazine must not be in the default catalogue", "dive_magazine" !in ids)
        assertTrue(DefaultSources.all.all { it.enabled })
    }
}
