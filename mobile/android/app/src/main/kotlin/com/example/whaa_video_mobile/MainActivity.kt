package com.example.whaa_video_mobile

import android.Manifest
import android.app.Activity
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodChannel
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicReference

/**
 * Hosts the Flutter engine and the small platform bridge the library needs:
 * picking one local file for upload, saving a downloaded original where the
 * phone's file manager can reach it, and handing large uploads to a foreground
 * service so they survive leaving the app.
 *
 * The Dart side only ever hands over paths, so a large video is streamed
 * instead of being copied through the channel.
 */
class MainActivity : FlutterActivity() {

    private var pendingPick: MethodChannel.Result? = null
    private val pendingUpload = AtomicReference<MethodChannel.Result?>(null)
    private var deferredUploadArgs: Map<String, Any?>? = null

    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)
        MethodChannel(flutterEngine.dartExecutor.binaryMessenger, CHANNEL)
            .setMethodCallHandler { call, result ->
                when (call.method) {
                    "pick" -> startPick(result)
                    "temporaryPath" -> result.success(
                        temporaryPath(call.argument<String>("name")).absolutePath
                    )
                    "save" -> save(
                        call.argument<String>("path"),
                        call.argument<String>("name"),
                        result
                    )
                    "discard" -> {
                        discard(call.argument<String>("path"))
                        result.success(null)
                    }
                    "uploadInBackground" -> startBackgroundUpload(
                        url = call.argument<String>("url"),
                        token = call.argument<String>("token"),
                        filePath = call.argument<String>("filePath"),
                        filename = call.argument<String>("filename"),
                        directoryId = call.argument<String>("directoryId"),
                        result = result,
                    )
                    else -> result.notImplemented()
                }
            }
    }

    private fun startBackgroundUpload(
        url: String?,
        token: String?,
        filePath: String?,
        filename: String?,
        directoryId: String?,
        result: MethodChannel.Result,
    ) {
        if (url.isNullOrEmpty() || token.isNullOrEmpty() ||
            filePath.isNullOrEmpty() || filename.isNullOrEmpty()
        ) {
            result.error("bad_arguments", "缺少上传参数", null)
            return
        }
        if (UploadForegroundService.isRunning() || pendingUpload.get() != null) {
            result.error("busy", "已有文件正在上传", null)
            return
        }
        if (!pendingUpload.compareAndSet(null, result)) {
            result.error("busy", "已有文件正在上传", null)
            return
        }

        val args = mapOf(
            "url" to url,
            "token" to token,
            "filePath" to filePath,
            "filename" to filename,
            "directoryId" to directoryId,
        )

        if (needsNotificationPermission()) {
            deferredUploadArgs = args
            requestPermissions(
                arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                NOTIFICATION_PERMISSION_REQUEST,
            )
            return
        }

        launchUploadService(args)
    }

    private fun needsNotificationPermission(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
        return checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
    }

    private fun launchUploadService(args: Map<String, Any?>) {
        UploadForegroundService.listener = UploadForegroundService.Listener { outcome ->
            runOnUiThread {
                val waiting = pendingUpload.getAndSet(null)
                UploadForegroundService.listener = null
                if (waiting == null) return@runOnUiThread
                try {
                    waiting.success(outcome.toChannelMap())
                } catch (_: Exception) {
                    // Flutter engine may already be gone; the notification still
                    // tells the user whether the upload finished.
                }
            }
        }
        try {
            UploadForegroundService.start(
                context = this,
                uploadUrl = args["url"] as String,
                token = args["token"] as String,
                filePath = args["filePath"] as String,
                filename = args["filename"] as String,
                directoryId = args["directoryId"] as String?,
            )
        } catch (error: Exception) {
            UploadForegroundService.listener = null
            val waiting = pendingUpload.getAndSet(null)
            waiting?.error("upload_failed", "无法开始后台上传", null)
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != NOTIFICATION_PERMISSION_REQUEST) return
        val args = deferredUploadArgs
        deferredUploadArgs = null
        if (args == null) return
        // Foreground service still runs without the permission; the OS may hide
        // the notification, but the upload itself continues.
        launchUploadService(args)
    }

    private fun startPick(result: MethodChannel.Result) {
        if (pendingPick != null) {
            result.error("busy", "已经有一个文件选择正在进行", null)
            return
        }
        pendingPick = result
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        try {
            startActivityForResult(intent, PICK_REQUEST)
        } catch (exception: Exception) {
            pendingPick = null
            result.error("unavailable", "这台设备没有可用的文件选择器", null)
        }
    }

    @Deprecated("The single-screen file picker still reports through onActivityResult")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != PICK_REQUEST) return
        val result = pendingPick ?: return
        pendingPick = null
        val uri = data?.data
        if (resultCode != Activity.RESULT_OK || uri == null) {
            result.success(null)
            return
        }
        Thread {
            try {
                val file = copyToCache(uri)
                runOnUiThread {
                    result.success(mapOf("name" to file.name, "path" to file.absolutePath))
                }
            } catch (exception: Exception) {
                runOnUiThread { result.error("pick_failed", "没有读到这个文件", null) }
            }
        }.start()
    }

    private fun save(path: String?, name: String?, result: MethodChannel.Result) {
        if (path.isNullOrEmpty() || name.isNullOrEmpty()) {
            result.error("bad_arguments", "缺少要保存的文件", null)
            return
        }
        Thread {
            try {
                val location = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    saveToDownloads(path, name)
                } else {
                    saveToAppDownloads(path, name)
                }
                runOnUiThread { result.success(mapOf("location" to location)) }
            } catch (exception: Exception) {
                runOnUiThread { result.error("save_failed", "文件没有保存", null) }
            }
        }.start()
    }

    /** Android 10 and later write into the public Downloads folder without a permission. */
    private fun saveToDownloads(path: String, name: String): String {
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, "application/octet-stream")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val uri = contentResolver.insert(collection, values)
            ?: throw IllegalStateException("Downloads does not accept the file")
        try {
            contentResolver.openOutputStream(uri).use { output ->
                requireNotNull(output) { "Downloads is not writable" }
                File(path).inputStream().use { input -> input.copyTo(output) }
            }
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            contentResolver.update(uri, values, null, null)
        } catch (exception: Exception) {
            contentResolver.delete(uri, null, null)
            throw exception
        }
        return "下载/$name"
    }

    /** Older Android keeps the copy in the app's own downloads folder. */
    private fun saveToAppDownloads(path: String, name: String): String {
        val directory = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: filesDir
        directory.mkdirs()
        val target = File(directory, name.replace(ILLEGAL, "_"))
        File(path).inputStream().use { input ->
            target.outputStream().use { output -> input.copyTo(output) }
        }
        return target.absolutePath
    }

    private fun copyToCache(uri: Uri): File {
        val name = displayName(uri) ?: "上传文件"
        val directory = File(cacheDir, "picked").apply { mkdirs() }
        val target = File(directory, name.replace(ILLEGAL, "_"))
        contentResolver.openInputStream(uri).use { input ->
            requireNotNull(input) { "the picked document is gone" }
            FileOutputStream(target).use { output -> input.copyTo(output) }
        }
        return target
    }

    private fun displayName(uri: Uri): String? {
        if (uri.scheme == "content") {
            contentResolver
                .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (index >= 0 && !cursor.isNull(index)) return cursor.getString(index)
                    }
                }
        }
        return uri.lastPathSegment?.substringAfterLast('/')
    }

    private fun temporaryPath(name: String?): File {
        val directory = File(cacheDir, "downloads").apply { mkdirs() }
        val safe = (name ?: "下载").replace(ILLEGAL, "_")
        return File(directory, safe)
    }

    private fun discard(path: String?) {
        if (path.isNullOrEmpty()) return
        try {
            File(path).delete()
        } catch (_: Exception) {
            // A temporary file that is already gone is fine.
        }
    }

    companion object {
        private const val CHANNEL = "whaa/mobile_files"
        private const val PICK_REQUEST = 0x5748
        private const val NOTIFICATION_PERMISSION_REQUEST = 0x5749
        private val ILLEGAL = Regex("[\\\\/:*?\"<>|]")
    }
}
