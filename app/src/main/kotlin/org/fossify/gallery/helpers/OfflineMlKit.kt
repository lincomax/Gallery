package org.fossify.gallery.helpers

import android.content.ContentResolver
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.ServiceConnection
import com.google.mlkit.common.MlKit
import java.util.concurrent.Executor

/**
 * Starts ML Kit with a context that can't reach Google Play Services. ML Kit reports there which of its features got used and when, which works
 * without internet access of the app itself. It only does this in the background, so finding text works the same as on a phone without Play Services.
 */
object OfflineMlKit {
    private var isStarted = false

    @Synchronized
    fun start(context: Context) {
        if (!isStarted) {
            MlKit.initialize(OfflineContext(context.applicationContext))
            isStarted = true
        }
    }

    private class OfflineContext(context: Context) : ContextWrapper(context) {
        override fun getApplicationContext(): Context = this

        override fun bindService(service: Intent, connection: ServiceConnection, flags: Int) = false

        override fun bindService(service: Intent, flags: Int, executor: Executor, connection: ServiceConnection) = false

        // only used to ask Play Services where to connect to, this is the exception it expects when that isn't possible
        override fun getContentResolver(): ContentResolver = throw IllegalArgumentException("ML Kit works offline")
    }
}
