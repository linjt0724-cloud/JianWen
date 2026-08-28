package com.ljt.news.data.i18n

import android.content.Context
import androidx.annotation.StringRes
import com.ljt.news.R
import com.ljt.news.data.repo.NewsRepository

/**
 * V0.3.6 — resolve stable internal IDs into localized display text **outside** Compose
 * (notifications, workers, AI prompt builders). Inside Compose use `stringResource(...)`.
 *
 * Only presentation is localized; the underlying IDs are never rewritten (任务书 §9).
 */
object UiLabels {

    fun category(context: Context, id: String): String =
        context.getString(NewsRepository.categoryLabelRes(id))

    @StringRes
    fun AppLanguage.labelRes(): Int = when (this) {
        AppLanguage.SYSTEM -> R.string.language_system
        AppLanguage.ZH_CN -> R.string.language_zh_cn
        AppLanguage.EN -> R.string.language_en
    }

    fun AppLanguage.label(context: Context): String = context.getString(labelRes())
}
