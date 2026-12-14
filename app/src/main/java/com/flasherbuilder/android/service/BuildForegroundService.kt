package com.flasherbuilder.android.service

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
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.flasherbuilder.android.MainActivity
import com.flasherbuilder.android.python.LogCallback
import com.flasherbuilder.android.python.PythonBackend
import java.io.File
import java.util.concurrent.Executors

class BuildForegroundService : Service() {

    private val executor = Executors.newSingleThreadExecutor()
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CANCEL -> {
                val cancelFile = File(cacheDir, CANCEL_FILENAME)
                cancelFile.writeText("cancel")
                BuildStateHolder.appendLog("[UI] Đã gửi tín hiệu hủy tiến trình...")
                return START_NOT_STICKY
            }
            ACTION_RUN -> {
                val taskAction = intent.getStringExtra(EXTRA_TASK_ACTION) ?: return START_NOT_STICKY
                val paramsJson = intent.getStringExtra(EXTRA_PARAMS_JSON) ?: "{}"
                startForegroundWithNotification("Đang chạy: $taskAction")
                acquireWakeLock()

                val cancelFile = File(cacheDir, CANCEL_FILENAME)
                if (cancelFile.exists()) cancelFile.delete()

                BuildStateHolder.startJob(taskAction)

                executor.execute {
                    try {
                        val result = PythonBackend.runTask(
                            context = applicationContext,
                            action = taskAction,
                            paramsJson = paramsJson,
                            cancelFilePath = cancelFile.absolutePath,
                            callback = object : LogCallback {
                                override fun onLog(line: String) {
                                    BuildStateHolder.appendLog(line)
                                }
                            },
                        )
                        when (result.status) {
                            "success" -> BuildStateHolder.finishJob(
                                JobStatus.SUCCESS,
                                "Hoàn tất tác vụ: $taskAction",
                            )
                            "cancelled" -> BuildStateHolder.finishJob(
                                JobStatus.CANCELLED,
                                result.message.ifBlank { "Đã hủy tác vụ." },
                            )
                            else -> BuildStateHolder.finishJob(
                                JobStatus.ERROR,
                                result.message.ifBlank { "Tác vụ thất bại (mã ${result.code})." },
                            )
                        }
                    } catch (e: Throwable) {
                        BuildStateHolder.appendLog("[EXCEPTION] ${e.message}")
                        BuildStateHolder.finishJob(
                            JobStatus.ERROR,
                            e.message ?: "Lỗi không xác định.",
                        )
                    } finally {
                        if (cancelFile.exists()) cancelFile.delete()
                        releaseWakeLock()
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf(startId)
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun startForegroundWithNotification(text: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Flasher Builder Tasks",
            NotificationManager.IMPORTANCE_LOW,
        )
        nm.createNotificationChannel(channel)

        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Flasher Builder")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setOngoing(true)
            .setContentIntent(openIntent)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun acquireWakeLock() {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "FlasherBuilder::BuildWakeLock")
            .apply { acquire(2 * 60 * 60 * 1000L) }
    }

    private fun releaseWakeLock() {
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
    }

    override fun onDestroy() {
        releaseWakeLock()
        executor.shutdownNow()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "flasher_builder_jobs"
        private const val NOTIFICATION_ID = 1001
        private const val CANCEL_FILENAME = "cancel.flag"

        const val ACTION_RUN = "com.flasherbuilder.android.ACTION_RUN"
        const val ACTION_CANCEL = "com.flasherbuilder.android.ACTION_CANCEL"
        const val EXTRA_TASK_ACTION = "task_action"
        const val EXTRA_PARAMS_JSON = "params_json"

        fun startTask(context: Context, action: String, paramsJson: String) {
            val intent = Intent(context, BuildForegroundService::class.java).apply {
                this.action = ACTION_RUN
                putExtra(EXTRA_TASK_ACTION, action)
                putExtra(EXTRA_PARAMS_JSON, paramsJson)
            }
            context.startForegroundService(intent)
        }

        fun cancelTask(context: Context) {
            val intent = Intent(context, BuildForegroundService::class.java).apply {
                this.action = ACTION_CANCEL
            }
            context.startService(intent)
        }
    }
}
