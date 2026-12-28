package pl.klawiatura

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class DlugiTekstTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val ctx: Context = instrumentation.targetContext
    private val device = UiDevice.getInstance(instrumentation)
    private val repo = ClipRepository(ctx)

    /** Polskie litery i emoji, żeby cięcie na kawałki trafiało też w trudne miejsca. */
    private fun text(length: Int) = buildString {
        var i = 0
        while (this.length < length) append("Linia ").append(i++).append(": zażółć gęślą jaźń 🙂🙃\n")
    }

    private fun items() = runBlocking { repo.observe().first() }

    @Before
    fun clean() = runBlocking {
        repo.observe().first().forEach { repo.delete(it.id) }
    }

    @Test
    fun baza_oddaje_caly_tekst() = runBlocking {
        val lengths = listOf(10, 100_000, 300_000, 3_000_000)
        for (n in lengths) {
            val t = text(n)
            repo.add(t, 500)
            val item = items().first()
            assertTrue("Podgląd ma być krótki", item.preview.length < 1100)
            assertTrue("Tekst $n znaków wrócił zmieniony", t == repo.fullText(item.id))
            Thread.sleep(5) // kolejność na liście zależy od czasu dodania
        }
        // Powtórzony tekst wraca na górę zamiast się dublować
        repo.add(text(10), 500)
        assertEquals(lengths.size, items().size)
        assertTrue(text(10) == repo.fullText(items().first().id))
    }

    @Test
    fun skopiowane_300_tysiecy_znakow_wkleja_sie_w_calosci() {
        val t = text(300_000)
        openField()
        ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("", t))
        pasteFromKeyboard("01-300-tysiecy")
        waitForPasted(t)
    }

    @Test
    fun wpis_3_miliony_znakow_wkleja_sie_w_calosci() {
        val t = text(3_000_000)
        runBlocking { repo.add(t, 500) }
        openField()
        pasteFromKeyboard("02-3-miliony")
        waitForPasted(t)
    }

    /** Klawiaturę trzeba wybrać tutaj, bo start testów zamyka aplikację i Android przełącza na inną. */
    private fun openField() {
        device.executeShellCommand("ime enable pl.klawiatura/.KeyboardService")
        device.executeShellCommand("ime set pl.klawiatura/.KeyboardService")
        device.executeShellCommand("am start -S -W -n pl.klawiatura.test/pl.klawiatura.ObcePole")
        assertNotNull("Nie widać klawiatury", device.wait(Until.findObject(By.desc("Schowek")), 30_000))
    }

    private fun pasteFromKeyboard(shotName: String) {
        val end = System.currentTimeMillis() + 15_000
        while (items().isEmpty() && System.currentTimeMillis() < end) Thread.sleep(200)
        assertEquals("Klawiatura nie zapamiętała tekstu", 1, items().size)
        device.findObject(By.desc("Schowek")).click()
        val item = device.wait(Until.findObject(By.res("pl.klawiatura:id/clipText")), 10_000)
        shot("$shotName-schowek")
        assertNotNull("Brak wpisu na liście schowka", item)
        item.click()
    }

    private fun waitForPasted(t: String) {
        val expected = ObcePole.opis(t)
        val ok = device.wait(Until.hasObject(By.text(expected)), 60_000) == true
        shot("wklejone-${t.length}")
        val seen = device.findObject(By.textStartsWith("znaki="))?.text
        assertTrue("Miało być: $expected, jest: $seen", ok)
    }

    private fun shot(name: String) {
        Thread.sleep(500)
        val dir = File(ctx.cacheDir, "zrzuty").apply { mkdirs() }
        val bitmap = instrumentation.uiAutomation.takeScreenshot()
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
