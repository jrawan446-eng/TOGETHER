package com.example.p2p

import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject

data class PeerIdentityCard(
    val uid: String,
    val username: String,
    val displayName: String,
    val phoneHash: String = "",
    val phoneMasked: String = "",
    val bio: String = "",
    val avatarColorHex: String = "#6366F1",
    val ecdhPublicKey: String = "",
    val lanIp: String = "",
    val lanPort: Int = 0,
    val online: Boolean = true,
    val togetherNumber: String = "",
    val togetherNumberCategory: String = "FREE",
    val togetherCountryIso: String = "PK",
    val togetherCountryDialCode: String = "+92",
    val timestampMs: Long = System.currentTimeMillis()
) {
    fun toJsonString(): String = JSONObject().apply {
        put("uid", uid)
        put("username", username)
        put("displayName", displayName)
        put("phoneHash", phoneHash)
        put("phoneMasked", phoneMasked)
        put("bio", bio)
        put("avatarColorHex", avatarColorHex)
        put("ecdhPublicKey", ecdhPublicKey)
        put("lanIp", lanIp)
        put("lanPort", lanPort)
        put("online", online)
        put("togetherNumber", togetherNumber)
        put("togetherNumberCategory", togetherNumberCategory)
        put("togetherCountryIso", togetherCountryIso)
        put("togetherCountryDialCode", togetherCountryDialCode)
        put("timestampMs", timestampMs)
    }.toString()

    fun toQrUri(): String = Uri.Builder()
        .scheme("together")
        .authority("peer")
        .appendQueryParameter("uid", uid)
        .appendQueryParameter("u", username)
        .appendQueryParameter("n", displayName)
        .appendQueryParameter("pm", phoneMasked)
        .appendQueryParameter("ph", phoneHash)
        .appendQueryParameter("pk", ecdhPublicKey)
        .appendQueryParameter("c", avatarColorHex)
        .appendQueryParameter("ip", lanIp)
        .appendQueryParameter("port", lanPort.toString())
        .appendQueryParameter("tn", togetherNumber)
        .appendQueryParameter("tnc", togetherNumberCategory)
        .appendQueryParameter("tci", togetherCountryIso)
        .appendQueryParameter("tcd", togetherCountryDialCode)
        .build()
        .toString()

    companion object {
        fun fromJson(raw: String): PeerIdentityCard? = try {
            val obj = JSONObject(raw)
            val uid = obj.optString("uid")
            val username = obj.optString("username")
            if (uid.isBlank() || username.isBlank()) null
            else PeerIdentityCard(
                uid = uid,
                username = username,
                displayName = obj.optString("displayName", username),
                phoneHash = obj.optString("phoneHash", ""),
                phoneMasked = obj.optString("phoneMasked", ""),
                bio = obj.optString("bio", ""),
                avatarColorHex = obj.optString("avatarColorHex", "#6366F1"),
                ecdhPublicKey = obj.optString("ecdhPublicKey", ""),
                lanIp = obj.optString("lanIp", ""),
                lanPort = obj.optInt("lanPort", 0),
                online = obj.optBoolean("online", true),
                togetherNumber = obj.optString("togetherNumber", ""),
                togetherNumberCategory = obj.optString("togetherNumberCategory", "FREE"),
                togetherCountryIso = obj.optString("togetherCountryIso", "PK").ifBlank { "PK" },
                togetherCountryDialCode = obj.optString("togetherCountryDialCode", "+92").ifBlank { "+92" },
                timestampMs = obj.optLong("timestampMs", System.currentTimeMillis())
            )
        } catch (_: Exception) {
            null
        }

        fun fromQrString(raw: String): PeerIdentityCard? {
            val trimmed = raw.trim()
            if (trimmed.startsWith("{")) return fromJson(trimmed)
            return try {
                val uri = Uri.parse(trimmed)
                if (uri.scheme != "together" || uri.host != "peer") return null
                val uid = uri.getQueryParameter("uid").orEmpty()
                val username = uri.getQueryParameter("u").orEmpty()
                if (uid.isBlank() || username.isBlank()) return null
                PeerIdentityCard(
                    uid = uid,
                    username = username,
                    displayName = uri.getQueryParameter("n")?.ifBlank { username } ?: username,
                    phoneMasked = uri.getQueryParameter("pm").orEmpty(),
                    phoneHash = uri.getQueryParameter("ph").orEmpty(),
                    ecdhPublicKey = uri.getQueryParameter("pk").orEmpty(),
                    avatarColorHex = uri.getQueryParameter("c")?.ifBlank { "#6366F1" } ?: "#6366F1",
                    lanIp = uri.getQueryParameter("ip").orEmpty(),
                    lanPort = uri.getQueryParameter("port")?.toIntOrNull() ?: 0,
                    online = true,
                    togetherNumber = uri.getQueryParameter("tn").orEmpty(),
                    togetherNumberCategory = uri.getQueryParameter("tnc")?.ifBlank { "FREE" } ?: "FREE",
                    togetherCountryIso = uri.getQueryParameter("tci")?.ifBlank { "PK" } ?: "PK",
                    togetherCountryDialCode = uri.getQueryParameter("tcd")?.ifBlank { "+92" } ?: "+92"
                )
            } catch (_: Exception) {
                null
            }
        }
    }
}

