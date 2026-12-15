package com.smartnotes.app

import android.content.Context

object WidgetUpdater {
    fun refreshAll(context: Context) {
        TasksWidgetProvider.updateAll(context)
        AiBriefWidgetProvider.updateAll(context)
        QuickCaptureWidgetProvider.updateAll(context)
    }
}
