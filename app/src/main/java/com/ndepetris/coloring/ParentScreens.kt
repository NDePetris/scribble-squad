package com.ndepetris.coloring

import android.app.AlertDialog
import android.content.Intent
import android.text.format.Formatter
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import com.ndepetris.coloring.core.ImportedSheets
import com.ndepetris.coloring.core.PictureStore
import com.ndepetris.coloring.core.PictureStore.Deleted

/** Asks for the PIN, or lets a parent choose one the first time. */
class PinScreen(main: MainActivity) : Screen(main) {
    override val isForParents = true
    private val pin = main.settings.pin
    private var typed = ""

    /** The new PIN, while it is typed a second time. */
    private var chosen: String? = null
    private val question = main.words("", 22f).apply { gravity = Gravity.CENTER }
    private val dots = main.words("", 34f).apply { gravity = Gravity.CENTER }
    private val hint = main.words("", 15f, heavy = false).apply { gravity = Gravity.CENTER }
    private val showWait = Runnable { show() }

    override val view = ScrollView(main).apply {
        isFillViewport = true
        addView(
            LinearLayout(main).apply {
                orientation = LinearLayout.VERTICAL
                addView(main.topBar("For Parents", main::back))
                addView(question, MATCH, WRAP)
                addView(dots, MATCH, WRAP)
                for (keys in listOf("123", "456", "789", " 0<")) addView(main.row(*keys.map(::key).toTypedArray()).apply { gravity = Gravity.CENTER })
                addView(hint.apply { setPadding(dp(24), dp(14), dp(24), dp(14)) }, MATCH, WRAP)
            },
        )
    }

    init {
        show()
    }

    private fun key(key: Char): View {
        val button = if (key == '<') main.iconButton("Delete the last digit", R.drawable.ic_back) { type { dropLast(1) } } else main.words(key.toString(), 26f).apply {
            gravity = Gravity.CENTER
            pressable(android.graphics.Color.WHITE, 18) { type { this + key } }
        }
        if (key == ' ') button.visibility = View.INVISIBLE
        return button.apply { layoutParams = LinearLayout.LayoutParams(dp(84), dp(60)).apply { setMargins(dp(6), dp(6), dp(6), dp(6)) } }
    }

    private fun show(problem: String? = null) {
        view.removeCallbacks(showWait)
        val wait = pin.waitMs
        question.text = when {
            wait > 0 -> "Too many tries. Wait ${(wait + 999) / 1000} seconds."
            pin.isSet -> "Enter your PIN"
            chosen == null -> "Choose a PIN for grown-ups"
            else -> "Enter it once more"
        }
        dots.text = List(Pin.LENGTH) { if (it < typed.length) "\u25CF" else "\u25CB" }.joinToString(" ")
        hint.text = problem ?: if (pin.isSet) FORGOTTEN else "It keeps children out of the settings and the trash."
        if (wait > 0) view.postDelayed(showWait, 500)
    }

    private fun type(change: String.() -> String) {
        if (pin.waitMs > 0) return
        typed = typed.change()
        if (typed.length < Pin.LENGTH) return show()
        val done = typed
        typed = ""
        when {
            pin.isSet -> if (pin.isRight(done)) enter() else show("That isn't it.")
            chosen == null -> {
                chosen = done
                show()
            }
            chosen == done -> {
                pin.choose(done)
                enter()
            }
            else -> {
                chosen = null
                show("Those two were different. Start again.")
            }
        }
    }

    private fun enter() {
        main.goHome()
        main.show(ParentScreen(main))
    }

    override fun close() {
        view.removeCallbacks(showWait)
    }

    private companion object {
        const val FORGOTTEN = "Forgot it? A new version of the app can reset it. Never clear the app's data for this. That would delete every picture."
    }
}

