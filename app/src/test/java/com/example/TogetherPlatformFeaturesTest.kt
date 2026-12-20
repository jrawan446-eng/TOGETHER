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
    fun `together number classification follows strict DIAMOND_PRO_MAX to FREE pattern priority`() {
        // DIAMOND PRO MAX (exclusively 0000000000 — PKR 500,000)
        val proMax = TogetherNumberEngine.classify("0000000000")
        assertEquals(TogetherNumberCategory.DIAMOND_PRO_MAX, proMax.category)
        assertEquals(500_000L, proMax.defaultPricePkr)

        // SUPER DIAMOND (all 10 digits identical 1–9 — PKR 150,000)
        val superDiamond9 = TogetherNumberEngine.classify("9999999999")
        assertEquals(TogetherNumberCategory.SUPER_DIAMOND, superDiamond9.category)
        assertEquals(150_000L, superDiamond9.defaultPricePkr)
        assertEquals(TogetherNumberCategory.SUPER_DIAMOND, TogetherNumberEngine.classify("1111111111").category)

        // DIAMOND (9-of-a-kind, full 10-digit palindrome, alternating 2-digit, mirror half, 8-of-a-kind)
        val diamondNine = TogetherNumberEngine.classify("7777777778")
        assertEquals(TogetherNumberCategory.DIAMOND, diamondNine.category)

        val diamondAlt = TogetherNumberEngine.classify("1212121212")
        assertEquals(TogetherNumberCategory.DIAMOND, diamondAlt.category)

        val diamondPal = TogetherNumberEngine.classify("1234554321")
        assertEquals(TogetherNumberCategory.DIAMOND, diamondPal.category)

        val diamondEight = TogetherNumberEngine.classify("7777777789")
        assertEquals(TogetherNumberCategory.DIAMOND, diamondEight.category)

        // PLATINUM (strong multi-group patterns / 7 matching digits)
        assertEquals(TogetherNumberCategory.PLATINUM, TogetherNumberEngine.classify("1112223345").category)
        assertEquals(TogetherNumberCategory.PLATINUM, TogetherNumberEngine.classify("1112223333").category)
        assertEquals(TogetherNumberCategory.PLATINUM, TogetherNumberEngine.classify("1113333987").category)
        assertEquals(TogetherNumberCategory.PLATINUM, TogetherNumberEngine.classify("1122334455").category)
        assertEquals(TogetherNumberCategory.PLATINUM, TogetherNumberEngine.classify("1112224567").category)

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
        assertEquals(TogetherNumberCategory.DIAMOND, TogetherNumberCategory.fromNameOrNormal("GOLDEN"))
        assertEquals(TogetherNumberCategory.SUPER_DIAMOND, TogetherNumberCategory.fromNameOrNormal("SUPER DIAMOND"))
        assertEquals(TogetherNumberCategory.DIAMOND_PRO_MAX, TogetherNumberCategory.fromNameOrNormal("DIAMOND PRO MAX"))

        // Priority ordering: DIAMOND_PRO_MAX < SUPER_DIAMOND < DIAMOND < PLATINUM < GOLD < SILVER < FREE
        assertTrue(TogetherNumberEngine.classify("0000000000").differenceCount < TogetherNumberEngine.classify("9999999999").differenceCount)
        assertTrue(TogetherNumberEngine.classify("9999999999").differenceCount < TogetherNumberEngine.classify("7777777778").differenceCount)
        assertTrue(TogetherNumberEngine.classify("7777777778").differenceCount < TogetherNumberEngine.classify("1112223345").differenceCount)
        assertTrue(TogetherNumberEngine.classify("1112223345").differenceCount < TogetherNumberEngine.classify("8888812345").differenceCount)
        assertTrue(TogetherNumberEngine.classify("8888812345").differenceCount < TogetherNumberEngine.classify("1123456789").differenceCount)
        assertTrue(TogetherNumberEngine.classify("1123456789").differenceCount < TogetherNumberEngine.classify("9123456780").differenceCount)

        // 0000000000 is allowed exclusively for DIAMOND PRO MAX; other leading-zero or short strings are rejected
        assertTrue(TogetherNumberEngine.isValidTenDigitNumber("0000000000"))
        assertFalse(TogetherNumberEngine.isValidTenDigitNumber("0123456789"))
        assertFalse(TogetherNumberEngine.isValidTenDigitNumber("12345"))
        assertTrue(TogetherNumberEngine.isValidTenDigitNumber("9876543210"))
    }

    @Test
    fun `default USD and PKR prices match 7-tier specification`() {
        assertEquals(0.00, TogetherNumberCategory.FREE.defaultPriceUsd, 0.001)
        assertEquals(0L, TogetherNumberCategory.FREE.defaultPricePkr)

        assertEquals(3.62, TogetherNumberCategory.SILVER.defaultPriceUsd, 0.001)
        assertEquals(1_000L, TogetherNumberCategory.SILVER.defaultPricePkr)

        assertEquals(14.46, TogetherNumberCategory.GOLD.defaultPriceUsd, 0.001)
        assertEquals(4_000L, TogetherNumberCategory.GOLD.defaultPricePkr)

        assertEquals(54.23, TogetherNumberCategory.PLATINUM.defaultPriceUsd, 0.001)
        assertEquals(15_000L, TogetherNumberCategory.PLATINUM.defaultPricePkr)

        assertEquals(180.77, TogetherNumberCategory.DIAMOND.defaultPriceUsd, 0.001)
        assertEquals(50_000L, TogetherNumberCategory.DIAMOND.defaultPricePkr)

        assertEquals(540.00, TogetherNumberCategory.SUPER_DIAMOND.defaultPriceUsd, 0.001)
        assertEquals(150_000L, TogetherNumberCategory.SUPER_DIAMOND.defaultPricePkr)

        assertEquals(1_800.00, TogetherNumberCategory.DIAMOND_PRO_MAX.defaultPriceUsd, 0.001)
        assertEquals(500_000L, TogetherNumberCategory.DIAMOND_PRO_MAX.defaultPricePkr)
    }

    @Test
    fun `country codes format and parse international qualified numbers without collisions`() {
        val pkFormatted = com.example.core.CountryCodes.formatQualified("PK", "+92", "1112223333")
        val ukFormatted = com.example.core.CountryCodes.formatQualified("GB", "+44", "1112223333")
        assertEquals("PK +92 | 1112223333", pkFormatted)
        assertEquals("UK +44 | 1112223333", ukFormatted)

        val pkParsed = com.example.core.CountryCodes.parseQualifiedInput(pkFormatted)
        val ukParsed = com.example.core.CountryCodes.parseQualifiedInput(ukFormatted)
        assertEquals("PK_1112223333", pkParsed?.registryKey)
        assertEquals("GB_1112223333", ukParsed?.registryKey)
        assertEquals("GB", ukParsed?.countryIso)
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
