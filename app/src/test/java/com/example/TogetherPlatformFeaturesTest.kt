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
    fun `together number classification follows strict GOLDEN to FREE pattern priority`() {
        // GOLDEN (highest tier: 9–10 matching / full-number patterns)
        val goldenSolid = TogetherNumberEngine.classify("9999999999")
        assertEquals(TogetherNumberCategory.GOLDEN, goldenSolid.category)

        val goldenNine = TogetherNumberEngine.classify("7777777778")
        assertEquals(TogetherNumberCategory.GOLDEN, goldenNine.category)

        val goldenAlt = TogetherNumberEngine.classify("1212121212")
        assertEquals(TogetherNumberCategory.GOLDEN, goldenAlt.category)

        val goldenPal = TogetherNumberEngine.classify("1234554321")
        assertEquals(TogetherNumberCategory.GOLDEN, goldenPal.category)

        // PLATINUM (7–8 matching digits or multiple strong repeated groups)
        assertEquals(TogetherNumberCategory.PLATINUM, TogetherNumberEngine.classify("1112223345").category)
        assertEquals(TogetherNumberCategory.PLATINUM, TogetherNumberEngine.classify("1113333987").category)
        assertEquals(TogetherNumberCategory.PLATINUM, TogetherNumberEngine.classify("1122334455").category)
        assertEquals(TogetherNumberCategory.PLATINUM, TogetherNumberEngine.classify("1112224567").category)
        assertEquals(TogetherNumberCategory.PLATINUM, TogetherNumberEngine.classify("7777777789").category)

        // GOLD (5–6 matching digits / strong repeated combinations)
        assertEquals(TogetherNumberCategory.GOLD, TogetherNumberEngine.classify("5555551234").category)
        assertEquals(TogetherNumberCategory.GOLD, TogetherNumberEngine.classify("8888812345").category)

        // SILVER (2–4 matching digits / simple repeats)
        assertEquals(TogetherNumberCategory.SILVER, TogetherNumberEngine.classify("9000123456").category)
        assertEquals(TogetherNumberCategory.SILVER, TogetherNumberEngine.classify("1123456789").category)
        assertEquals(TogetherNumberCategory.SILVER, TogetherNumberEngine.classify("8080765432").category)

        // FREE (random / no meaningful repeating pattern)
        assertEquals(TogetherNumberCategory.FREE, TogetherNumberEngine.classify("9123456780").category)
        assertEquals(TogetherNumberCategory.FREE, TogetherNumberEngine.classify("1234567890").category)

        // Backward-compatible legacy alias mapping
        assertEquals(TogetherNumberCategory.FREE, TogetherNumberCategory.fromNameOrNormal("NORMAL"))
        assertEquals(TogetherNumberCategory.GOLDEN, TogetherNumberCategory.fromNameOrNormal("DIAMOND"))

        // Priority ordering: GOLDEN rank < PLATINUM < GOLD < SILVER < FREE
        assertTrue(TogetherNumberEngine.classify("9999999999").differenceCount < TogetherNumberEngine.classify("1112223345").differenceCount)
        assertTrue(TogetherNumberEngine.classify("1112223345").differenceCount < TogetherNumberEngine.classify("8888812345").differenceCount)
        assertTrue(TogetherNumberEngine.classify("8888812345").differenceCount < TogetherNumberEngine.classify("1123456789").differenceCount)
        assertTrue(TogetherNumberEngine.classify("1123456789").differenceCount < TogetherNumberEngine.classify("9123456780").differenceCount)

        // Invalid numbers rejected
        assertFalse(TogetherNumberEngine.isValidTenDigitNumber("0123456789"))
        assertFalse(TogetherNumberEngine.isValidTenDigitNumber("12345"))
        assertTrue(TogetherNumberEngine.isValidTenDigitNumber("9876543210"))
    }

    @Test
    fun `default USD prices match specification`() {
        assertEquals(0.00, TogetherNumberCategory.FREE.defaultPriceUsd, 0.001)
        assertEquals(3.62, TogetherNumberCategory.SILVER.defaultPriceUsd, 0.001)
        assertEquals(14.46, TogetherNumberCategory.GOLD.defaultPriceUsd, 0.001)
        assertEquals(54.23, TogetherNumberCategory.PLATINUM.defaultPriceUsd, 0.001)
        assertEquals(180.77, TogetherNumberCategory.GOLDEN.defaultPriceUsd, 0.001)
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
    fun `spreadsheet JSON round-trip and per-cell LWW merge preserve concurrent edits`() {
        val local = SpreadsheetData(
            rows = 8,
            cols = 4,
            cells = mapOf("A1" to "local_new", "C3" to "keep_me"),
            formats = mapOf("C3" to com.example.core.CellFormat(bold = true)),
            updatedAtMs = 150L,
            cellUpdatedAt = mapOf("A1" to 300L, "C3" to 150L),
            formatUpdatedAt = mapOf("C3" to 250L)
        )
        val remote = SpreadsheetData(
            rows = 10,
            cols = 5,
            cells = mapOf("A1" to "remote_old", "B2" to "remote_new"),
            updatedAtMs = 200L,
            cellUpdatedAt = mapOf("A1" to 120L, "B2" to 220L)
        )
        val merged = SpreadsheetData.mergeLww(local, remote)
        val decoded = SpreadsheetData.fromJson(merged.toJsonString())
        assertEquals(10, decoded.rows)
        assertEquals(5, decoded.cols)
        assertEquals("local_new", decoded.cells["A1"])
        assertEquals("remote_new", decoded.cells["B2"])
        assertEquals("keep_me", decoded.cells["C3"])
        assertTrue(decoded.formats["C3"]?.bold == true)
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
