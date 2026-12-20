package com.matthewmccarty.neumes.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.text.FontFamily
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.color.ColorProvider as DayNightColorProvider
import androidx.glance.unit.ColorProvider
import com.matthewmccarty.neumes.app.HoursApplication
import com.matthewmccarty.neumes.app.MainActivity
import com.matthewmccarty.neumes.core.LiturgicalDay
import com.matthewmccarty.neumes.core.LocalDay
import com.matthewmccarty.neumes.core.ObservanceTitle
import com.matthewmccarty.neumes.core.OfficeHour
import com.matthewmccarty.neumes.core.OfficeTradition
import com.matthewmccarty.neumes.core.SQLiteContentRepository
import com.matthewmccarty.neumes.core.SundialTimeMath
import com.matthewmccarty.neumes.model.AppDisplayMode
import com.matthewmccarty.neumes.model.Preferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * The Current Hour widget (`HoursWidget`): the day's rank and title, and the canonical hour of the moment, light by day
 * and dark for the night Hours under the Dynamic appearance. It is drawn again at each hour's beginning.
 */
class HoursWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val app = context.applicationContext as HoursApplication
        val preferences = app.preferences
        val tradition = OfficeTradition.fromRaw(preferences.string(Preferences.OFFICE_TRADITION)) ?: OfficeTradition.Roman1960
        val day = withContext(Dispatchers.IO) {
            runCatching {
                SQLiteContentRepository(app.editions.office(tradition), tradition).use { it.day(LocalDay.currentOfficeDay()) }
            }.getOrNull()
        }
        val hour = OfficeHour.current()
        val dark = when (AppDisplayMode.fromRaw(preferences.string(Preferences.APPEARANCE_MODE)) ?: AppDisplayMode.Dynamic) {
            AppDisplayMode.Dynamic -> SundialTimeMath.prefersDarkAppearance(hour)
            AppDisplayMode.System -> null
        }
        HoursWidgetUpdates.scheduleNext(context)
        provideContent {
            GlanceTheme { WidgetContent(day, hour, dark) }
        }
    }
}

@Composable
private fun WidgetContent(day: LiturgicalDay?, hour: OfficeHour, dark: Boolean?) {
    val background = when (dark) {
        true -> ColorProvider(Color.Black)
        false -> ColorProvider(Color.White)
        null -> GlanceTheme.colors.widgetBackground
    }
    val ink = when (dark) {
        true -> ColorProvider(Color(red = 0.85f, green = 0.84f, blue = 0.82f))
        false -> ColorProvider(Color.Black)
        null -> GlanceTheme.colors.onSurface
    }
    val lightRubric = Color(red = 0.68f, green = 0.12f, blue = 0.09f)
    val darkRubric = Color(red = 0.87f, green = 0.27f, blue = 0.20f)
    val rubric = when (dark) {
        true -> ColorProvider(darkRubric)
        false -> ColorProvider(lightRubric)
        null -> DayNightColorProvider(day = lightRubric, night = darkRubric)
    }
    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(background)
            .cornerRadius(24.dp)
            .padding(14.dp)
            .clickable(actionStartActivity<MainActivity>()),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        day?.rankLabel?.let {
            Text(it, style = TextStyle(color = rubric, fontSize = 11.sp, fontFamily = FontFamily.Serif), maxLines = 1)
        }
        day?.let {
            Text(
                ObservanceTitle.latin(it.titleLatin),
                style = TextStyle(color = ink, fontSize = 15.sp, fontFamily = FontFamily.Serif, textAlign = TextAlign.Center),
                maxLines = 3,
            )
        }
        Spacer(GlanceModifier.height(10.dp))
        Text(hour.latinName, style = TextStyle(color = rubric, fontSize = 20.sp, fontFamily = FontFamily.Serif))
        Text(hour.customaryTimeRange, style = TextStyle(color = ink, fontSize = 11.sp))
    }
}

class HoursWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = HoursWidget()
}

/**
 * Draws the widgets again as each canonical hour begins (`HoursTimelineProvider.transitionDates`). An inexact alarm
 * suffices: the hour changes within a few minutes of its time, and asks no leave for exact alarms.
 */
object HoursWidgetUpdates {
    private val transitionHours = listOf(0, 4, 6, 8, 10, 13, 16, 20)

    fun scheduleNext(context: Context) {
        val now = LocalDateTime.now()
        val next = (0..1).flatMap { offset ->
            transitionHours.map { now.toLocalDate().plusDays(offset.toLong()).atTime(it, 0) }
        }.first { it.isAfter(now) }
        val millis = next.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val alarms = context.getSystemService(AlarmManager::class.java)
        val intent = PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, HoursWidgetTick::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        alarms.set(AlarmManager.RTC, millis, intent)
    }

    suspend fun updateAll(context: Context) {
        if (GlanceAppWidgetManager(context).getGlanceIds(HoursWidget::class.java).isNotEmpty()) {
            HoursWidget().updateAll(context)
        }
    }
}

/** The alarm at an hour's beginning. */
class HoursWidgetTick : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                HoursWidgetUpdates.updateAll(context)
            } finally {
                pending.finish()
            }
        }
    }
}
