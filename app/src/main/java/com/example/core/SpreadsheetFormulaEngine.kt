package com.example.core

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

data class CellFormat(
    val bold: Boolean = false,
    val italic: Boolean = false,
    val align: String = "START", // START, CENTER, END
    val bgColorHex: String = ""
) {
    fun toJson(): JSONObject = JSONObject()
        .put("b", bold)
        .put("i", italic)
        .put("a", align)
        .put("bg", bgColorHex)

    companion object {
        fun fromJson(obj: JSONObject?): CellFormat = if (obj == null) CellFormat() else CellFormat(
            bold = obj.optBoolean("b", false),
            italic = obj.optBoolean("i", false),
            align = obj.optString("a", "START"),
            bgColorHex = obj.optString("bg", "")
        )
    }
}

data class SpreadsheetData(
    val rows: Int = 12,
    val cols: Int = 6,
    val cells: Map<String, String> = emptyMap(),
    val formats: Map<String, CellFormat> = emptyMap(),
    val updatedAtMs: Long = System.currentTimeMillis(),
    val cellUpdatedAt: Map<String, Long> = emptyMap(),
    val formatUpdatedAt: Map<String, Long> = emptyMap()
) {
    fun toJsonString(): String {
        val cellsObj = JSONObject()
        cells.forEach { (k, v) -> if (v.isNotEmpty()) cellsObj.put(k, v) }
        val fmtObj = JSONObject()
        formats.forEach { (k, v) -> fmtObj.put(k, v.toJson()) }
        val cellTsObj = JSONObject()
        cellUpdatedAt.forEach { (k, v) -> cellTsObj.put(k, v) }
        val fmtTsObj = JSONObject()
        formatUpdatedAt.forEach { (k, v) -> fmtTsObj.put(k, v) }
        return JSONObject()
            .put("rows", rows)
            .put("cols", cols)
            .put("cells", cellsObj)
            .put("formats", fmtObj)
            .put("updatedAtMs", updatedAtMs)
            .put("cellUpdatedAt", cellTsObj)
            .put("formatUpdatedAt", fmtTsObj)
            .toString()
    }

    companion object {
        fun fromJson(raw: String): SpreadsheetData = try {
            val obj = JSONObject(raw)
            val rows = obj.optInt("rows", 12).coerceIn(1, 100)
            val cols = obj.optInt("cols", 6).coerceIn(1, 26)
            val cellsMap = linkedMapOf<String, String>()
            val cObj = obj.optJSONObject("cells")
            if (cObj != null) {
                val keys = cObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    cellsMap[k] = cObj.optString(k, "")
                }
            }
            val fmtMap = linkedMapOf<String, CellFormat>()
            val fObj = obj.optJSONObject("formats")
            if (fObj != null) {
                val keys = fObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    fmtMap[k] = CellFormat.fromJson(fObj.optJSONObject(k))
                }
            }
            val cellTsMap = linkedMapOf<String, Long>()
            val ctObj = obj.optJSONObject("cellUpdatedAt")
            if (ctObj != null) {
                val keys = ctObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    cellTsMap[k] = ctObj.optLong(k, 0L)
                }
            }
            val fmtTsMap = linkedMapOf<String, Long>()
            val ftObj = obj.optJSONObject("formatUpdatedAt")
            if (ftObj != null) {
                val keys = ftObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    fmtTsMap[k] = ftObj.optLong(k, 0L)
                }
            }
            SpreadsheetData(
                rows = rows,
                cols = cols,
                cells = cellsMap,
                formats = fmtMap,
                updatedAtMs = obj.optLong("updatedAtMs", 0L),
                cellUpdatedAt = cellTsMap,
                formatUpdatedAt = fmtTsMap
            )
        } catch (_: Exception) {
            SpreadsheetData()
        }

        fun mergeLww(local: SpreadsheetData, remote: SpreadsheetData): SpreadsheetData {
            val allCellKeys = local.cells.keys + remote.cells.keys + local.cellUpdatedAt.keys + remote.cellUpdatedAt.keys
            val mergedCells = linkedMapOf<String, String>()
            val mergedCellTs = linkedMapOf<String, Long>()
            for (k in allCellKeys) {
                val lTs = local.cellUpdatedAt[k] ?: if (k in local.cells) local.updatedAtMs else -1L
                val rTs = remote.cellUpdatedAt[k] ?: if (k in remote.cells) remote.updatedAtMs else -1L
                val takeRemote = rTs > lTs
                val value = if (takeRemote) remote.cells[k] else local.cells[k]
                val ts = maxOf(lTs, rTs)
                if (!value.isNullOrEmpty()) {
                    mergedCells[k] = value
                }
                if (ts >= 0L) {
                    mergedCellTs[k] = ts
                }
            }

            val allFmtKeys = local.formats.keys + remote.formats.keys + local.formatUpdatedAt.keys + remote.formatUpdatedAt.keys
            val mergedFormats = linkedMapOf<String, CellFormat>()
            val mergedFmtTs = linkedMapOf<String, Long>()
            for (k in allFmtKeys) {
                val lTs = local.formatUpdatedAt[k] ?: if (k in local.formats) local.updatedAtMs else -1L
                val rTs = remote.formatUpdatedAt[k] ?: if (k in remote.formats) remote.updatedAtMs else -1L
                val fmt = if (rTs > lTs) remote.formats[k] else local.formats[k]
                val ts = maxOf(lTs, rTs)
                if (fmt != null) mergedFormats[k] = fmt
                if (ts >= 0L) mergedFmtTs[k] = ts
            }

            return SpreadsheetData(
                rows = maxOf(local.rows, remote.rows),
                cols = maxOf(local.cols, remote.cols),
                cells = mergedCells,
                formats = mergedFormats,
                updatedAtMs = maxOf(local.updatedAtMs, remote.updatedAtMs),
                cellUpdatedAt = mergedCellTs,
                formatUpdatedAt = mergedFmtTs
            )
        }
    }
}

