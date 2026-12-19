package com.granvia536.oddly

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.granvia536.oddly.data.db.ArticleEntity
import com.granvia536.oddly.data.db.OddlyDatabase
import com.granvia536.oddly.data.db.PreferenceWeightEntity
import com.granvia536.oddly.domain.learning.PreferenceEngine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = OddlyTestApplication::class)
class OddlyDatabaseAndLearningTest {

    private lateinit var db: OddlyDatabase
    private lateinit var engine: PreferenceEngine

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            OddlyDatabase::class.java
        ).allowMainThreadQueries().build()

        engine = PreferenceEngine(
            articleDao = db.articleDao(),
            swipeHistoryDao = db.swipeHistoryDao(),
            preferenceWeightDao = db.preferenceWeightDao(),
            feedSourceDao = db.feedSourceDao()
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun sampleArticle(
        id: String,
        title: String,
        subject: String,
        tone: String,
        humour: String,
        unusualness: Float = 0.75f
    ) = ArticleEntity(
        id = id,
        url = "https://example.com/$id",
        canonicalUrl = "https://example.com/$id",
        title = title,
        normalizedTitle = title.lowercase(),
        description = "Curiosity summary for $title",
        imageUrl = "test-images/$id.jpg",
        publisherId = "smithsonian",
        publisherName = "Smithsonian",
        language = "en",
        publishedAtEpochMs = 1_765_400_000_000L,
        fetchedAtEpochMs = 1_765_400_000_000L,
        aiProcessed = true,
        aiMainSubject = subject,
        aiSubcategoriesCsv = subject,
        aiHumourType = humour,
        aiEditorialTone = tone,
        aiUnusualnessScore = unusualness,
        aiQualitiesCsv = "fascinating",
        aiExcluded = false
    )

    @Test
    fun readOrThirdSeenArticlesDisappearUnlessSavedOrLoved() = runTest {
        val read = sampleArticle("read", "Already read story", "Science", "Serious", "None")
        val seenThreeTimes = sampleArticle("seen", "Seen repeatedly story", "Science", "Serious", "None")
        val savedRead = sampleArticle("saved-read", "Saved read story", "Science", "Serious", "None")
            .copy(isSaved = true, readAtEpochMs = 1_765_410_000_000L)
        val lovedRead = sampleArticle("loved-read", "Loved read story", "Science", "Serious", "None")
            .copy(swipeState = ArticleEntity.SWIPE_LIKED, readAtEpochMs = 1_765_410_000_000L)
        val expired = sampleArticle("expired", "Expired story", "Science", "Serious", "None")
            .copy(firstFeedSeenAtEpochMs = 1_765_400_000_000L)
        val recentlySeen = sampleArticle("recent", "Recently seen story", "Science", "Serious", "None")
            .copy(firstFeedSeenAtEpochMs = 1_765_500_000_001L)
        db.articleDao().insertIgnore(listOf(read, seenThreeTimes, savedRead, lovedRead, expired, recentlySeen))

        db.articleDao().markArticleRead("read", 1_765_410_000_000L)
        repeat(3) { db.articleDao().incrementFeedViewCount("seen", 1_765_400_000_000L) }

        val cutoff = 1_765_500_000_000L
        val visibleIds = db.articleDao().observeDiscoverCandidates(expiryCutoffEpochMs = cutoff).first().map { it.id }.toSet()
        assertTrue("Read story should be hidden", "read" !in visibleIds)
        assertTrue("Third-time-seen story should be hidden", "seen" !in visibleIds)
        assertTrue("Bookmarked story should remain eligible", "saved-read" in visibleIds)
        assertTrue("A read article must stay hidden even if previously loved", "loved-read" !in visibleIds)
        assertTrue("An article first seen more than 24 hours ago must stay hidden", "expired" !in visibleIds)
        assertTrue("An article seen within 24 hours remains eligible", "recent" in visibleIds)
    }

    @Test
    fun likedKeywordsRankMatchingArticlesAboveUnmatchedArticles() = runTest {
        val liked = sampleArticle("a1", "Parrot chess tournament", "Animals", "Witty", "Deadpan")
            .copy(keywordsCsv = "parrots,chess,animal games,competition")
        val disliked = sampleArticle("a2", "Deep ocean eel habitat", "Animals", "Serious", "None")
            .copy(keywordsCsv = "deep sea,eels,marine biology,habitat change")
        val matching = sampleArticle("a3", "Parrots learn to play chess", "Animals", "Serious", "None")
            .copy(keywordsCsv = "parrots,chess,bird intelligence,animal games")
        val unmatched = sampleArticle("a4", "New deep-sea eel census", "Animals", "Witty", "Playful")
            .copy(keywordsCsv = "deep sea,eels,marine biology,habitat change")
        db.articleDao().insertIgnore(listOf(liked, disliked, matching, unmatched))

        engine.recordSwipe(liked, liked = true, nowMs = 1_765_410_000_000L)
        engine.recordSwipe(disliked, liked = false, nowMs = 1_765_410_001_000L)

        val candidates = db.articleDao().observeDiscoverCandidates().first()
        val ranked = engine.rankCandidates(candidates, db.preferenceWeightDao().getAll(), "all", 0.18f, 1_765_410_005_000L)
        assertTrue(ranked.indexOfFirst { it.article.id == "a3" } < ranked.indexOfFirst { it.article.id == "a4" })
        assertTrue(db.preferenceWeightDao().getAll().all { it.dimension == PreferenceWeightEntity.DIM_KEYWORD })
    }

    @Test
    fun undoRestoresCardAndResetPreservesSavedArticles() = runTest {
        val story1 = sampleArticle("s1", "Ancient Roman vending machine for holy water", "Archaeology", "Wonder-filled", "Playful")
        val story2 = sampleArticle("s2", "Town elects golden retriever as mayor", "Animals", "Delightful", "Whimsical")
        db.articleDao().insertIgnore(listOf(story1, story2))

        // Save story1, swipe story2
        engine.toggleSave(story1)
        engine.recordSwipe(story2, liked = true)

        // Undo story2 swipe
        val restored = engine.undoLastSwipe()
        assertNotNull(restored)
        assertEquals(ArticleEntity.SWIPE_UNSEEN, restored!!.swipeState)
        assertEquals(0, db.swipeHistoryDao().observeTotalCount().first())

        // Swipe again and then reset learned preferences
        engine.recordSwipe(story2, liked = false)
        engine.resetLearnedPreferencesKeepSaved()

        assertTrue(db.preferenceWeightDao().getAll().isEmpty())
        assertEquals(0, db.swipeHistoryDao().observeTotalCount().first())
        // Saved story1 MUST remain saved
        val saved = db.articleDao().observeSavedArticles().first()
        assertEquals(1, saved.size)
        assertEquals("s1", saved.first().id)
    }

    @Test
    fun swipeLearnsOnlyFourArticleKeywordsAndUndoReversesThem() = runTest {
        val article = sampleArticle("reef-1", "Rare coral reef fish", "Animals", "Intriguing", "None")
            .copy(keywordsCsv = "coral reefs,marine life,fish,conservation")
        db.articleDao().insertIgnore(listOf(article))
        engine.recordSwipe(article, liked = false, nowMs = 1_765_410_000_000L)

        val learned = db.preferenceWeightDao().getAll()
        assertEquals(4, learned.size)
        assertTrue(learned.all { it.dimension == PreferenceWeightEntity.DIM_KEYWORD && it.weight < 0f })
        val history = db.swipeHistoryDao().getAllForBackup().single()
        assertEquals("coral reefs,marine life,fish,conservation", history.keywordsCsv)
        assertEquals("", history.subject)
        assertEquals("", history.tone)

        engine.undoLastSwipe()
        val afterUndo = db.preferenceWeightDao().getAll()
        assertTrue(afterUndo.all { it.weight == 0f && it.positiveCount == 0 && it.negativeCount == 0 })
    }

    @Test
    fun apostropheVariantsMergeAndNewSwipesIncrementTheSameKeyword() = runTest {
        val now = 1_765_410_000_000L
        db.preferenceWeightDao().upsertAll(listOf(
            PreferenceWeightEntity(
                key = "KEYWORD:anna's archive",
                dimension = PreferenceWeightEntity.DIM_KEYWORD,
                label = "Anna's Archive",
                weight = 0.55f,
                positiveCount = 1,
                negativeCount = 0,
                lastUpdatedEpochMs = now
            ),
            PreferenceWeightEntity(
                key = "KEYWORD:annas archive",
                dimension = PreferenceWeightEntity.DIM_KEYWORD,
                label = "Annas Archive",
                weight = 0.55f,
                positiveCount = 1,
                negativeCount = 0,
                lastUpdatedEpochMs = now + 1
            ),
            PreferenceWeightEntity(
                key = "KEYWORD:sam’s club",
                dimension = PreferenceWeightEntity.DIM_KEYWORD,
                label = "Sam’s Club",
                weight = 0.55f,
                positiveCount = 1,
                negativeCount = 0,
                lastUpdatedEpochMs = now
            ),
            PreferenceWeightEntity(
                key = "KEYWORD:sams club",
                dimension = PreferenceWeightEntity.DIM_KEYWORD,
                label = "Sams Club",
                weight = 0.55f,
                positiveCount = 1,
                negativeCount = 0,
                lastUpdatedEpochMs = now + 1
            )
        ))

        engine.consolidateKeywordPreferences()
        val merged = db.preferenceWeightDao().getAll().sortedBy { it.label }
        assertEquals(2, merged.size)
        assertEquals(setOf("annas archive", "sams club"), merged.map { it.key.substringAfter(":") }.toSet())
        assertTrue(merged.all { it.weight == 1.10f && it.positiveCount == 2 })

        val article = sampleArticle("same-keyword", "Anna Archive news", "Technology", "Neutral", "None")
            .copy(keywordsCsv = "Annas Archive, Sam's Club")
        db.articleDao().insertIgnore(listOf(article))
        engine.recordSwipe(article, liked = true, nowMs = now + 2)

        val afterSwipe = db.preferenceWeightDao().getAll()
        assertEquals(2, afterSwipe.size)
        assertTrue(afterSwipe.all { kotlin.math.abs(it.weight - 1.65f) < 0.0001f && it.positiveCount == 3 })
    }

    @Test
    fun manualKeywordAdjustmentChangesScoreByExactly055AndPreservesSwipeCounts() = runTest {
        val article = sampleArticle("manual-1", "Coral reef discovery", "Nature", "Curious", "None")
            .copy(keywordsCsv = "coral reefs,marine life")
        db.articleDao().insertIgnore(listOf(article))
        engine.recordSwipe(article, liked = true, nowMs = 1_765_410_000_000L)

        engine.adjustKeywordWeight("coral reefs", increase = true, nowMs = 1_765_410_000_000L)
        val increased = db.preferenceWeightDao().getAll().single { it.label == "coral reefs" }
        assertEquals(1.10f, increased.weight, 0.0001f)
        assertEquals(1, increased.positiveCount)
        assertEquals(0, increased.negativeCount)

        engine.adjustKeywordWeight("coral reefs", increase = false, nowMs = 1_765_410_000_000L)
        val decreased = db.preferenceWeightDao().getAll().single { it.label == "coral reefs" }
        assertEquals(0.55f, decreased.weight, 0.0001f)
        assertEquals(1, decreased.positiveCount)
        assertEquals(0, decreased.negativeCount)
    }

    @Test
    fun negativeKeywordWeightsDoNotDecayAndManualAdjustmentIsRequired() = runTest {
        val oldTimestamp = 1_700_000_000_000L
        val now = oldTimestamp + 90L * 86_400_000L
        val article = sampleArticle("fixed-negative", "Blocked topic story", "Science", "Serious", "None")
            .copy(keywordsCsv = "blocked topic")
        db.articleDao().insertIgnore(listOf(article))
        val key = PreferenceWeightEntity.makeKey(PreferenceWeightEntity.DIM_KEYWORD, "blocked topic")
        db.preferenceWeightDao().upsertAll(listOf(
            PreferenceWeightEntity(
                key = key,
                dimension = PreferenceWeightEntity.DIM_KEYWORD,
                label = "blocked topic",
                weight = -2.0f,
                positiveCount = 0,
                negativeCount = 1,
                lastUpdatedEpochMs = oldTimestamp
            )
        ))

        val ranked = engine.rankCandidates(
            listOf(article),
            db.preferenceWeightDao().getAll(),
            "all",
            0.18f,
            now
        )
        assertEquals(-2.0f, ranked.single().score - 0.10f, 0.02f)

        engine.adjustKeywordWeight("blocked topic", increase = true, nowMs = now)
        val manuallyChanged = db.preferenceWeightDao().getAll().single()
        assertEquals(-1.45f, manuallyChanged.weight, 0.0001f)
    }

    @Test
    fun articlesWithCombinedKeywordScoreAtOrBelowMinusThreeAreHidden() = runTest {
        val now = 1_765_410_000_000L
        val hidden = sampleArticle("hidden-minus-three", "Blocked story", "Science", "Serious", "None")
            .copy(keywordsCsv = "blocked")
        val visible = sampleArticle("visible-above-minus-three", "Less negative story", "Science", "Serious", "None")
            .copy(keywordsCsv = "discouraged")
        db.preferenceWeightDao().upsertAll(listOf(
            PreferenceWeightEntity(
                key = PreferenceWeightEntity.makeKey(PreferenceWeightEntity.DIM_KEYWORD, "blocked"),
                dimension = PreferenceWeightEntity.DIM_KEYWORD,
                label = "blocked",
                weight = -3.0f,
                positiveCount = 0,
                negativeCount = 1,
                lastUpdatedEpochMs = now
            ),
            PreferenceWeightEntity(
                key = PreferenceWeightEntity.makeKey(PreferenceWeightEntity.DIM_KEYWORD, "discouraged"),
                dimension = PreferenceWeightEntity.DIM_KEYWORD,
                label = "discouraged",
                weight = -2.45f,
                positiveCount = 0,
                negativeCount = 1,
                lastUpdatedEpochMs = now
            )
        ))

        val ranked = engine.rankCandidates(
            listOf(hidden, visible),
            db.preferenceWeightDao().getAll(),
            "all",
            0.18f,
            now
        )

        assertEquals(listOf("visible-above-minus-three"), ranked.map { it.article.id })
    }

    @Test
    fun deletingKeywordRemovesItsWeightAndExistingSwipeLearningEntries() = runTest {
        val article = sampleArticle("delete-keyword", "Coral reef discovery", "Nature", "Curious", "None")
            .copy(keywordsCsv = "coral reefs,marine life,fish")
        db.articleDao().insertIgnore(listOf(article))
        engine.recordSwipe(article, liked = true, nowMs = 1_765_410_000_000L)

        engine.deleteKeywordPreference("marine life")

        assertTrue(db.preferenceWeightDao().getAll().none { it.label == "marine life" })
        val history = db.swipeHistoryDao().getAllForBackup().single()
        assertEquals("coral reefs,fish", history.keywordsCsv)
        engine.deleteSwipeAndRebuildPreferences(history.id)
        assertTrue(db.preferenceWeightDao().getAll().none { it.label == "marine life" })
    }
    @Test
    fun oneNegativeSwipeDoesNotPermanentlyBanKeyword() = runTest {
        val dislikedScience = sampleArticle("d1", "Dry chemistry paper", "Science", "Serious", "None")
            .copy(keywordsCsv = "chemistry,chemical reactions,lab research,molecules")
        val freshScience = sampleArticle("d2", "Bioluminescent mushrooms glow in neon green", "Science", "Wonder-filled", "None", 0.92f)
            .copy(keywordsCsv = "glowing fungi,bioluminescence,mushrooms,nature")
        db.articleDao().insertIgnore(listOf(dislikedScience, freshScience))

        engine.recordSwipe(dislikedScience, liked = false, nowMs = 1_765_410_000_000L)

        val candidates = db.articleDao().observeDiscoverCandidates().first()
        val weights = db.preferenceWeightDao().getAll()
        val ranked = engine.rankCandidates(candidates, weights, "all", 0.18f, 1_765_410_001_000L)

        assertEquals(1, ranked.size)
        assertEquals("d2", ranked.first().article.id)
        assertTrue(ranked.first().isExplorationPick)
    }
}
