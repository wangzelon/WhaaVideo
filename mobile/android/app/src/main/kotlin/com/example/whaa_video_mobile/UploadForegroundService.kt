package com.example.whaa_video_mobile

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
import android.os.SystemClock
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * Keeps a multipart upload alive after the user leaves the Flutter activity.
 *
 * Android freely freezes or kills background network work that is not tied to a
 * foreground service. This service posts a persistent notification, streams the
 * cached file to POST /files, and reports the HTTP outcome back to MainActivity.
 */
class UploadForegroundService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null || intent.action != ACTION_UPLOAD) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        if (!running.compareAndSet(false, true)) {
            return START_NOT_STICKY
        }

        val uploadUrl = intent.getStringExtra(EXTRA_URL).orEmpty()
        val token = intent.getStringExtra(EXTRA_TOKEN).orEmpty()
        val filePath = intent.getStringExtra(EXTRA_FILE_PATH).orEmpty()
        val filename = intent.getStringExtra(EXTRA_FILENAME).orEmpty()
        val directoryId = intent.getStringExtra(EXTRA_DIRECTORY_ID)

        ensureChannel()
        enterForeground(
            buildNotification(
                title = "正在上传",
                text = filename.ifEmpty { "文件" },
                progress = 0,
                indeterminate = true,
            )
        )

        thread(name = "whaa-upload", isDaemon = true) {
            try {
                val outcome = performUpload(
                    uploadUrl = uploadUrl,
                    token = token,
                    filePath = filePath,
                    filename = filename,
                    directoryId = directoryId,
                )
                finishWith(outcome)
            } catch (error: Exception) {
                finishWith(
                    UploadOutcome(
                        ok = false,
                        statusCode = null,
                        body = null,
                        errorMessage = userMessage(error),
                    )
                )
            } finally {
                running.set(false)
                stopForeground(STOP_FOREGROUND_DETACH)
                stopSelf(startId)
            }
        }
        return START_NOT_STICKY
    }

    private fun enterForeground(notification: Notification) {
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

    private fun finishWith(outcome: UploadOutcome) {
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(
            NOTIFICATION_ID,
            buildNotification(
                title = if (outcome.ok) "上传完成" else "上传失败",
                text = outcome.notificationText(),
                progress = if (outcome.ok) 100 else 0,
                indeterminate = false,
                ongoing = false,
            ),
        )
        listener?.onFinished(outcome)
    }

    private fun performUpload(
        uploadUrl: String,
        token: String,
        filePath: String,
        filename: String,
        directoryId: String?,
    ): UploadOutcome {
        if (uploadUrl.isEmpty() || token.isEmpty() || filePath.isEmpty() || filename.isEmpty()) {
            return UploadOutcome(false, null, null, "缺少上传参数")
        }
        val file = File(filePath)
        if (!file.isFile) {
            return UploadOutcome(false, null, null, "找不到要上传的文件")
        }

        val boundary = "WhaaBoundary${System.currentTimeMillis()}"
        val crlf = "\r\n"
        val charset = StandardCharsets.UTF_8

        val preamble = StringBuilder()
        if (!directoryId.isNullOrEmpty()) {
            preamble.append("--").append(boundary).append(crlf)
            preamble.append("Content-Disposition: form-data; name=\"directoryId\"")
                .append(crlf).append(crlf)
            preamble.append(directoryId).append(crlf)
        }
        preamble.append("--").append(boundary).append(crlf)
        preamble.append(
            "Content-Disposition: form-data; name=\"file\"; filename=\"" +
                escapeFilename(filename) + "\""
        ).append(crlf)
        preamble.append("Content-Type: application/octet-stream").append(crlf).append(crlf)

        val preambleBytes = preamble.toString().toByteArray(charset)
        val epilogueBytes = (crlf + "--" + boundary + "--" + crlf).toByteArray(charset)
        val totalBytes = preambleBytes.size.toLong() + file.length() + epilogueBytes.size.toLong()

        val connection = (URL(uploadUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = 30_000
            readTimeout = 60 * 60 * 1000
            doOutput = true
            requestMethod = "POST"
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            setRequestProperty("Connection", "Keep-Alive")
            setFixedLengthStreamingMode(totalBytes)
        }

        try {
            DataOutputStream(connection.outputStream).use { output ->
                var sent = 0L
                output.write(preambleBytes)
                sent += preambleBytes.size
                publishProgress(filename, sent, totalBytes)

                FileInputStream(file).use { input ->
                    val buffer = ByteArray(64 * 1024)
                    var lastPublishAt = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        sent += read
                        val now = SystemClock.elapsedRealtime()
                        if (now - lastPublishAt >= 500L) {
                            publishProgress(filename, sent, totalBytes)
                            lastPublishAt = now
                        }
                    }
                }

                output.write(epilogueBytes)
                sent += epilogueBytes.size
                publishProgress(filename, sent, totalBytes)
                output.flush()
            }

            val status = connection.responseCode
            val stream = if (status in 200..299) {
                connection.inputStream
            } else {
                connection.errorStream ?: connection.inputStream
            }
            val body = stream?.bufferedReader(charset)?.use { it.readText() }.orEmpty()
            return if (status in 200..299) {
                UploadOutcome(true, status, body, null)
            } else {
                UploadOutcome(
                    ok = false,
                    statusCode = status,
                    body = body,
                    errorMessage = messageForStatus(status),
                )
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun publishProgress(filename: String, sent: Long, total: Long) {
        val percent = if (total <= 0L) 0 else ((sent * 100L) / total).toInt().coerceIn(0, 100)
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(
            NOTIFICATION_ID,
            buildNotification(
                title = "正在上传 $percent%",
                text = filename,
                progress = percent,
                indeterminate = false,
            ),
        )
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "文件上传",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "大文件上传时保持连接"
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(
        title: String,
        text: String,
        progress: Int,
        indeterminate: Boolean,
        ongoing: Boolean = true,
    ): Notification {
        val launch = packageManager.getLaunchIntentForPackage(packageName)
        val contentIntent = if (launch == null) {
            null
        } else {
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    PendingIntent.FLAG_IMMUTABLE
                } else {
                    0
                }
            PendingIntent.getActivity(this, 0, launch, flags)
        }

        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }

        builder
            .setContentTitle(title)
            .setContentText(text)
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setOnlyAlertOnce(true)
            .setOngoing(ongoing)
            .setContentIntent(contentIntent)

        if (ongoing || progress in 1..99) {
            builder.setProgress(100, progress, indeterminate)
        } else {
            builder.setProgress(0, 0, false)
        }

        @Suppress("DEPRECATION")
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            builder.setPriority(Notification.PRIORITY_LOW)
        }

        return builder.build()
    }

    private fun escapeFilename(name: String): String =
        name.replace("\\", "_").replace("\"", "_")

    private fun userMessage(error: Exception): String {
        val message = error.message.orEmpty()
        return when {
            message.contains("timeout", ignoreCase = true) -> "上传超时，请检查网络后重试"
            message.contains("Unable to resolve host", ignoreCase = true) ->
                "无法连接服务器，请稍后重试"
            message.contains("failed to connect", ignoreCase = true) ->
                "无法连接服务器，请稍后重试"
            message.contains("Connection reset", ignoreCase = true) ->
                "无法连接服务器，请稍后重试"
            else -> "无法连接服务器，请稍后重试"
        }
    }

    private fun messageForStatus(statusCode: Int): String = when (statusCode) {
        401 -> "登录已过期，请重新登录"
        403 -> "当前账号无权执行此操作"
        404 -> "找不到对应的内容"
        409 -> "服务器拒绝了这次操作"
        413 -> "文件太大，服务器拒绝接收"
        else -> "请求失败（$statusCode）"
    }

    companion object {
        const val ACTION_UPLOAD = "com.example.whaa_video_mobile.action.UPLOAD"
        const val EXTRA_URL = "url"
        const val EXTRA_TOKEN = "token"
        const val EXTRA_FILE_PATH = "filePath"
        const val EXTRA_FILENAME = "filename"
        const val EXTRA_DIRECTORY_ID = "directoryId"

        private const val CHANNEL_ID = "whaa_uploads"
        private const val NOTIFICATION_ID = 0x57485550

        private val running = AtomicBoolean(false)

        @Volatile
        var listener: Listener? = null

        fun isRunning(): Boolean = running.get()

        fun start(
            context: Context,
            uploadUrl: String,
            token: String,
            filePath: String,
            filename: String,
            directoryId: String?,
        ) {
            val intent = Intent(context, UploadForegroundService::class.java).apply {
                action = ACTION_UPLOAD
                putExtra(EXTRA_URL, uploadUrl)
                putExtra(EXTRA_TOKEN, token)
                putExtra(EXTRA_FILE_PATH, filePath)
                putExtra(EXTRA_FILENAME, filename)
                if (!directoryId.isNullOrEmpty()) {
                    putExtra(EXTRA_DIRECTORY_ID, directoryId)
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }

    fun interface Listener {
        fun onFinished(outcome: UploadOutcome)
    }
}

data class UploadOutcome(
    val ok: Boolean,
    val statusCode: Int?,
    val body: String?,
    val errorMessage: String?,
) {
    fun notificationText(): String = when {
        ok -> "文件已入库"
        !errorMessage.isNullOrEmpty() -> errorMessage!!
        else -> "请稍后重试"
    }

    fun toChannelMap(): Map<String, Any?> = mapOf(
        "ok" to ok,
        "statusCode" to statusCode,
        "body" to body,
        "errorMessage" to errorMessage,
    )
}