/**
 * Extensible Excel-compatible formula evaluator.
 * Supports:
 *   =SUM(range/list), =AVERAGE(range/list), =MIN(range/list), =MAX(range/list), =COUNT(range/list)
 *   Cell references & arithmetic: =A1+B1, =A1-B2, =A1*B1, =A1/B1, =C2+10
 */
object SpreadsheetFormulaEngine {
    private val cellRefRegex = Regex("^[A-Za-z]+(\\d+)$")
    private val tokenRefRegex = Regex("\\b([A-Za-z]+\\d+)\\b")

    fun colIndexToLetter(index: Int): String {
        var n = index
        val sb = StringBuilder()
        while (n >= 0) {
            sb.append(('A' + (n % 26)))
            n = (n / 26) - 1
        }
        return sb.reverse().toString()
    }

    fun colLetterToIndex(col: String): Int {
        var result = 0
        for (ch in col.uppercase()) {
            if (ch !in 'A'..'Z') return -1
            result = result * 26 + (ch - 'A' + 1)
        }
        return result - 1
    }

    fun cellKey(rowZeroBased: Int, colZeroBased: Int): String =
        "${colIndexToLetter(colZeroBased)}${rowZeroBased + 1}"

    fun parseCellCoord(ref: String): Pair<Int, Int>? {
        val m = cellRefRegex.matchEntire(ref.trim()) ?: return null
        val letters = ref.trim().takeWhile { it.isLetter() }
        val rowNum = m.groupValues[1].toIntOrNull() ?: return null
        val colIdx = colLetterToIndex(letters)
        if (rowNum < 1 || colIdx < 0) return null
        return (rowNum - 1) to colIdx
    }

    fun evaluateDisplay(
        cellKey: String,
        cells: Map<String, String>,
        visited: MutableSet<String> = mutableSetOf()
    ): String {
        val raw = cells[cellKey.uppercase()] ?: cells[cellKey] ?: ""
        val trimmed = raw.trim()
        if (!trimmed.startsWith("=")) return raw

        val upperKey = cellKey.uppercase()
        if (!visited.add(upperKey)) return "#CYCLE!"

        return try {
            val expr = trimmed.substring(1).trim()
            val value = evaluateExpression(expr, cells, visited)
            formatNumber(value)
        } catch (e: ArithmeticException) {
            if (e.message == "DIV0") "#DIV/0!" else "#ERR"
        } catch (e: IllegalArgumentException) {
            when (e.message) {
                "REF" -> "#REF!"
                "CYCLE" -> "#CYCLE!"
                else -> "#ERR"
            }
        } catch (_: Exception) {
            "#ERR"
        } finally {
            visited.remove(upperKey)
        }
    }

