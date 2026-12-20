package com.example.p2p

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.data.local.AppSettingsEntity
import com.example.data.local.TogetherDatabase
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Free-tier Firebase Cloud Messaging service used strictly for lightweight push wakeups.
 * Never receives or permanently stores personal chat content in the cloud.
 */
class TogetherMessagingService : FirebaseMessagingService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        serviceScope.launch {
            try {
                val dao = TogetherDatabase.getInstance(applicationContext).settingsDao()
                val cur = dao.getSettings() ?: AppSettingsEntity()
                dao.upsert(cur.copy(fcmToken = token))
            } catch (_: Exception) {
            }
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        val type = message.data["type"]?.uppercase() ?: "NEW_MESSAGE"
        val defaultTitle = when (type) {
            "INCOMING_CALL" -> "Incoming TOGETHER Call"
            "MISSED_CALL" -> "Missed Call"
            "FRIEND_REQUEST" -> "New Friend Request"
            "FRIEND_ACCEPTED" -> "Friend Request Accepted"
            "BUSINESS_INQUIRY" -> "New Business Inquiry"
            "SOCIAL_INTERACTION" -> "Social Activity"
            "WATCH_INVITE" -> "Watch Together Invite"
            else -> "TOGETHER"
        }
        val defaultBody = when (type) {
            "INCOMING_CALL" -> "Tap to answer your call"
            "MISSED_CALL" -> "You missed a call. Tap to call back."
            "FRIEND_REQUEST" -> "Someone wants to connect using your Together Number"
            "FRIEND_ACCEPTED" -> "You are now connected on TOGETHER"
            "BUSINESS_INQUIRY" -> "A customer asked about a product in your catalog"
            "SOCIAL_INTERACTION" -> "Someone liked or commented on your post"
            "WATCH_INVITE" -> "A friend invited you to a shared watch session"
            else -> "New encrypted message"
        }
        val title = message.data["title"]?.takeIf { it.isNotBlank() } ?: defaultTitle
        val body = message.data["body"]?.takeIf { it.isNotBlank() } ?: defaultBody
        val targetId = message.data["targetId"].orEmpty()
        showWakeupNotification(type, title, body, targetId)
    }

    private fun showWakeupNotification(type: String, title: String, body: String, targetId: String) {
        val manager = getSystemService(NotificationManager::class.java)
        val (channelId, channelName, requestCode, priority) = when (type) {
            "INCOMING_CALL" -> NotificationMeta("together_calls", "Incoming Calls", 502, NotificationCompat.PRIORITY_MAX)
            "MISSED_CALL" -> NotificationMeta("together_missed_calls", "Missed Calls", 505, NotificationCompat.PRIORITY_DEFAULT)
            "FRIEND_REQUEST", "FRIEND_ACCEPTED" -> NotificationMeta("together_friends", "Friends & Requests", 503, NotificationCompat.PRIORITY_HIGH)
            "BUSINESS_INQUIRY" -> NotificationMeta("together_business", "Business Inquiries", 506, NotificationCompat.PRIORITY_HIGH)
            "SOCIAL_INTERACTION" -> NotificationMeta("together_social", "Social Interactions", 507, NotificationCompat.PRIORITY_DEFAULT)
            "WATCH_INVITE" -> NotificationMeta("together_watch", "Watch Together Invites", 504, NotificationCompat.PRIORITY_HIGH)
            else -> NotificationMeta("together_messages", "Messages", 501, NotificationCompat.PRIORITY_HIGH)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val importance = if (priority == NotificationCompat.PRIORITY_DEFAULT) {
                NotificationManager.IMPORTANCE_DEFAULT
            } else {
                NotificationManager.IMPORTANCE_HIGH
            }
            manager.createNotificationChannel(
                NotificationChannel(channelId, channelName, importance)
            )
        }
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("notification_type", type)
            if (targetId.isNotBlank()) putExtra("notification_target_id", targetId)
        }
        val pending = PendingIntent.getActivity(
            this,
            requestCode,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notification = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setPriority(priority)
            .setCategory(
                when (type) {
                    "INCOMING_CALL", "MISSED_CALL" -> NotificationCompat.CATEGORY_CALL
                    "FRIEND_REQUEST", "FRIEND_ACCEPTED", "SOCIAL_INTERACTION", "WATCH_INVITE" -> NotificationCompat.CATEGORY_SOCIAL
                    else -> NotificationCompat.CATEGORY_MESSAGE
                }
            )
            .setAutoCancel(true)
            .setContentIntent(pending)
            .build()
        manager.notify((System.currentTimeMillis() % 100_000).toInt(), notification)
    }

    private data class NotificationMeta(
        val channelId: String,
        val channelName: String,
        val requestCode: Int,
        val priority: Int
    )
}