/** Packs, trash, storage, and the tablet test until the family trial is over. */
class ParentScreen(main: MainActivity) : Screen(main) {
    override val isForParents = true
    private val settings = main.settings
    private val content = LinearLayout(main).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(18), 0, dp(18), dp(24))
    }
    override val view = LinearLayout(main).apply {
        orientation = LinearLayout.VERTICAL
        addView(main.topBar("For Parents", main::back), MATCH, WRAP)
        addView(ScrollView(main).apply { addView(content) }, LinearLayout.LayoutParams(MATCH, 0, 1f))
    }

    private class Found(val space: PictureStore.Space, val withoutSheet: List<PictureStore.Entry>, val damagedSheets: Int)

    /** The file that the parent can go on with, as this screen shows it. */
    private var waiting: String? = null
    private var isBuilt = false

    override fun refresh() {
        main.load({ Found(main.store.space(), (main.store.pictures() + main.store.trashed()).filter { it.info.sheet.id !in main.pages }, main.sheets.damaged()) }, ::build)
        val doubtful = unreadable()
        MainActivity.importThread.execute {
            main.stage.dropOld()
            val fine = doubtful.filter { it.canBeRead() }
            fine.forEach { main.settings.setReadable(it.id, true) }
            main.runOnUiThread { if (main.screen === this && isBuilt && (fine.isNotEmpty() || main.stage.waiting != waiting)) refresh() }
        }
    }

    private fun unreadable() = settings.unreadableSheets.let { ids -> main.catalog.imported.filter { it.id in ids } }

    private fun build(found: Found) = content.run {
        isBuilt = true
        waiting = main.stage.waiting
        removeAllViews()
        if (found.withoutSheet.isNotEmpty()) {
            title("Pictures without a sheet")
            val (own, others) = found.withoutSheet.map { it.info.sheet.id.substringBefore('/') }.partition { it == ImportedSheets.PACK }
            if (others.isNotEmpty()) text("${pictures(others.size)} can't be shown, because this version of the app doesn't have the pack: ${others.distinct().joinToString()}. Nothing is lost. They come back with a version that has it.")
            if (own.isNotEmpty()) text("${pictures(own.size)} can't be shown, because a sheet that you added can't be read. The files of both are kept.")
        }
        val unreadable = unreadable()
        if (unreadable.isNotEmpty() || found.damagedSheets > 0) {
            title("Sheets that can't be read")
            if (unreadable.isNotEmpty()) text("The files of ${unreadable.joinToString { "\"${it.title}\"" }} are damaged. Nothing was deleted. To color it anew, add it again, and hide the damaged one.")
            if (found.damagedSheets > 0) text("${if (found.damagedSheets == 1) "1 sheet" else "${found.damagedSheets} sheets"} that you added can't be shown at all, because its files are damaged. They are kept.")
        }
        title("My Sheets")
        text("Add coloring pages of your own. They are only on this tablet. If the app is uninstalled or its data is cleared, they are gone, like the pictures.")
        val file = waiting
        if (file != null) {
            addView(main.row(
                main.button("Go On Adding", R.drawable.ic_plus, SUN) { main.show(FrameScreen(main)) },
                main.button("Throw Away", R.drawable.ic_trash) { MainActivity.importThread.execute { main.stage.clear(file); main.runOnUiThread(::refresh) } },
            ), WRAP, WRAP)
            text("A sheet isn't finished yet.")
        } else {
            addView(main.button("Add a File", R.drawable.ic_plus, SUN) { main.picker.pick() }, WRAP, WRAP)
        }
        if (main.catalog.imported.isNotEmpty()) {
            space()
            addView(main.button("Change My Sheets", R.drawable.ic_pictures) { main.show(MySheetsScreen(main)) }, WRAP, WRAP)
        }
        title("Packs")
        for (pack in main.packs.filter { !it.isRetired && it.id != ImportedSheets.PACK }) {
            switch(pack.title, pack.id !in settings.hiddenPacks) { isOn ->
                settings.hiddenPacks = if (isOn) settings.hiddenPacks - pack.id else settings.hiddenPacks + pack.id
            }
        }
        text("Pictures from a hidden pack stay in My Pictures.")
        title("Trash")
        val space = found.space
        text("${pictures(space.trashed.size)}, ${size(space.trashBytes)}")
        addView(main.button("Open Trash", R.drawable.ic_trash) { main.show(TrashScreen(main)) }, WRAP, WRAP)
        title("Save to Photos")
        switch("Photo button in My Pictures", settings.hasPhotoButton) { settings.hasPhotoButton = it }
        text("Turn it off only if this child's profile can't save photos.")
        title("Storage")
        text("${pictures(space.pictures)}, ${size(space.pictureBytes)}. This tablet has ${size(main.filesDir.usableSpace)} left.")
        title("Tablet test")
        text("For trying the app on the Fire tablets. It goes away after the family trial.")
        switch("Show the numbers while coloring and replaying", settings.isTesting) { settings.isTesting = it }
        text("Memory for adding sheets: ${ImportCheck.result(main)}")
        if (file == null) addView(main.button("Memory check", R.drawable.ic_show) { ImportCheck(main).start() }, WRAP, WRAP)
        space()
        addView(main.button("Tablet check", R.drawable.ic_show) { main.startActivity(Intent(main, CheckActivity::class.java)) }, WRAP, WRAP)
    }

    private fun space() = content.addView(View(main), MATCH, main.dp(10))
    private fun title(text: String) = content.addView(main.words(text, 20f).apply { setPadding(0, dp(20), 0, dp(6)) })
    private fun text(text: String) = content.addView(main.words(text, 16f, heavy = false).apply { setPadding(0, 0, 0, dp(8)) })

    private fun switch(label: String, isOn: Boolean, change: (Boolean) -> Unit) = content.addView(
        Switch(main).apply {
            text = label
            textSize = 17f
            setTextColor(INK)
            isChecked = isOn
            setOnCheckedChangeListener { _, now -> change(now) }
        },
        LinearLayout.LayoutParams(minOf(main.resources.displayMetrics.widthPixels - main.dp(36), main.dp(460)), main.dp(56)),
    )

    private fun size(bytes: Long) = Formatter.formatShortFileSize(main, bytes)
}

