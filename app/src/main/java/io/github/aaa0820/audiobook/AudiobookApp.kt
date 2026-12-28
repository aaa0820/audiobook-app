package io.github.aaa0820.audiobook

import android.app.Activity
import android.app.Application
import android.os.Bundle

class AudiobookApp : Application() {
    override fun onCreate() {
        super.onCreate()
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) {
                AppForeground.onStarted()
            }

            override fun onActivityStopped(activity: Activity) {
                AppForeground.onStopped()
            }

            override fun onActivityCreated(activity: Activity, state: Bundle?) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }
}

/**
 * App 前台状态（started 的 Activity 计数）：详情 pending 轮询在后台
 * 暂停发起下一轮、回到前台继续（元气约定）。默认 true，单测/无
 * Activity 场景不误暂停。
 */
object AppForeground {
    @Volatile
    var isForeground: Boolean = true
        private set

    private var startedCount = 0

    @Synchronized
    fun onStarted() {
        startedCount++
        isForeground = true
    }

    @Synchronized
    fun onStopped() {
        startedCount = (startedCount - 1).coerceAtLeast(0)
        if (startedCount == 0) isForeground = false
    }
}
