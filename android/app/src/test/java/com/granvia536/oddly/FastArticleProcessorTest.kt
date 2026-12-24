package com.granvia536.oddly

import com.granvia536.oddly.data.ai.ArticleKeywordExtractor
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
    fun dictionaryRecognisesPhrasesAndRelatedTermsWithoutAi() {
        val keywords = ArticleKeywordExtractor.extract(
            "Rare angelfish discovered around coral reefs",
            "Marine biologists found unusual fish living in the deep sea."
        )

        assertTrue(keywords.contains("coral reef"))
        assertTrue(keywords.contains("marine life"))
        assertTrue(keywords.contains("fish"))
        assertTrue(keywords.contains("deep sea"))
        assertFalse(keywords.contains("discovered"))
        assertFalse(keywords.contains("around"))
    }

    @Test
    fun dictionaryRecognisesMultiwordConceptsAndDropsGenericFiller() {
        val keywords = ArticleKeywordExtractor.extract(
            "Chipotle says it will drop nonstick surface after social media outrage",
            "Even though the grill surface is changing, the company said it is responding to feedback."
        )
        assertTrue(keywords.contains("nonstick surface"))
        assertTrue(keywords.contains("social media"))
        assertFalse(keywords.contains("drop"))
        assertFalse(keywords.contains("even"))
        assertFalse(keywords.contains("though"))
    }

    @Test
    fun dictionaryNormalisesSpanishAndCatalanAliases() {
        val spanish = ArticleKeywordExtractor.extract(
            "Tiburones y tortugas marinas en arrecifes de coral",
            ""
        )
        val catalan = ArticleKeywordExtractor.extract(
            "Peixos i taurons observen esculls de coral",
            ""
        )

        assertTrue(spanish.contains("shark"))
        assertTrue(spanish.contains("sea turtle"))
        assertTrue(spanish.contains("coral reef"))
        assertTrue(catalan.contains("fish"))
        assertTrue(catalan.contains("shark"))
        assertTrue(catalan.contains("coral reef"))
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
            "The latest Catalan election campaign enters its final week",
            defaults
        )
        assertNotNull(politics)
        assertTrue(politics!!.contains("Strict exclusion"))

        val custom = FastArticleProcessor.findExclusionReason(
            "A new documentary about unusual deep-sea creatures",
            defaults.copy(customBlockedKeywords = "deep-sea creatures")
        )
        assertNotNull(custom)
        assertTrue(custom!!.contains("Strict exclusion"))
    }

    @Test
    fun defaultStrictTopicsIncludeOriginalAndNewRequestedTerms() {
        val blockedStories = listOf(
            "Donald Trump announces a new policy",
            "Trump announces a new policy",
            "Gaza ceasefire talks resume",
            "Barça reveals its new stadium plans",
            "A soccer club opens a museum",
            "Football fans visit a historic ground",
            "A pádel court opens in the city",
            "Fútbol femenino attracts record attendance",
            "Puigdemont gives an interview",
            "Elon Musk launches a new project",
            "Los futbolistas celebran la victoria",
            "El baloncesto vuelve a la ciudad",
            "Ada Colau anuncia una iniciativa"
        )
        blockedStories.forEach { headline ->
            assertNotNull("Must strictly exclude: $headline", FastArticleProcessor.findExclusionReason(headline, OddlySettings()))
        }
    }

    @Test
    fun strictTopicsCanBeEditedOrRemovedFromSettings() {
        val removed = OddlySettings(customBlockedKeywords = "")
        assertNull(FastArticleProcessor.findExclusionReason("Elon Musk launches a new project", removed))

        val edited = removed.copy(customBlockedKeywords = "space tourism")
        assertNotNull(FastArticleProcessor.findExclusionReason("Space tourism takes off", edited))
        assertNull(FastArticleProcessor.findExclusionReason("Elon Musk launches a new project", edited))
    }

    @Test
    fun formerKotlinToggleRulesAreNowEditableListEntries() {
        val defaults = OddlySettings()
        listOf(
            "The election campaign enters its final week",
            "A new armed conflict is reported",
            "A major earthquake strikes the region",
            "A murder trial begins",
            "The stock market closes higher"
        ).forEach { headline ->
            assertNotNull("Must match the migrated editable list: $headline", FastArticleProcessor.findExclusionReason(headline, defaults))
        }
        val edited = defaults.copy(customBlockedKeywords = "deep sea, space tourism")
        assertNotNull(FastArticleProcessor.findExclusionReason("Space tourism takes off", edited))
        assertNull(FastArticleProcessor.findExclusionReason("A political debate takes place", edited))
    }

    @Test
    fun newlyRequestedTermsAreInTheEditableStrictBlockList() {
        val defaults = OddlySettings()
        val blockedStories = listOf(
            "AI research changes the industry",
            "La IA llega a los hospitales",
            "Elon announces a new company",
            "Musk comments on technology",
            "Tesla opens a factory",
            "The Lakers win a game",
            "NBA season begins",
            "NFL teams prepare",
            "SpaceX launches a rocket",
            "La ultraderecha gana apoyo",
            "The Rams sign a player",
            "A coupon is available",
            "Coupons for shoppers",
            "Un nuevo cupón de descuento",
            "Ucrania announces a new project",
            "Palantar shares rise"
        )
        blockedStories.forEach { headline ->
            assertNotNull("Must strictly exclude: $headline", FastArticleProcessor.findExclusionReason(headline, defaults))
        }
    }

    @Test
    fun latestRequestedTermsAreStrictlyExcluded() {
        val defaults = OddlySettings()
        listOf(
            "Jensen announces a new AI project",
            "Huang discusses semiconductor demand",
            "Waymo expands its driverless taxi service",
            "WeRide launches autonomous vehicles",
            "Uber changes its ride-hailing service",
            "Doctor Doom returns in a new film",
            "Doom game receives an update",
            "Doomsday storyline announced",
            "Marvel reveals its next series",
            "The Avengers return to cinemas",
            "Baskonia wins its latest match",
            "Nvidia announces its latest graphics processor"
        ).forEach { headline ->
            assertNotNull("Must strictly exclude: $headline", FastArticleProcessor.findExclusionReason(headline, defaults))
        }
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