private fun pictures(count: Int) = if (count == 1) "1 picture" else "$count pictures"

/** The only place where pictures can be deleted for good. */
class TrashScreen(main: MainActivity) : Screen(main) {
    override val isForParents = true
    private var pictures = emptyList<PictureStore.Entry>()
    private var space: PictureStore.Space? = null
    internal var question: AlertDialog? = null
        private set
    private val cards = Cards(main, ::card)
    private val summary = main.words("", 16f, heavy = false).apply { setPadding(dp(20), 0, dp(20), dp(6)) }
    private val empty = main.button("Empty Trash", R.drawable.ic_trash, SUN) {
        val shown = space!! // Whatever comes into the trash from now on stays there.
        val frees = "This frees ${Formatter.formatShortFileSize(main, shown.trashBytes)}"
        // Without pictures, there are only files that couldn't be deleted last time.
        ask(if (shown.trashed.isEmpty()) "Finish deleting?" else "Delete ${pictures(shown.trashed.size)} for good?", "$frees and can't be undone.") {
            main.load({ main.store.emptyTrash(shown.trashed) }) { tell(it) }
        }
    }
    override val view = LinearLayout(main).apply {
        orientation = LinearLayout.VERTICAL
        addView(main.topBar("Trash", main::back, empty), MATCH, WRAP)
        addView(summary, MATCH, WRAP)
        addView(cards.grid, LinearLayout.LayoutParams(MATCH, 0, 1f))
    }

    override fun refresh() = main.load({ main.store.trashed() to main.store.space() }) { (found, space) ->
        pictures = found
        this.space = space
        empty.visibility = if (space.trashBytes > 0) View.VISIBLE else View.GONE
        summary.text = if (found.isEmpty() && space.trashBytes == 0L) "The trash is empty." else "Emptying it frees ${Formatter.formatShortFileSize(main, space.trashBytes)}."
        cards.show(found.size)
    }

    private fun card(position: Int): View {
        val picture = pictures[position]
        val page = main.pages[picture.info.sheet.id]
        val title = page?.title ?: "Missing sheet"
        val preview = PreviewView(main).also { if (page != null) main.previews.show(it, picture, page) }
        val below = LinearLayout(main).apply {
            orientation = LinearLayout.VERTICAL
            addView(main.words(title, 15f).apply { maxLines = 1 })
            addView(main.words(main.day(picture.modified), 14f, heavy = false))
            addView(
                main.row(
                    main.smallButton("Restore", SUN) { main.load({ main.store.putBack(picture.id) }) { if (!it) main.say(FAILED); refresh() } },
                    main.smallButton("Delete", PAPER) {
                        ask("Delete this picture for good?", "$title, ${main.day(picture.modified)}. This can't be undone.") {
                            main.load({ main.store.deleteForever(picture.id) }) { tell(listOf(it)) }
                        }
                    },
                ),
                MATCH, WRAP,
            )
        }
        return main.card(preview, title, below) {}.apply { isClickable = false }
    }

    private fun ask(title: String, text: String, delete: () -> Unit) {
        question?.dismiss()
        question = AlertDialog.Builder(main).setTitle(title).setMessage(text)
            .setNegativeButton("Keep", null).setPositiveButton("Delete Forever") { _, _ -> delete() }.show()
    }

    private fun tell(results: List<Deleted>) {
        val busy = results.count { it == Deleted.BUSY }
        when {
            Deleted.FAILED in results -> main.say(FAILED)
            Deleted.INCOMPLETE in results -> main.say("Some files couldn't be deleted yet, so not all space is free. Empty Trash tries again.")
            busy > 0 -> main.say("${pictures(busy)} still being saved, so not deleted. Try again in a moment.")
            Deleted.NOT_IN_TRASH in results -> main.say("That picture isn't in the trash anymore.")
        }
        refresh()
    }

    override fun close() {
        question?.dismiss()
    }

    private companion object {
        const val FAILED = "That didn't work. Try again later."
    }
}
