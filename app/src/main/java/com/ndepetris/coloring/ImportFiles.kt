package com.ndepetris.coloring

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.OpenableColumns
import android.util.Log
import com.ndepetris.coloring.core.GrayImage
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream

/** Something about a file that a parent can understand. */
class ImportProblem(message: String) : IOException(message)

/**
 * The one file that is being added. It is a copy, so that a parent can go on after Android has closed the app. It goes
 * once its sheet is finished, or when the parent leaves.
 */
class ImportStage(private val folder: File) {
    private val source = File(folder, "source")
    private val title = File(folder, "title")
    val isWaiting get() = source.length() > 0

    /** The name that the file had, as a first idea for the sheet's. */
    fun title(): String = try {
        title.readText()
    } catch (_: IOException) {
        ""
    }

    /** Copies no more than [most] bytes, whatever the other app says about the size. */
    fun take(name: String, most: Long = MOST_BYTES, open: () -> InputStream) {
        clear()
        if (!folder.isDirectory && !folder.mkdirs()) throw IOException("Can't make $folder")
        val unfinished = File(folder, "source.tmp")
        try {
            open().use { from ->
                unfinished.outputStream().use { to ->
                    val part = ByteArray(64 * 1024)
                    var count = 0L
                    while (true) {
                        val more = from.read(part)
                        if (more < 0) break
                        count += more
                        if (count > most) throw ImportProblem("This file is too big. ${most / 1_000_000} MB is the most.")
                        to.write(part, 0, more)
                    }
                    if (count == 0L) throw ImportProblem("This file is empty.")
                }
            }
            title.writeText(name)
            if (!unfinished.renameTo(source)) throw IOException("Can't rename $unfinished")
        } finally {
            unfinished.delete()
        }
    }

    fun clear() = listOf(source, title, File(folder, "source.tmp")).forEach { it.delete() }

    /** Nobody goes on with something from days ago. */
    fun dropOld() {
        if (System.currentTimeMillis() - source.lastModified() > DAY_MS) clear()
    }

    /** What is really in the file counts, not its name. */
    val isPdf get() = source.inputStream().use { file -> ByteArray(5).let { file.read(it) == 5 && String(it, Charsets.US_ASCII) == "%PDF-" } }

    /** One page of a PDF at a time, and how many pages there are. A picture has one. */
    fun read(page: Int): Pair<GrayImage, Int> {
        if (!isWaiting) throw ImportProblem("The file is gone. Please choose it again.")
        try {
            if (isPdf) return readPdf(page)
            return gray(readPicture(ImageDecoder.createSource(source))) to 1
        } catch (e: TooLargeException) {
            throw ImportProblem("This picture is too large. ${MOST_PIXELS / 1_000_000} megapixels is the most.")
        } catch (e: ImageDecoder.DecodeException) {
            throw ImportProblem("This isn't a picture or PDF that can be read, or it is damaged.")
        }
    }

    private fun gray(picture: Bitmap): GrayImage {
        try {
            if (minOf(picture.width, picture.height) < FEWEST_PIXELS) throw ImportProblem("This picture is too small to color.")
            return picture.toGray()
        } finally {
            picture.recycle()
        }
    }

    private fun readPdf(number: Int): Pair<GrayImage, Int> {
        try {
            PdfRenderer(ParcelFileDescriptor.open(source, ParcelFileDescriptor.MODE_READ_ONLY)).use { pdf ->
                if (pdf.pageCount == 0) throw ImportProblem("This PDF has no pages.")
                pdf.openPage(number.coerceIn(0, pdf.pageCount - 1)).use { page ->
                    val scale = PDF_LONG_EDGE / maxOf(page.width, page.height)
                    val picture = Bitmap.createBitmap(maxOf(1, (page.width * scale).toInt()), maxOf(1, (page.height * scale).toInt()), Bitmap.Config.ARGB_8888)
                    picture.eraseColor(Color.WHITE)
                    page.render(picture, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                    return gray(picture) to pdf.pageCount
                }
            }
        } catch (_: SecurityException) {
            throw ImportProblem("This PDF is locked with a password.")
        } catch (e: ImportProblem) {
            throw e
        } catch (e: IOException) {
            throw ImportProblem("This PDF can't be read. It may be damaged.")
        }
    }

    private companion object {
        const val MOST_BYTES = 50_000_000L
        const val DAY_MS = 24 * 60 * 60 * 1000L
        const val FEWEST_PIXELS = 200

        /** A little larger than a finished page, so that scaling down keeps lines smooth. The pack tool does the same. */
        const val PDF_LONG_EDGE = 3000f
    }
}

/**
 * Asks the tablet's own file picker. The parent area stays open for the answer to exactly this question, and only for a
 * few minutes. If Android closes the app meanwhile, the file is kept, and the parent goes on after the PIN.
 */
class FilePicker(private val main: MainActivity) {
    private var asked = 0L
    val isWaiting get() = asked != 0L

    fun pick() {
        if (isWaiting) return
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
            .putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("image/png", "image/jpeg", "image/webp", "image/heic", "application/pdf"))
        try {
            main.startActivityForResult(intent, REQUEST)
            asked = SystemClock.elapsedRealtime()
        } catch (e: ActivityNotFoundException) {
            refused(e)
        } catch (e: SecurityException) {
            refused(e)
        }
    }

    private fun refused(e: Exception) {
        Log.e("ScribbleSquad", "No file picker", e)
        main.say("This tablet doesn't let the app choose files in this profile.")
    }

    fun forget() {
        asked = 0
    }

    fun answer(request: Int, result: Int, data: Intent?) {
        if (request != REQUEST) return
        val isInTime = isWaiting && SystemClock.elapsedRealtime() - asked < MOST_MS
        forget()
        val file = data?.data
        when {
            result != Activity.RESULT_OK -> if (isInTime) main.say("No file was chosen.") else main.closeParentArea()
            file == null -> main.say("That didn't work. Please try again.")
            isInTime -> main.show(FrameScreen(main, file))
            else -> {
                main.closeParentArea()
                val context = main.applicationContext
                MainActivity.importThread.execute {
                    val text = try {
                        main.stage.take(file, context)
                        "Your file is ready. Open the parent area to go on."
                    } catch (e: Exception) {
                        (e as? ImportProblem)?.message ?: "This file can't be opened. Please try again."
                    }
                    main.runOnUiThread { if (!main.isDestroyed) main.say(text) }
                }
            }
        }
    }

    private companion object {
        const val REQUEST = 2
        const val MOST_MS = 10 * 60 * 1000L
    }
}

/** Copies a file that another app offers. */
fun ImportStage.take(file: Uri, context: android.content.Context) {
    val name = context.contentResolver.query(file, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }.orEmpty()
    take(titleFrom(name)) { context.contentResolver.openInputStream(file) ?: throw FileNotFoundException("$file") }
}

/** "happy_fish-2.PNG" becomes "Happy fish 2". */
internal fun titleFrom(file: String) = file.substringBeforeLast('.').replace(Regex("[_\\-\\s]+"), " ").trim().take(MOST_TITLE).replaceFirstChar { it.uppercase() }

const val MOST_TITLE = 40
