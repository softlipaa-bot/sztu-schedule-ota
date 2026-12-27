package com.sztu.schedule

import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.util.Log
import com.sztu.schedule.widget.ScheduleWidgetUpdater
import com.sztu.schedule.widget.WidgetRefreshScheduler

class ScheduleApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // 进程起来就挂上节次闹钟，并立刻重绘一次小组件
        try {
            ScheduleWidgetUpdater.updateAll(this)
            WidgetRefreshScheduler.scheduleNext(this)
        } catch (_: Exception) {
        }
        LegacyAttendanceCleanup.runOnce(this)
    }
}

/** 升级后只清理已下线模块的通知、渠道和独立偏好，不触碰教务和教学辅助系统。 */
internal object LegacyAttendanceCleanup {
    private const val DONE = "retired_watch_cleanup_v2"
    fun runOnce(context: Context) {
        val prefs = context.getSharedPreferences("sztu_cleanup", Context.MODE_PRIVATE)
        if (prefs.getBoolean(DONE, false)) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        try {
            manager.cancel(1001)
            manager.cancel(2102)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                manager.deleteNotificationChannel("sztu_watch")
                manager.deleteNotificationChannelGroup("sztu_watch")
                manager.deleteNotificationChannel("sztu_duifene_listen")
            }
            if (context.deleteSharedPreferences("sztu_duifene")) {
                prefs.edit().putBoolean(DONE, true).apply()
            }
        } catch (e: Exception) {
            Log.w("LegacyAttendanceCleanup", "Will retry cleanup on next launch", e)
        }
    }
}
