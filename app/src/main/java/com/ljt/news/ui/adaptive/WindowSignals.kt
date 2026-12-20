package com.ljt.news.ui.adaptive

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import kotlinx.coroutines.flow.map

/** A crease/hinge in **window pixels** (as reported by Jetpack WindowManager). */
data class WindowFold(
    val leftPx: Float,
    val rightPx: Float,
    val vertical: Boolean,
    val separating: Boolean,
)

/** Converts a window-space crease into the split area's local dp space. */
fun WindowFold.toLocal(areaLeftPx: Float, density: Float): FoldGeometry =
    FoldGeometry(
        vertical = vertical,
        startDp = (leftPx - areaLeftPx) / density,
        endDp = (rightPx - areaLeftPx) / density,
        separating = separating,
    )

internal tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * Current folding feature of the window, or null on regular phones/tablets, in previews and
 * on devices without WindowManager extensions.
 */
@Composable
fun windowFoldState(): State<WindowFold?> {
    val context = LocalContext.current
    val inPreview = LocalInspectionMode.current
    val activity = remember(context) { context.findActivity() }
    if (inPreview || activity == null) return remember { mutableStateOf(null) }
    val flow = remember(activity) {
        runCatching {
            WindowInfoTracker.getOrCreate(activity).windowLayoutInfo(activity).map { info ->
                info.displayFeatures.filterIsInstance<FoldingFeature>().firstOrNull()?.let { f ->
                    WindowFold(
                        leftPx = f.bounds.left.toFloat(),
                        rightPx = f.bounds.right.toFloat(),
                        vertical = f.orientation == FoldingFeature.Orientation.VERTICAL,
                        separating = f.isSeparating || f.occlusionType == FoldingFeature.OcclusionType.FULL,
                    )
                }
            }
        }.getOrNull()
    }
    return flow?.collectAsStateWithLifecycle(initialValue = null) ?: remember { mutableStateOf(null) }
}

/**
 * Honors the system "Remove animations" switch (Settings → Accessibility, or developer
 * "Animator duration scale = off"). Re-read on every resume because toggling it does not
 * recreate the activity.
 */
@Composable
fun rememberReducedMotion(): Boolean {
    val context = LocalContext.current
    var reduced by remember { mutableStateOf(isReducedMotion(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { reduced = isReducedMotion(context) }
    return reduced
}

fun isReducedMotion(context: Context): Boolean =
    runCatching {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }.getOrDefault(false)
