package com.bratai.assistant.ui

import android.app.Activity
import android.app.Application
import android.os.Bundle

// hwui: экран мог получить колбэк (скачивание, прогрев голоса, распознавание)
// уже после onDestroy — обновление View у уничтоженного окна даёт гонку с hwui.
// Здесь одна проверка «экран жив» для всех экранов и запасная проверка через
// ActivityLifecycleCallbacks: даже если экран не переопределил onDestroy.
object UiCall {

    private val destroyed = HashSet<Any>()

    @Volatile private var hookInstalled = false

    fun install(application: Application?) {

        if (application == null || hookInstalled) return

        hookInstalled = true

        application.registerActivityLifecycleCallbacks(
            object : Application.ActivityLifecycleCallbacks {

                override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}

                override fun onActivityStarted(activity: Activity) {}

                override fun onActivityResumed(activity: Activity) {}

                override fun onActivityPaused(activity: Activity) {}

                override fun onActivityStopped(activity: Activity) {}

                override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}

                override fun onActivityDestroyed(activity: Activity) {
                    synchronized(destroyed) { destroyed.add(activity) }
                }
            }
        )
    }

    // Колбэки экранов без Application привязываются к живому окну сами.
    fun markDestroyed(activity: Activity) {
        markDestroyedKey(activity)
    }

    internal fun markDestroyedKey(key: Any) {
        synchronized(destroyed) { destroyed.add(key) }
    }

    fun alive(activity: Activity): Boolean =
        alive(activity.isFinishing, activity.isDestroyed, activity)

    // Чистая часть правила — проверяется JVM-тестом без android-стабов.
    fun alive(finishing: Boolean, destroyedFlag: Boolean, key: Any?): Boolean {

        if (finishing) return false

        if (destroyedFlag) return false

        return synchronized(destroyed) { key == null || !destroyed.contains(key) }
    }

    // Главный на весь проект путь: отрисовать что-то после колбэка.
    fun call(activity: Activity, block: () -> Unit) {
        activity.runOnUiThread {
            if (alive(activity)) block()
        }
    }
}