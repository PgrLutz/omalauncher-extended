package dev.omalauncher

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import dev.omalauncher.linux.AGENTS
import dev.omalauncher.linux.AgentPhase
import dev.omalauncher.linux.AgentSession

class AgentNotifications(
    private val context: Context,
) {
    private val nm by lazy { context.getSystemService(NotificationManager::class.java) }
    private var channel = false

    fun post(
        session: AgentSession,
        alert: Boolean,
    ) {
        if (!nm.areNotificationsEnabled()) return
        if (!channel) {
            channel = true
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, context.getString(R.string.agent_status_channel), NotificationManager.IMPORTANCE_HIGH).apply {
                    description = context.getString(R.string.agent_status_channel_description)
                },
            )
        }
        val agent = AGENTS.firstOrNull { it.bin == session.agent }
        val agentName = agent?.name ?: session.agent
        val folder = session.cwd?.trimEnd('/')?.substringAfterLast('/')?.takeIf { it.isNotEmpty() }
        val title = if (folder == null) agentName else context.getString(R.string.agent_status_title, agentName, folder)
        val text = text(session)
        val id = session.id
        val builder =
            Notification
                .Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(Notification.BigTextStyle().bigText(text))
                .setWhen(session.since)
                .setShowWhen(true)
                .setContentIntent(
                    PendingIntent.getActivity(
                        context,
                        id,
                        Intent(context, AgentSessionActivity::class.java).putExtra(EXTRA_SESSION, id),
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                    ),
                ).setDeleteIntent(broadcast(ACTION_DISMISS, id, null))
                .setAutoCancel(false)
                .setGroup(GROUP)
                .setGroupAlertBehavior(if (alert) Notification.GROUP_ALERT_ALL else Notification.GROUP_ALERT_SUMMARY)
                .setOnlyAlertOnce(!alert)
        val logoId = context.resources.getIdentifier("agent_${session.agent.replace('-', '_')}", "drawable", context.packageName)
        if (logoId != 0) builder.setLargeIcon(Icon.createWithResource(context, logoId))
        session.request?.let { request ->
            builder.setCategory(Notification.CATEGORY_REMINDER)
            builder.addAction(Notification.Action.Builder(null, context.getString(R.string.agent_status_allow), broadcast(ACTION_ALLOW, id, request.id)).build())
            builder.addAction(Notification.Action.Builder(null, context.getString(R.string.agent_status_deny), broadcast(ACTION_DENY, id, request.id)).build())
        }
        nm.notify(TAG, id, builder.build())
    }

    fun cancel(id: Int) = runCatching { nm.cancel(TAG, id) }

    fun cancelAll() = runCatching { nm.activeNotifications.filter { it.tag == TAG }.forEach { nm.cancel(TAG, it.id) } }

    private fun text(session: AgentSession): String {
        val word =
            when (session.phase) {
                AgentPhase.Running -> R.string.agent_status_running
                AgentPhase.Input -> R.string.agent_status_input
                AgentPhase.Permission -> if (session.request != null) R.string.agent_status_permission else R.string.agent_status_permission_terminal
                AgentPhase.Done -> R.string.agent_status_done
            }
        val summary = session.summary ?: return context.getString(word)
        return context.getString(R.string.agent_status_line, context.getString(word), summary)
    }

    private fun broadcast(
        action: String,
        session: Int,
        request: String?,
    ): PendingIntent {
        val intent =
            Intent(context, AgentStatusReceiver::class.java)
                .setAction(action)
                .putExtra(EXTRA_SESSION, session)
                .apply { if (request != null) putExtra(EXTRA_REQUEST, request) }
        val code = session * 4 + when (action) {
            ACTION_ALLOW -> 1
            ACTION_DENY -> 2
            else -> 3
        }
        return PendingIntent.getBroadcast(context, code, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    companion object {
        const val CHANNEL = "coding_agents"
        const val TAG = "agent-status"
        const val GROUP = "dev.omalauncher.agent_status"
        const val ACTION_ALLOW = "dev.omalauncher.agent.ALLOW"
        const val ACTION_DENY = "dev.omalauncher.agent.DENY"
        const val ACTION_DISMISS = "dev.omalauncher.agent.DISMISS"
        const val EXTRA_SESSION = "session"
        const val EXTRA_REQUEST = "request"
    }
}
