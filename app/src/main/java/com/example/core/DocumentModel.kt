package com.example.core

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

enum class DocBlockType(val label: String) {
    HEADING_1("H1"),
    HEADING_2("H2"),
    HEADING_3("H3"),
    PARAGRAPH("Body"),
    BULLET("Bullet"),
    NUMBERED("List");

    companion object {
        fun fromRaw(raw: String?): DocBlockType =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: PARAGRAPH
    }
}

enum class DocTextAlign(val label: String) {
    START("Left"),
    CENTER("Center"),
    END("Right");

    companion object {
        fun fromRaw(raw: String?): DocTextAlign =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: START
    }
}

data class DocBlock(
    val id: String = "blk_${UUID.randomUUID().toString().take(8)}",
    val type: DocBlockType = DocBlockType.PARAGRAPH,
    val text: String = "",
    val bold: Boolean = false,
    val italic: Boolean = false,
    val underline: Boolean = false,
    val align: DocTextAlign = DocTextAlign.START,
    val updatedAtMs: Long = System.currentTimeMillis(),
    val order: Int = 0
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("type", type.name)
        .put("text", text)
        .put("bold", bold)
        .put("italic", italic)
        .put("underline", underline)
        .put("align", align.name)
        .put("updatedAtMs", updatedAtMs)
        .put("order", order)

    companion object {
        fun fromJson(obj: JSONObject, fallbackOrder: Int): DocBlock = DocBlock(
            id = obj.optString("id").ifBlank { "blk_$fallbackOrder" },
            type = DocBlockType.fromRaw(obj.optString("type")),
            text = obj.optString("text", ""),
            bold = obj.optBoolean("bold", false),
            italic = obj.optBoolean("italic", false),
            underline = obj.optBoolean("underline", false),
            align = DocTextAlign.fromRaw(obj.optString("align")),
            updatedAtMs = obj.optLong("updatedAtMs", 0L),
            order = obj.optInt("order", fallbackOrder)
        )
    }
}

object DocumentCodec {
    fun encode(blocks: List<DocBlock>): String {
        val arr = JSONArray()
        blocks.forEachIndexed { idx, block ->
            arr.put(block.copy(order = idx).toJson())
        }
        return arr.toString()
    }

    fun decode(rawJson: String): List<DocBlock> {
        if (rawJson.isBlank()) return defaultInitialBlocks()
        return try {
            val arr = JSONArray(rawJson)
            val list = (0 until arr.length()).mapNotNull { i ->
                arr.optJSONObject(i)?.let { DocBlock.fromJson(it, i) }
            }
            list.ifEmpty { defaultInitialBlocks() }
        } catch (_: Exception) {
            listOf(DocBlock(type = DocBlockType.PARAGRAPH, text = rawJson, order = 0))
        }
    }

    fun defaultInitialBlocks(): List<DocBlock> = listOf(
        DocBlock(type = DocBlockType.HEADING_1, text = "Untitled Document", bold = true, order = 0),
        DocBlock(type = DocBlockType.PARAGRAPH, text = "", order = 1)
    )

    /**
     * Deterministic LWW merge per block ID so concurrent edits on two devices
     * converge cleanly without dropping non-overlapping paragraphs.
     */
    fun mergeBlocks(local: List<DocBlock>, remote: List<DocBlock>): List<DocBlock> {
        val map = linkedMapOf<String, DocBlock>()
        local.forEach { map[it.id] = it }
        remote.forEach { incoming ->
            val cur = map[incoming.id]
            if (cur == null || incoming.updatedAtMs >= cur.updatedAtMs) {
                map[incoming.id] = incoming
            }
        }
        return map.values.sortedWith(compareBy<DocBlock> { it.order }.thenBy { it.id })
            .mapIndexed { idx, block -> block.copy(order = idx) }
    }

    fun toPlainSummary(blocks: List<DocBlock>, maxChars: Int = 120): String =
        blocks.joinToString(" ") { it.text.trim() }
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(maxChars)
}
