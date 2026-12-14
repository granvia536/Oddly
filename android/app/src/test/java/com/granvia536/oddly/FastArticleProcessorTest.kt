package com.granvia536.oddly

import com.granvia536.oddly.data.ai.FastArticleProcessor
import com.granvia536.oddly.data.ai.ImageKeywordGenerator
import com.granvia536.oddly.data.prefs.OddlySettings
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = OddlyTestApplication::class)
class FastArticleProcessorTest {

    @Test
    fun imageKeywordsUseHeadlineAndDescriptionWithoutGenericNewsWords() {
        val keywords = ImageKeywordGenerator.generate(
            "Rare blue lobster discovered off the coast of Maine",
            "Divers photographed the unusual crustacean near a rocky reef."
        ).lowercase()

        assertTrue(keywords.contains("lobster"))
        assertTrue(keywords.contains("maine"))
        assertTrue(keywords.contains("crustacean") || keywords.contains("divers"))
        assertFalse(keywords.contains("discovered"))
    }

    @Test
    fun emptyDescriptionStillProducesUsefulHeadlineKeywords() {
        val keywords = ImageKeywordGenerator.generate(
            "Tiny glass frog with transparent skin",
            ""
        )
        assertTrue(keywords.contains("glass"))
        assertTrue(keywords.contains("frog"))
        assertTrue(keywords.length <= 120)
    }

    @Test
    fun deterministicExclusionsCatchPoliticsAndRespectCustomKeywords() {
        val defaults = OddlySettings()
        val politics = FastArticleProcessor.findExclusionReason(
            "Puigdemont speaks during the latest Catalan election campaign",
            defaults
        )
        assertNotNull(politics)
        assertTrue(politics!!.contains("Politics"))

        val custom = FastArticleProcessor.findExclusionReason(
            "A new documentary about unusual deep-sea creatures",
            defaults.copy(customBlockedKeywords = "deep-sea creatures")
        )
        assertNotNull(custom)
        assertTrue(custom!!.contains("Blocked keyword"))
    }

    @Test
    fun interestingNonExcludedStoryPassesRules() {
        assertNull(
            FastArticleProcessor.findExclusionReason(
                "Rare blue lobster spotted by divers near Maine",
                OddlySettings()
            )
        )
    }
}
