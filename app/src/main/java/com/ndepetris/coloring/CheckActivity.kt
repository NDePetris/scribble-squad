package com.ndepetris.coloring

import android.Manifest
import android.app.Activity
import android.app.ActivityManager
import android.content.ContentValues
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Debug
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.FileProvider
import com.ndepetris.coloring.core.GrayImage
import com.ndepetris.coloring.core.SheetProcessor
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * Step 0 of SPEC.md: shows what a child profile lets this app do. Delete it once both Fire tablets pass.
 * Results are stored, because Android may close the app while the camera is open.
 */
class CheckActivity : Activity() {
    private lateinit var drawView: DrawView
    private lateinit var report: TextView
    private val buttons = mutableMapOf<String, Button>()
    private val results by lazy { getSharedPreferences("results", MODE_PRIVATE) }
    private val resultsChanged = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> showReport() }

    /** Checks waiting for another screen: the camera, the file picker or a permission question. */
    private val waiting = mutableSetOf<String>()

    /** One fixed place, so the photo can still be found if Android closed the app meanwhile. */
    private val cameraFile by lazy { File(File(cacheDir, "camera"), "photo.jpg") }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val density = resources.displayMetrics.density
        drawView = DrawView(this)
        report = TextView(this).apply {
            textSize = 14f
            val pad = (8 * density).toInt()
            setPadding(pad, pad, pad, pad)
        }
        val buttonRow = LinearLayout(this)
        fun button(name: String, action: () -> Unit) {
            val button = Button(this).apply {
                text = name
                setOnClickListener { if (name !in waiting && name !in running) action() }
            }
            buttons[name] = button
            buttonRow.addView(button, LinearLayout.LayoutParams(0, (56 * density).toInt(), 1f))
        }
        button(DOWNLOAD, ::download)
        button(PICKER, ::pickFile)
        button(SAVE, ::savePhoto)
        button(CAMERA, ::takePhoto)
        button(SECTIONS, ::findSections)
        setContentView(
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                addView(buttonRow, MATCH_PARENT, WRAP_CONTENT)
                addView(report, MATCH_PARENT, WRAP_CONTENT)
                addView(drawView, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            },
        )

        waiting += savedInstanceState?.getStringArrayList(WAITING_KEY).orEmpty()
        for (name in buttons.keys) {
            val unfinished = results.getString(name, null) in listOf(RUNNING, WAITING)
            if (unfinished && name !in waiting && name !in running) record(name, "INTERRUPTED: the app closed first. Try again")
        }
        results.registerOnSharedPreferenceChangeListener(resultsChanged)
        showReport()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putStringArrayList(WAITING_KEY, ArrayList(waiting))
    }

    /** Android delivers answers before this runs, so a check still waiting here never got one. */
    override fun onResume() {
        super.onResume()
        for (name in waiting.toList()) {
            waiting -= name
            record(name, "INTERRUPTED: no answer came back. Try again")
        }
    }

    override fun onDestroy() {
        results.unregisterOnSharedPreferenceChangeListener(resultsChanged)
        super.onDestroy()
    }

    private fun download() = check(DOWNLOAD) {
        val connection = URL(TEST_FILE).openConnection() as HttpURLConnection
        connection.connectTimeout = 15_000
        connection.readTimeout = 15_000
        try {
            val bytes = connection.inputStream.use { it.readBytes() }
            "${bytes.size} bytes, ${decode(ImageDecoder.createSource(ByteBuffer.wrap(bytes)))}"
        } finally {
            connection.disconnect()
        }
    }

    private fun pickFile() = waitFor(PICKER) {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*")
        startActivityForResult(intent, PICKER_REQUEST)
    }

    private fun takePhoto() = waitFor(CAMERA) {
        cameraFile.parentFile?.mkdirs()
        cameraFile.delete() // So an old photo can't pass for a new one.
        val intent = Intent(MediaStore.ACTION_IMAGE_CAPTURE)
            .putExtra(MediaStore.EXTRA_OUTPUT, FileProvider.getUriForFile(this, "$packageName.files", cameraFile))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        startActivityForResult(intent, CAMERA_REQUEST)
    }

    /** Measures what adding a sheet will need: first the largest page there is, then the photo of the camera check. */
    private fun findSections() = check(SECTIONS) {
        val edge = SheetProcessor.LONG_EDGE
        val largest = measured {
            GrayImage(edge, edge, ByteArray(edge * edge) {
                val x = it % edge
                val y = it / edge
                (if (x % 128 < 5 || y % 128 < 5 || (x + y) % 512 < 4 || it % 9973 == 0) 20 else 235 - x / 64).toByte()
            })
        }
        val photo = if (cameraFile.length() == 0L) "no photo yet, so tap Camera first and then this again" else measured {
            val picture = readPicture(ImageDecoder.createSource(cameraFile))
            picture.toGray().also { picture.recycle() }
        }
        "largest page: $largest. Photo: $photo"
    }

    /** Watches the memory of the whole app meanwhile. What Java hasn't cleaned up yet counts too. */
    private fun measured(sheet: () -> GrayImage): String {
        val java = Runtime.getRuntime()
        java.gc()
        val before = Debug.getPss() / 1000
        var mostJava = 0L
        var mostInAll = 0L
        val isDone = AtomicBoolean()
        val watcher = thread {
            while (!isDone.get()) {
                mostJava = maxOf(mostJava, java.totalMemory() - java.freeMemory())
                mostInAll = maxOf(mostInAll, Debug.getPss() / 1000)
                Thread.sleep(50)
            }
        }
        val start = System.nanoTime()
        val result = try {
            "${SheetProcessor.process(sheet()).sectionCount} sections"
        } catch (e: OutOfMemoryError) {
            "OUT OF MEMORY"
        } finally {
            isDone.set(true)
            watcher.join()
        }
        val seconds = "%.1f".format((System.nanoTime() - start) / 1e9)
        return "$result in $seconds s, Java up to ${mostJava / 1_000_000} of ${java.maxMemory() / 1_000_000} MB, whole app $before to $mostInAll MB"
    }

    private fun savePhoto() {
        val permission = Manifest.permission.WRITE_EXTERNAL_STORAGE
        if (Build.VERSION.SDK_INT <= 28 && checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) {
            waitFor(SAVE) { requestPermissions(arrayOf(permission), SAVE_REQUEST) }
        } else {
            writePhoto()
        }
    }

    private fun writePhoto() {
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
            "$name, ${decode(ImageDecoder.createSource(contentResolver, uri))}. Now look for it in Photos"
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        // An empty answer means the question was interrupted. onResume records that.
        if (requestCode != SAVE_REQUEST || grantResults.isEmpty()) return
        waiting -= SAVE
        if (grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            writePhoto()
        } else {
            record(SAVE, "FAILED: storage permission was refused")
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        val name = if (requestCode == CAMERA_REQUEST) CAMERA else PICKER
        waiting -= name
        if (resultCode != RESULT_OK) {
            record(name, "CLOSED without a picture. Note whether it opened at all")
            return
        }
        check(name) {
            if (name == CAMERA) {
                if (cameraFile.length() == 0L) error("the camera app saved no photo")
                "full-size photo, ${cameraFile.length() / 1000} kB, ${decode(ImageDecoder.createSource(cameraFile))}"
            } else {
                val uri = data?.data ?: error("no file came back")
                "${fileName(uri)}, ${decode(ImageDecoder.createSource(contentResolver, uri))}"
            }
        }
    }

    /** Decodes every pixel, scaled down to save memory. Throws if the image is damaged or cut short. */
    private fun decode(source: ImageDecoder.Source): String {
        var fullSize = ""
        val bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            fullSize = "${info.size.width} x ${info.size.height}"
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetSampleSize(maxOf(1, maxOf(info.size.width, info.size.height) / 1024))
        }
        bitmap.recycle()
        return "decoded $fullSize"
    }

    private fun fileName(uri: Uri): String =
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        } ?: "unnamed file"

    /** Starts a check that another screen has to answer. */
    private fun waitFor(name: String, open: () -> Unit) {
        waiting += name
        record(name, WAITING)
        try {
            open()
        } catch (e: Exception) { // No app answers, or the child profile blocks it.
            waiting -= name
            record(name, "FAILED: $e")
        }
    }

    /** Runs a check off the main thread and records what it returns, or why it failed. */
    private fun check(name: String, work: () -> String) {
        running += name
        record(name, RUNNING)
        thread {
            val result = try {
                "OK: ${work()}"
            } catch (e: Exception) {
                "FAILED: $e"
            }
            runOnUiThread {
                running -= name
                record(name, result)
            }
        }
    }

    private fun record(name: String, result: String) = results.edit().putString(name, result).apply()

    private fun showReport() {
        val memory = ActivityManager.MemoryInfo()
        getSystemService(ActivityManager::class.java).getMemoryInfo(memory)
        val screen = resources.displayMetrics
        val app = packageManager.getPackageInfo(packageName, 0)
        val device = "App ${app.versionName} (${app.longVersionCode}) on ${Build.MANUFACTURER} ${Build.MODEL}, " +
            "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), " +
            "${memory.totalMem / 1_000_000} MB RAM, ${screen.widthPixels} x ${screen.heightPixels}"
        val lines = buttons.keys.map { "$it: ${results.getString(it, "not tried")}" }
        report.text = (listOf(device) + lines + "Draw below with one finger.").joinToString("\n")
        for ((name, button) in buttons) button.isEnabled = name !in waiting && name !in running
    }

    private companion object {
        const val DOWNLOAD = "Download"
        const val PICKER = "Pick file"
        const val SAVE = "Save photo"
        const val CAMERA = "Camera"
        const val SECTIONS = "Sections"
        const val RUNNING = "RUNNING..."
        const val WAITING = "WAITING for the other screen..."
        const val WAITING_KEY = "waiting"
        const val SAVE_REQUEST = 1
        const val CAMERA_REQUEST = 2
        const val PICKER_REQUEST = 3
        const val TEST_FILE = "https://raw.githubusercontent.com/github/explore/main/topics/android/android.png"

        /** Checks working in the background. Shared, because the work outlives a recreated screen. */
        val running = mutableSetOf<String>()
    }
}
