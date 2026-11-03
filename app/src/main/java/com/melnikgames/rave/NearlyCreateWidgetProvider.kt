package com.melnikgames.rave
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
class NearlyCreateWidgetProvider : AppWidgetProvider() {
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
            val tw = w - (h - 16f) - 82f
            val isWide = w >= h * 1.4f && tw >= 76f
            val isBig = !isWide && w >= 130f && h >= 150f
            val views: RemoteViews = when {
                isWide -> RemoteViews(context.packageName, R.layout.widget_create_wide).apply {
                    val title = minOf(h * 0.26f, tw / 7.6f).coerceIn(10f, 20f)
                    val sub = minOf(title * 0.68f, tw / 15.5f).coerceIn(8f, 12f)
                    val showSub = h >= 54f && tw >= 124f
                    setTextViewTextSize(R.id.widget_title, TypedValue.COMPLEX_UNIT_SP, title)
                    setTextViewTextSize(R.id.widget_sub, TypedValue.COMPLEX_UNIT_SP, sub)
                    setViewVisibility(R.id.widget_sub, if (showSub) View.VISIBLE else View.GONE)
                }
                isBig -> RemoteViews(context.packageName, R.layout.widget_create_big).apply {
                    val title = minOf((w - 28f) / 7.6f, 6f + h * 0.08f).coerceIn(12f, 28f)
                    val sub = (title * 0.62f).coerceIn(10f, 15f)
                    val showSub = h >= 170f
                    setTextViewTextSize(R.id.widget_title, TypedValue.COMPLEX_UNIT_SP, title)
                    setTextViewTextSize(R.id.widget_sub, TypedValue.COMPLEX_UNIT_SP, sub)
                    setViewVisibility(R.id.widget_sub, if (showSub) View.VISIBLE else View.GONE)
                }
                else -> RemoteViews(context.packageName, R.layout.widget_create_small)
            }
            val intent = Intent(context, ImportActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            val pi = PendingIntent.getActivity(
                context, 4242, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(android.R.id.background, pi)
            views.setOnClickPendingIntent(R.id.widget_btn, pi)
            manager.updateAppWidget(id, views)
        }
    }
}
