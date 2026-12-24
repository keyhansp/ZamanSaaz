package ir.zamansaz.pro.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.*
import androidx.glance.appwidget.*
import androidx.glance.layout.*
import androidx.glance.text.*
import ir.zamansaz.pro.util.JalaliDate

class ZamanSazWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        provideContent {
            GlanceTheme {
                WidgetContent()
            }
        }
    }

    @Composable
    private fun WidgetContent() {
        Column(
            modifier = GlanceModifier
                .fillMaxSize()
                .background(GlanceTheme.colors.surface)
                .padding(14.dp)
        ) {
            Text(
                text = "زمان‌ساز پرو",
                style = TextStyle(fontWeight = FontWeight.Bold, fontSize = 15.sp, color = GlanceTheme.colors.primary)
            )
            Spacer(modifier = GlanceModifier.height(4.dp))
            Text(
                text = JalaliDate.todayFormatted(),
                style = TextStyle(fontSize = 12.sp, color = GlanceTheme.colors.secondary)
            )
            Spacer(modifier = GlanceModifier.height(8.dp))
            Text(
                text = "🐸 روی قورباغه امروز تمرکز کن • بافر ۳۰٪ را حفظ کن",
                style = TextStyle(fontSize = 12.sp, color = GlanceTheme.colors.onSurface)
            )
        }
    }
}

class ZamanSazWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = ZamanSazWidget()
}
