package com.example

import com.example.core.AdPlacementSurface
import com.example.core.DocBlock
import com.example.core.DocBlockType
import com.example.core.DocTextAlign
import com.example.core.DocumentCodec
import com.example.core.MonetizationManager
import com.example.core.SpreadsheetData
import com.example.core.SpreadsheetFormulaEngine
import com.example.core.TogetherNumberCategory
import com.example.core.TogetherNumberEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TogetherPlatformFeaturesTest {

    @Test
    fun `together number classification follows exact difference count formula`() {
        // 10-digit solid -> maxFreq = 10, diff = 0 -> DIAMOND
        val diamondSolid = TogetherNumberEngine.classify("9999999999")
        assertEquals(0, diamondSolid.differenceCount)
        assertEquals(TogetherNumberCategory.DIAMOND, diamondSolid.category)

        // maxFreq = 8, diff = 2 -> DIAMOND
        val diamond2 = TogetherNumberEngine.classify("7777777789")
        assertEquals(2, diamond2.differenceCount)
        assertEquals(TogetherNumberCategory.DIAMOND, diamond2.category)

        // maxFreq = 6, diff = 4 -> PLATINUM
        val platinum = TogetherNumberEngine.classify("5555551234")
        assertEquals(4, platinum.differenceCount)
        assertEquals(TogetherNumberCategory.PLATINUM, platinum.category)

        // maxFreq = 5, diff = 5 -> GOLD
        val gold = TogetherNumberEngine.classify("8888812345")
        assertEquals(5, gold.differenceCount)
        assertEquals(TogetherNumberCategory.GOLD, gold.category)

        // maxFreq = 2, diff = 8 -> SILVER (when listed) or NORMAL (when free registration)
        val silver = TogetherNumberEngine.classify("9000123456", forcePremiumTier = true)
        assertEquals(7, silver.differenceCount)
        assertEquals(TogetherNumberCategory.SILVER, silver.category)

        val normal = TogetherNumberEngine.classify("9123456780", forcePremiumTier = false)
        assertEquals(TogetherNumberCategory.NORMAL, normal.category)

        // Invalid numbers rejected
        assertFalse(TogetherNumberEngine.isValidTenDigitNumber("0123456789"))
        assertFalse(TogetherNumberEngine.isValidTenDigitNumber("12345"))
        assertTrue(TogetherNumberEngine.isValidTenDigitNumber("9876543210"))
    }

    @Test
    fun `default USD prices match specification`() {
        assertEquals(3.62, TogetherNumberCategory.SILVER.defaultPriceUsd, 0.001)
        assertEquals(14.46, TogetherNumberCategory.GOLD.defaultPriceUsd, 0.001)
        assertEquals(54.23, TogetherNumberCategory.PLATINUM.defaultPriceUsd, 0.001)
        assertEquals(180.77, TogetherNumberCategory.DIAMOND.defaultPriceUsd, 0.001)
    }

    @Test
    fun `spreadsheet formula engine computes SUM AVERAGE MIN MAX COUNT and detects errors`() {
        val cells = mapOf(
            "A1" to "10",
            "A2" to "20",
            "A3" to "30",
            "A4" to "40",
            "B1" to "=SUM(A1:A4)",
            "B2" to "=AVERAGE(A1:A4)",
            "B3" to "=MIN(A1:A4)",
            "B4" to "=MAX(A1:A4)",
            "B5" to "=COUNT(A1:A4)",
            "C1" to "=A1+A4*2",
            "C2" to "=A1/0",
            "D1" to "=D2+1",
            "D2" to "=D1+1"
        )
        assertEquals("100", SpreadsheetFormulaEngine.evaluateDisplay("B1", cells))
        assertEquals("25", SpreadsheetFormulaEngine.evaluateDisplay("B2", cells))
        assertEquals("10", SpreadsheetFormulaEngine.evaluateDisplay("B3", cells))
        assertEquals("40", SpreadsheetFormulaEngine.evaluateDisplay("B4", cells))
        assertEquals("4", SpreadsheetFormulaEngine.evaluateDisplay("B5", cells))
        assertEquals("90", SpreadsheetFormulaEngine.evaluateDisplay("C1", cells))
        assertEquals("#DIV/0!", SpreadsheetFormulaEngine.evaluateDisplay("C2", cells))
        assertEquals("#CYCLE!", SpreadsheetFormulaEngine.evaluateDisplay("D1", cells))
    }

    @Test
    fun `spreadsheet JSON round-trip and LWW merge preserve cells`() {
        val local = SpreadsheetData(rows = 8, cols = 4, cells = mapOf("A1" to "5"), updatedAtMs = 100L)
        val remote = SpreadsheetData(rows = 10, cols = 5, cells = mapOf("A1" to "9", "B2" to "12"), updatedAtMs = 200L)
        val merged = SpreadsheetData.mergeLww(local, remote)
        val decoded = SpreadsheetData.fromJson(merged.toJsonString())
        assertEquals(10, decoded.rows)
        assertEquals(5, decoded.cols)
        assertEquals("9", decoded.cells["A1"])
        assertEquals("12", decoded.cells["B2"])
    }

    @Test
    fun `word document codec preserves formatting and merges blocks deterministically`() {
        val local = listOf(
            DocBlock(id = "b1", type = DocBlockType.HEADING_1, text = "Old Title", bold = true, updatedAtMs = 10L, order = 0),
            DocBlock(id = "b2", type = DocBlockType.BULLET, text = "Local item", italic = true, underline = true, align = DocTextAlign.CENTER, updatedAtMs = 20L, order = 1)
        )
        val remote = listOf(
            DocBlock(id = "b1", type = DocBlockType.HEADING_1, text = "New Title", bold = true, updatedAtMs = 50L, order = 0),
            DocBlock(id = "b3", type = DocBlockType.PARAGRAPH, text = "Remote note", updatedAtMs = 40L, order = 2)
        )
        val merged = DocumentCodec.mergeBlocks(local, remote)
        val roundTripped = DocumentCodec.decode(DocumentCodec.encode(merged))
        assertEquals(3, roundTripped.size)
        assertEquals("New Title", roundTripped[0].text)
        assertTrue(roundTripped[1].italic && roundTripped[1].underline)
        assertEquals(DocTextAlign.CENTER, roundTripped[1].align)
        assertEquals("Remote note", roundTripped[2].text)
    }

    @Test
    fun `monetization manager strictly blocks ads on protected surfaces and requires backend verification`() {
        assertFalse(MonetizationManager.shouldShowBanner(AdPlacementSurface.ACTIVE_CALL, true))
        assertFalse(MonetizationManager.shouldShowBanner(AdPlacementSurface.VIDEO_MEETING, true))
        assertFalse(MonetizationManager.shouldShowBanner(AdPlacementSurface.STREAM_WATCH_ROOM, true))
        assertFalse(MonetizationManager.shouldShowBanner(AdPlacementSurface.DOCUMENT_EDITOR, true))
        assertFalse(MonetizationManager.shouldShowBanner(AdPlacementSurface.SPREADSHEET_EDITOR, true))
        assertFalse(MonetizationManager.shouldShowBanner(AdPlacementSurface.AUTH_SCREEN, true))
        assertTrue(MonetizationManager.requiresBackendVerification())
    }
}
