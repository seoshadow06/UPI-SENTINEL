package com.example.upisentinel

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.RemoteViews
import android.widget.Toast

class PanicWidgetProvider : AppWidgetProvider() {

    companion object {
        const val PANIC_TOGGLE_ACTION = "com.example.upisentinel.PANIC_TOGGLE_ACTION"

        internal fun updateAllWidgets(context: Context) {
            val appWidgetManager = AppWidgetManager.getInstance(context)
            val componentName = ComponentName(context, PanicWidgetProvider::class.java)
            val appWidgetIds = appWidgetManager.getAppWidgetIds(componentName)
            for (appWidgetId in appWidgetIds) {
                updateAppWidget(context, appWidgetManager, appWidgetId)
            }
        }

        private fun updateAppWidget(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int) {
            val views = RemoteViews(context.packageName, R.layout.panic_widget)
            val intent = Intent(context, PanicWidgetProvider::class.java).apply {
                action = PANIC_TOGGLE_ACTION
            }
            val pendingIntentFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
            val pendingIntent = PendingIntent.getBroadcast(context, 0, intent, pendingIntentFlags)
            views.setOnClickPendingIntent(R.id.btn_panic, pendingIntent)

            val prefs = context.getSharedPreferences("upi_sentinel", Context.MODE_PRIVATE)
            val isPanicMode = prefs.getBoolean("panic_mode_enabled", false)

            if (isPanicMode) {
                views.setInt(R.id.btn_panic, "setBackgroundResource", R.drawable.panic_button_red)
                views.setTextViewText(R.id.btn_panic, "PANIC")
            } else {
                views.setInt(R.id.btn_panic, "setBackgroundResource", R.drawable.panic_button_green)
                views.setTextViewText(R.id.btn_panic, "SAFE")
            }
            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        for (appWidgetId in appWidgetIds) {
            updateAppWidget(context, appWidgetManager, appWidgetId)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == PANIC_TOGGLE_ACTION) {
            val prefs = context.getSharedPreferences("upi_sentinel", Context.MODE_PRIVATE)
            val isPanicMode = prefs.getBoolean("panic_mode_enabled", false)

            if (isPanicMode) {
                // If in panic, tapping widget should open settings to deactivate
                val mainActivityIntent = Intent(context, MainActivity::class.java)
                mainActivityIntent.flags = Intent.FLAG_ACTIVITY_NEW_TASK
                context.startActivity(mainActivityIntent)
            } else {
                // If not in panic, activate immediately
                prefs.edit().apply {
                    putBoolean("panic_mode_enabled", true)
                    remove("known_payees")
                    remove("last_txn_timestamp")
                    apply()
                }
                Toast.makeText(context, "Panic Mode Activated", Toast.LENGTH_SHORT).show()
                updateAllWidgets(context)
            }
        }
    }
}