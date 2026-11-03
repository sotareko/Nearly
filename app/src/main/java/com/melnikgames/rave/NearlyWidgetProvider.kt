package com.melnikgames.rave
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.os.Bundle
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
class NearlyWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        for (id in appWidgetIds) update(context, appWidgetManager, id)
    }
    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        update(context, appWidgetManager, appWidgetId)
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
    }
    companion object {
        fun update(context: Context, manager: AppWidgetManager, id: Int) {
            val b = WidgetSizing.box(context, manager, id)
            val w = b.w.toFloat()
            val h = b.h.toFloat()
            val tw = w - h - 40f
            val isWide = w >= h * 1.35f && tw >= 64f
            val isSmall = !isWide && (w < 84f || h < 84f)
            val views: RemoteViews = when {
                isWide -> RemoteViews(context.packageName, R.layout.widget_rave_wide).apply {
                    val title = minOf(h * 0.34f, tw / 3.9f).coerceIn(12f, 40f)
                    val sub = minOf(title * 0.42f, tw / 7.5f).coerceIn(8f, 13f)
                    val showSub = h >= 56f && tw >= 100f
                    setTextViewTextSize(R.id.widget_text, TypedValue.COMPLEX_UNIT_SP, title)
                    setTextViewTextSize(R.id.widget_sub, TypedValue.COMPLEX_UNIT_SP, sub)
                    setViewVisibility(R.id.widget_sub, if (showSub) View.VISIBLE else View.GONE)
                }
                isSmall -> RemoteViews(context.packageName, R.layout.widget_rave_small)
                else -> RemoteViews(context.packageName, R.layout.widget_rave_tall).apply {
                    val title = minOf((w - 24f) / 3.9f, h * 0.16f).coerceIn(10f, 36f)
                    val sub = minOf(title * 0.42f, (w - 24f) / 8.5f).coerceIn(8f, 14f)
                    val showSub = h >= 150f && w >= 110f
                    val showEq = h >= 120f
                    setTextViewTextSize(R.id.widget_text, TypedValue.COMPLEX_UNIT_SP, title)
                    setTextViewTextSize(R.id.widget_sub, TypedValue.COMPLEX_UNIT_SP, sub)
                    setViewVisibility(R.id.widget_sub, if (showSub) View.VISIBLE else View.GONE)
                    setViewVisibility(R.id.widget_eq, if (showEq) View.VISIBLE else View.GONE)
                }
            }
            val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)
            if (launch != null) {
                val pi = PendingIntent.getActivity(
                    context, 0, launch,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                views.setOnClickPendingIntent(android.R.id.background, pi)
            }
            manager.updateAppWidget(id, views)
        }
    }
}
