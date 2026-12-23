package com.ndepetris.coloring

import android.Manifest
import android.app.Activity
import android.app.ActivityManager
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/**
 * Step 0 of SPEC.md: shows what a child profile lets this app do.
 * Results are stored, because Android may close the app while the camera is open.
 */
class MainActivity : Activity() {
    private lateinit var drawView: DrawView
    private lateinit var report: TextView
    private val results by lazy { getSharedPreferences("results", MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val density = resources.displayMetrics.density
        drawView = DrawView(this)
        report = TextView(this).apply {
            textSize = 14f
            val pad = (8 * density).toInt()
            setPadding(pad, pad, pad, pad)
        }
        val buttons = LinearLayout(this)
        fun button(label: String, action: () -> Unit) = buttons.addView(
            Button(this).apply {
                text = label
                setOnClickListener { action() }
            },
            LinearLayout.LayoutParams(0, (56 * density).toInt(), 1f),
        )
        button(DOWNLOAD, ::download)
        button(SAVE, ::savePhoto)
        button(CAMERA) { open(CAMERA, CAMERA_REQUEST, Intent(MediaStore.ACTION_IMAGE_CAPTURE)) }
        button(PICKER) {
            open(
                PICKER,
                PICKER_REQUEST,
                Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"),
            )
        }
        setContentView(
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                addView(buttons, MATCH_PARENT, WRAP_CONTENT)
                addView(report, MATCH_PARENT, WRAP_CONTENT)
                addView(drawView, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            },
        )
        showReport()
    }

    private fun download() = check(DOWNLOAD) {
        val connection = URL(TEST_FILE).openConnection() as HttpURLConnection
        connection.connectTimeout = 15_000
        connection.readTimeout = 15_000
        try {
            val bytes = connection.inputStream.use { it.readBytes() }
            val image = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: error("the file is not an image")
            "${bytes.size} bytes, ${image.width} x ${image.height} image"
        } finally {
            connection.disconnect()
        }
    }

    private fun savePhoto() {
        val permission = Manifest.permission.WRITE_EXTERNAL_STORAGE
        if (Build.VERSION.SDK_INT <= 28 && checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(permission), SAVE_REQUEST)
            return
        }
        val copy = drawView.bitmap.copy(Bitmap.Config.ARGB_8888, false)
        check(SAVE) {
            val name = "scribble-check-${System.currentTimeMillis()}.png"
            // Android 9 keeps the file name only if it is given a full path.
            @Suppress("DEPRECATION")
            val oldPath = if (Build.VERSION.SDK_INT <= 28) {
                "${Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)}/$name"
            } else {
                null
            }
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, name)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                oldPath?.let { put(MediaStore.Images.Media.DATA, it) }
            }
            val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: error("the photo library refused the picture")
            val written = contentResolver.openOutputStream(uri)?.use { copy.compress(Bitmap.CompressFormat.PNG, 100, it) }
            if (written != true) error("the picture could not be written")
            // Android 9 also needs a scan to fill in the date and size, or photo apps may not list it.
            oldPath?.let { MediaScannerConnection.scanFile(this, arrayOf(it), null, null) }
            "$name, read back as ${describeImage(uri)}. Now look for it in Photos"
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        if (requestCode != SAVE_REQUEST) return
        if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            savePhoto()
        } else {
            record(SAVE, "FAILED: storage permission was refused")
        }
    }

    private fun open(name: String, requestCode: Int, intent: Intent) {
        record(name, "asked the tablet to open it")
        try {
            startActivityForResult(intent, requestCode)
        } catch (e: Exception) { // No app answers, or the child profile blocks it.
            record(name, "FAILED: $e")
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        val name = if (requestCode == CAMERA_REQUEST) CAMERA else PICKER
        if (resultCode != RESULT_OK) {
            record(name, "CLOSED without a picture. Note whether it opened at all")
            return
        }
        check(name) {
            if (requestCode == CAMERA_REQUEST) {
                @Suppress("DEPRECATION") // The replacement needs Android 13.
                val photo = data?.getParcelableExtra<Bitmap>("data") ?: error("no photo came back")
                "got a ${photo.width} x ${photo.height} preview"
            } else {
                "read ${describeImage(data?.data ?: error("no file came back"))}"
            }
        }
    }

    private fun describeImage(uri: Uri): String {
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, size) }
        if (size.outWidth <= 0) error("the picture could not be read")
        return "${size.outWidth} x ${size.outHeight}"
    }

    /** Runs a check off the main thread and records what it returns, or why it failed. */
    private fun check(name: String, work: () -> String) {
        record(name, "working...")
        thread {
            val result = try {
                "OK: ${work()}"
            } catch (e: Exception) {
                "FAILED: $e"
            }
            runOnUiThread { record(name, result) }
        }
    }

    private fun record(name: String, result: String) {
        results.edit().putString(name, result).apply()
        showReport()
    }

    private fun showReport() {
        val memory = ActivityManager.MemoryInfo()
        getSystemService(ActivityManager::class.java).getMemoryInfo(memory)
        val screen = resources.displayMetrics
        val device = "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), " +
            "${memory.totalMem / 1_000_000} MB RAM, ${screen.widthPixels} x ${screen.heightPixels}"
        val lines = listOf(DOWNLOAD, SAVE, CAMERA, PICKER).map { "$it: ${results.getString(it, "not tried")}" }
        report.text = (listOf(device) + lines + "Draw below with one finger.").joinToString("\n")
    }

    private companion object {
        const val DOWNLOAD = "Download"
        const val SAVE = "Save photo"
        const val CAMERA = "Camera"
        const val PICKER = "Pick file"
        const val SAVE_REQUEST = 1
        const val CAMERA_REQUEST = 2
        const val PICKER_REQUEST = 3
        const val TEST_FILE = "https://raw.githubusercontent.com/github/explore/main/topics/android/android.png"
    }
}
