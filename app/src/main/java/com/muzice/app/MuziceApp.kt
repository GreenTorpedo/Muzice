package com.muzice.app

import android.app.Application
import android.util.Log
import androidx.work.Configuration
import java.io.File

class MuziceApp : Application(), Configuration.Provider {

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().build()

    override fun onCreate() {
        super.onCreate()
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                File(filesDir, "muzice_crash.log").appendText(
                    "\n==== ${System.currentTimeMillis()} thread=${thread.name}\n" +
                        Log.getStackTraceString(throwable)
                )
            }
            previous?.uncaughtException(thread, throwable)
        }
    }
}