    private fun evaluateExpression(
        expr: String,
        cells: Map<String, String>,
        visited: MutableSet<String>
    ): Double {
        val funcMatch = Regex("^([A-Za-z]+)\\((.*)\\)$").matchEntire(expr.trim())
        if (funcMatch != null) {
            val fn = funcMatch.groupValues[1].uppercase()
            val argsRaw = funcMatch.groupValues[2]
            val values = collectNumericArgs(argsRaw, cells, visited)
            return when (fn) {
                "SUM" -> values.sum()
                "AVERAGE", "AVG" -> if (values.isEmpty()) throw ArithmeticException("DIV0") else values.average()
                "MIN" -> values.minOrNull() ?: 0.0
                "MAX" -> values.maxOrNull() ?: 0.0
                "COUNT" -> values.size.toDouble()
                else -> throw IllegalArgumentException("ERR")
            }
        }

        // Substitute single cell references into numeric literals
        val substituted = tokenRefRegex.replace(expr) { match ->
            val ref = match.groupValues[1].uppercase()
            val coord = parseCellCoord(ref) ?: throw IllegalArgumentException("REF")
            if (coord.first < 0 || coord.second < 0) throw IllegalArgumentException("REF")
            val evaluated = evaluateDisplay(ref, cells, visited)
            if (evaluated == "#CYCLE!") throw IllegalArgumentException("CYCLE")
            if (evaluated.startsWith("#")) throw IllegalArgumentException("REF")
            val num = evaluated.toDoubleOrNull() ?: 0.0
            "($num)"
        }
        return SimpleMathParser(substituted).parse()
    }

    private fun collectNumericArgs(
        argsRaw: String,
        cells: Map<String, String>,
        visited: MutableSet<String>
    ): List<Double> {
        if (argsRaw.isBlank()) return emptyList()
        val result = mutableListOf<Double>()
        argsRaw.split(",").map { it.trim() }.filter { it.isNotEmpty() }.forEach { part ->
            if (":" in part) {
                val bounds = part.split(":")
                if (bounds.size != 2) throw IllegalArgumentException("REF")
                val start = parseCellCoord(bounds[0]) ?: throw IllegalArgumentException("REF")
                val end = parseCellCoord(bounds[1]) ?: throw IllegalArgumentException("REF")
                val rMin = minOf(start.first, end.first)
                val rMax = maxOf(start.first, end.first)
                val cMin = minOf(start.second, end.second)
                val cMax = maxOf(start.second, end.second)
                for (r in rMin..rMax) {
                    for (c in cMin..cMax) {
                        val ref = cellKey(r, c)
                        val text = evaluateDisplay(ref, cells, visited).trim()
                        if (text == "#CYCLE!") throw IllegalArgumentException("CYCLE")
                        val n = text.toDoubleOrNull()
                        if (n != null) result.add(n)
                    }
                }
            } else if (cellRefRegex.matches(part)) {
                val text = evaluateDisplay(part.uppercase(), cells, visited).trim()
                if (text == "#CYCLE!") throw IllegalArgumentException("CYCLE")
                val n = text.toDoubleOrNull()
                if (n != null) result.add(n)
            } else {
                val n = part.toDoubleOrNull()
                if (n != null) result.add(n)
            }
        }
        return result
    }

    private fun formatNumber(value: Double): String {
        if (value.isNaN() || value.isInfinite()) return "#ERR"
        return if (abs(value - value.toLong()) < 1e-9) {
            value.toLong().toString()
        } else {
            String.format(java.util.Locale.US, "%.2f", value).trimEnd('0').trimEnd('.')
        }
    }

    private class SimpleMathParser(private val input: String) {
        private var pos = -1
        private var ch = 0

        private fun nextChar() {
            ch = if (++pos < input.length) input[pos].code else -1
        }

        private fun eat(charToEat: Int): Boolean {
            while (ch == ' '.code) nextChar()
            if (ch == charToEat) {
                nextChar()
                return true
            }
            return false
        }

        fun parse(): Double {
            nextChar()
            val x = parseExpression()
            if (pos < input.length) throw IllegalArgumentException("ERR")
            return x
        }

        private fun parseExpression(): Double {
            var x = parseTerm()
            while (true) {
                x = when {
                    eat('+'.code) -> x + parseTerm()
                    eat('-'.code) -> x - parseTerm()
                    else -> return x
                }
            }
        }

        private fun parseTerm(): Double {
            var x = parseFactor()
            while (true) {
                x = when {
                    eat('*'.code) -> x * parseFactor()
                    eat('/'.code) -> {
                        val d = parseFactor()
                        if (abs(d) < 1e-12) throw ArithmeticException("DIV0")
                        x / d
                    }
                    else -> return x
                }
            }
        }

        private fun parseFactor(): Double {
            if (eat('+'.code)) return parseFactor()
            if (eat('-'.code)) return -parseFactor()
            var x: Double
            val startPos = pos
            if (eat('('.code)) {
                x = parseExpression()
                if (!eat(')'.code)) throw IllegalArgumentException("ERR")
            } else if ((ch in '0'.code..'9'.code) || ch == '.'.code) {
                while ((ch in '0'.code..'9'.code) || ch == '.'.code) nextChar()
                x = input.substring(startPos, pos).toDouble()
            } else {
                throw IllegalArgumentException("ERR")
            }
            return x
        }
    }
}
