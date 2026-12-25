package ir.zamansaz.pro.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.*
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.*
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.layout.*
import androidx.glance.text.*
import ir.zamansaz.pro.MainActivity
import ir.zamansaz.pro.data.local.AppDatabase
import ir.zamansaz.pro.data.model.TaskEntity
import ir.zamansaz.pro.util.JalaliDate

private val TASK_ID_PARAM = ActionParameters.Key<Long>("widget_task_id")

class CompleteWidgetTaskAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val taskId = parameters[TASK_ID_PARAM] ?: return
        try {
            AppDatabase.getInstance(context).plannerDao().markTaskCompletedById(taskId)
        } catch (_: Exception) {
        }
        ZamanSazWidget().update(context, glanceId)
    }
}

class ZamanSazWidget : GlanceAppWidget() {

    companion object {
        suspend fun refreshAll(context: Context) {
            try {
                ZamanSazWidget().updateAll(context)
            } catch (_: Exception) {
            }
        }
    }

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val todayKey = JalaliDate.today().key()
        val tasks = try {
            AppDatabase.getInstance(context).plannerDao().getTodayWidgetTasks(todayKey)
        } catch (_: Exception) {
            emptyList()
        }
        provideContent {
            GlanceTheme {
                WidgetContent(tasks = tasks)
            }
        }
    }

    @Composable
    private fun WidgetContent(tasks: List<TaskEntity>) {
        Column(
            modifier = GlanceModifier
                .fillMaxSize()
                .background(GlanceTheme.colors.surface)
                .padding(12.dp)
        ) {
            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = GlanceModifier.defaultWeight()) {
                    Text(
                        text = "Zurvan",
                        style = TextStyle(fontWeight = FontWeight.Bold, fontSize = 15.sp, color = GlanceTheme.colors.primary)
                    )
                    Text(
                        text = JalaliDate.todayFormatted(),
                        style = TextStyle(fontSize = 11.sp, color = GlanceTheme.colors.secondary)
                    )
                }
                Box(
                    modifier = GlanceModifier
                        .background(GlanceTheme.colors.primary)
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                        .clickable(actionStartActivity<MainActivity>()),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "+ ثبت سریع",
                        style = TextStyle(fontWeight = FontWeight.Bold, fontSize = 11.sp, color = GlanceTheme.colors.onPrimary)
                    )
                }
            }

            Spacer(modifier = GlanceModifier.height(8.dp))

            if (tasks.isEmpty()) {
                Text(
                    text = "✨ امروزت خلوت است — برای افزودن کار روی «+ ثبت سریع» بزن",
                    style = TextStyle(fontSize = 12.sp, color = GlanceTheme.colors.onSurface),
                    modifier = GlanceModifier.clickable(actionStartActivity<MainActivity>())
                )
            } else {
                tasks.take(5).forEach { t ->
                    Row(
                        modifier = GlanceModifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                            .clickable(
                                actionRunCallback<CompleteWidgetTaskAction>(
                                    actionParametersOf(TASK_ID_PARAM to t.id)
                                )
                            ),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "○ ",
                            style = TextStyle(fontWeight = FontWeight.Bold, fontSize = 14.sp, color = GlanceTheme.colors.primary)
                        )
                        Text(
                            text = if (t.scheduledStart.isNotBlank()) "${JalaliDate.toPersianDigits(t.scheduledStart)} • ${t.title}" else t.title,
                            style = TextStyle(fontSize = 12.sp, color = GlanceTheme.colors.onSurface),
                            maxLines = 1,
                            modifier = GlanceModifier.defaultWeight()
                        )
                    }
                }
            }
        }
    }
}

class ZamanSazWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = ZamanSazWidget()
}
