package com.example.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Genuine Google Sheets REST API v4 client using OkHttp.
 * Requires a valid OAuth 2.0 Bearer access token with scope:
 *   https://www.googleapis.com/auth/spreadsheets
 *
 * Never fakes or simulates cloud saves — returns explicit status errors when
 * OAuth credentials or network permissions are missing.
 */
data class GoogleSheetsResult<T>(
    val ok: Boolean,
    val data: T? = null,
    val statusCode: Int = 0,
    val errorMessage: String = "",
    val authRequired: Boolean = false
)

data class GoogleSheetMetadata(
    val spreadsheetId: String,
    val title: String,
    val sheetNames: List<String>,
    val primarySheetId: Int = 0
)

class GoogleSheetsService(
    private val baseUrl: String = "https://sheets.googleapis.com/v4/spreadsheets",
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()
) {
    companion object {
        const val SCOPE_SHEETS = "https://www.googleapis.com/auth/spreadsheets"
        private val JSON_TYPE = "application/json; charset=utf-8".toMediaType()
    }

    fun buildValuesUrl(spreadsheetId: String, range: String): String {
        val encodedRange = URLEncoder.encode(range.ifBlank { "Sheet1!A1:Z100" }, "UTF-8").replace("+", "%20")
        return "$baseUrl/${spreadsheetId.trim()}/values/$encodedRange"
    }

    fun extractSpreadsheetId(input: String): String {
        val trimmed = input.trim()
        val match = Regex("/spreadsheets/d/([a-zA-Z0-9-_]+)").find(trimmed)
        return match?.groupValues?.get(1) ?: trimmed
    }

    suspend fun getSpreadsheetMetadata(
        spreadsheetIdOrUrl: String,
        accessToken: String
    ): GoogleSheetsResult<GoogleSheetMetadata> = withContext(Dispatchers.IO) {
        val token = accessToken.trim()
        if (token.isEmpty()) {
            return@withContext GoogleSheetsResult(
                ok = false,
                errorMessage = "Google OAuth access token required (scope: spreadsheets).",
                authRequired = true
            )
        }
        val id = extractSpreadsheetId(spreadsheetIdOrUrl)
        if (id.isEmpty()) {
            return@withContext GoogleSheetsResult(ok = false, errorMessage = "Invalid Spreadsheet ID or URL.")
        }
        val req = Request.Builder()
            .url("$baseUrl/$id?fields=spreadsheetId,properties.title,sheets(properties(sheetId,title))")
            .header("Authorization", "Bearer $token")
            .get()
            .build()
        execute(req) { body ->
            val json = JSONObject(body)
            val title = json.optJSONObject("properties")?.optString("title", "Google Sheet") ?: "Google Sheet"
            val sheetsArr = json.optJSONArray("sheets") ?: JSONArray()
            val names = mutableListOf<String>()
            var firstId = 0
            for (i in 0 until sheetsArr.length()) {
                val props = sheetsArr.optJSONObject(i)?.optJSONObject("properties") ?: continue
                if (i == 0) firstId = props.optInt("sheetId", 0)
                val n = props.optString("title")
                if (n.isNotBlank()) names.add(n)
            }
            GoogleSheetMetadata(id, title, names, firstId)
        }
    }

    suspend fun readValues(
        spreadsheetIdOrUrl: String,
        range: String,
        accessToken: String
    ): GoogleSheetsResult<List<List<String>>> = withContext(Dispatchers.IO) {
        val token = accessToken.trim()
        if (token.isEmpty()) {
            return@withContext GoogleSheetsResult(
                ok = false,
                errorMessage = "Connect Google OAuth with Sheets scope before reading.",
                authRequired = true
            )
        }
        val id = extractSpreadsheetId(spreadsheetIdOrUrl)
        val req = Request.Builder()
            .url(buildValuesUrl(id, range))
            .header("Authorization", "Bearer $token")
            .get()
            .build()
        execute(req) { body ->
            val json = JSONObject(body)
            val valuesArr = json.optJSONArray("values") ?: JSONArray()
            buildList {
                for (r in 0 until valuesArr.length()) {
                    val rowArr = valuesArr.optJSONArray(r) ?: continue
                    add(buildList {
                        for (c in 0 until rowArr.length()) {
                            add(rowArr.optString(c, ""))
                        }
                    })
                }
            }
        }
    }

    suspend fun updateValues(
        spreadsheetIdOrUrl: String,
        range: String,
        values: List<List<String>>,
        accessToken: String
    ): GoogleSheetsResult<Int> = withContext(Dispatchers.IO) {
        val token = accessToken.trim()
        if (token.isEmpty()) {
            return@withContext GoogleSheetsResult(
                ok = false,
                errorMessage = "Connect Google OAuth with Sheets scope to save changes to Google Sheets.",
                authRequired = true
            )
        }
        val id = extractSpreadsheetId(spreadsheetIdOrUrl)
        val outer = JSONArray()
        values.forEach { row ->
            val rowArr = JSONArray()
            row.forEach { cell -> rowArr.put(cell) }
            outer.put(rowArr)
        }
        val bodyJson = JSONObject().apply {
            put("range", range.ifBlank { "Sheet1!A1:Z100" })
            put("majorDimension", "ROWS")
            put("values", outer)
        }.toString()
        val req = Request.Builder()
            .url("${buildValuesUrl(id, range)}?valueInputOption=USER_ENTERED")
            .header("Authorization", "Bearer $token")
            .put(bodyJson.toRequestBody(JSON_TYPE))
            .build()
        execute(req) { body ->
            JSONObject(body).optInt("updatedCells", 0)
        }
    }

    suspend fun appendRow(
        spreadsheetIdOrUrl: String,
        range: String,
        rowValues: List<String>,
        accessToken: String
    ): GoogleSheetsResult<String> = withContext(Dispatchers.IO) {
        val token = accessToken.trim()
        if (token.isEmpty()) {
            return@withContext GoogleSheetsResult(
                ok = false,
                errorMessage = "Connect Google OAuth with Sheets scope to append rows.",
                authRequired = true
            )
        }
        val id = extractSpreadsheetId(spreadsheetIdOrUrl)
        val rowArr = JSONArray().apply { rowValues.forEach { put(it) } }
        val payload = JSONObject().apply {
            put("values", JSONArray().put(rowArr))
        }.toString()
        val req = Request.Builder()
            .url("${buildValuesUrl(id, range)}:append?valueInputOption=USER_ENTERED&insertDataOption=INSERT_ROWS")
            .header("Authorization", "Bearer $token")
            .post(payload.toRequestBody(JSON_TYPE))
            .build()
        execute(req) { body ->
            JSONObject(body).optJSONObject("updates")?.optString("updatedRange", "").orEmpty()
        }
    }

    suspend fun addDimension(
        spreadsheetIdOrUrl: String,
        sheetId: Int,
        dimension: String, // "ROWS" or "COLUMNS"
        count: Int,
        accessToken: String
    ): GoogleSheetsResult<Unit> = withContext(Dispatchers.IO) {
        val token = accessToken.trim()
        if (token.isEmpty()) {
            return@withContext GoogleSheetsResult(
                ok = false,
                errorMessage = "Connect Google OAuth with Sheets scope to modify sheet grid.",
                authRequired = true
            )
        }
        val id = extractSpreadsheetId(spreadsheetIdOrUrl)
        val payload = JSONObject().apply {
            put(
                "requests",
                JSONArray().put(
                    JSONObject().put(
                        "appendDimension",
                        JSONObject()
                            .put("sheetId", sheetId)
                            .put("dimension", dimension)
                            .put("length", count.coerceIn(1, 50))
                    )
                )
            )
        }.toString()
        val req = Request.Builder()
            .url("$baseUrl/$id:batchUpdate")
            .header("Authorization", "Bearer $token")
            .post(payload.toRequestBody(JSON_TYPE))
            .build()
        execute(req) { Unit }
    }

    private fun <T> execute(request: Request, parse: (String) -> T): GoogleSheetsResult<T> {
        return try {
            client.newCall(request).execute().use { resp ->
                val rawBody = resp.body?.string().orEmpty()
                if (resp.isSuccessful) {
                    GoogleSheetsResult(ok = true, data = parse(rawBody), statusCode = resp.code)
                } else {
                    val apiMsg = runCatching {
                        JSONObject(rawBody).optJSONObject("error")?.optString("message").orEmpty()
                    }.getOrDefault("")
                    val authNeeded = resp.code == 401 || resp.code == 403
                    GoogleSheetsResult(
                        ok = false,
                        statusCode = resp.code,
                        authRequired = authNeeded,
                        errorMessage = apiMsg.ifBlank {
                            when (resp.code) {
                                401 -> "OAuth token expired or invalid. Reconnect Google Sheets."
                                403 -> "Permission denied. Grant Sheets edit access and scope."
                                404 -> "Spreadsheet not found. Check the ID or sharing link."
                                else -> "Google Sheets API error (${resp.code})."
                            }
                        }
                    )
                }
            }
        } catch (e: Exception) {
            GoogleSheetsResult(
                ok = false,
                errorMessage = "Network error contacting Google Sheets: ${e.localizedMessage ?: "Check connection"}"
            )
        }
    }
}
