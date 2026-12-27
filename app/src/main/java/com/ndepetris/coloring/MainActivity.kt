package com.ndepetris.coloring

import android.app.Activity
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.ndepetris.coloring.core.ImportedSheets
import com.ndepetris.coloring.core.Picture
import com.ndepetris.coloring.core.PictureSaver
import com.ndepetris.coloring.core.PictureStore
import com.ndepetris.coloring.core.Sheet
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CancellationException
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledThreadPoolExecutor

/** One of the app's screens. Leaving it with Back throws it away. */
abstract class Screen(protected val main: MainActivity) {
    abstract val view: View

    /** Runs whenever the screen comes to the front, or a picture went to the trash or came back. */
    open fun refresh() {}

    /** The app goes to the background. */
    open fun pause() {}
    open fun close() {}
    open fun turn() {}

    /** Closes whatever lies open on this screen. False if nothing does, so that Back leaves the screen. */
    open fun closeOpen() = false

    /** Closes when the app goes to the background, so that a child can't find it open. */
    open val isForParents get() = false
}

/**
 * Holds the screens, the first of which is Home. A single activity, so that leaving one picture always comes before
 * opening the next.
 */
class MainActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private val screens = ArrayList<Screen>()

    /** The one in front. */
    val screen get() = screens.last()
    private lateinit var place: FrameLayout
    private lateinit var trouble: View
    private lateinit var message: LinearLayout
    private lateinit var wait: View

    /** Pictures that can't be saved right now, also after the child has left them. */
    private val troubled = HashSet<PictureSaver>()

    /** Changes when the child opens something else or goes back, so that a picture that loads too late is dropped. */
    @Volatile private var opening: Any? = null

    /** The last replay that started to load. */
    private var openingReplay: Any? = null

    val settings by lazy { Settings(this) }

    private val builtIn by lazy { loadPacks(assets) }

    /** Changes only on the main thread, as a whole. Every thread may read it. */
    @Volatile private var known: Catalog? = null
    val catalog get() = known ?: Catalog(builtIn, emptyList()).also { known = it }

    /** All packs, also those that children don't see. */
    val packs get() = catalog.packs
    val visiblePacks get() = packs.filter { !it.isRetired && it.id !in settings.hiddenPacks }

    /** All sheets. A picture can be opened even if its pack is hidden or retired. */
    val pages get() = catalog.pages
    val store get() = store(this)

    /** What parents have added. Change it only on the saving thread. */
    val sheets by lazy { ImportedSheets(File(filesDir, ImportedSheets.PACK)) }
    val stage by lazy { ImportStage(File(cacheDir, "import")) }
    val picker = FilePicker(this)
    val previews get() = previews(this)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        place = FrameLayout(this)
        trouble = words("Your picture can't be saved right now. Please show this to a grown-up.", 16f, heavy = false).apply {
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setBackgroundColor(PALE_SUN)
            visibility = View.GONE
        }
        message = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(8), dp(8), dp(8))
            background = rounded(INK, dp(20))
            elevation = dp(6).toFloat()
            isClickable = true // Touches must not reach what is behind it.
            visibility = View.GONE
        }
        wait = words("Opening your picture\u2026", 20f).apply {
            gravity = Gravity.CENTER
            setBackgroundColor(PAPER)
            isClickable = true
            visibility = View.GONE
        }
        setContentView(
            FrameLayout(this).apply {
                addView(place)
                addView(wait)
                addView(trouble, FrameLayout.LayoutParams(MATCH, WRAP))
                addView(message)
            },
        )
        // Comes before anything that Home reads, so Home knows these sheets from the start.
        load({ sheets.tidy(); sheets.all() }, ::showSheets)
        importThread.execute(stage::dropOld)
        show(HomeScreen(this))
        lookingThread.execute { Sticker.loadSmall() } // So that the tray is ready at the first tap.
    }

    fun show(screen: Screen) {
        screens += screen
        place.removeAllViews()
        place.addView(screen.view)
        screen.refresh()
        placeMessage()
    }

    /** Away from the tools while coloring. */
    private fun placeMessage() {
        val edge = if (screen is ColoringScreen) Gravity.TOP else Gravity.BOTTOM
        message.layoutParams = FrameLayout.LayoutParams(WRAP, WRAP, edge or Gravity.CENTER_HORIZONTAL).apply { setMargins(dp(12), dp(20), dp(12), dp(20)) }
    }

    fun back() {
        if (cancelOpening()) return
        if (screens.size == 1) moveTaskToBack(true) else returnTo(screens.size - 2)
    }

    fun goHome() = returnTo(0)

    private fun returnTo(index: Int) {
        while (screens.size > index + 1) screens.removeAt(screens.size - 1).close()
        place.removeAllViews()
        place.addView(screen.view)
        screen.refresh()
        placeMessage()
    }

    private fun cancelOpening(): Boolean {
        val wasOpening = opening != null
        opening = null
        wait.visibility = View.GONE
        return wasOpening
    }

    /** Reads something from storage and shows it. It comes after whatever is still being saved. */
    fun <T> load(read: () -> T, show: (T) -> Unit) = savingThread.execute {
        val result = runCatching(read).onFailure { Log.e("ScribbleSquad", "Storage can't be read", it) }
        handler.post { if (!isDestroyed) result.onSuccess(show) }
    }

    private fun showSheets(found: List<ImportedSheets.Entry>) {
        val settings = settings // Pages may outlive this activity.
        known = Catalog(builtIn, found.map { sheet -> ImportedPage(sheet) { settings.setReadable(it, false) } })
    }

    /** Changes the parent's own sheets on the saving thread, and then shows what is there now. */
    fun <T> changeSheets(change: ImportedSheets.() -> T, then: (Result<T>) -> Unit) = load({
        val result = runCatching { sheets.change() }.onFailure { Log.e("ScribbleSquad", "The sheets can't be changed", it) }
        result to sheets.all()
    }) { (result, found) ->
        showSheets(found)
        then(result)
    }

    /** Whether a child can start a new picture on it. */
    fun canStart(page: Page) = visiblePacks.any { pack -> pack.pages.any { it.id == page.id } }

    fun startNew(page: Page) {
        if (canStart(page)) open(page) { startNew(it) }
    }

    /** Opens a picture of [page] to color. [find] runs on the saving thread. */
    fun open(page: Page, find: PictureStore.(Sheet) -> Picture?) {
        if (opening != null) return // The second tap of a double tap.
        val turn = Any()
        opening = turn
        val start = System.nanoTime()
        handler.postDelayed({ if (opening == turn) wait.visibility = View.VISIBLE }, 150)
        val store = store
        savingThread.execute {
            val opened = try {
                val lines = page.loadLines()
                val sections = page.loadSections()
                store.find(page.sheet(sections))?.let { picture ->
                    try {
                        OpenPicture(page, lines, Painting(sections, kind = page.kind).apply { open(picture) }, picture.info, picture.saver, start)
                    } catch (e: Throwable) {
                        picture.saver.close()
                        throw e
                    }
                }
            } catch (e: Exception) { // The files stay as they are.
                null.also { Log.e("ScribbleSquad", "A picture can't be opened", e) }
            } catch (e: OutOfMemoryError) {
                null.also { Log.e("ScribbleSquad", "No memory to open a picture", e) }
            }
            handler.post {
                if (isDestroyed || opening != turn) {
                    opened?.saver?.close()
                } else {
                    cancelOpening()
                    if (opened == null) say("This picture can't be opened right now.") else show(ColoringScreen(this, opened))
                }
            }
        }
    }

    /** Plays how a picture was made. */
    fun play(picture: PictureStore.Entry) {
        if (opening != null) return
        val turn = Any()
        opening = turn
        openingReplay = turn
        handler.postDelayed({ if (opening == turn) wait.visibility = View.VISIBLE }, 150)
        look(picture, { it }, isWanted = { opening == turn }) { result ->
            if (isDestroyed || opening != turn) {
                result.onSuccess { it.artwork.close() }
            } else {
                cancelOpening()
                result.onSuccess { show(ReplayScreen(this, it)) }.onFailure { say("This picture can't be played right now.") }
            }
        }
    }

    /** Waits for the answer about permission. Only Android 9 asks. */
    private var photoToSave: PictureStore.Entry? = null
    private var isSavingPhoto = false

    fun savePhoto(picture: PictureStore.Entry) {
        if (isSavingPhoto || photoToSave != null) return
        if (Photos.needsPermission(this)) {
            photoToSave = picture
            requestPermissions(Photos.PERMISSIONS, PHOTO_REQUEST)
            return
        }
        isSavingPhoto = true
        say("Saving to Photos\u2026")
        val title = pages.getValue(picture.info.sheet.id).title
        val name = title + SimpleDateFormat(" yyyy-MM-dd HH.mm.ss", Locale.ROOT).format(Date())
        look(picture, { it.artwork.use { _ -> Photos.save(applicationContext, name, Photos.write(Photos.draw(it))) } }) { result ->
            isSavingPhoto = false
            // The reason matters only on the tablet test, which finds out if a child's profile allows this at all.
            val reason = result.exceptionOrNull()?.takeIf { settings.isTesting }?.let { " ($it)" }.orEmpty()
            if (!isDestroyed) say(if (result.isSuccess) "Saved to Photos" else "That didn't work. Your picture is still here.$reason")
        }
    }

    override fun onRequestPermissionsResult(request: Int, permissions: Array<out String>, results: IntArray) {
        val picture = photoToSave ?: return
        photoToSave = null
        when {
            results.isEmpty() -> Unit // The question was interrupted.
            Photos.needsPermission(this) -> say("Ask a grown-up to let Scribble Squad use Photos.")
            else -> savePhoto(picture)
        }
    }

    /**
     * Reads a picture to look at it. The saving thread only finds the files, or paint that is still in memory, and
     * never waits for storage that fails. The rest happens on another thread, so saving can go on. Once it isn't
     * [isWanted] anymore, nothing more is loaded.
     */
    private fun <T> look(picture: PictureStore.Entry, use: (ShownPicture) -> T, isWanted: () -> Boolean = { true }, then: (Result<T>) -> Unit) {
        val page = pages.getValue(picture.info.sheet.id)
        val store = store
        fun finish(result: Result<T>) {
            result.onFailure { if (it !is CancellationException) Log.e("ScribbleSquad", "A picture can't be shown", it) }
            handler.post { then(result) }
        }
        fun checkWanted() {
            if (!isWanted()) throw CancellationException()
        }
        savingThread.execute {
            val artwork = runCatching { checkWanted(); checkNotNull(store.artwork(picture)) { "Nothing can be read" } }.getOrElse { return@execute finish(Result.failure(it)) }
            lookingThread.execute {
                val result = runCatching {
                    checkWanted()
                    val sections = page.loadSections()
                    check(page.sheet(sections) == artwork.info.sheet) { "The sheet has changed" }
                    use(ShownPicture(page, artwork, Painting(sections, mostUndoBytes = 0, page.kind), page.loadLines()))
                }
                if (result.isFailure) artwork.close()
                finish(result)
            }
        }
    }

    /** Called on the saving thread. */
    fun report(saver: PictureSaver, isTrouble: Boolean) {
        handler.post {
            if (isTrouble) troubled += saver else troubled -= saver
            trouble.visibility = if (troubled.isEmpty()) View.GONE else View.VISIBLE
        }
    }

    /** Nothing is deleted. After [UNDO_MS], only the parent area can bring the picture back. */
    fun trash(picture: PictureStore.Entry) {
        if (opening != null) return // It may be this very picture.
        load({ store.moveToTrash(picture.id) }) { isDone ->
            if (isDone) say("Picture moved to trash", "Undo") { putBack(picture.id) } else say("That didn't work. Your picture is still here.")
            screen.refresh()
        }
    }

    private fun putBack(id: String) = load({ store.putBack(id) }) { isDone ->
        if (!isDone) say("That didn't work. The picture is still in the trash.")
        screen.refresh()
    }

    /** A short message, with a button if there is something to do about it. */
    fun say(text: String, button: String? = null, action: () -> Unit = {}) {
        message.removeAllViews()
        message.addView(words(text, 16f, heavy = false).apply { setTextColor(Color.WHITE); setPadding(0, dp(12), dp(12), dp(12)) })
        if (button != null) {
            val undo = words(button, 18f).apply {
                gravity = Gravity.CENTER
                setPadding(dp(22), 0, dp(22), 0)
                pressable(SUN, 14) {
                    hideMessage.run()
                    action()
                }
            }
            message.addView(undo, WRAP, dp(52))
        }
        message.visibility = View.VISIBLE
        handler.removeCallbacks(hideMessage)
        handler.postDelayed(hideMessage, UNDO_MS)
    }

    private val hideMessage = Runnable { message.visibility = View.GONE }

    override fun onStop() {
        super.onStop()
        if (opening != null && opening == openingReplay) cancelOpening() // Nobody is watching.
        screen.pause()
        if (!picker.isWaiting) closeParentArea()
    }

    fun closeParentArea() {
        if (screens.any { it.isForParents }) goHome()
    }

    /** Somebody has opened the app anew instead of coming back from the file picker. It may be a child. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        picker.forget()
        closeParentArea()
    }

    @Deprecated("Still the way to do this on Android 9 and 11.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) = picker.answer(requestCode, resultCode, data)

    /** Android gives the answer before this. */
    override fun onResume() {
        super.onResume()
        if (picker.isWaiting) {
            picker.forget()
            closeParentArea()
        }
    }

    /** Pictures may have been saved or yesterday may have become today. */
    override fun onRestart() {
        super.onRestart()
        screen.refresh()
    }

    override fun onDestroy() {
        opening = null
        screens.asReversed().forEach { it.close() }
        super.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        screens.forEach { it.turn() }
    }

    @Deprecated("Still the way to do this on Android 9 and 11.")
    override fun onBackPressed() {
        if (!screen.closeOpen()) back()
    }

    companion object {
        const val UNDO_MS = 8000L

        /** Shared by the whole app and kept while it runs, because a picture may still be saving after its screen is gone. */
        val savingThread = ScheduledThreadPoolExecutor(1)

        /** Loads and draws whole pictures for replays and photos. */
        internal val lookingThread = Executors.newSingleThreadExecutor()

        /** Reads what a parent wants to add and finds its sections, one at a time. */
        internal val importThread = Executors.newSingleThreadExecutor()
        private const val PHOTO_REQUEST = 1
        private var store: PictureStore? = null
        private var previews: Previews? = null

        private fun store(main: MainActivity) =
            store ?: PictureStore(File(main.filesDir, "pictures"), savingThread, canPaint = Painting::canRepeat).also { store = it }

        private fun previews(main: MainActivity) = previews ?: Previews(store(main), savingThread).also { previews = it }
    }
}
