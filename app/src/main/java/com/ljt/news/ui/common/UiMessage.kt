package com.ljt.news.ui.common

import android.content.Context
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource

/**
 * V0.3.6 — a localized user message that carries **no** Android Context.
 *
 * ViewModels in this app are plain `ViewModel`s without an Application reference. Instead of
 * handing them a Context (which would leak lifecycle concerns into the state layer) they now
 * emit a resource id plus format arguments, and the Composable layer resolves the text with
 * whatever app language is currently active (任务书 §20/§21).
 */
sealed interface UiMessage {

    @get:StringRes
    val resId: Int

    val args: List<Any>

    data class Res(
        @StringRes override val resId: Int,
        override val args: List<Any> = emptyList(),
    ) : UiMessage

    data class Plural(
        @PluralsRes val pluralRes: Int,
        val quantity: Int,
        override val args: List<Any> = emptyList(),
    ) : UiMessage {
        @get:StringRes
        override val resId: Int get() = 0
    }
}

fun uiText(@StringRes resId: Int, vararg args: Any): UiMessage =
    UiMessage.Res(resId, args.toList())

fun uiPlural(@PluralsRes pluralRes: Int, quantity: Int, vararg args: Any): UiMessage =
    UiMessage.Plural(pluralRes, quantity, args.toList())

/**
 * Resolve the message **without** a Composable scope (e.g. inside `LaunchedEffect`, where
 * `stringResource` is not available). The passed [context] must be the locale-wrapped Activity
 * context — `LocalContext.current` already is, because `MainActivity.attachBaseContext`
 * installs the app language before any resource is resolved.
 */
fun UiMessage.resolve(context: Context): String = when (this) {
    is UiMessage.Res ->
        if (args.isEmpty()) context.getString(resId) else context.getString(resId, *args.toTypedArray())
    is UiMessage.Plural ->
        if (args.isEmpty()) context.resources.getQuantityString(pluralRes, quantity)
        else context.resources.getQuantityString(pluralRes, quantity, *args.toTypedArray())
}

/** Resolve the message inside a Composable (the only place the current locale is known). */
@Composable
fun UiMessage.asString(): String = when (this) {
    is UiMessage.Res ->
        if (args.isEmpty()) stringResource(resId) else stringResource(resId, *args.toTypedArray())
    is UiMessage.Plural ->
        if (args.isEmpty()) pluralStringResource(pluralRes, quantity)
        else pluralStringResource(pluralRes, quantity, *args.toTypedArray())
}
