package com.ndepetris.coloring

import android.app.AlertDialog
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.text.InputFilter
import android.text.InputType
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import com.ndepetris.coloring.core.ColorablePage
import com.ndepetris.coloring.core.GrayImage
import com.ndepetris.coloring.core.ImportedSheets
import com.ndepetris.coloring.core.SheetProcessor
import com.ndepetris.coloring.core.SheetSettings
import java.util.concurrent.CancellationException

/** A page with controls below it, or beside it on a tablet that is held sideways. */
abstract class ImportScreen(main: MainActivity, title: String, end: View) : Screen(main) {
    override val isForParents = true
    protected val place = FrameLayout(main)
    protected val controls = LinearLayout(main).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(14), dp(6), dp(14), dp(12))
    }
    private val scroll = ScrollView(main).apply { addView(controls) }
    private val body = LinearLayout(main).apply {
        addView(place)
        addView(scroll)
    }
    override val view = LinearLayout(main).apply {
        orientation = LinearLayout.VERTICAL
        addView(main.topBar(title, main::back, end), MATCH, WRAP)
        addView(body, LinearLayout.LayoutParams(MATCH, 0, 1f))
    }

    /** Changes when whatever is being worked on isn't wanted anymore. */
    @Volatile private var wanted = Any()

    init {
        turn()
    }

    final override fun turn() {
        body.orientation = if (main.isWide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        place.layoutParams = if (main.isWide) LinearLayout.LayoutParams(0, MATCH, 1f) else LinearLayout.LayoutParams(MATCH, 0, 1f)
        scroll.layoutParams = if (main.isWide) LinearLayout.LayoutParams(main.dp(320), MATCH) else LinearLayout.LayoutParams(MATCH, WRAP)
    }

    /**
     * Works on the import thread, one thing at a time. A newer call or leaving the screen makes an older one stop at its
     * next step, and its result is dropped. [show] gets the result, or [fail] something to tell the parent.
     */
    protected fun <T> work(delayMs: Long = 0, make: (step: () -> Unit) -> T, fail: (String) -> Unit, show: (T) -> Unit) {
        val mine = Any()
        wanted = mine
        fun start() {
            if (wanted !== mine) return
            MainActivity.importThread.execute {
                val step = { if (wanted !== mine) throw CancellationException() }
                val result = try {
                    step()
                    Result.success(make(step))
                } catch (_: CancellationException) {
                    return@execute
                } catch (e: Exception) {
                    Log.e("ScribbleSquad", "A sheet can't be added", e)
                    Result.failure(e)
                } catch (e: OutOfMemoryError) {
                    Log.e("ScribbleSquad", "No memory to add a sheet", e)
                    Result.failure(ImportProblem("This tablet doesn't have enough memory for this page right now."))
                }
                view.post {
                    if (wanted === mine) result.fold(show) { fail((it as? ImportProblem)?.message ?: "That didn't work. Please try again.") }
                }
            }
        }
        if (delayMs == 0L) start() else view.postDelayed(::start, delayMs)
    }

    protected fun stopWork() {
        wanted = Any()
    }

    override fun close() = stopWork()

    protected fun enable(button: View, isOn: Boolean) {
        button.isEnabled = isOn
        button.alpha = if (isOn) 1f else 0.4f
    }
}

/** The first step: which part of the picture or PDF page to use, and which side is up. */
class FrameScreen private constructor(main: MainActivity, private var file: Uri?, private val next: View) : ImportScreen(main, "Frame the page", next) {
    constructor(main: MainActivity, file: Uri? = null) : this(main, file, main.button("Next", R.drawable.ic_check, SUN) {})

    private val frame = CropView(main)

    /** The staged file that this screen shows. Without a new [file], it goes on with the one that waits. */
    internal var source: String? = null
        private set

    /** What went wrong, if anything did. */
    internal var problem: String? = null
        private set
    internal val isReady get() = picture != null
    private val note = main.words("", 16f, heavy = false).apply { gravity = Gravity.CENTER }
    private val pageNote = main.words("", 16f).apply { gravity = Gravity.CENTER; layoutParams = LinearLayout.LayoutParams(0, WRAP, 1.4f) }
    private val pages = main.row(main.smallButton("Page Before", Color.WHITE) { go(page - 1) }, pageNote, main.smallButton("Next Page", Color.WHITE) { go(page + 1) })
    private val turnButton = main.smallButton("Turn", Color.WHITE) { turnPicture() }

    /** Only while this screen is in front, because the next one needs the memory. */
    private var picture: GrayImage? = null
    private var page = 0
    private var pageCount = 1
    private var turns = 0

