package com.example.data

import android.content.Context
import android.util.Log
import com.example.R
import com.example.core.SpreadsheetData
import com.example.data.local.DocVersionEntity
import com.example.data.local.WorkDao
import com.example.data.local.WorkDocumentEntity
import com.example.data.local.WorkSpreadsheetEntity
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

/**
 * Real-time cloud collaborative sync for TOGETHER Business Workspace Docs & Sheets.
 * Uses named Firestore database with memberUids RBAC and LWW conflict resolution.
 */
class CollaborativeWorkRepository(
    private val context: Context,
    private val workDao: WorkDao
) {
    private val tag = "CollaborativeWorkRepo"
    private var docListener: ListenerRegistration? = null
    private var sheetListener: ListenerRegistration? = null

    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private fun dbOrNull(): FirebaseFirestore? = runCatching {
        FirebaseFirestore.getInstance(context.getString(R.string.firestore_database_id))
    }.getOrNull()

    private fun currentAuthUid(): String? = runCatching {
        FirebaseAuth.getInstance().currentUser?.uid
    }.getOrNull()

    fun startSync(currentUid: String) {
        val db = dbOrNull() ?: return
        stopSync()

        docListener = db.collection("work_documents")
            .whereArrayContains("memberUids", currentUid)
            .addSnapshotListener { snap, err ->
                if (err != null || snap == null) {
                    if (err != null) Log.w(tag, "doc listener error", err)
                    return@addSnapshotListener
                }
                ioScope.launch {
                    runCatching {
                        snap.documents.forEach { d ->
                            mergeRemoteDocument(currentUid, d)
                        }
                    }
                }
            }

        sheetListener = db.collection("work_spreadsheets")
            .whereArrayContains("memberUids", currentUid)
            .addSnapshotListener { snap, err ->
                if (err != null || snap == null) {
                    if (err != null) Log.w(tag, "sheet listener error", err)
                    return@addSnapshotListener
                }
                ioScope.launch {
                    runCatching {
                        snap.documents.forEach { d ->
                            mergeRemoteSpreadsheet(currentUid, d)
                        }
                    }
                }
            }
    }

    fun stopSync() {
        docListener?.remove()
        docListener = null
        sheetListener?.remove()
        sheetListener = null
    }

    suspend fun pushDocument(doc: WorkDocumentEntity): Boolean = withContext(Dispatchers.IO) {
        val db = dbOrNull() ?: return@withContext false
        val authUid = currentAuthUid() ?: return@withContext false
        val members = (listOf(doc.ownerUid, authUid) + doc.memberUidsCsv.split(",").map { it.trim() })
            .filter { it.isNotEmpty() }.distinct().take(25)
        runCatching {
            db.collection("work_documents").document(doc.id).set(
                hashMapOf(
                    "id" to doc.id,
                    "ownerUid" to doc.ownerUid,
                    "workspaceId" to doc.workspaceId,
                    "title" to doc.title,
                    "contentJson" to doc.contentJson.take(150_000),
                    "memberUids" to members,
                    "roleMapJson" to doc.roleMapJson,
                    "versionNumber" to doc.versionNumber,
                    "createdAtMs" to doc.createdAtMs,
                    "updatedAtMs" to doc.updatedAtMs,
                    "updatedAt" to Timestamp.now()
                )
            ).await()
            workDao.upsertDocument(doc.copy(syncStatus = "SYNCED_CLOUD"))
            true
        }.getOrElse { err ->
            Log.w(tag, "pushDocument failed", err)
            false
        }
    }

    suspend fun pushSpreadsheet(sheet: WorkSpreadsheetEntity): Boolean = withContext(Dispatchers.IO) {
        val db = dbOrNull() ?: return@withContext false
        val authUid = currentAuthUid() ?: return@withContext false
        val members = (listOf(sheet.ownerUid, authUid) + sheet.memberUidsCsv.split(",").map { it.trim() })
            .filter { it.isNotEmpty() }.distinct().take(25)
        runCatching {
            db.collection("work_spreadsheets").document(sheet.id).set(
                hashMapOf(
                    "id" to sheet.id,
                    "ownerUid" to sheet.ownerUid,
                    "workspaceId" to sheet.workspaceId,
                    "title" to sheet.title,
                    "sheetJson" to sheet.sheetJson.take(150_000),
                    "memberUids" to members,
                    "roleMapJson" to sheet.roleMapJson,
                    "googleSpreadsheetId" to sheet.googleSpreadsheetId,
                    "googleSheetRange" to sheet.googleSheetRange,
                    "googleLastSyncedMs" to sheet.googleLastSyncedMs,
                    "versionNumber" to sheet.versionNumber,
                    "createdAtMs" to sheet.createdAtMs,
                    "updatedAtMs" to sheet.updatedAtMs,
                    "updatedAt" to Timestamp.now()
                )
            ).await()
            val status = if (sheet.syncStatus == "SYNCED_GOOGLE_SHEETS") "SYNCED_GOOGLE_SHEETS" else "SYNCED_CLOUD"
            workDao.upsertSpreadsheet(sheet.copy(syncStatus = status))
            true
        }.getOrElse { err ->
            Log.w(tag, "pushSpreadsheet failed", err)
            false
        }
    }

    suspend fun pushVersionSnapshot(collection: String, targetId: String, version: DocVersionEntity) = withContext(Dispatchers.IO) {
        val db = dbOrNull() ?: return@withContext
        runCatching {
            db.collection(collection).document(targetId)
                .collection("versions").document(version.id)
                .set(
                    hashMapOf(
                        "id" to version.id,
                        "targetId" to version.targetId,
                        "targetType" to version.targetType,
                        "versionNumber" to version.versionNumber,
                        "authorUid" to version.authorUid,
                        "authorName" to version.authorName,
                        "snapshotJson" to version.snapshotJson.take(120_000),
                        "summary" to version.summary,
                        "createdAtMs" to version.createdAtMs,
                        "createdAt" to Timestamp.now()
                    )
                ).await()
        }
    }

    private suspend fun mergeRemoteDocument(currentUid: String, docSnap: DocumentSnapshot) {
        val id = docSnap.getString("id") ?: docSnap.id
        val ownerUid = docSnap.getString("ownerUid") ?: return
        val remoteUpdated = docSnap.getLong("updatedAtMs") ?: 0L
        val local = workDao.getDocument(currentUid, id) ?: workDao.getDocument(ownerUid, id)
        if (local != null && local.updatedAtMs > remoteUpdated) {
            return // Local edit is newer; LWW keeps local until next push
        }
        val members = (docSnap.get("memberUids") as? List<*>)
            ?.mapNotNull { it as? String }
            ?.joinToString(",")
            .orEmpty()
        workDao.upsertDocument(
            WorkDocumentEntity(
                id = id,
                ownerUid = local?.ownerUid ?: currentUid,
                workspaceId = docSnap.getString("workspaceId").orEmpty(),
                title = docSnap.getString("title").orEmpty().ifBlank { "Untitled Document" },
                contentJson = docSnap.getString("contentJson") ?: "[]",
                memberUidsCsv = members,
                roleMapJson = docSnap.getString("roleMapJson") ?: "{}",
                syncStatus = "SYNCED_CLOUD",
                versionNumber = (docSnap.getLong("versionNumber") ?: 1L).toInt(),
                createdAtMs = docSnap.getLong("createdAtMs") ?: System.currentTimeMillis(),
                updatedAtMs = remoteUpdated
            )
        )
    }

    private suspend fun mergeRemoteSpreadsheet(currentUid: String, snap: DocumentSnapshot) {
        val id = snap.getString("id") ?: snap.id
        val ownerUid = snap.getString("ownerUid") ?: return
        val remoteUpdated = snap.getLong("updatedAtMs") ?: 0L
        val remoteJson = snap.getString("sheetJson") ?: "{}"
        val local = workDao.getSpreadsheet(currentUid, id) ?: workDao.getSpreadsheet(ownerUid, id)
        val mergedJson = if (local != null) {
            SpreadsheetData.mergeLww(
                SpreadsheetData.fromJson(local.sheetJson),
                SpreadsheetData.fromJson(remoteJson)
            ).toJsonString()
        } else {
            remoteJson
        }
        val members = (snap.get("memberUids") as? List<*>)
            ?.mapNotNull { it as? String }
            ?.joinToString(",")
            .orEmpty()
        workDao.upsertSpreadsheet(
            WorkSpreadsheetEntity(
                id = id,
                ownerUid = local?.ownerUid ?: currentUid,
                workspaceId = snap.getString("workspaceId").orEmpty(),
                title = snap.getString("title").orEmpty().ifBlank { "Untitled Spreadsheet" },
                sheetJson = mergedJson,
                memberUidsCsv = members,
                roleMapJson = snap.getString("roleMapJson") ?: "{}",
                syncStatus = "SYNCED_CLOUD",
                googleSpreadsheetId = snap.getString("googleSpreadsheetId").orEmpty().ifBlank { local?.googleSpreadsheetId.orEmpty() },
                googleSheetRange = snap.getString("googleSheetRange").orEmpty().ifBlank { local?.googleSheetRange ?: "Sheet1!A1:Z100" },
                googleLastSyncedMs = snap.getLong("googleLastSyncedMs") ?: local?.googleLastSyncedMs ?: 0L,
                googleSyncError = local?.googleSyncError.orEmpty(),
                versionNumber = maxOf((snap.getLong("versionNumber") ?: 1L).toInt(), local?.versionNumber ?: 1),
                createdAtMs = snap.getLong("createdAtMs") ?: System.currentTimeMillis(),
                updatedAtMs = maxOf(remoteUpdated, local?.updatedAtMs ?: 0L)
            )
        )
    }

    companion object {
        fun colLetter(colIndex: Int): String = ('A' + colIndex.coerceIn(0, 25)).toString()

        fun spreadsheetDataToRows(data: SpreadsheetData): List<List<String>> {
            val rows = data.rows.coerceIn(1, 100)
            val cols = data.cols.coerceIn(1, 26)
            return List(rows) { r ->
                List(cols) { c ->
                    data.cells["${colLetter(c)}${r + 1}"].orEmpty()
                }
            }
        }

        fun rowsToSpreadsheetData(rowsData: List<List<String>>, existing: SpreadsheetData): SpreadsheetData {
            val maxRows = maxOf(existing.rows, rowsData.size.coerceIn(1, 100))
            val maxCols = maxOf(existing.cols, rowsData.maxOfOrNull { it.size }?.coerceIn(1, 26) ?: existing.cols)
            val now = System.currentTimeMillis()
            val newCells = existing.cells.toMutableMap()
            val newTs = existing.cellUpdatedAt.toMutableMap()
            rowsData.forEachIndexed { r, row ->
                row.forEachIndexed { c, value ->
                    if (c < 26 && r < 100) {
                        val ref = "${colLetter(c)}${r + 1}"
                        if (value.isNotEmpty()) {
                            newCells[ref] = value
                            newTs[ref] = now
                        }
                    }
                }
            }
            return existing.copy(
                rows = maxRows,
                cols = maxCols,
                cells = newCells,
                cellUpdatedAt = newTs,
                updatedAtMs = now
            )
        }
    }
}
