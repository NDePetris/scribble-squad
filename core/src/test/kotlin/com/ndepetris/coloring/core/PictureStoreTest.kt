package com.ndepetris.coloring.core

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.file.Files
import java.util.Random
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PictureStoreTest {
    private val root: File = Files.createTempDirectory("pictures").toFile()
    private val thread = ScheduledThreadPoolExecutor(1)
    private val sheet = Sheet("test/fish", 1, 300, 200, 1234)
    private val random = Random(11)

    @AfterTest
    fun cleanUp() {
        thread.shutdownNow()
        thread.awaitTermination(10, TimeUnit.SECONDS)
        root.deleteRecursively()
        File("${root.path}-trash").deleteRecursively()
    }

    /** Storage that can break at any single step. */
    private class ShakyDisk : Disk() {
        var steps = 0

        /** At this step, storage fails once. */
        var failAt = -1

        /** From this step on, the app is dead. */
        var crashAt = -1
        var isFull = false
        var refusesWrites = false
        var refusesSync = false
        var refusesToDelete = ""
        val isDead get() = crashAt in 1..steps

        /** What an empty battery can't take away. */
        val synced = HashMap<File, Long>()
        private val names = HashMap<RandomAccessFile, File>()

        /** Returns false if the step should stop halfway. */
        private fun step(): Boolean {
            if (isDead) throw IOException("dead")
            steps++
            return steps != failAt && steps != crashAt && !isFull
        }

        private fun fail(): Nothing = throw IOException("step $steps")

        override fun write(file: RandomAccessFile, bytes: ByteArray) {
            if (!step() || refusesWrites) {
                super.write(file, bytes.copyOf(bytes.size / 2))
                fail()
            }
            super.write(file, bytes)
        }

        /** Fails after doing the work, which is the trickier case: the bytes may be there or not. */
        override fun sync(file: RandomAccessFile) = if (step() && !refusesSync) super.sync(file) else fail()
        override fun cut(file: RandomAccessFile, length: Long) = if (step()) super.cut(file, length) else fail()
        override fun rename(from: File, to: File) = if (step()) super.rename(from, to) else fail()
        override fun delete(file: File) = if (step() && (refusesToDelete.isEmpty() || refusesToDelete !in file.name)) super.delete(file) else fail()
    }

    private fun store(disk: Disk = Disk()) = PictureStore(root, thread, disk) { it !is Action.Stroke || it.version == 1 }

    /** Stands in for the canvas. The paint is one number that depends on every stroke and their order. */
    private inner class Canvas(val picture: Picture) {
        var paint = 0
        private val undo = ArrayList<Int>()
        private val redo = ArrayList<Int>()
        val saver = picture.saver
        var actions = 0

        /** The paint after every action, by number. */
        val seen = HashMap<Int, Int>()

        init {
            saver.firstRetryMs = 1
            if (picture.tiles.isNotEmpty()) {
                val pixels = ByteArray(PaintTile.BYTES)
                picture.tiles.single().read(pixels)
                paint = ByteBuffer.wrap(pixels).getInt()
            }
            picture.replay(::apply)
            seen[saver.completed] = paint
        }

        private fun apply(action: Action) {
            val color = if (action is Action.Stroke) action.color else (action as Action.Fill).color
            paint = paint * 31 + color
        }

        fun paint(color: Int = random.nextInt()) {
            undo += paint
            redo.clear()
            val action = if (color % 3 == 0) Action.Fill(1, 1f, 2f, color, 0) else stroke(color)
            apply(action)
            saver.painted(action)
            seen[saver.completed] = paint
        }

        fun undo(): Boolean {
            redo += paint
            paint = undo.removeLastOrNull() ?: return false.also { redo.removeAt(redo.size - 1) }
            saver.undone()
            seen[saver.completed] = paint
            return true
        }

        fun redo(): Boolean {
            undo += paint
            paint = redo.removeLastOrNull() ?: return false.also { undo.removeAt(undo.size - 1) }
            saver.redone()
            seen[saver.completed] = paint
            return true
        }

        fun save() {
            if (!saver.isSavingPaint) saver.savePaint(listOf(PaintTile(0, ByteArray(PaintTile.BYTES).also { ByteBuffer.wrap(it).putInt(paint) })))
        }
    }

    private fun stroke(color: Int, points: Int = 3, version: Int = 1) =
        Action.Stroke(2, version, color, 3, 1, true, FloatArray(points * 2) { it * 1.5f }, IntArray(points) { it * 8 })

    private fun settle() = thread.submit {}.get(10, TimeUnit.SECONDS)

    private fun waitUntil(what: String, isTrue: () -> Boolean) {
        val end = System.nanoTime() + 10_000_000_000
        while (!isTrue()) {
            assertTrue(System.nanoTime() < end, what)
            Thread.sleep(1)
        }
    }

    private fun waitUntilSafe(canvas: Canvas) = waitUntil("everything is saved") {
        canvas.saver.durable == canvas.saver.completed && !canvas.saver.isSavingPaint
    }

    private fun reopen(): Canvas = thread.submit<Canvas> { Canvas(store().openLatest(sheet)) }.get()

    /** Strokes, undo, redo and saved paint, always the same. */
    private fun Canvas.session(each: () -> Unit = ::settle) {
        fun act(action: () -> Unit) {
            action()
            each()
        }
        for (color in 1..3) act { paint(color) }
        act { save() }
        act { undo() }
        act { undo() }
        act { redo() }
        act { save() }
        act { undo() }
        act { paint(4) }
        act { save() }
        act {
            saver.setLinesOnTop(false)
            seen[saver.completed] = paint
        }
        act { paint(5) }
        act { save() }
        act { paint(6) }
    }

    @Test
    fun `a picture opens as it was left`() {
        val canvas = Canvas(store().startNew(sheet))
        canvas.save()
        settle()
        assertTrue(store().pictures(sheet.id).isEmpty(), "a blank picture takes no storage")
        canvas.session()
        val again = reopen()
        assertEquals(canvas.paint, again.paint)
        assertEquals(1, again.picture.replayCount)
        assertEquals(canvas.picture.folder, again.picture.folder)
        assertFalse(again.picture.info.linesOnTop)
        assertEquals(canvas.picture.info.created, again.picture.info.created)
        again.paint(9)
        settle()
        assertEquals(again.paint, reopen().paint)
    }

    @Test
    fun `opening writes no actions and offers no undo`() {
        Canvas(store().startNew(sheet)).session()
        val before = root.walk().filter { it.isFile }.associate { it to it.readBytes().toList() }
        val again = reopen()
        settle()
        assertFalse(again.undo())
        assertEquals(before, root.walk().filter { it.isFile }.associate { it to it.readBytes().toList() })
    }

    /** [lose] can take away what wasn't on the storage chip yet. */
    private fun crashEverywhere(lose: (File, Random) -> Unit) {
        val whole = ShakyDisk()
        Canvas(store(whole).startNew(sheet)).session()
        assertTrue(whole.steps > 30, "only ${whole.steps} steps")
        for (crash in 1..whole.steps) {
            root.listFiles()!!.forEach { it.deleteRecursively() }
            val disk = ShakyDisk().apply { crashAt = crash }
            val canvas = Canvas(store(disk).startNew(sheet))
            canvas.saver.firstRetryMs = 60_000
            var durable = 0
            canvas.session {
                settle()
                if (!disk.isDead) durable = canvas.saver.durable
            }
            assertTrue(disk.isDead)
            durable = maxOf(durable, canvas.saver.durable)
            root.walk().filter { it.isFile }.toList().forEach { lose(it, random) }

            val again = reopen()
            val found = canvas.seen.filter { it.value == again.paint && it.key >= durable }
            assertTrue(durable == 0 || found.isNotEmpty(), "after step $crash, $durable actions were safe, but the paint is ${again.paint}")
            // It must also go on from there.
            again.paint(77)
            again.save()
            waitUntilSafe(again)
            again.paint(78)
            waitUntilSafe(again)
            assertEquals(again.paint, reopen().paint, "going on after step $crash")
        }
    }

    @Test
    fun `a crash at any step keeps everything that was safe`() = crashEverywhere { _, _ -> }

    @Test
    fun `a torn end from an empty battery keeps everything that was safe`() = crashEverywhere { file, random ->
        // The file got longer, but the new part was never filled, or only partly.
        if (file.name.endsWith(".log")) file.appendBytes(ByteArray(random.nextInt(40)).also { if (random.nextBoolean()) random.nextBytes(it) })
    }

    @Test
    fun `a failure at any step is tried again and repeats no action`() {
        val whole = ShakyDisk()
        Canvas(store(whole).startNew(sheet)).session()
        for (fail in 1..whole.steps) {
            root.listFiles()!!.forEach { it.deleteRecursively() }
            val canvas = Canvas(store(ShakyDisk().apply { failAt = fail }).startNew(sheet))
            var trouble = false
            canvas.saver.onTrouble = { trouble = it }
            canvas.session()
            waitUntilSafe(canvas)
            settle()
            assertFalse(trouble)
            val files = PictureFiles(canvas.picture.folder)
            assertEquals(listOf(0), files.logs(), "step $fail")
            val scan = files.scanLog(0, emptyList()) { true }
            assertEquals(LogScan.End.CLEAN, scan.end, "step $fail")
            assertEquals(canvas.saver.completed, scan.last, "step $fail")
            assertEquals(canvas.paint, reopen().paint, "step $fail")
        }
    }

    @Test
    fun `random sessions with crashes always reopen to what was safe`() {
        repeat(60) { round ->
            root.listFiles()!!.forEach { it.deleteRecursively() }
            var canvas = Canvas(store().startNew(sheet))
            repeat(4) {
                val disk = ShakyDisk().apply { crashAt = 1 + random.nextInt(60) }
                canvas = Canvas(if (root.list()!!.isEmpty()) store(disk).startNew(sheet) else store(disk).openLatest(sheet))
                canvas.saver.firstRetryMs = 60_000
                while (!disk.isDead) {
                    when (random.nextInt(8)) {
                        0, 1 -> canvas.undo()
                        2 -> canvas.redo()
                        3 -> canvas.save()
                        else -> canvas.paint()
                    }
                    if (random.nextInt(3) == 0) settle()
                }
                settle()
                val durable = canvas.saver.durable
                val again = reopen()
                assertTrue(durable == 0 || canvas.seen.any { it.key >= durable && it.value == again.paint }, "round $round")
            }
        }
    }

    @Test
    fun `undo and redo across saved paint reopen right`() {
        for (steps in listOf("ppsu", "ppsur", "ppsuup", "ppusr", "ppusrr", "pppuusrr", "pppuusrrsu", "ppuspsuu", "psupsup", "ppsuusrr")) {
            root.listFiles()!!.forEach { it.deleteRecursively() }
            val canvas = Canvas(store().startNew(sheet))
            for (step in steps) {
                when (step) {
                    'p' -> canvas.paint()
                    'u' -> canvas.undo()
                    'r' -> canvas.redo()
                    's' -> canvas.save()
                }
                settle()
                assertEquals(canvas.paint, reopen().paint, "$steps at $step")
            }
        }
    }

    private fun flip(file: File, at: Int) = file.writeBytes(file.readBytes().also { it[at] = (it[at].toInt() xor 0x55).toByte() })

    @Test
    fun `damaged paint falls back to older paint and then to the log, and is kept`() {
        val canvas = Canvas(store().startNew(sheet))
        canvas.session()
        val files = PictureFiles(canvas.picture.folder)
        assertEquals(2, files.paints().size)
        for (left in listOf(1, 0)) {
            flip(files.paint(files.paints().first()), 200)
            assertEquals(canvas.paint, reopen().paint)
            assertEquals(left, files.paints().size)
        }
        assertEquals(2, files.folder.list()!!.count { it.endsWith(".damaged") })
    }

    /** The checksums are right, so only unpacking the pixels shows that something is wrong. */
    private fun breakPixels(files: PictureFiles, number: Int) {
        val saved = files.readPaint(number)
        val junk = PaintTile.decode(ByteBuffer.allocate(105).putInt(0).put(1).put(ByteArray(100) { 0x55 }).rewind() as ByteBuffer)
        files.writePaint(SavedPaint(number, saved.info, listOf(junk)), Disk())
    }

    @Test
    fun `paint that can't be unpacked falls back to older paint and then to the log`() {
        val canvas = Canvas(store().startNew(sheet))
        canvas.session()
        val files = PictureFiles(canvas.picture.folder)
        for (left in listOf(1, 0)) {
            breakPixels(files, files.paints().first())
            val again = reopen()
            assertEquals(canvas.picture.folder, again.picture.folder)
            assertEquals(canvas.paint, again.paint)
            assertEquals(left, files.paints().size)
        }
    }

    @Test
    fun `old paint that is saved after a gap never hides newer actions`() {
        var crash = 0
        do {
            crash++
            root.listFiles()!!.forEach { it.deleteRecursively() }
            val disk = ShakyDisk()
            val canvas = Canvas(store(disk).startNew(sheet))
            canvas.saver.firstRetryMs = 60_000
            canvas.paint(1)
            canvas.paint(2)
            settle()
            // While the writing thread is busy: the paint is copied, two more actions finish, and then the log gets a gap.
            val busy = CountDownLatch(1)
            thread.execute { busy.await() }
            canvas.save()
            canvas.paint(4)
            canvas.paint(5)
            canvas.saver.mostWaitingBytes = 0
            canvas.paint(7)
            assertTrue(canvas.saver.needsPaint)
            disk.crashAt = disk.steps + crash
            busy.countDown()
            settle()
            val durable = canvas.saver.durable
            if (crash > 3) assertEquals(4, durable, "the actions reached the log")
            val again = reopen()
            assertTrue(canvas.seen.any { it.key >= durable && it.value == again.paint }, "after step $crash, $durable actions were safe")
            again.paint(77)
            if (again.saver.needsPaint) again.save()
            waitUntilSafe(again)
            assertEquals(again.paint, reopen().paint, "going on after step $crash")
        } while (disk.isDead)
        assertTrue(crash > 5, "only $crash steps")
    }

    @Test
    fun `the log that knows the most wins over a newer one that is behind`() {
        val canvas = Canvas(store().startNew(sheet))
        canvas.paint(1)
        canvas.paint(2)
        canvas.save()
        settle()
        canvas.paint(4)
        canvas.paint(5)
        settle()
        val files = PictureFiles(canvas.picture.folder)
        files.log(2).writeBytes(files.logStart(2, canvas.picture.info))
        assertEquals(canvas.paint, reopen().paint)
    }

    @Test
    fun `any damaged byte in a log leaves a picture that opens`() {
        val canvas = Canvas(store().startNew(sheet))
        for (color in 1..6) canvas.paint(color)
        settle()
        val file = PictureFiles(canvas.picture.folder).log(0)
        val good = file.readBytes()
        val scan = PictureFiles(canvas.picture.folder).scanLog(0, emptyList()) { true }
        val start = scan.offsets.first().toInt()
        fun check(what: String, wholeActions: Int) {
            val again = reopen()
            assertEquals(canvas.seen[wholeActions] ?: 0, again.paint, what)
            again.paint(50)
            if (again.saver.needsPaint) again.save()
            waitUntilSafe(again)
            assertEquals(again.paint, reopen().paint, what)
            again.picture.folder.deleteRecursively()
            file.parentFile.mkdirs()
        }
        for (at in good.indices) {
            val before = scan.offsets.count { it <= at } - 1
            file.writeBytes(good.copyOf(at))
            if (at >= start) check("cut at $at", scan.offsets.count { it <= at }.let { if (at.toLong() in scan.offsets) it - 1 else before })
            file.parentFile.mkdirs()
            file.writeBytes(good)
            flip(file, at)
            if (at >= start) check("flipped $at", before) else assertNotNull(reopen())
            file.parentFile.mkdirs()
        }
    }

    @Test
    fun `paint survives when the log's start is lost, and the damaged log is kept`() {
        val canvas = Canvas(store().startNew(sheet))
        canvas.paint(1)
        canvas.paint(2)
        canvas.save()
        settle()
        val log = PictureFiles(canvas.picture.folder).log(0)
        flip(log, 20)
        val damaged = log.readBytes().toList()
        val again = reopen()
        assertEquals(canvas.paint, again.paint)
        assertEquals(canvas.picture.info, again.picture.info)
        assertTrue(again.saver.needsPaint)
        again.save()
        waitUntilSafe(again)
        for (color in 5..9) {
            again.paint(color)
            again.save()
            settle()
        }
        assertEquals(again.paint, reopen().paint)
        assertEquals(damaged, log.readBytes().toList())
        val files = PictureFiles(canvas.picture.folder)
        assertTrue(files.logs().first() in files.paints(), "the paint that the new log starts from is still there")
    }

    @Test
    fun `full storage never stops coloring, and everything is saved once there is room`() {
        val disk = ShakyDisk()
        val canvas = Canvas(store(disk).startNew(sheet))
        canvas.saver.mostWaitingBytes = 2_000
        canvas.saver.troubleAfterMs = 20
        val trouble = ArrayList<Boolean>()
        canvas.saver.onTrouble = { trouble += it }
        canvas.paint(1)
        canvas.save()
        settle()
        disk.isFull = true
        for (color in 2..100) canvas.paint(color)
        canvas.save()
        waitUntil("the app notices") { trouble.lastOrNull() == true }
        assertEquals(1, canvas.saver.durable)
        // Half a write may hold a few newer actions, and those count too.
        assertTrue(reopen().paint in canvas.seen.filterKeys { it >= 1 }.values, "the picture still opens")
        for (color in 101..110) canvas.paint(color)
        assertTrue(canvas.undo())
        disk.isFull = false
        waitUntil("the first paint is saved") { !canvas.saver.isSavingPaint }
        while (canvas.saver.needsPaint) {
            canvas.save()
            settle()
        }
        waitUntilSafe(canvas)
        settle()
        assertEquals(false, trouble.last())
        assertEquals(canvas.paint, reopen().paint)
        // Actions go to the new log now, and undo reaches back to before it.
        canvas.paint(200)
        settle()
        assertEquals(canvas.saver.completed, canvas.saver.durable)
        assertFalse(canvas.saver.needsPaint)
        canvas.undo()
        canvas.undo()
        assertTrue(canvas.saver.needsPaint)
        canvas.save()
        waitUntilSafe(canvas)
        assertEquals(canvas.paint, reopen().paint)
    }

    @Test
    fun `a sheet holds many pictures, and the last colored one opens`() {
        val pictures = List(3) { Canvas(store().startNew(sheet)).apply { paint(it + 1) } }
        val other = Canvas(store().startNew(sheet.copy(id = "test/crab"))).apply { paint(9) }
        settle()
        for ((i, canvas) in (pictures + other).withIndex()) {
            canvas.picture.folder.listFiles()!!.forEach { it.setLastModified(1_000_000L + i * 10_000) }
        }
        assertEquals(pictures.reversed().map { it.picture.folder }, store().pictures(sheet.id).map { it.files.folder })
        assertEquals(pictures[2].paint, reopen().paint)
        val oldest = store().pictures(sheet.id).last()
        val again = Canvas(assertNotNull(store().open(oldest, sheet)))
        assertEquals(pictures[0].paint, again.paint)
        again.paint(20)
        settle()
        assertEquals(again.paint, reopen().paint)
    }

    private fun Canvas.leave() = saver.close(
        if (saver.isPaintBehind) listOf(PaintTile(0, ByteArray(PaintTile.BYTES).also { ByteBuffer.wrap(it).putInt(paint) })) else null,
    )

    private fun <T> onThread(work: () -> T): T = thread.submit<T> { work() }.get()

    private fun PictureStore.openAgain(canvas: Canvas) = onThread {
        Canvas(assertNotNull(open(pictures(sheet.id).single { it.id == canvas.picture.folder.name }, sheet)))
    }

    /** Android 9 knows the time of a file only to the second. */
    @Test
    fun `of pictures colored in the same second the newer one comes first`() {
        val store = store()
        val ids = List(6) {
            Thread.sleep(3)
            val canvas = Canvas(onThread { store.startNew(sheet) })
            canvas.paint()
            canvas.leave()
            settle()
            canvas.picture.folder.name
        }
        root.walk().filter { it.isFile }.forEach { it.setLastModified(1_000_000) }
        assertEquals(ids.reversed(), onThread { store.pictures() }.map { it.id })
    }

    @Test
    fun `switching between pictures at once mixes nothing up`() {
        val store = store()
        var canvases = List(4) { onThread { Canvas(store.startNew(sheet)) } }
        repeat(40) {
            canvases = canvases.map { canvas ->
                repeat(1 + random.nextInt(3)) { canvas.paint() }
                if (random.nextBoolean()) canvas.save()
                if (random.nextBoolean()) canvas.undo()
                canvas.leave()
                val again = store.openAgain(canvas)
                assertEquals(canvas.paint, again.paint)
                assertEquals(canvas.picture.folder, again.picture.folder)
                again
            }
        }
        canvases.forEach { it.leave() }
        settle()
        assertEquals(canvases.map { it.paint }, canvases.map { store().openAgain(it).paint })
    }

    @Test
    fun `what storage refused is still saved after the child has left`() {
        val disk = ShakyDisk()
        val store = store(disk)
        val canvas = onThread { Canvas(store.startNew(sheet)) }
        canvas.paint(1)
        settle()
        disk.isFull = true
        canvas.paint(2)
        canvas.save()
        canvas.paint(4)
        canvas.leave()
        settle()
        // Another picture gets along, and the first one still comes back as it was left.
        val other = onThread { Canvas(store.startNew(sheet)) }
        other.paint(9)
        val again = store.openAgain(canvas)
        assertEquals(canvas.paint, again.paint)
        again.paint(5)
        again.leave()
        disk.isFull = false
        waitUntil("both are saved") { again.saver.durable == again.saver.completed && other.saver.durable == 1 }
        settle()
        assertEquals(again.paint, store().openAgain(canvas).paint)
        assertEquals(other.paint, store().openAgain(other).paint)
    }

    /** The writer has nothing left to do, and is about to close or not, when the child paints once more and leaves. */
    @Test
    fun `an action right before closing is still saved`() {
        for (isFull in listOf(false, true)) for (last in listOf("paint", "undo")) {
            root.listFiles()!!.forEach { it.deleteRecursively() }
            val disk = ShakyDisk()
            val store = store(disk)
            val canvas = onThread { Canvas(store.startNew(sheet)) }
            canvas.paint(1)
            canvas.save()
            settle()
            var isLate = false
            canvas.saver.beforeClosing = {
                if (!isLate) {
                    isLate = true
                    disk.isFull = isFull
                    if (last == "paint") canvas.paint(2) else canvas.undo()
                    canvas.leave()
                    assertFalse(canvas.saver.isSafe)
                }
            }
            onThread { canvas.saver.work() }
            assertTrue(isLate)
            settle()
            if (isFull) assertEquals(1, canvas.saver.durable)
            disk.isFull = false
            waitUntil("the last action is safe") { canvas.saver.durable == 2 }
            settle()
            assertEquals(canvas.paint, onThread { Canvas(store().openLatest(sheet)) }.paint, "$last, full: $isFull")
        }
    }

    /** The child taps a picture, goes back before it shows, and taps it again. The first saver hears of it late or early. */
    @Test
    fun `opening, cancelling and opening again keeps one saver and all artwork`() {
        for (isFull in listOf(false, true)) for (firstLetsGo in listOf("before", "after", "at the end")) {
            root.listFiles()!!.forEach { it.deleteRecursively() }
            val disk = ShakyDisk()
            val store = store(disk)
            val canvas = onThread { Canvas(store.startNew(sheet)) }
            canvas.paint(1)
            settle()
            disk.isFull = isFull
            canvas.paint(2)
            canvas.leave()
            settle()
            val cancelled = store.openAgain(canvas)
            assertEquals(canvas.paint, cancelled.paint)
            if (firstLetsGo == "before") cancelled.saver.close()
            var again = store.openAgain(canvas)
            assertEquals(canvas.paint, again.paint, "full: $isFull, $firstLetsGo")
            if (isFull || firstLetsGo != "before") assertTrue(cancelled.saver === again.saver)
            if (firstLetsGo == "after") cancelled.saver.close()
            settle()
            again.paint(3)
            again.save()
            again.paint(4)
            again.leave()
            if (firstLetsGo == "at the end") cancelled.saver.close()
            settle()
            disk.isFull = false
            waitUntil("everything is safe") { again.saver.isSafe }
            settle()
            assertEquals(again.paint, onThread { Canvas(store().openLatest(sheet)) }.paint)
            val last = store.openAgain(canvas)
            assertEquals(again.paint, last.paint)
            assertTrue(last.saver !== again.saver, "the old one has let go")
        }
    }

    @Test
    fun `a picture that somebody is coloring isn't opened a second time`() {
        val disk = ShakyDisk()
        val store = store(disk)
        val canvas = onThread { Canvas(store.startNew(sheet)) }
        canvas.paint(1)
        settle()
        disk.isFull = true
        canvas.paint(2)
        settle()
        assertNull(onThread { store.open(store.pictures().single(), sheet) })
    }

    @Test
    fun `a new picture that storage refuses can still be found and opened`() {
        val disk = ShakyDisk()
        val store = store(disk)
        disk.isFull = true
        val blank = onThread { Canvas(store.startNew(sheet)) }
        blank.leave()
        val canvas = onThread { Canvas(store.startNew(sheet)) }
        canvas.paint(1)
        canvas.leave()
        settle()
        val entry = onThread { store.pictures().single() }
        assertEquals(canvas.picture.folder.name, entry.id)
        assertEquals(1, store.readPaint(entry)!!.second.size, "its preview shows the paint")
        onThread { store.savePreview(entry, byteArrayOf(1)) }
        assertFalse(onThread { store.moveToTrash(entry.id) })
        val again = onThread { Canvas(store.openLatest(sheet)) }
        assertEquals(canvas.paint, again.paint)
        again.paint(2)
        again.leave()
        disk.isFull = false
        waitUntil("it is saved") { again.saver.isSafe }
        settle()
        assertEquals(listOf(entry.id), onThread { store.pictures() }.map { it.id })
        assertEquals(again.paint, onThread { Canvas(store().openLatest(sheet)) }.paint)
    }

    @Test
    fun `a late save never brings a picture back from the trash, and undo loses nothing`() {
        for (putBackFirst in listOf(false, true)) {
            root.listFiles()!!.forEach { it.deleteRecursively() }
            val disk = ShakyDisk()
            val pictures = File(root, "pictures")
            val store = PictureStore(pictures, thread, disk) { true }
            val canvas = onThread { Canvas(store.startNew(sheet)) }
            val id = canvas.picture.folder.name
            canvas.paint(1)
            canvas.save()
            settle()
            disk.isFull = true
            canvas.paint(2)
            canvas.leave()
            settle()
            assertFalse(onThread { store.moveToTrash(id) }, "storage refuses this too")
            assertEquals(1, onThread { store.pictures() }.size)
            // Only the trash works again, while the save waits for its next try.
            canvas.saver.firstRetryMs = 300
            settle()
            val busy = CountDownLatch(1)
            thread.execute {
                disk.isFull = false
                store.moveToTrash(id)
                if (putBackFirst) store.putBack(id)
                busy.countDown()
            }
            busy.await()
            waitUntil("the last paint is saved") { canvas.saver.durable == 2 }
            settle()
            assertEquals(if (putBackFirst) listOf(id) else emptyList(), pictures.list()!!.toList())
            if (!putBackFirst) assertTrue(onThread { store.putBack(id) })
            val again = onThread { Canvas(PictureStore(pictures, thread) { true }.openLatest(sheet)) }
            assertEquals(canvas.paint, again.paint)
        }
    }

    @Test
    fun `a crash while trashing or putting back leaves the whole picture in one place`() {
        val pictures = File(root, "pictures")
        for (crash in 1..2) {
            root.listFiles()!!.forEach { it.deleteRecursively() }
            val disk = ShakyDisk()
            val store = PictureStore(pictures, thread, disk) { true }
            val canvas = onThread { Canvas(store.startNew(sheet)) }
            canvas.session()
            canvas.leave()
            settle()
            val id = canvas.picture.folder.name
            fun files(folder: File) = folder.listFiles().orEmpty().associate { it.name to it.readBytes().toList() }
            val before = files(File(pictures, id))
            disk.crashAt = disk.steps + crash
            onThread { store.moveToTrash(id) && store.putBack(id) }
            val places = listOf(pictures, File(root, "pictures-trash")).map { File(it, id) }.filter { it.exists() }
            assertEquals(before, files(places.single()))
        }
    }

    @Test
    fun `a preview belongs to one revision and is made again after a change`() {
        val store = store()
        val canvas = onThread { Canvas(store.startNew(sheet)) }
        fun entry() = onThread { store.pictures().single() }
        canvas.paint(1)
        canvas.save()
        settle()
        val first = entry()
        assertNull(first.preview)
        assertFalse(first.isPreviewFresh)
        assertEquals(1, store.readPaint(first)!!.second.size)
        onThread { store.savePreview(first, byteArrayOf(1)) }
        assertTrue(entry().isPreviewFresh)
        canvas.paint(2)
        settle()
        assertEquals(listOf<Byte>(1), entry().preview!!.readBytes().toList(), "the old one still shows for now")
        assertFalse(entry().isPreviewFresh)
        onThread { store.savePreview(first, byteArrayOf(9)) }
        assertFalse(entry().isPreviewFresh, "a late preview of the old picture is dropped")
        val second = entry()
        onThread { store.savePreview(second, byteArrayOf(2)) }
        assertEquals(listOf<Byte>(2), entry().preview!!.readBytes().toList())
        assertEquals(1, canvas.picture.folder.list()!!.count { it.startsWith("preview") })
        entry().preview!!.delete()
        assertFalse(entry().isPreviewFresh)
        assertEquals(canvas.paint, reopen().paint)
        // The picture moved, so a late preview must not make a folder where it was.
        val third = entry()
        onThread { store.moveToTrash(third.id); store.savePreview(third, byteArrayOf(3)) }
        assertEquals(0, onThread { store.pictures() }.size)
        assertFalse(File(root, third.id).exists())
        File(root.path + "-trash").deleteRecursively()
    }

    @Test
    fun `paint never goes onto a sheet that changed`() {
        val canvas = Canvas(store().startNew(sheet))
        canvas.session()
        for (changed in listOf(sheet.copy(sectionsChecksum = 5), sheet.copy(width = 301), sheet.copy(version = 2))) {
            assertNull(store().open(store().pictures(sheet.id).single(), changed))
            assertNotEquals(canvas.picture.folder, store().openLatest(changed).folder)
        }
        assertEquals(canvas.paint, reopen().paint)
    }

    @Test
    fun `a sticker has its own tiles, and can be undone`() {
        val count = PaintTile.countOn(sheet)
        val picture = thread.submit<Picture> { store().openLatest(sheet) }.get()
        fun tile(index: Int) = PaintTile(index, ByteArray(PaintTile.BYTES) { index.toByte() })
        picture.saver.painted(stroke(1))
        picture.saver.painted(Action.ShapedSticker(1, 101, StickerPlace(5f, 5f, 300f, 20f), 0))
        picture.saver.savePaint(listOf(tile(0), tile(2 * count - 1)))
        settle()
        val pixels = ByteArray(PaintTile.BYTES)
        fun format(number: Int) = String(File(picture.folder, "paint-$number.bin").readBytes().copyOfRange(8, 12))
        assertEquals("SSP2", format(2))
        val saved = thread.submit<Picture> { store().openLatest(sheet) }.get()
        assertEquals(listOf(0, 2 * count - 1), saved.tiles.map { it.index })
        saved.tiles.last().read(pixels)
        assertEquals((2 * count - 1).toByte(), pixels[7])

        picture.saver.undone()
        settle()
        val undone = ArrayList<Action>()
        thread.submit<Picture> { store().openLatest(sheet) }.get().replay { undone += it }
        assertTrue(undone.single() is Action.Stroke)

        picture.saver.savePaint(listOf(tile(0), tile(count - 1)))
        settle()
        assertEquals("SSP1", format(3), "without stickers, the format from before")
        assertEquals(listOf(0, count - 1), thread.submit<Picture> { store().openLatest(sheet) }.get().tiles.map { it.index })
        picture.saver.painted(stroke(2))

        picture.saver.savePaint(listOf(tile(2 * count))) // No such place, so older paint and the log are used.
        settle()
        assertTrue(thread.submit<Picture> { store().openLatest(sheet) }.get().tiles.none { it.index == 2 * count })
    }

    @Test
    fun `an action from a newer app stops the log there`() {
        val canvas = Canvas(store().startNew(sheet))
        canvas.paint(1)
        canvas.saver.painted(stroke(2, version = 2))
        settle()
        val again = reopen()
        assertEquals(canvas.seen[1], again.paint)
        assertTrue(again.saver.needsPaint)
    }

    @Test
    fun `every kind of action reads back the same`() {
        val read = Action.read(Action.write(7, stroke(-5, points = 400)))
        val stroke = read.second as Action.Stroke
        assertEquals(7, read.first)
        assertEquals(listOf(2, 1, -5, 3, 1, true), listOf(stroke.tool, stroke.version, stroke.color, stroke.pattern, stroke.size, stroke.stayInside))
        assertEquals(List(800) { it * 1.5f }, stroke.points.toList())
        assertEquals(List(400) { it * 8 }, stroke.times.toList())
        assertEquals(true, (Action.read(Action.write(8, Action.LinesOnTop(true))).second as Action.LinesOnTop).on)
        val sticker = Action.read(Action.write(9, Action.Sticker(1, 124, 1.5f, 2.5f, 3, -5))).second as Action.Sticker
        assertEquals(listOf<Any>(1, 124, 1.5f, 2.5f, 3, -5), listOf(sticker.version, sticker.sticker, sticker.x, sticker.y, sticker.size, sticker.color))
        val shaped = Action.ShapedSticker(1, 7, StickerPlace(1.5f, 2.5f, 333.25f, -92.5f), -6)
        val again = Action.read(Action.write(10, shaped)).second as Action.ShapedSticker
        assertEquals(listOf<Any>(1, 7, shaped.place, -6), listOf(again.version, again.sticker, again.place, again.color))
        val stamp = Action.read(Action.write(11, Action.Stamp(1, 7, shaped.place, -6))).second as Action.Stamp
        assertEquals(listOf<Any>(1, 7, shaped.place, -6), listOf(stamp.version, stamp.sticker, stamp.place, stamp.color))
        assertEquals(listOf<Byte>(6, 7, 8), listOf(sticker, shaped, stamp).map { Action.write(1, it)[4] }, "never change these")
        val wrong = listOf(Float.NaN, Float.NEGATIVE_INFINITY, 1e30f).flatMap { listOf(StickerPlace(it, 0f, 100f), StickerPlace(0f, it, 100f), StickerPlace(0f, 0f, it), StickerPlace(0f, 0f, 100f, it)) } +
            listOf(StickerPlace(0f, 0f, 0f), StickerPlace(0f, 0f, -100f), StickerPlace(0f, 0f, 100f, 180.5f))
        for (place in wrong) assertFailsWith<DamagedException>("$place") { Action.read(Action.write(1, Action.ShapedSticker(1, 7, place, 0))) }
        for (place in wrong) assertFailsWith<DamagedException>("$place") { Action.read(Action.write(1, Action.Stamp(1, 7, place, 0))) }
        assertTrue(Action.write(1, stroke(1, points = Action.MOST_POINTS)).size <= Action.MOST_BYTES)
        for (bad in listOf(Float.NaN, Float.POSITIVE_INFINITY, 1e30f)) {
            assertFailsWith<DamagedException> { Action.read(Action.write(1, Action.Fill(1, bad, 0f, 0, 0))) }
        }
    }

    private fun contents() = root.walk().filter { it.isFile }.associate { it to it.readBytes().toList() }
    private val trash = File("${root.path}-trash")

    /** The paint at the end, and the one that replaying every step gives. */
    private fun Artwork.paints(): Pair<Int, Int> {
        fun number(tiles: List<PaintTile>) = tiles.singleOrNull()?.let { tile -> ByteBuffer.wrap(ByteArray(PaintTile.BYTES).also(tile::read)).getInt() } ?: 0
        fun Int.then(action: Action) = this * 31 + if (action is Action.Stroke) action.color else (action as Action.Fill).color
        var end = number(tiles)
        finish { end = end.then(it) }
        var replayed = number(start)
        for (i in 0 until steps) replayed = replayed.then(step(i))
        return end to replayed
    }

    @Test
    fun `a replay skips undone steps, ends on the picture and changes no file`() {
        val store = store()
        val canvas = Canvas(store.startNew(sheet))
        canvas.session()
        canvas.saver.close()
        settle()
        val before = contents()
        val artwork = onThread { store.artwork(store.pictures().single())!! }
        assertEquals(canvas.paint to canvas.paint, artwork.paints())
        assertEquals(4, artwork.steps, "1, 4, 5 and 6")
        assertEquals(listOf(true, false), artwork.durations.map { it == 0 }.distinct().sortedDescending())
        assertFalse(artwork.info.linesOnTop)
        assertEquals(before, contents())
        // It was read at one moment, so nothing that happens later reaches it.
        val again = onThread { Canvas(store.open(store.pictures().single(), sheet)!!) }
        repeat(20) { again.paint() }
        again.save()
        waitUntilSafe(again)
        again.saver.close()
        settle()
        val id = again.picture.folder.name
        assertTrue(onThread { store.moveToTrash(id) })
        assertEquals(PictureStore.Deleted.YES, onThread { store.deleteForever(id) })
        assertEquals(canvas.paint to canvas.paint, artwork.paints())
        artwork.close()
        assertFailsWith<IOException> { artwork.step(0) }
    }

    @Test
    fun `a replay and a photo have what storage still refuses`() {
        val disk = ShakyDisk()
        val store = store(disk)
        val canvas = Canvas(store.startNew(sheet))
        canvas.saver.firstRetryMs = 60_000
        canvas.paint(1)
        canvas.save()
        settle()
        disk.isFull = true
        canvas.paint(2)
        canvas.saver.close(listOf(PaintTile(0, ByteArray(PaintTile.BYTES).also { ByteBuffer.wrap(it).putInt(canvas.paint) })))
        settle()
        val artwork = onThread { store.artwork(store.pictures().single())!! }
        assertEquals(canvas.paint, artwork.paints().first)
        assertEquals(1, artwork.steps, "the second is only in the paint")
    }

    @Test
    fun `a replay doesn't read what a failed save writes again`() {
        val disk = ShakyDisk()
        val store = store(disk)
        val canvas = Canvas(store.startNew(sheet))
        canvas.saver.firstRetryMs = 60_000
        repeat(3) { canvas.paint() }
        settle()
        val log = PictureFiles(canvas.picture.folder).log(0)
        val sure = log.length()
        val surePaint = canvas.paint
        disk.refusesSync = true
        repeat(2) { canvas.paint() }
        canvas.saver.close(listOf(PaintTile(0, ByteArray(PaintTile.BYTES).also { ByteBuffer.wrap(it).putInt(canvas.paint) })))
        settle()
        val longer = log.length()
        assertTrue(longer > sure, "whole actions are in the file, but nobody knows if they last")
        onThread { store.artwork(store.pictures().single())!! }.use { artwork ->
            assertEquals(longer, log.length())
            assertEquals(3, artwork.steps)
            disk.refusesWrites = true
            onThread { canvas.saver.work() } // Cuts the end off, and then writes only a part of it.
            assertTrue(log.length() in sure until longer)
            assertEquals(canvas.paint to surePaint, artwork.paints(), "the finished picture is from memory")
        }
        disk.refusesWrites = false
        disk.refusesSync = false
        onThread { canvas.saver.work() }
        assertEquals(canvas.paint, reopen().paint)
    }

    @Test
    fun `a replay starts from saved paint if the log does`() {
        val store = store()
        val canvas = Canvas(store.startNew(sheet))
        canvas.saver.mostWaitingBytes = 0
        canvas.paint(1)
        canvas.save()
        waitUntilSafe(canvas)
        canvas.saver.mostWaitingBytes = 1_000_000
        repeat(3) { canvas.paint() }
        canvas.saver.close()
        settle()
        val entry = onThread { store.pictures().single() }
        onThread { store.artwork(entry)!! }.use {
            assertEquals(3, it.steps)
            assertEquals(canvas.paint to canvas.paint, it.paints())
        }
        // Without that paint there is no way to show how it was made, but maybe still the picture.
        val files = PictureFiles(canvas.picture.folder)
        flip(files.paint(1), 200)
        val before = contents()
        onThread { store.artwork(entry) }?.use { assertEquals(0, it.steps) }
        assertEquals(before, contents())
    }

    @Test
    fun `a damaged or newer log still gives the finished picture`() {
        val store = store()
        val canvas = Canvas(store.startNew(sheet))
        repeat(3) { canvas.paint() }
        settle()
        val length = PictureFiles(canvas.picture.folder).log(0).length()
        val half = canvas.paint
        val newer = stroke(5, version = 2)
        canvas.saver.painted(newer)
        canvas.paint = canvas.paint * 31 + 5
        canvas.save()
        canvas.saver.close()
        settle()
        val entry = onThread { store.pictures().single() }
        onThread { store.artwork(entry)!! }.use { assertEquals(canvas.paint to half, it.paints()) }
        flip(PictureFiles(canvas.picture.folder).log(0), length.toInt() - 5)
        onThread { store.artwork(entry)!! }.use {
            assertEquals(canvas.paint, it.paints().first)
            assertEquals(2, it.steps)
        }
        PictureFiles(canvas.picture.folder).log(0).delete()
        onThread { store.artwork(entry)!! }.use { assertEquals(canvas.paint to 0, it.paints()) }
    }

    private fun PictureStore.trashOne(): Canvas = Canvas(startNew(sheet)).also {
        it.paint()
        it.save()
        it.saver.close()
        settle()
        assertTrue(onThread { moveToTrash(it.picture.folder.name) })
    }

    @Test
    fun `only pictures in the trash can be deleted, and only those`() {
        val store = store()
        val gone = store.trashOne()
        val back = store.trashOne()
        val kept = Canvas(store.startNew(sheet)).apply { paint(); saver.close() }
        settle()
        assertEquals(2, onThread { store.trashed() }.size)
        val id = back.picture.folder.name
        assertTrue(onThread { store.putBack(id) })
        val before = contents()
        // The parent asked while the picture was being put back.
        assertEquals(PictureStore.Deleted.NOT_IN_TRASH, onThread { store.deleteForever(id) })
        for (odd in listOf("", ".", "..", "../${root.name}", "../${root.name}/$id", "/tmp", kept.picture.folder.name)) {
            assertEquals(PictureStore.Deleted.NOT_IN_TRASH, onThread { store.deleteForever(odd) }, odd)
        }
        val link = Files.createSymbolicLink(File(trash, "link").toPath(), File(root, id).toPath()).toFile()
        assertEquals(PictureStore.Deleted.NOT_IN_TRASH, onThread { store.deleteForever("link") })
        link.delete()
        assertEquals(before, contents())
        assertEquals(listOf(gone.picture.folder.name), onThread { store.space() }.trashed)
        assertTrue(onThread { store.space() }.trashBytes > 0)
        assertEquals(listOf(PictureStore.Deleted.YES), onThread { store.emptyTrash(store.space().trashed) })
        assertFalse(onThread { store.putBack(gone.picture.folder.name) })
        assertEquals(emptyList(), trash.list()!!.toList())
        assertEquals(before, contents())
        assertEquals(0L, onThread { store.space() }.trashBytes)
    }

    @Test
    fun `emptying the trash skips a picture that is still being saved, and doesn't come back for it`() {
        val disk = ShakyDisk()
        val store = store(disk)
        val done = store.trashOne()
        val busy = Canvas(store.startNew(sheet))
        busy.saver.firstRetryMs = 60_000
        busy.paint()
        settle()
        disk.isFull = true
        busy.paint()
        busy.save()
        busy.saver.close()
        settle()
        // Moving and deleting work again, but writing doesn't.
        disk.isFull = false
        disk.refusesWrites = true
        val id = busy.picture.folder.name
        assertTrue(onThread { store.moveToTrash(id) })
        assertEquals(PictureStore.Deleted.BUSY, onThread { store.deleteForever(id) })
        // The parent sees one picture and confirms. Meanwhile the other is saved, and could be deleted too.
        val confirmed = onThread { store.space() }.trashed
        assertEquals(listOf(done.picture.folder.name), confirmed)
        assertEquals(PictureStore.Deleted.BUSY, onThread { store.emptyTrash(listOf(id)) }.single())
        disk.refusesWrites = false
        onThread { busy.saver.work() }
        settle()
        assertEquals(2, onThread { store.space() }.trashed.size)
        assertEquals(listOf(PictureStore.Deleted.YES), onThread { store.emptyTrash(confirmed) })
        assertEquals(listOf(id), trash.list()!!.toList())
        assertFalse(done.picture.folder.exists())
        assertTrue(onThread { store.putBack(id) })
        assertEquals(busy.paint, reopen().paint)
    }

    @Test
    fun `files that storage keeps don't count as deleted`() {
        val disk = ShakyDisk()
        val store = store(disk)
        store.trashOne()
        val before = onThread { store.space() }
        disk.refusesToDelete = "paint-"
        assertEquals(listOf(PictureStore.Deleted.INCOMPLETE), onThread { store.emptyTrash(before.trashed) })
        val after = onThread { store.space() }
        assertEquals(emptyList(), after.trashed)
        assertTrue(after.trashBytes in 1 until before.trashBytes, "only what is really gone was freed")
        assertEquals(listOf(PictureStore.Deleted.INCOMPLETE), onThread { store.emptyTrash(emptyList()) })
        disk.refusesToDelete = ""
        assertEquals(listOf(PictureStore.Deleted.YES), onThread { store.emptyTrash(emptyList()) })
        assertEquals(0L, onThread { store.space() }.trashBytes)
    }

    @Test
    fun `a late preview doesn't bring a deleted picture back`() {
        val store = store()
        store.trashOne()
        val entry = onThread { store.trashed().single() }
        assertNotNull(store.readPaint(entry))
        assertEquals(PictureStore.Deleted.YES, onThread { store.deleteForever(entry.id) })
        onThread { store.savePreview(entry, ByteArray(10)) }
        assertEquals(emptyList(), trash.list()!!.toList())
        assertNull(store.readPaint(entry))
    }

    @Test
    fun `a crash while deleting leaves a whole picture or none`() {
        for (crash in 1..8) {
            val disk = ShakyDisk()
            val store = store(disk)
            store.trashOne()
            disk.crashAt = disk.steps + crash
            onThread { store.emptyTrash(store.space().trashed) }
            val next = store()
            val left = onThread { next.trashed() }
            assertTrue(left.size == if (crash == 1) 1 else 0, "after step $crash")
            onThread { next.emptyTrash(next.space().trashed) }
            assertEquals(emptyList(), trash.list()!!.toList(), "after step $crash")
        }
    }
}