/**
 * Public-only Business QR identity payload (Section 40).
 * Strictly excludes authentication tokens, passwords, or private credentials.
 */
data class BusinessQrCard(
    val ownerUid: String,
    val companyName: String,
    val category: String = "",
    val togetherNumber: String = "",
    val countryIso: String = "PK",
    val verifiedBadge: Boolean = false
) {
    fun toQrUri(): String = Uri.Builder()
        .scheme("together")
        .authority("business")
        .appendQueryParameter("uid", ownerUid)
        .appendQueryParameter("n", companyName)
        .appendQueryParameter("cat", category)
        .appendQueryParameter("tn", togetherNumber)
        .appendQueryParameter("tci", countryIso)
        .appendQueryParameter("v", if (verifiedBadge) "1" else "0")
        .build()
        .toString()

    companion object {
        fun fromQrString(raw: String): BusinessQrCard? {
            val trimmed = raw.trim()
            if (trimmed.isBlank()) return null
            if (trimmed.startsWith("{")) {
                return try {
                    val obj = JSONObject(trimmed)
                    if (obj.optString("type") != "business") return null
                    val ownerUid = obj.optString("uid").ifBlank { obj.optString("ownerUid") }
                    val name = obj.optString("companyName").ifBlank { obj.optString("n") }
                    if (ownerUid.isBlank() || name.isBlank()) null
                    else BusinessQrCard(
                        ownerUid = ownerUid,
                        companyName = name,
                        category = obj.optString("category", obj.optString("cat", "")),
                        togetherNumber = obj.optString("togetherNumber", obj.optString("tn", "")),
                        countryIso = obj.optString("countryIso", obj.optString("tci", "PK")).ifBlank { "PK" },
                        verifiedBadge = obj.optBoolean("verifiedBadge", false)
                    )
                } catch (_: Exception) {
                    null
                }
            }
            return try {
                val uri = Uri.parse(trimmed)
                if (uri.scheme != "together" || uri.host != "business") return null
                val ownerUid = uri.getQueryParameter("uid").orEmpty()
                val companyName = uri.getQueryParameter("n").orEmpty()
                if (ownerUid.isBlank() || companyName.isBlank()) null
                else BusinessQrCard(
                    ownerUid = ownerUid,
                    companyName = companyName,
                    category = uri.getQueryParameter("cat").orEmpty(),
                    togetherNumber = uri.getQueryParameter("tn").orEmpty(),
                    countryIso = uri.getQueryParameter("tci")?.ifBlank { "PK" } ?: "PK",
                    verifiedBadge = uri.getQueryParameter("v") == "1"
                )
            } catch (_: Exception) {
                null
            }
        }
    }
}

