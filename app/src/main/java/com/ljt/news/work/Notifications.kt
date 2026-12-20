package com.ljt.news.work

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.ljt.news.MainActivity
import com.ljt.news.data.db.ArticleEntity

object Notifications {

    const val CHANNEL_GENERAL = "news_general"
    const val CHANNEL_IMPORTANT = "news_important"
    const val EXTRA_ARTICLE_ID = "notif_article_id"
    private const val GROUP_CURATED = "news_curated"
    private var nextId: Int = 10001

    fun ensureChannels(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_GENERAL, context.getString(com.ljt.news.R.string.notif_channel_general), NotificationManager.IMPORTANCE_DEFAULT),
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_IMPORTANT, context.getString(com.ljt.news.R.string.notif_channel_important), NotificationManager.IMPORTANCE_HIGH),
        )
    }

    fun permissionGranted(context: Context): Boolean =
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else true

    private fun openArticleIntent(context: Context, articleId: Long): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
            if (articleId > 0L) putExtra(EXTRA_ARTICLE_ID, articleId)
        }
        val requestCode = if (articleId > 0L) (articleId xor (articleId ushr 32)).toInt() else 0
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    /**
     * Post curated notifications only (AI top-rated, keyword-boosted, and 竹新社/TNews365)
     * with a cleaned BigTextStyle summary and deep link to the target article.
     */
    fun notifyNewArticles(
        context: Context,
        newArticles: List<ArticleEntity>,
        keywordBoostedKeys: Set<String>,
    ) {
        if (!permissionGranted(context)) return
        val selected = NotificationSelector.select(newArticles, keywordBoostedKeys)
        if (selected.isEmpty()) return
        ensureChannels(context)

        for (item in selected) {
            val a = item.article
            val displayTitle = a.titleZh?.takeIf { it.isNotBlank() } ?: a.title
            val sourcePrefix = if (item.reason == NotificationSelector.Reason.TNEWS365) {
                a.feedName
            } else {
                "🔥 ${a.feedName}"
            }
            val builder = NotificationCompat.Builder(context, CHANNEL_IMPORTANT)
                .setSmallIcon(android.R.drawable.star_on)
                .setContentTitle("$sourcePrefix · $displayTitle")
                .setContentText(item.summary)
                .setStyle(NotificationCompat.BigTextStyle().bigText(item.summary))
                .setGroup(GROUP_CURATED)
                .setAutoCancel(true)
                .setContentIntent(openArticleIntent(context, a.id))
            context.post(builder.build(), nextId++)
        }
    }

    private fun Context.post(notification: android.app.Notification, id: Int) {
        try {
            NotificationManagerCompat.from(this).notify(id, notification)
        } catch (_: SecurityException) {
        }
    }
}
