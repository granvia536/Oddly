package com.granvia536.oddly

import com.granvia536.oddly.data.ai.ArticleAnalyzer
import com.granvia536.oddly.data.ai.ModelVerifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ModelVerifierAndAiParsingTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun rejectsMissingUndersizedOrHtmlErrorModelFiles() {
        val missing = File(tempFolder.root, "missing.litertlm")
        assertFalse(ModelVerifier.verifyBasicFile(missing, minBytes = 100L).isValid)

        val htmlFake = tempFolder.newFile("fake_gated.litertlm")
        htmlFake.writeText("<!DOCTYPE html><html><body>401 Unauthorized</body></html>" + "x".repeat(300))
        val htmlResult = ModelVerifier.verifyBasicFile(htmlFake, minBytes = 100L)
        assertFalse(htmlResult.isValid)
        assertTrue(htmlResult.errorReason!!.contains("HTML"))

        val binaryStub = tempFolder.newFile("valid_binary_header.litertlm")
        binaryStub.writeBytes(byteArrayOf(0x4C, 0x52, 0x54, 0x4D) + ByteArray(512) { 1 })
        val validResult = ModelVerifier.verifyBasicFile(binaryStub, minBytes = 256L)
        assertTrue(validResult.isValid)
        assertEquals(516L, validResult.sizeBytes)
        assertTrue(validResult.sha256Prefix.length == 16)
    }

    @Test
    fun parsesStructuredGemmaAnalysisJsonEvenWithMarkdownFences() {
        val rawModelOutput = """
            ```json
            {
              "mainSubject": "Archaeology",
              "subcategories": ["Ancient Rome", "Food History"],
              "humourType": "Deadpan",
              "editorialTone": "Wonder-filled",
              "unusualnessScore": 0.89,
              "qualities": ["fascinating", "absurd"],
              "violatesExclusions": false,
              "exclusionReason": null,
              "similaritySummary": "Matches your interest in quirky ancient discoveries",
              "confidence": 0.94
            }
            ```
        """.trimIndent()

        val parsed = ArticleAnalyzer.parseAnalysisJson(rawModelOutput)
        assertEquals("Archaeology", parsed.mainSubject)
        assertEquals(listOf("Ancient Rome", "Food History"), parsed.subcategories)
        assertEquals("Deadpan", parsed.humourType)
        assertEquals("Wonder-filled", parsed.editorialTone)
        assertEquals(0.89f, parsed.unusualnessScore, 0.01f)
        assertFalse(parsed.violatesExclusions)
    }

    @Test
    fun parsesExclusionFlagCorrectly() {
        val raw = """
            {
              "mainSubject": "Politics",
              "subcategories": ["Elections"],
              "humourType": "None",
              "editorialTone": "Serious",
              "unusualnessScore": 0.15,
              "qualities": [],
              "violatesExclusions": true,
              "exclusionReason": "National election coverage",
              "similaritySummary": "Filtered out by strict exclusions"
            }
        """.trimIndent()

        val parsed = ArticleAnalyzer.parseAnalysisJson(raw)
        assertTrue(parsed.violatesExclusions)
        assertEquals("National election coverage", parsed.exclusionReason)
    }
}
