package com.ndepetris.coloring

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.view.MotionEvent
import android.widget.GridView
import android.widget.Switch
import androidx.test.platform.app.InstrumentationRegistry
import com.ndepetris.coloring.core.Sheet
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ParentTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = AppDriver()

    @After
    fun finish() = app.finish()

    private fun <T> onStore(work: com.ndepetris.coloring.core.PictureStore.() -> T) = app.onSavingThread { app.main.store.work() }

    private fun holdGear(ms: Long) {
        val gear = app.waitFor("the gear") { app.find("For parents") }
        val start = SystemClock.uptimeMillis()
        fun touch(action: Int) = app.onScreen { gear.dispatchTouchEvent(MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, 20f, 20f, 0)) }
        touch(MotionEvent.ACTION_DOWN)
        Thread.sleep(ms)
        touch(MotionEvent.ACTION_UP)
    }

    private fun type(pin: String) = pin.forEach { app.tap(it.toString()) }

    private fun enterArea() {
        holdGear(2300)
        app.waitFor("the PIN question") { app.find("Choose a PIN for grown-ups") ?: app.find("Enter your PIN") }
        val isNew = app.onScreen { app.find("Enter your PIN") } == null
        type("2468")
        if (isNew) type("2468")
        app.waitFor("the parent area") { app.find("Storage") }
    }

    private fun colorIn(sheet: String) {
        app.tap(sheet)
        app.tap("Fill")
        app.tapPage(app.waitForColoring().page)
        app.onScreen { app.main.back() }
    }

    @Test
    fun aPinIsAskedWaitsAfterFiveWrongTriesAndCanBeResetOnce() {
        val saved = instrumentation.targetContext.getSharedPreferences("pin-test", Context.MODE_PRIVATE)
        saved.edit().clear().commit()
        var now = 1_000_000L
        fun pin(resets: Int = 0) = Pin(saved, resets) { now }
        assertFalse(pin().isSet || pin().isRight(""))
        pin().choose("1234")
        assertTrue(pin().isRight("1234"))
        assertFalse(saved.all.values.any { "1234" in it.toString() })
        repeat(4) { assertFalse(pin().isRight("0000")) }
        assertTrue("four wrong ones don't matter", pin().isRight("1234"))
        repeat(5) { assertFalse(pin().isRight("0000")) }
        assertFalse("also after a restart", pin().isRight("1234"))
        assertEquals(30_000, pin().waitMs)
        now -= 500_000
        assertEquals("a clock that was set back", 30_000, pin().waitMs)
        now += 530_000
        assertTrue(pin().isRight("1234"))

        saved.edit().putString("hiddenPacks", "stays").commit()
        assertFalse(pin(1).isSet)
        pin(1).choose("9876")
        assertTrue("only once", pin(1).isRight("9876"))
        assertEquals("stays", saved.getString("hiddenPacks", null))
        saved.edit().clear().commit()
    }

    @Test
    fun childrenDontGetInByTapping() {
        holdGear(300)
        Thread.sleep(2200)
        assertTrue(app.main.screen is HomeScreen)
        app.tap("For parents")
        app.waitFor("the hint") { app.find("Grown-ups: hold the gear for two seconds.") }
        enterArea()
        app.onScreen { app.main.goHome() }
        holdGear(2300)
        app.waitFor("the PIN question") { app.find("Enter your PIN") }
        type("1111")
        app.waitFor("another try") { app.find("That isn't it.") }
        assertTrue(app.main.screen is PinScreen)
    }

    @Test
    fun theAreaClosesInTheBackground() {
        enterArea()
        app.tap("Open Trash")
        app.waitFor("the trash") { app.find("The trash is empty.") }
        val context = instrumentation.targetContext
        context.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        app.waitFor("Home in the background") { app.main.screen as? HomeScreen }
    }

    @Test
    fun aHiddenPackKeepsItsPicturesButOffersNoNewOnes() {
        app.tap("First Sheets")
        colorIn("Castle Hill")
        app.onScreen { app.main.goHome() }
        enterArea()
        app.onScreen { (app.find("First Sheets") as Switch).isChecked = false }
        app.onScreen { app.main.goHome() }
        app.waitFor("Home") { app.find("Keep Coloring") }
        assertNull(app.onScreen { app.find("First Sheets") })
        val castle = app.main.pages.getValue("generated/castle")
        assertFalse(app.onScreen { app.main.canStart(castle) })
        app.onScreen { app.main.startNew(castle) }
        app.onScreen { app.main.show(PicturesScreen(app.main, castle)) }
        app.waitFor("the picture") { app.find("Castle Hill, Today") }
        assertNull(app.onScreen { app.find("Start New") })
        app.tap("Castle Hill, Today")
        assertEquals(1, app.waitForColoring().page.saver!!.completed)
        app.onScreen { app.main.goHome() }

        enterArea()
        app.onScreen { (app.find("First Sheets") as Switch).isChecked = true }
        app.onScreen { app.main.goHome() }
        app.waitFor("the pack") { app.find("First Sheets") }
    }

    @Test
    fun retiredPacksAreKnown() {
        val old = loadPacks(instrumentation.context.assets).single { it.id == "old" }
        assertTrue(old.isRetired)
        assertEquals("old/boat", old.pages.single().id)
        assertFalse(app.main.packs.single { it.id == "generated" }.isRetired)
    }

    @Test
    fun aMovedSheetKeepsItsIdAndIsStartedFromItsNewPack() {
        val assets = instrumentation.context.assets
        fun pack(id: String, more: String, page: String) =
            readPack(id, """{ "format": 1, "id": "$id", "title": "Pack", $more "pages": [ { "id": "$id/one", "title": "One", "width": 300, "height": 400 }, { "id": "$id/two", "title": "Two", "width": 300, "height": 400 $page } ] }""", assets)
        fun List<Pack>.pages() = withMovedPages().map { pack -> pack.pages.map { it.id } }
        val farm = pack("farm", "\"retired\": true,", ", \"shownIn\": \"zoo\"")
        val zoo = pack("zoo", "", "")
        assertEquals(listOf(listOf("farm/one"), listOf("zoo/one", "zoo/two", "farm/two")), listOf(farm, zoo).pages())
        assertEquals("A sheet must not get lost with a missing pack", listOf(listOf("farm/one", "farm/two")), listOf(farm).pages())
    }

    /** Next to the good pack `old` there are packs with broken JSON, with a page that is too big, and with no file at all. */
    @Test
    fun aDamagedPackDoesntStopTheOthers() {
        assertEquals(4, instrumentation.context.assets.list("packs")!!.size)
        assertEquals(listOf("old"), loadPacks(instrumentation.context.assets).map { it.id })
        val good = """{ "format": 1, "id": "zoo", "title": "Zoo", "pages": [ { "id": "zoo/cat", "title": "Cat", "width": 300, "height": 400 } ] }"""
        fun read(json: String) = runCatching { readPack("zoo", json, instrumentation.context.assets) }
        assertEquals("zoo/cat", read(good).getOrThrow().pages.single().id)
        for ((from, to) in listOf("zoo/cat" to "generated/castle", "\"zoo\"" to "\"farm\"", "300" to "0", "\"title\": \"Cat\"," to "", "pages" to "sheets")) {
            assertTrue(from, read(good.replace(from, to)).isFailure)
        }
    }

    @Test
    fun aPictureWithoutItsPackIsKeptAndTheParentLearnsOfIt() {
        val castle = app.main.pages.getValue("generated/castle")
        val sections = castle.loadSections()
        val painting = Painting(sections)
        val known = castle.sheet(sections)
        onStore { startNew(Sheet("ocean/turtle", 1, known.width, known.height, known.sectionsChecksum)) }.saver.run {
            painted(painting.fill(700f, 300f, 0xFF00FF00.toInt(), Pattern.SOLID)!!)
            close(painting.copyPaint())
        }
        val before = onStore { pictures() }.single().revision
        enterArea()
        app.waitFor("the notice") { app.find("Pictures without a sheet") }
        app.waitFor("the pack's name") { app.find("1 picture can't be shown, because this version of the app doesn't have the pack: ocean. Nothing is lost. They come back with a version that has it.") }
        assertEquals(before, onStore { pictures() }.single().revision)
    }

    @Test
    fun theTrashRestoresAndDeletesOnlyWhatWasAsked() {
        app.tap("First Sheets")
        for (sheet in listOf("Castle Hill", "Rocket Trip", "Friendly Robot")) colorIn(sheet)
        onStore { pictures().forEach { moveToTrash(it.id) } }
        app.onScreen { app.main.goHome() }
        enterArea()
        app.tap("Open Trash")
        fun button(sheet: String, label: String) {
            val card = app.look(sheet)
            app.onScreen { checkNotNull(app.find(label, card)).performClick() }
        }
        fun waitForTrash(size: Int) = app.waitFor("$size pictures in the trash") { app.all<GridView>().firstOrNull { it.count == size } }
        waitForTrash(3)
        button("Castle Hill", "Restore")
        waitForTrash(2)
        assertEquals(listOf("generated/castle"), onStore { pictures() }.map { it.info.sheet.id })
        button("Rocket Trip", "Delete")
        assertEquals("not before the parent has confirmed", 2, onStore { trashed() }.size)
        confirm()
        waitForTrash(1)
        assertEquals(listOf("generated/robot"), onStore { trashed() }.map { it.info.sheet.id })
        app.tap("Empty Trash")
        confirm()
        app.waitFor("an empty trash") { app.find("The trash is empty.") }
        assertEquals(1, onStore { pictures() }.size)
        assertEquals(0L, onStore { space() }.trashBytes)
    }

    private fun confirm() = app.onScreen { (app.main.screen as TrashScreen).question!!.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick() }
}
