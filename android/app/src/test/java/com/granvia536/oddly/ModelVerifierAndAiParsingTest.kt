package com.granvia536.oddly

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


}