    init {
        place.addView(frame)
        controls.addView(note, MATCH, WRAP)
        controls.addView(pages, MATCH, WRAP)
        controls.addView(main.row(turnButton), MATCH, WRAP)
        pages.visibility = View.GONE
        next.setOnClickListener { goOn() }
    }

    override fun refresh() {
        if (picture == null) load()
    }

    private fun go(to: Int) {
        if (to !in 0 until pageCount) return
        page = to
        turns = 0
        frame.reset()
        load()
    }

    private fun load() {
        note.text = "Opening\u2026"
        problem = null
        show(null)
        val (number, degrees) = page to turns * 90
        val (new, known) = file to source
        work(make = { step ->
            val from = new?.let { main.stage.take(it, main.applicationContext) } ?: known ?: main.stage.waiting ?: throw ImportProblem(ImportStage.GONE)
            step()
            val (read, count) = main.stage.read(from, number)
            step()
            val upright = read.rotate(degrees)
            Opened(from, upright, count, preview(upright))
        }, fail = { file = null; fail(it) }) { (from, read, count, small) ->
            file = null
            source = from
            pageCount = count
            pages.visibility = if (count > 1) View.VISIBLE else View.GONE
            pageNote.text = "Page ${page + 1} of $count"
            note.text = "Drag the corners to cut off edges, logos or text."
            show(read)
            frame.show(small)
        }
    }

    private data class Opened(val source: String, val picture: GrayImage, val pageCount: Int, val preview: Bitmap)

    private fun fail(text: String) {
        problem = text
        note.text = text
    }

    private fun preview(picture: GrayImage) = (if (maxOf(picture.width, picture.height) > PREVIEW) picture.scaleToLongEdge(PREVIEW) else picture).toBitmap()

    private fun show(read: GrayImage?) {
        picture = read
        if (read == null) frame.show(null)
        enable(next, read != null)
        enable(turnButton, read != null)
    }

    internal fun turnPicture() {
        val old = picture ?: return
        turns = (turns + 1) % 4
        frame.turn()
        show(null)
        work(make = { old.rotate(90).let { it to preview(it) } }, fail = ::fail) { (read, small) ->
            show(read)
            frame.show(small)
        }
    }

    internal fun goOn() {
        val whole = picture ?: return
        val from = source ?: return
        val area = frame.area
        val left = (area.left * whole.width).toInt()
        val top = (area.top * whole.height).toInt()
        val width = ((area.right - area.left) * whole.width).toInt().coerceIn(1, whole.width - left)
        val height = ((area.bottom - area.top) * whole.height).toInt().coerceIn(1, whole.height - top)
        show(null)
        note.text = ""
        work(make = {
            val cut = whole.crop(left, top, width, height)
            // Finding sections takes much more memory than the picture itself, so never on more than a page.
            if (maxOf(width, height) > SheetProcessor.LONG_EDGE) cut.scaleToLongEdge(SheetProcessor.LONG_EDGE) else cut
        }, fail = ::fail) { main.show(ReviewScreen(main, it, from)) }
    }

    private companion object {
        const val PREVIEW = 1400
    }
}

/**
 * The second step: what the section finder made of the page. What the parent sees is exactly what is saved, never a
 * smaller version, because a smaller page has other sections.
 */
class ReviewScreen private constructor(main: MainActivity, private val picture: GrayImage, private val source: String, private val add: View) : ImportScreen(main, "Check the parts", add) {
    constructor(main: MainActivity, picture: GrayImage, source: String) : this(main, picture, source, main.button("Add", R.drawable.ic_check, SUN) {})

    /** A finished page, and the settings that made it. */
    class Found(val settings: SheetSettings, val page: ColorablePage, val tinted: Bitmap, val original: Bitmap)

    internal val sheet = SheetView(main)
    private val note = main.words("", 16f, heavy = false).apply { setPadding(dp(4), dp(4), dp(4), dp(8)) }
    private val look = main.smallButton("Show Original", Color.WHITE) { showOriginal(!sheet.isOriginal) }
    private val reset = main.smallButton("Reset", Color.WHITE) { change(SheetSettings()) }
    private val buttons = HashMap<View, () -> SheetSettings?>()
    private var settings = SheetSettings()

    /** Null while a page is being worked out. Two of them at once would be too much for a small tablet. */
    internal var found: Found? = null
        private set
    internal var problem: String? = null
        private set
    private var isAdding = false
    internal var question: AlertDialog? = null
        private set
    internal val nameField = EditText(main).apply {
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        filters = arrayOf(InputFilter.LengthFilter(MOST_TITLE))
        hint = "My Sheet"
    }

