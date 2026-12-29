package com.xaytag.app

import android.app.Activity
import android.app.Application
import android.os.Bundle
import com.xaytag.app.data.Notes
import com.xaytag.app.data.Recorder
import com.xaytag.app.data.Reminders

/** Sichert, sobald man die App verlässt. */
class App : Application(), Application.ActivityLifecycleCallbacks {
    lateinit var notes: Notes
        private set
    lateinit var recorder: Recorder
        private set
    lateinit var reminders: Reminders
        private set
    /** Klaus ändert etwas, während eine Notiz offen sein kann: vorher sichern, danach neu lesen. */
    var beforeOutside: () -> Unit = {}
    var afterOutside: (String) -> Unit = {}
    private var visible = 0

    override fun onCreate() {
        super.onCreate()
        notes = Notes(this)
        recorder = Recorder(this, notes)
        reminders = Reminders(this, notes)
        notes.onChanged = reminders::plan
        notes.onLoaded = {
            recorder.recover()
            reminders.fire()
        }
        registerActivityLifecycleCallbacks(this)
    }

    override fun onActivityStarted(activity: Activity) {
        visible++
        notes.visible = true
    }

    override fun onActivityStopped(activity: Activity) {
        visible--
        notes.visible = visible > 0
        if (visible <= 0 && !activity.isChangingConfigurations) notes.backup()
    }

    override fun onActivityCreated(activity: Activity, state: Bundle?) {}
    override fun onActivityResumed(activity: Activity) {}
    override fun onActivityPaused(activity: Activity) {}
    override fun onActivitySaveInstanceState(activity: Activity, out: Bundle) {}
    override fun onActivityDestroyed(activity: Activity) {}
}
