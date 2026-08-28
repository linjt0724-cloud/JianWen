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
import com.ljt.news.R
import com.ljt.news.data.db.ArticleEntity

object Notifications {

    const val CHANNEL_GENERAL = "news_general"
    const val CHANNEL_IMPORTANT = "news_important"
    private const val SUMMARY_NOTIFICATION_ID = 10000
    private var nextId: Int = 10001

    fun ensureChannels(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_GENERAL, context.getString(R.string.notif_channel_general), NotificationManager.IMPORTANCE_DEFAULT),
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_IMPORTANT, context.getString(R.string.notif_channel_important), NotificationManager.IMPORTANCE_HIGH),
        )
    }

    fun permissionGranted(context: Context): Boolean =
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else true

    private fun openAppIntent(context: Context): PendingIntent = PendingIntent.getActivity(
        context,
        0,
        Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /** Post one grouped notification per category; important ones also get a high-priority ping. */
    fun notifyNewArticles(
        context: Context,
        newArticles: List<ArticleEntity>,
        keywordBoostedKeys: Set<String>,
    ) {
        if (!permissionGranted(context)) return
        ensureChannels(context)
        val byCategory = newArticles.groupBy { it.category }
        var postedImportant = 0

        for ((category, articles) in byCategory) {
            val important = articles.filter {
                it.aiRating == 2 || it.dedupKey in keywordBoostedKeys
            }
            // V0.3.6: category label follows the app UI language; the category ID itself is untouched.
            val label = com.ljt.news.data.i18n.UiLabels.category(context, category)
            val countText = context.resources.getQuantityString(
                R.plurals.new_article_count, articles.size, articles.size,
            )

            val builder = NotificationCompat.Builder(context, CHANNEL_GENERAL)
                .setSmallIcon(android.R.drawable.ic_menu_report_image)
                .setContentTitle(context.getString(R.string.notif_new_articles_title, label, countText))
                .setStyle(NotificationCompat.InboxStyle().also { b ->
                    articles.take(5).forEach { b.addLine(it.title) }
                    if (articles.size > 5) {
                        b.setSummaryText(
                            context.resources.getQuantityString(
                                R.plurals.more_count, articles.size - 5, articles.size - 5,
                            ),
                        )
                    }
                })
                .setGroup("cat_$category")
                .setAutoCancel(true)
                .setContentIntent(openAppIntent(context))
            context.post(builder.build(), nextId++)

            // high-priority pings for important news (max 3 per refresh to avoid spam)
            for (a in important.take(3 - postedImportant.coerceAtMost(3))) {
                if (postedImportant >= 3) break
                NotificationCompat.Builder(context, CHANNEL_IMPORTANT)
                    .setSmallIcon(android.R.drawable.star_on)
                    .setContentTitle("🔥 $label · ${a.title}")
                    .setContentText(a.summaryText?.take(120))
                    .setGroup("cat_$category")
                    .setAutoCancel(true)
                    .setContentIntent(openAppIntent(context))
                    .build()
                    .let { context.post(it, nextId++) }
                postedImportant++
            }
        }

        // group summary so Android can collapse everything on modern versions
        val total = newArticles.size
        val summary = NotificationCompat.Builder(context, CHANNEL_GENERAL)
            .setSmallIcon(android.R.drawable.ic_menu_report_image)
            .setContentTitle(context.getString(R.string.notif_summary_title))
            .setContentText(
                context.getString(
                    R.string.notif_summary_text,
                    context.resources.getQuantityString(R.plurals.item_count, total, total),
                ),
            )
            .setGroup("news_refresh")
            .setGroupSummary(true)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(context))
            .build()
        context.post(summary, SUMMARY_NOTIFICATION_ID)
    }

    private fun Context.post(notification: android.app.Notification, id: Int) {
        try {
            NotificationManagerCompat.from(this).notify(id, notification)
        } catch (_: SecurityException) {
        }
    }
}