    init {
        place.addView(sheet)
        controls.addView(note, MATCH, WRAP)
        controls.addView(main.row(look, reset), MATCH, WRAP)
        controls.addView(choice("Lines", "Find Fewer", "Find More", LINES.reversed(), { it.lineDarkness }) { copy(lineDarkness = it) }, MATCH, WRAP)
        controls.addView(choice("Gaps in lines", "Close Fewer", "Close More", GAPS, { it.gapBridge }) { copy(gapBridge = it) }, MATCH, WRAP)
        add.setOnClickListener { askName() }
        change(settings, waitMs = 0)
    }

    /** Two buttons that go through [steps]. */
    private fun choice(label: String, less: String, more: String, steps: List<Int>, now: (SheetSettings) -> Int, change: SheetSettings.(Int) -> SheetSettings) = main.row(
        main.words(label, 15f).apply { layoutParams = LinearLayout.LayoutParams(0, WRAP, 1f) },
        *listOf(less to -1, more to 1).map { (name, by) ->
            val to = { steps.getOrNull(steps.indexOf(now(settings)) + by)?.let { settings.change(it) } }
            main.smallButton(name, Color.WHITE) { to()?.let(::change) }.also { buttons[it] = to }
        }.toTypedArray(),
    ).apply { setPadding(dp(4), dp(6), 0, 0) }

    /**
     * Waits a moment, because a parent often taps several times. Add stays off until the page fits the settings. The
     * page from before goes first, so that its memory is free for the new one. Only a small, pale copy stays on screen.
     */
    internal fun change(to: SheetSettings, waitMs: Long = WAIT_MS) {
        settings = to
        problem = null
        found = null
        sheet.fade()
        update("Looking for parts to color\u2026")
        work(waitMs, make = { step ->
            val upright = SheetProcessor.prepare(picture, to)
            step()
            val page = try {
                SheetProcessor.findPage(upright, to, step)
            } catch (e: IllegalStateException) {
                if (e is CancellationException) throw e
                throw ImportProblem("This picture has too much fine detail to color.")
            }
            step()
            Found(to, page, tinted(page), alphaBitmap(ByteArray(upright.pixels.size) { (255 - upright[it]).toByte() }, upright.width, upright.height))
        }, fail = { problem = it; update(it) }) {
            found = it
            sheet.show(it)
            val count = it.page.sectionCount
            update((listOf(if (count == 1) "1 part to color. Tap it to see how far it goes." else "$count parts to color. Tap one to see how far it goes.") + warnings(it.page)).joinToString("\n"))
        }
    }

    private fun update(text: String) {
        note.text = text
        enable(add, found?.settings == settings && !isAdding)
        enable(reset, settings != SheetSettings() && !isAdding)
        for ((button, to) in buttons) enable(button, to() != null && !isAdding)
    }

    internal fun showOriginal(isOn: Boolean) {
        sheet.isOriginal = isOn
        look.text = if (isOn) "Show Parts" else "Show Original"
    }

    private fun askName() {
        if (found?.settings != settings || isAdding || question?.isShowing == true) return
        if (nameField.text.isEmpty()) nameField.setText(main.stage.title(source))
        (nameField.parent as? ViewGroup)?.removeView(nameField)
        val box = FrameLayout(main).apply { setPadding(dp(20), dp(8), dp(20), 0); addView(nameField) }
        question = AlertDialog.Builder(main).setTitle("Name the sheet").setView(box)
            .setNegativeButton("Back", null).setPositiveButton("Add") { _, _ -> finish(nameField.text.toString().trim()) }.show()
    }

    internal fun finish(title: String) {
        val page = found?.takeIf { it.settings == settings }?.page ?: return
        if (isAdding) return
        isAdding = true
        update("Adding your sheet\u2026")
        fun failed() {
            isAdding = false
            problem = "It couldn't be saved"
            update("The sheet couldn't be saved. This tablet may be full. Nothing was added.")
        }
        work(make = { ImportedSheets.Packed(page) }, fail = { failed() }) { packed ->
            val stage = main.stage
            // The parent may have left and chosen another file by the time this is saved. Only this sheet's file goes.
            main.changeSheets({ add(packed, title).also { MainActivity.importThread.execute { stage.clear(source) } } }) { result ->
                when {
                    main.screen !== this -> {} // The parent has left meanwhile.
                    result.isSuccess -> {
                        main.goHome()
                        main.show(ParentScreen(main))
                        main.say("The sheet is in My Sheets now.")
                    }
                    else -> failed()
                }
            }
        }
    }

    override fun close() {
        super.close()
        question?.dismiss()
        // Android may hold on to a closed screen for a while, and the next import needs the memory.
        found = null
        sheet.clear()
    }