object P2pPacketTypes {
    const val DISCOVERY_QUERY = "DISCOVERY_QUERY"
    const val DISCOVERY_BEACON = "DISCOVERY_BEACON"
    const val CHAT_MESSAGE = "CHAT_MESSAGE"
    const val DELIVERY_ACK = "DELIVERY_ACK"
    const val MSG_EDIT = "MSG_EDIT"
    const val MSG_DELETE = "MSG_DELETE"
    const val MSG_REACT = "MSG_REACT"
    const val TYPING = "TYPING"
    const val MEDIA_REQUEST = "MEDIA_REQUEST"
    const val MEDIA_CHUNK = "MEDIA_CHUNK"
    const val CALL_INVITE = "CALL_INVITE"
    const val CALL_ACCEPT = "CALL_ACCEPT"
    const val CALL_REJECT = "CALL_REJECT"
    const val CALL_END = "CALL_END"
    const val RTC_OFFER = "RTC_OFFER"
    const val RTC_ANSWER = "RTC_ANSWER"
    const val RTC_ICE = "RTC_ICE"
    const val CALL_ANNOTATION = "CALL_ANNOTATION"
    const val WATCH_SYNC = "WATCH_SYNC"
    const val WATCH_CHAT = "WATCH_CHAT"
    const val WORKSPACE_SYNC = "WORKSPACE_SYNC"
    const val WORKSPACE_OP = "WORKSPACE_OP"
    const val WORKSPACE_INVITE = "WORKSPACE_INVITE"
    const val DOC_SYNC = "DOC_SYNC"
    const val SHEET_SYNC = "SHEET_SYNC"
    const val FILE_META = "FILE_META"
    const val CALL_STATE_SYNC = "CALL_STATE_SYNC"
    const val STATUS_POST = "STATUS_POST"
    const val STATUS_VIEW = "STATUS_VIEW"
    const val STATUS_REACT = "STATUS_REACT"
    const val FRIEND_REQUEST = "FRIEND_REQUEST"
    const val FRIEND_ACCEPT = "FRIEND_ACCEPT"
    const val FRIEND_REJECT = "FRIEND_REJECT"
    const val FRIEND_REMOVE = "FRIEND_REMOVE"
    const val WATCH_INVITE = "WATCH_INVITE"
    const val WATCH_END = "WATCH_END"
}

data class P2pEnvelope(
    val packetId: String,
    val type: String,
    val senderUid: String,
    val senderName: String,
    val senderUsername: String = "",
    val senderPublicKey: String = "",
    val senderLanIp: String = "",
    val senderLanPort: Int = 0,
    val targetUid: String,
    val chatId: String = "",
    val payloadJson: String = "{}",
    val timestampMs: Long = System.currentTimeMillis()
) {
    fun toJsonString(): String = JSONObject().apply {
        put("packetId", packetId)
        put("type", type)
        put("senderUid", senderUid)
        put("senderName", senderName)
        put("senderUsername", senderUsername)
        put("senderPublicKey", senderPublicKey)
        put("senderLanIp", senderLanIp)
        put("senderLanPort", senderLanPort)
        put("targetUid", targetUid)
        put("chatId", chatId)
        put("payloadJson", payloadJson)
        put("timestampMs", timestampMs)
    }.toString()

    companion object {
        fun fromJson(raw: String): P2pEnvelope? = try {
            val obj = JSONObject(raw)
            val packetId = obj.optString("packetId")
            val type = obj.optString("type")
            val senderUid = obj.optString("senderUid")
            if (packetId.isBlank() || type.isBlank() || senderUid.isBlank()) null
            else P2pEnvelope(
                packetId = packetId,
                type = type,
                senderUid = senderUid,
                senderName = obj.optString("senderName", "Peer"),
                senderUsername = obj.optString("senderUsername", ""),
                senderPublicKey = obj.optString("senderPublicKey", ""),
                senderLanIp = obj.optString("senderLanIp", ""),
                senderLanPort = obj.optInt("senderLanPort", 0),
                targetUid = obj.optString("targetUid", ""),
                chatId = obj.optString("chatId", ""),
                payloadJson = obj.optString("payloadJson", "{}"),
                timestampMs = obj.optLong("timestampMs", System.currentTimeMillis())
            )
        } catch (_: Exception) {
            null
        }
    }
}

fun List<String>.toCsv(): String = distinct().filter { it.isNotBlank() }.joinToString(",")
fun String.fromCsv(): List<String> = split(",").map { it.trim() }.filter { it.isNotBlank() }.distinct()

fun JSONArray.toStringList(): List<String> = (0 until length()).mapNotNull { optString(it).takeIf(String::isNotBlank) }
