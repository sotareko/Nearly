package com.melnikgames.rave
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.res.Configuration
data class WidgetBox(val w: Int, val h: Int)
object WidgetSizing {
    fun box(context: Context, manager: AppWidgetManager, id: Int): WidgetBox {
        val o = manager.getAppWidgetOptions(id)
        val land = context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val minW = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0)
        val maxW = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 0)
        val minH = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0)
        val maxH = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0)
        var w = if (land) maxW else minW
        var h = if (land) minH else maxH
        if (w <= 0) w = maxOf(minW, maxW)
        if (h <= 0) h = maxOf(minH, maxH)
        if (w <= 0) w = 110
        if (h <= 0) h = 110
        return WidgetBox(w, h)
    }
}