    companion object {
        private const val WAIT_MS = 500L

        /** How dark a line must be, in percent. */
        private val LINES = listOf(5, 10, 15, 25, 35, 45, 60)
        private val GAPS = listOf(0, 2, 4, 6, 8, 10, 12)

        internal fun warnings(page: ColorablePage) = buildList {
            if (page.sectionCount < 5) add("That is very few. If lines are missing, tap Find More.")
            if (page.sectionCount > 400) add("That is a lot, and many may be too small to tap. Find Fewer may help.")
            if (page.largestShare > 0.70) add("One part covers most of the page. If color would run through a gap, tap Close More.")
            if (page.solidBlackShare > 0.10) add("Much of the page is black, and black stays black.")
        }
    }
}

/** Names, hides and deletes the parent's own sheets. */
class MySheetsScreen(main: MainActivity) : Screen(main) {
    override val isForParents = true
    private var sheets = emptyList<ImportedPage>()
    private val cards = Cards(main, ::card)
    internal var question: AlertDialog? = null
        private set
    override val view = LinearLayout(main).apply {
        orientation = LinearLayout.VERTICAL
        addView(main.topBar("My Sheets", main::back), MATCH, WRAP)
        addView(main.words("Children don't see a hidden sheet, but its pictures stay in My Pictures.", 16f, heavy = false).apply { setPadding(dp(20), 0, dp(20), dp(6)) }, MATCH, WRAP)
        addView(cards.grid, LinearLayout.LayoutParams(MATCH, 0, 1f))
    }

    override fun refresh() {
        sheets = main.catalog.imported
        cards.show(sheets.size)
    }

    private fun card(position: Int): View {
        val page = sheets[position]
        val isHidden = page.sheet.isHidden
        val preview = PreviewView(main).also { main.previews.show(it, page) }
        if (isHidden) preview.alpha = 0.4f
        val below = LinearLayout(main).apply {
            orientation = LinearLayout.VERTICAL
            addView(main.words(page.title, 15f).apply { maxLines = 1 })
            addView(main.words(if (page.id in main.settings.unreadableSheets) "Can't be read" else if (isHidden) "Hidden" else "Children see it", 14f, heavy = false))
            addView(
                main.row(
                    main.smallButton(if (isHidden) "Show" else "Hide", SUN) { change { change(page.sheet, isHidden = !isHidden) } },
                    main.smallButton("Rename", PAPER) { rename(page) },
                    main.smallButton("Delete", PAPER) { askToDelete(page) },
                ),
                MATCH, WRAP,
            )
        }
        return main.card(preview, page.title, below) {}.apply { isClickable = false }
    }

    private fun change(change: ImportedSheets.() -> Boolean) = main.changeSheets(change) {
        if (it.getOrDefault(false) != true) main.say(FAILED)
        refresh()
    }

    private fun rename(page: ImportedPage) {
        val field = EditText(main).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            filters = arrayOf(InputFilter.LengthFilter(MOST_TITLE))
            setText(page.title)
        }
        val box = FrameLayout(main).apply { setPadding(dp(20), dp(8), dp(20), 0); addView(field) }
        ask(AlertDialog.Builder(main).setTitle("Rename the sheet").setView(box).setNegativeButton("Back", null)
            .setPositiveButton("Rename") { _, _ -> change { change(page.sheet, title = field.text.toString().trim()) } })
    }

    private fun askToDelete(page: ImportedPage) = ask(
        AlertDialog.Builder(main).setTitle("Delete \"${page.title}\" for good?")
            .setMessage("This can't be undone. It only works while no picture uses the sheet, also none in the trash. You can always hide it instead.")
            .setNegativeButton("Keep", null).setPositiveButton("Delete Forever") { _, _ ->
                main.changeSheets({ delete(page.sheet, main.store) }) { result ->
                    when (result.getOrDefault(ImportedSheets.Deleted.FAILED)) {
                        ImportedSheets.Deleted.YES -> main.settings.setReadable(page.id, true)
                        ImportedSheets.Deleted.IN_USE -> main.say("A picture still uses this sheet, maybe one in the trash. You can hide the sheet instead.")
                        ImportedSheets.Deleted.UNSURE -> main.say("Some saved files can't be read, so it isn't sure that no picture uses this sheet. You can hide it instead.")
                        ImportedSheets.Deleted.FAILED -> main.say(FAILED)
                    }
                    refresh()
                }
            },
    )

    private fun ask(dialog: AlertDialog.Builder) {
        question?.dismiss()
        question = dialog.show()
    }

    override fun close() {
        question?.dismiss()
    }

    private companion object {
        const val FAILED = "That didn't work. Try again later."
    }
}
