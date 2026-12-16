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
    fun distinguishesFunnyAnimalsFromSeriousAnimals() = runTest {
        val funnyAnimal = sampleArticle("a1", "Parrot wins local chess tournament", "Animals", "Witty", "Deadpan")
        val seriousAnimal = sampleArticle("a2", "Habitat shift in deep ocean eels", "Animals", "Serious", "None")
        val candidateFunny = sampleArticle("a3", "Penguin steals zoologist clipboard", "Animals", "Witty", "Deadpan")
        val candidateSerious = sampleArticle("a4", "Annual migratory bird census report", "Animals", "Serious", "None")

        db.articleDao().insertIgnore(listOf(funnyAnimal, seriousAnimal, candidateFunny, candidateSerious))

        // User likes funny Animals, dislikes serious Animals
        engine.recordSwipe(funnyAnimal, liked = true, nowMs = 1_765_410_000_000L)
        engine.recordSwipe(funnyAnimal, liked = true, nowMs = 1_765_410_001_000L)
        engine.recordSwipe(seriousAnimal, liked = false, nowMs = 1_765_410_002_000L)

        val candidates = db.articleDao().observeDiscoverCandidates().first()
        val weights = db.preferenceWeightDao().getAll()
        val ranked = engine.rankCandidates(
            candidates = candidates,
            weights = weights,
            languageCode = "all",
            explorationRate = 0.18f,
            nowMs = 1_765_410_005_000L
        )

        // Liked stories remain in Discover; only the explicitly disliked story is removed.
        assertEquals(3, ranked.size)
        val rankedIds = ranked.map { it.article.id }.toSet()
        assertTrue(rankedIds.containsAll(setOf("a1", "a3", "a4")))
        assertTrue("The disliked story must not return to Discover", "a2" !in rankedIds)

        val funnyScore = ranked.first { it.article.id == "a3" }.score
        val seriousScore = ranked.first { it.article.id == "a4" }.score
        assertTrue("Funny animal stories should rank above serious animal stories", funnyScore > seriousScore)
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
    fun dislikedArticleLearnsEditorialCategoriesWithoutKeywordWeights() = runTest {
        val article = sampleArticle(
            "reef-1",
            "Rare coral reef fish",
            "Animals",
            "Intriguing",
            "None"
        ).copy(keywordsCsv = "coral reef,marine life,fish")

        db.articleDao().insertIgnore(listOf(article))
        engine.recordSwipe(article, liked = false, nowMs = 1_765_410_000_000L)

        val learned = db.preferenceWeightDao().getAll()
        assertTrue(learned.none { it.dimension == PreferenceWeightEntity.DIM_KEYWORD })
        assertTrue(learned.any { it.dimension == PreferenceWeightEntity.DIM_SUBJECT && it.weight < 0f })

        val history = db.swipeHistoryDao().getAllForBackup().single()
        assertEquals("", history.keywordsCsv)

        engine.undoLastSwipe()
        val afterUndo = db.preferenceWeightDao().getAll()
        assertTrue(afterUndo.none { it.dimension == PreferenceWeightEntity.DIM_KEYWORD })
        assertTrue(afterUndo.all { it.weight == 0f || it.dimension != PreferenceWeightEntity.DIM_SUBJECT })
    }

    @Test
    fun oneNegativeSwipeDoesNotPermanentlyBanCategory() = runTest {
        val dislikedScience = sampleArticle("d1", "Dry chemistry paper", "Science", "Serious", "None")
        val freshScience = sampleArticle("d2", "Bioluminescent mushrooms glow in neon green", "Science", "Wonder-filled", "None", 0.92f)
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
