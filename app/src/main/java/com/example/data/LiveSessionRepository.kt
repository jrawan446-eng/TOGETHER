package com.example.data

import com.example.core.OperationType
import com.example.core.handleFirestoreError
import com.example.model.CallSession
import com.example.model.RemoteAnnotation
import com.example.model.SharedAiSession
import com.example.model.SharedAiTurn
import com.example.model.StatusUpdate
import com.example.model.WatchRoom
import com.example.model.WorkspaceRoom
import com.example.model.WorkspaceStroke
import com.example.model.WorkspaceTask
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.util.UUID

class LiveSessionRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    private fun requireUserId(): String =
        auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing live sessions.")

    // --- 1. Calls, Dual Screen & Remote Assistance ---
    fun observeCalls(userId: String): Flow<List<CallSession>> = flow {
        val uid = requireUserId()
        check(uid == userId)
        emitAll(
            db.collection("calls")
                .whereArrayContains("memberUids", uid)
                .snapshots()
                .map { snap ->
                    snap.toObjects(CallSession::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.updatedAt ?: it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error -> unwrapFlowError(error, "calls", uid) }
        )
    }

    fun observeAnnotations(callId: String, userId: String): Flow<List<RemoteAnnotation>> = flow {
        val uid = requireUserId()
        check(uid == userId)
        emitAll(
            db.collection("calls").document(callId).collection("annotations")
                .whereArrayContains("memberUids", uid)
                .snapshots()
                .map { snap ->
                    snap.toObjects(RemoteAnnotation::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedBy { it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error -> unwrapFlowError(error, "calls/$callId/annotations", uid) }
        )
    }

    suspend fun startCallSession(
        title: String,
        callType: String,
        memberUids: List<String>,
        screenShareInitial: Boolean = false
    ): Result<CallSession> {
        var docPath = "calls"
        return try {
            val uid = requireUserId()
            val callId = "call_${UUID.randomUUID().toString().replace("-", "").take(16)}"
            val members = (listOf(uid) + memberUids).distinct().take(25)
            val screenShares = if (screenShareInitial) listOf(uid) else emptyList()
            val ref = db.collection("calls").document(callId)
            docPath = ref.path
            val sdp = "v=0\no=together-webrtc 1 2 IN IP4 0.0.0.0\ns=${callType}\nt=0 0\na=ice-options:trickle\na=stun:stun.l.google.com:19302"
            ref.set(
                mapOf(
                    "hostUid" to uid,
                    "memberUids" to members,
                    "title" to title.trim().take(80).ifBlank { "Together Call" },
                    "callType" to (callType.takeIf { it in listOf("VOICE", "VIDEO", "GROUP_VIDEO", "SCREEN_SHARE", "DUAL_SCREEN") } ?: "VIDEO"),
                    "status" to "ACTIVE",
                    "sdpOffer" to sdp,
                    "sdpAnswer" to "",
                    "screenShareUids" to screenShares,
                    "dualLayout" to "SPLIT",
                    "bandwidthMode" to "AUTO",
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            val created = ref.get().await()
                .toObject(CallSession::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                ?: CallSession(
                    id = callId,
                    hostUid = uid,
                    memberUids = members,
                    title = title,
                    callType = callType,
                    status = "ACTIVE",
                    sdpOffer = sdp,
                    screenShareUids = screenShares
                )
            Result.success(created)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateCallScreenShare(
        callId: String,
        screenShareUids: List<String>,
        callType: String
    ): Result<Unit> {
        var docPath = "calls/$callId"
        return try {
            requireUserId()
            db.collection("calls").document(callId).update(
                mapOf(
                    "screenShareUids" to screenShareUids.distinct().take(10),
                    "callType" to callType,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateCallLayoutAndBandwidth(
        callId: String,
        dualLayout: String,
        bandwidthMode: String
    ): Result<Unit> {
        var docPath = "calls/$callId"
        return try {
            requireUserId()
            db.collection("calls").document(callId).update(
                mapOf(
                    "dualLayout" to (dualLayout.takeIf { it in listOf("SPLIT", "PIP", "FULL_SWITCH") } ?: "SPLIT"),
                    "bandwidthMode" to (bandwidthMode.takeIf { it in listOf("AUTO", "LOW", "HD") } ?: "AUTO"),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun endCallSession(callId: String): Result<Unit> {
        var docPath = "calls/$callId"
        return try {
            requireUserId()
            db.collection("calls").document(callId).update(
                mapOf(
                    "status" to "ENDED",
                    "sdpAnswer" to "ended",
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun addRemoteAnnotation(
        call: CallSession,
        authorName: String,
        kind: String,
        instruction: String,
        pointsEncoded: String,
        colorHex: String = "#14B8A6"
    ): Result<Unit> {
        var docPath = "calls/${call.id}/annotations"
        return try {
            val uid = requireUserId()
            val annId = "ann_${UUID.randomUUID().toString().replace("-", "").take(14)}"
            val ref = db.collection("calls").document(call.id).collection("annotations").document(annId)
            docPath = ref.path
            ref.set(
                mapOf(
                    "callId" to call.id,
                    "authorUid" to uid,
                    "authorName" to authorName.trim().take(60).ifBlank { "Helper" },
                    "memberUids" to (call.memberUids + uid).distinct().take(25),
                    "kind" to (kind.takeIf { it in listOf("POINTER", "STROKE", "STEP") } ?: "POINTER"),
                    "instruction" to instruction.trim().take(200),
                    "pointsEncoded" to pointsEncoded.take(4000),
                    "colorHex" to colorHex.take(12),
                    "createdAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    // --- 2. Together Watch Rooms ---
    fun observeWatchRooms(userId: String): Flow<List<WatchRoom>> = flow {
        val uid = requireUserId()
        check(uid == userId)
        emitAll(
            db.collection("watch_rooms")
                .whereArrayContains("memberUids", uid)
                .snapshots()
                .map { snap ->
                    snap.toObjects(WatchRoom::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.updatedAt ?: it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error -> unwrapFlowError(error, "watch_rooms", uid) }
        )
    }

    suspend fun createWatchRoom(
        title: String,
        videoTitle: String,
        youtubeVideoId: String,
        watchMode: String,
        privacy: String,
        memberUids: List<String>
    ): Result<WatchRoom> {
        var docPath = "watch_rooms"
        return try {
            val uid = requireUserId()
            val roomId = "watch_${UUID.randomUUID().toString().replace("-", "").take(14)}"
            val inviteCode = "TOG${(1000..9999).random()}"
            val members = (listOf(uid) + memberUids).distinct().take(25)
            val ref = db.collection("watch_rooms").document(roomId)
            docPath = ref.path
            ref.set(
                mapOf(
                    "hostUid" to uid,
                    "memberUids" to members,
                    "title" to title.trim().take(80).ifBlank { "Together Cinema" },
                    "privacy" to (privacy.takeIf { it in listOf("FRIENDS", "INVITE_ONLY") } ?: "FRIENDS"),
                    "watchMode" to (watchMode.takeIf { it in listOf("SYNC_VIDEO", "SCREEN_SHARE") } ?: "SYNC_VIDEO"),
                    "videoTitle" to videoTitle.trim().take(120).ifBlank { "Featured Stream" },
                    "youtubeVideoId" to youtubeVideoId.trim().take(32),
                    "playbackState" to "PAUSED",
                    "positionMs" to 0L,
                    "hostLocked" to false,
                    "inviteCode" to inviteCode,
                    "latestReaction" to "",
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            val created = ref.get().await()
                .toObject(WatchRoom::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                ?: WatchRoom(
                    id = roomId,
                    hostUid = uid,
                    memberUids = members,
                    title = title,
                    videoTitle = videoTitle,
                    youtubeVideoId = youtubeVideoId,
                    inviteCode = inviteCode
                )
            Result.success(created)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun syncWatchPlayback(
        room: WatchRoom,
        playbackState: String,
        positionMs: Long,
        youtubeVideoId: String = room.youtubeVideoId,
        videoTitle: String = room.videoTitle,
        watchMode: String = room.watchMode
    ): Result<Unit> {
        var docPath = "watch_rooms/${room.id}"
        return try {
            requireUserId()
            db.collection("watch_rooms").document(room.id).update(
                mapOf(
                    "playbackState" to (playbackState.takeIf { it in listOf("PLAYING", "PAUSED") } ?: "PAUSED"),
                    "positionMs" to positionMs.coerceIn(0L, 86_400_000L),
                    "youtubeVideoId" to youtubeVideoId.take(32),
                    "videoTitle" to videoTitle.take(120).ifBlank { "Stream" },
                    "watchMode" to (watchMode.takeIf { it in listOf("SYNC_VIDEO", "SCREEN_SHARE") } ?: "SYNC_VIDEO"),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun toggleWatchHostLock(room: WatchRoom): Result<Unit> {
        var docPath = "watch_rooms/${room.id}"
        return try {
            requireUserId()
            db.collection("watch_rooms").document(room.id).update(
                mapOf(
                    "hostLocked" to !room.hostLocked,
                    "privacy" to room.privacy,
                    "title" to room.title,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun sendWatchReaction(roomId: String, reaction: String): Result<Unit> {
        var docPath = "watch_rooms/$roomId"
        return try {
            requireUserId()
            db.collection("watch_rooms").document(roomId).update(
                mapOf(
                    "latestReaction" to reaction.take(32),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    // --- 3. Collaborative Workspaces ---
    fun observeWorkspaces(userId: String): Flow<List<WorkspaceRoom>> = flow {
        val uid = requireUserId()
        check(uid == userId)
        emitAll(
            db.collection("workspaces")
                .whereArrayContains("memberUids", uid)
                .snapshots()
                .map { snap ->
                    snap.toObjects(WorkspaceRoom::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.updatedAt ?: it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error -> unwrapFlowError(error, "workspaces", uid) }
        )
    }

    fun observeWorkspaceTasks(workspaceId: String, userId: String): Flow<List<WorkspaceTask>> = flow {
        val uid = requireUserId()
        check(uid == userId)
        emitAll(
            db.collection("workspaces").document(workspaceId).collection("tasks")
                .whereArrayContains("memberUids", uid)
                .snapshots()
                .map { snap ->
                    snap.toObjects(WorkspaceTask::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedBy { it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error -> unwrapFlowError(error, "workspaces/$workspaceId/tasks", uid) }
        )
    }

    fun observeWorkspaceStrokes(workspaceId: String, userId: String): Flow<List<WorkspaceStroke>> = flow {
        val uid = requireUserId()
        check(uid == userId)
        emitAll(
            db.collection("workspaces").document(workspaceId).collection("strokes")
                .whereArrayContains("memberUids", uid)
                .snapshots()
                .map { snap ->
                    snap.toObjects(WorkspaceStroke::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedBy { it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error -> unwrapFlowError(error, "workspaces/$workspaceId/strokes", uid) }
        )
    }

    suspend fun createWorkspace(title: String, memberUids: List<String>): Result<WorkspaceRoom> {
        var docPath = "workspaces"
        return try {
            val uid = requireUserId()
            val wsId = "ws_${UUID.randomUUID().toString().replace("-", "").take(14)}"
            val members = (listOf(uid) + memberUids).distinct().take(25)
            val ref = db.collection("workspaces").document(wsId)
            docPath = ref.path
            val initialNotes = "# ${title.trim().ifBlank { "Shared Workspace" }}\n\n- Real-time collaborative document\n- Add tasks, sketches, and AI summaries together."
            ref.set(
                mapOf(
                    "ownerUid" to uid,
                    "memberUids" to members,
                    "title" to title.trim().take(80).ifBlank { "Project Studio" },
                    "sharedNotes" to initialNotes,
                    "sharedLinks" to "",
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            val created = ref.get().await()
                .toObject(WorkspaceRoom::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                ?: WorkspaceRoom(id = wsId, ownerUid = uid, memberUids = members, title = title, sharedNotes = initialNotes)
            Result.success(created)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateWorkspaceNotes(workspaceId: String, notes: String): Result<Unit> {
        var docPath = "workspaces/$workspaceId"
        return try {
            requireUserId()
            db.collection("workspaces").document(workspaceId).update(
                mapOf(
                    "sharedNotes" to notes.take(15_000),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateWorkspaceLinks(workspaceId: String, links: String): Result<Unit> {
        var docPath = "workspaces/$workspaceId"
        return try {
            requireUserId()
            db.collection("workspaces").document(workspaceId).update(
                mapOf(
                    "sharedLinks" to links.take(3000),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun addWorkspaceTask(
        workspace: WorkspaceRoom,
        title: String,
        assigneeName: String,
        priority: String = "MEDIUM"
    ): Result<Unit> {
        var docPath = "workspaces/${workspace.id}/tasks"
        return try {
            val uid = requireUserId()
            val taskId = "task_${UUID.randomUUID().toString().replace("-", "").take(14)}"
            val ref = db.collection("workspaces").document(workspace.id).collection("tasks").document(taskId)
            docPath = ref.path
            ref.set(
                mapOf(
                    "workspaceId" to workspace.id,
                    "authorUid" to uid,
                    "memberUids" to (workspace.memberUids + uid).distinct().take(25),
                    "title" to title.trim().take(160).ifBlank { "Untitled task" },
                    "assigneeName" to assigneeName.trim().take(60),
                    "completed" to false,
                    "priority" to (priority.takeIf { it in listOf("LOW", "MEDIUM", "HIGH") } ?: "MEDIUM"),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun toggleWorkspaceTask(workspaceId: String, task: WorkspaceTask): Result<Unit> {
        var docPath = "workspaces/$workspaceId/tasks/${task.id}"
        return try {
            requireUserId()
            db.collection("workspaces").document(workspaceId)
                .collection("tasks").document(task.id).update(
                    mapOf(
                        "completed" to !task.completed,
                        "title" to task.title,
                        "assigneeName" to task.assigneeName,
                        "priority" to task.priority,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun addWhiteboardStroke(
        workspace: WorkspaceRoom,
        pointsEncoded: String,
        colorHex: String,
        strokeWidth: Double
    ): Result<Unit> {
        var docPath = "workspaces/${workspace.id}/strokes"
        return try {
            val uid = requireUserId()
            val strokeId = "st_${UUID.randomUUID().toString().replace("-", "").take(14)}"
            val ref = db.collection("workspaces").document(workspace.id).collection("strokes").document(strokeId)
            docPath = ref.path
            ref.set(
                mapOf(
                    "workspaceId" to workspace.id,
                    "authorUid" to uid,
                    "memberUids" to (workspace.memberUids + uid).distinct().take(25),
                    "pointsEncoded" to pointsEncoded.take(8000),
                    "colorHex" to colorHex.take(12),
                    "strokeWidth" to strokeWidth.coerceIn(1.0, 32.0),
                    "createdAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun clearWhiteboardStrokes(workspaceId: String, strokeIds: List<String>): Result<Unit> {
        var docPath = "workspaces/$workspaceId/strokes"
        return try {
            requireUserId()
            for (id in strokeIds) {
                db.collection("workspaces").document(workspaceId)
                    .collection("strokes").document(id).delete().await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    // --- 4. Shared AI Sessions ---
    fun observeSharedAiSessions(userId: String): Flow<List<SharedAiSession>> = flow {
        val uid = requireUserId()
        check(uid == userId)
        emitAll(
            db.collection("shared_ai_sessions")
                .whereArrayContains("memberUids", uid)
                .snapshots()
                .map { snap ->
                    snap.toObjects(SharedAiSession::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.updatedAt ?: it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error -> unwrapFlowError(error, "shared_ai_sessions", uid) }
        )
    }

    fun observeSharedAiTurns(sessionId: String, userId: String): Flow<List<SharedAiTurn>> = flow {
        val uid = requireUserId()
        check(uid == userId)
        emitAll(
            db.collection("shared_ai_sessions").document(sessionId).collection("turns")
                .whereArrayContains("memberUids", uid)
                .snapshots()
                .map { snap ->
                    snap.toObjects(SharedAiTurn::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedBy { it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error -> unwrapFlowError(error, "shared_ai_sessions/$sessionId/turns", uid) }
        )
    }

    suspend fun createSharedAiSession(
        title: String,
        mode: String,
        memberUids: List<String>,
        linkedChatId: String = "",
        contextConsentGranted: Boolean = false
    ): Result<SharedAiSession> {
        var docPath = "shared_ai_sessions"
        return try {
            val uid = requireUserId()
            val sessionId = "ai_${UUID.randomUUID().toString().replace("-", "").take(14)}"
            val members = (listOf(uid) + memberUids).distinct().take(25)
            val ref = db.collection("shared_ai_sessions").document(sessionId)
            docPath = ref.path
            ref.set(
                mapOf(
                    "ownerUid" to uid,
                    "memberUids" to members,
                    "title" to title.trim().take(100).ifBlank { "Shared AI Session" },
                    "mode" to (mode.takeIf { it in listOf("ASSISTANT", "ENTERTAINMENT", "TRANSLATE", "BRAINSTORM") } ?: "ASSISTANT"),
                    "contextConsentGranted" to contextConsentGranted,
                    "linkedChatId" to linkedChatId.take(128),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            val created = ref.get().await()
                .toObject(SharedAiSession::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                ?: SharedAiSession(id = sessionId, ownerUid = uid, memberUids = members, title = title, mode = mode)
            Result.success(created)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateSharedAiSettings(
        session: SharedAiSession,
        mode: String,
        contextConsentGranted: Boolean
    ): Result<Unit> {
        var docPath = "shared_ai_sessions/${session.id}"
        return try {
            requireUserId()
            db.collection("shared_ai_sessions").document(session.id).update(
                mapOf(
                    "mode" to (mode.takeIf { it in listOf("ASSISTANT", "ENTERTAINMENT", "TRANSLATE", "BRAINSTORM") } ?: "ASSISTANT"),
                    "contextConsentGranted" to contextConsentGranted,
                    "title" to session.title,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun appendSharedAiTurn(
        session: SharedAiSession,
        authorName: String,
        role: String,
        text: String
    ): Result<Unit> {
        var docPath = "shared_ai_sessions/${session.id}/turns"
        return try {
            val uid = requireUserId()
            val turnId = "t_${UUID.randomUUID().toString().replace("-", "").take(14)}"
            val ref = db.collection("shared_ai_sessions").document(session.id).collection("turns").document(turnId)
            docPath = ref.path
            ref.set(
                mapOf(
                    "sessionId" to session.id,
                    "authorUid" to uid,
                    "authorName" to authorName.trim().take(60).ifBlank { "TOGETHER" },
                    "memberUids" to (session.memberUids + uid).distinct().take(25),
                    "role" to (role.takeIf { it in listOf("user", "model") } ?: "user"),
                    "text" to text.trim().take(15_000).ifBlank { "..." },
                    "createdAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    // --- 5. 24-Hour Status Stories ---
    fun observeStatuses(): Flow<List<StatusUpdate>> = flow {
        val uid = requireUserId()
        emitAll(
            db.collection("statuses")
                .limit(30)
                .snapshots()
                .map { snap ->
                    val nowMs = System.currentTimeMillis()
                    snap.toObjects(StatusUpdate::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .filter { it.expiresAtMs == 0L || it.expiresAtMs > nowMs }
                        .sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error -> unwrapFlowError(error, "statuses", uid) }
        )
    }

    suspend fun postStatus(
        authorName: String,
        authorUsername: String,
        authorAvatarColorHex: String,
        mediaType: String,
        caption: String,
        imageBase64: String,
        videoUri: String = "",
        videoDurationMs: Long = 0L,
        bgColorHex: String,
        visibility: String,
        allowedUids: List<String> = emptyList(),
        excludedUids: List<String> = emptyList()
    ): Result<Unit> {
        var docPath = "statuses"
        return try {
            val uid = requireUserId()
            val cleanCaption = caption.trim().take(280)
            val cleanImage = imageBase64.take(160_000)
            val cleanVideoUri = videoUri.trim().take(500)
            val cleanDuration = videoDurationMs.coerceIn(0L, 3_600_000L)
            require(cleanCaption.isNotEmpty() || cleanImage.length >= 10 || cleanVideoUri.length >= 5) {
                "Add a caption or select a photo/video before posting."
            }
            val statusId = "st_${UUID.randomUUID().toString().replace("-", "").take(16)}"
            val ref = db.collection("statuses").document(statusId)
            docPath = ref.path
            val expiresAt = System.currentTimeMillis() + 86_400_000L
            ref.set(
                mapOf(
                    "authorUid" to uid,
                    "authorName" to authorName.trim().take(60).ifBlank { "Member" },
                    "authorUsername" to authorUsername.trim().take(30),
                    "authorAvatarColorHex" to authorAvatarColorHex.takeIf { it.length in 4..12 }.orEmpty().ifBlank { "#6366F1" },
                    "mediaType" to (mediaType.takeIf { it in listOf("TEXT", "IMAGE", "VIDEO") } ?: "TEXT"),
                    "caption" to cleanCaption,
                    "imageBase64" to cleanImage,
                    "videoUri" to cleanVideoUri,
                    "videoDurationMs" to cleanDuration,
                    "bgColorHex" to bgColorHex.takeIf { it.length in 4..12 }.orEmpty().ifBlank { "#6366F1" },
                    "visibility" to (visibility.takeIf { it in listOf("EVERYONE", "CONTACTS", "CONTACTS_EXCEPT", "ONLY_SHARE_WITH") } ?: "EVERYONE"),
                    "allowedUids" to allowedUids.distinct().take(100),
                    "excludedUids" to excludedUids.distinct().take(100),
                    "viewerUids" to emptyList<String>(),
                    "viewerEntries" to emptyList<String>(),
                    "reactionSummary" to "",
                    "expiresAtMs" to expiresAt,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun markStatusViewed(status: StatusUpdate, viewerName: String): Result<Unit> {
        var docPath = "statuses/${status.id}"
        return try {
            val uid = requireUserId()
            if (uid == status.authorUid || uid in status.viewerUids) return Result.success(Unit)
            val updatedUids = (status.viewerUids + uid).distinct().take(100)
            val safeName = viewerName.replace("|", " ").trim().take(48).ifBlank { "Member" }
            val entry = "$uid|$safeName|${System.currentTimeMillis()}"
            val updatedEntries = (status.viewerEntries.filterNot { it.startsWith("$uid|") } + entry).take(100)
            db.collection("statuses").document(status.id).update(
                mapOf(
                    "viewerUids" to updatedUids,
                    "viewerEntries" to updatedEntries,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun reactToStatus(status: StatusUpdate, emoji: String): Result<Unit> {
        var docPath = "statuses/${status.id}"
        return try {
            requireUserId()
            val tokens = status.reactionSummary.split(" ").filter { it.isNotBlank() }.toMutableList()
            if (emoji in tokens) tokens.remove(emoji) else tokens.add(emoji)
            db.collection("statuses").document(status.id).update(
                mapOf(
                    "reactionSummary" to tokens.joinToString(" ").take(160),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteStatus(statusId: String): Result<Unit> {
        var docPath = "statuses/$statusId"
        return try {
            requireUserId()
            db.collection("statuses").document(statusId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    private fun unwrapFlowError(error: Throwable, path: String, uid: String): Nothing {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val toLog = firestoreError ?: (error as? Exception)
        if (toLog != null && auth.currentUser?.uid == uid) {
            handleFirestoreError(toLog, OperationType.LIST, path)
        }
        throw error
    }
}
