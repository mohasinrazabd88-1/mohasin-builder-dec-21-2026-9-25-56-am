package com.example.core

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class ActiveBuildState(
    val isActive: Boolean = false,
    val projectId: Long = 0L,
    val buildId: Long = 0L,
    val projectName: String = "",
    val statusText: String = "",
    val progressDone: Int = 0,
    val progressTotal: Int = 0
)

/**
 * Foreground service that runs STRICTLY while an APK/AAB build pipeline is active so Android
 * does not kill the app during upload or GitHub Actions compilation. Stops itself immediately
 * once the build finishes, fails, or is stopped by the user.
 */
class BuildMonitorService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannels(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val projectId = intent.getLongExtra(EXTRA_PROJECT_ID, 0L)
                val buildId = intent.getLongExtra(EXTRA_BUILD_ID, 0L)
                val projectName = intent.getStringExtra(EXTRA_PROJECT_NAME).orEmpty().ifBlank { "Android App" }
                val message = intent.getStringExtra(EXTRA_MESSAGE).orEmpty().ifBlank { "Build running…" }
                val done = intent.getIntExtra(EXTRA_PROGRESS_DONE, 0)
                val total = intent.getIntExtra(EXTRA_PROGRESS_TOTAL, 0)

                _activeState.value = ActiveBuildState(
                    isActive = true,
                    projectId = projectId,
                    buildId = buildId,
                    projectName = projectName,
                    statusText = message,
                    progressDone = done,
                    progressTotal = total
                )

                val notification = buildOngoingNotification(projectName, message, done, total)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    startForeground(
                        ONGOING_NOTIFICATION_ID,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                    )
                } else {
                    startForeground(ONGOING_NOTIFICATION_ID, notification)
                }
            }

            ACTION_UPDATE -> {
                if (!_activeState.value.isActive) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                val current = _activeState.value
                val projectName = intent.getStringExtra(EXTRA_PROJECT_NAME).orEmpty().ifBlank { current.projectName }
                val message = intent.getStringExtra(EXTRA_MESSAGE).orEmpty().ifBlank { current.statusText }
                val done = intent.getIntExtra(EXTRA_PROGRESS_DONE, 0)
                val total = intent.getIntExtra(EXTRA_PROGRESS_TOTAL, 0)

                _activeState.value = current.copy(
                    projectName = projectName,
                    statusText = message,
                    progressDone = done,
                    progressTotal = total
                )

                val nm = getSystemService(NotificationManager::class.java)
                nm?.notify(ONGOING_NOTIFICATION_ID, buildOngoingNotification(projectName, message, done, total))
            }

            ACTION_FINISH -> {
                val projectName = intent.getStringExtra(EXTRA_PROJECT_NAME).orEmpty()
                    .ifBlank { _activeState.value.projectName }
                    .ifBlank { "Android App" }
                val success = intent.getBooleanExtra(EXTRA_SUCCESS, false)
                val message = intent.getStringExtra(EXTRA_MESSAGE).orEmpty()
                    .ifBlank { if (success) "APK/AAB ready to download!" else "Build failed." }
                val postResult = intent.getBooleanExtra(EXTRA_POST_RESULT, true)

                _activeState.value = ActiveBuildState()
                stopForeground(STOP_FOREGROUND_REMOVE)
                if (postResult) {
                    postCompletionNotification(projectName, success, message)
                }
                stopSelf()
            }

            ACTION_STOP -> {
                _activeState.value = ActiveBuildState()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        _activeState.value = ActiveBuildState()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        _activeState.value = ActiveBuildState()
        super.onDestroy()
    }

    private fun buildOngoingNotification(
        projectName: String,
        message: String,
        done: Int,
        total: Int
    ): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            100,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, BuildMonitorService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPending = PendingIntent.getService(
            this,
            101,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(this, CHANNEL_ONGOING_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Building: $projectName")
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openPending)
            .addAction(0, "Stop", stopPending)

        if (total > 0 && done in 0..total) {
            builder.setProgress(total, done, false)
        } else {
            builder.setProgress(0, 0, true)
        }
        return builder.build()
    }

    private fun postCompletionNotification(
        projectName: String,
        success: Boolean,
        message: String
    ) {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            102,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(this, CHANNEL_RESULT_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(
                if (success) "Build Succeeded: $projectName" else "Build Failed: $projectName"
            )
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(openPending)
            .build()

        runCatching {
            val nm = getSystemService(NotificationManager::class.java)
            nm?.notify(RESULT_NOTIFICATION_ID, notification)
        }
    }

    companion object {
        private const val CHANNEL_ONGOING_ID = "mohasin_build_ongoing"
        private const val CHANNEL_RESULT_ID = "mohasin_build_result"
        private const val ONGOING_NOTIFICATION_ID = 7001
        private const val RESULT_NOTIFICATION_ID = 7002

        private const val ACTION_START = "com.example.action.BUILD_MONITOR_START"
        private const val ACTION_UPDATE = "com.example.action.BUILD_MONITOR_UPDATE"
        private const val ACTION_FINISH = "com.example.action.BUILD_MONITOR_FINISH"
        private const val ACTION_STOP = "com.example.action.BUILD_MONITOR_STOP"

        private const val EXTRA_PROJECT_ID = "project_id"
        private const val EXTRA_BUILD_ID = "build_id"
        private const val EXTRA_PROJECT_NAME = "project_name"
        private const val EXTRA_MESSAGE = "message"
        private const val EXTRA_PROGRESS_DONE = "progress_done"
        private const val EXTRA_PROGRESS_TOTAL = "progress_total"
        private const val EXTRA_SUCCESS = "success"
        private const val EXTRA_POST_RESULT = "post_result"

        private val _activeState = MutableStateFlow(ActiveBuildState())
        val activeState: StateFlow<ActiveBuildState> = _activeState.asStateFlow()

        private fun ensureChannels(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val nm = context.getSystemService(NotificationManager::class.java) ?: return
                if (nm.getNotificationChannel(CHANNEL_ONGOING_ID) == null) {
                    nm.createNotificationChannel(
                        NotificationChannel(
                            CHANNEL_ONGOING_ID,
                            "Active Build Status",
                            NotificationManager.IMPORTANCE_LOW
                        ).apply {
                            description = "Shows background progress while compiling APK/AAB"
                            setShowBadge(false)
                        }
                    )
                }
                if (nm.getNotificationChannel(CHANNEL_RESULT_ID) == null) {
                    nm.createNotificationChannel(
                        NotificationChannel(
                            CHANNEL_RESULT_ID,
                            "Build Results",
                            NotificationManager.IMPORTANCE_DEFAULT
                        ).apply {
                            description = "Notifies when a build succeeds or fails"
                        }
                    )
                }
            }
        }

        fun start(
            context: Context,
            projectId: Long,
            buildId: Long,
            projectName: String,
            message: String
        ) {
            val intent = Intent(context, BuildMonitorService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_PROJECT_ID, projectId)
                putExtra(EXTRA_BUILD_ID, buildId)
                putExtra(EXTRA_PROJECT_NAME, projectName)
                putExtra(EXTRA_MESSAGE, message)
            }
            runCatching {
                ContextCompat.startForegroundService(context, intent)
            }
        }

        fun updateProgress(
            context: Context,
            projectName: String,
            message: String,
            done: Int = 0,
            total: Int = 0
        ) {
            if (!_activeState.value.isActive) return
            val intent = Intent(context, BuildMonitorService::class.java).apply {
                action = ACTION_UPDATE
                putExtra(EXTRA_PROJECT_NAME, projectName)
                putExtra(EXTRA_MESSAGE, message)
                putExtra(EXTRA_PROGRESS_DONE, done)
                putExtra(EXTRA_PROGRESS_TOTAL, total)
            }
            runCatching {
                context.startService(intent)
            }
        }

        fun finish(
            context: Context,
            projectName: String,
            success: Boolean,
            message: String,
            postResultNotification: Boolean = true
        ) {
            if (!_activeState.value.isActive) return
            val intent = Intent(context, BuildMonitorService::class.java).apply {
                action = ACTION_FINISH
                putExtra(EXTRA_PROJECT_NAME, projectName)
                putExtra(EXTRA_SUCCESS, success)
                putExtra(EXTRA_MESSAGE, message)
                putExtra(EXTRA_POST_RESULT, postResultNotification)
            }
            runCatching {
                context.startService(intent)
            }
        }
    }
}
