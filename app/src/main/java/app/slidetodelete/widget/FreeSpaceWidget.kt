package app.slidetodelete.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.glance.Button
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.LinearProgressIndicator
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import app.slidetodelete.MainActivity
import app.slidetodelete.R
import app.slidetodelete.data.prefs.UserPreferencesRepository
import app.slidetodelete.data.stats.GoalMath
import app.slidetodelete.data.stats.GoalProgress
import app.slidetodelete.data.storage.DeviceStorage
import app.slidetodelete.data.storage.DeviceStorageRepository
import app.slidetodelete.ui.components.formatSize
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Home-screen widget: free space, goal progress and a "Start swiping" button. Read-only: it never stages, commits or
 * deletes anything; its only action opens the app's deck picker. Refreshed by the system every few hours
 * (updatePeriodMillis) and by [WidgetUpdater] after every commit.
 */
class FreeSpaceWidget : GlanceAppWidget() {

    // Exact size so the content can drop lines that would not fit (large font sizes in a small cell).
    override val sizeMode: SizeMode = SizeMode.Exact

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Dependencies {
        fun storage(): DeviceStorageRepository
        fun preferences(): UserPreferencesRepository
    }

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val deps = EntryPointAccessors.fromApplication(context.applicationContext, Dependencies::class.java)
        val storage = deps.storage().read()
        val prefs = deps.preferences()
        val goal = prefs.goal.first()?.let { GoalMath.progress(it, prefs.cleanupTotals.first().bytesFreed) }
        provideContent {
            GlanceTheme { WidgetContent(context, storage, goal) }
        }
    }

    /**
     * Free space first, then the goal, then the button, each only when the widget is tall enough for it at the
     * current font size (the whole widget opens the app anyway, so dropping the button loses nothing). Text wraps
     * to at most two lines instead of being cut mid-line.
     */
    @Composable
    private fun WidgetContent(context: Context, storage: DeviceStorage, goal: GoalProgress?) {
        val open = actionStartActivity(MainActivity.openIntent(context, MainActivity.OPEN_SWIPE))
        val fontScale = context.resources.configuration.fontScale.coerceAtLeast(1f)
        val height = LocalSize.current.height.value
        val showGoal = goal != null && height >= GOAL_MIN_HEIGHT_DP * fontScale
        val showButton = height >= BUTTON_MIN_HEIGHT_DP * fontScale + (if (showGoal) GOAL_EXTRA_DP * fontScale else 0f)
        Column(
            modifier = GlanceModifier
                .fillMaxSize()
                .background(GlanceTheme.colors.widgetBackground)
                .cornerRadius(16.dp)
                .padding(12.dp)
                .clickable(open),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                context.getString(R.string.widget_free, formatSize(context.resources, storage.freeBytes)),
                style = TextStyle(color = GlanceTheme.colors.onSurface, fontWeight = FontWeight.Bold),
                maxLines = 2,
            )
            if (showGoal && goal != null) {
                Spacer(GlanceModifier.height(6.dp))
                Text(
                    if (goal.complete) {
                        context.getString(R.string.widget_goal_done, formatSize(context.resources, goal.goal.targetBytes))
                    } else {
                        context.getString(
                            R.string.widget_goal,
                            formatSize(context.resources, goal.freedBytes),
                            formatSize(context.resources, goal.goal.targetBytes),
                        )
                    },
                    style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant),
                    maxLines = 2,
                )
                Spacer(GlanceModifier.height(4.dp))
                LinearProgressIndicator(
                    progress = goal.fraction,
                    modifier = GlanceModifier.fillMaxWidth(),
                    color = GlanceTheme.colors.primary,
                    backgroundColor = GlanceTheme.colors.surfaceVariant,
                )
            }
            if (showButton) {
                Spacer(GlanceModifier.height(8.dp))
                Button(text = context.getString(R.string.widget_start_swiping), onClick = open, maxLines = 1)
            }
        }
    }

    private companion object {
        /** Rough heights (dp at font scale 1) that each part needs, padding included. */
        const val GOAL_MIN_HEIGHT_DP = 80f
        const val BUTTON_MIN_HEIGHT_DP = 96f
        const val GOAL_EXTRA_DP = 40f
    }
}

class FreeSpaceWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = FreeSpaceWidget()
}

/** Refreshes placed widgets after something changed what they show (a commit, a new goal). Never blocks the caller. */
@Singleton
class WidgetUpdater @Inject constructor(
    @param:ApplicationContext private val context: Context,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    fun requestUpdate() {
        scope.launch {
            // No widget placed, or the host is unavailable: nothing to refresh.
            runCatching { FreeSpaceWidget().updateAll(context) }
        }
    }
}
