package de.ticotronic.strichliste

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.core.view.children
import org.robolectric.shadows.ShadowDialog
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = android.app.Application::class, qualifiers = "de-w411dp-h914dp-xhdpi")
class UiTest {
    @get:Rule val rule = createComposeRule()
    private val today = LocalDate.of(2026, 10, 14)
    private val store by lazy { Store(RuntimeEnvironment.getApplication()) }

    private fun shot(name: String, dialog: Boolean = false) {
        rule.waitForIdle()
        val node = if (dialog) rule.onNode(isDialog()) else rule.onAllNodes(isRoot()).onFirst()
        save((node.fetchSemanticsNode().root as ViewRootForTest).view.rootView, name)
    }

    private fun dialogNode(match: (SemanticsNode) -> Boolean): SemanticsNode {
        fun roots(v: View): List<ViewRootForTest> =
            listOfNotNull(v as? ViewRootForTest) + ((v as? ViewGroup)?.children?.flatMap { roots(it) }?.toList() ?: emptyList())
        return roots(ShadowDialog.getLatestDialog().window!!.decorView)
            .flatMap { it.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true) }.first(match)
    }

    private fun save(view: View, name: String) {
        val f = File("build/shots/$name.png").apply { parentFile!!.mkdirs() }
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { view.draw(Canvas(bitmap)) }
        f.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun tick() = repeat(5) {
        rule.mainClock.advanceTimeBy(200)
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
    }

    private fun start() = rule.setContent { AppTheme { Root(store, today) } }

    @Test fun ablauf() {
        start()
        shot("leer")
        // Textfelder in Dialogen werden unter Robolectric nie "idle" (auch nackte AlertDialogs nicht),
        // deshalb hier direkt über den Semantikbaum bedienen.
        rule.mainClock.autoAdvance = false
        rule.onNodeWithText("Kategorie").performClick()
        tick()
        dialogNode { SemanticsActions.SetText in it.config }.config[SemanticsActions.SetText].action!!(AnnotatedString("Fitnessstudio"))
        tick()
        save(ShadowDialog.getLatestDialog().window!!.decorView, "dialog")
        dialogNode { n -> SemanticsActions.OnClick in n.config && n.config.getOrNull(SemanticsProperties.Text)?.any { it.text == "Speichern" } == true }
            .config[SemanticsActions.OnClick].action!!()
        tick()
        rule.mainClock.autoAdvance = true
        rule.onNodeWithText("Heute").performClick()
        rule.onNodeWithText("Gestern").performClick()
        val id = store.categories.single().id
        assertEquals(setOf(today, today.minusDays(1)), store.days(id))
        rule.onNodeWithText("Rückgängig").performClick()
        rule.waitForIdle()
        assertEquals(setOf(today), store.days(id))

        rule.onNodeWithText("Datum").performClick()
        shot("datum", true)
        rule.onNodeWithText("Eintragen").performClick()
        assertEquals(setOf(today, today.minusDays(2)), store.days(id))

        rule.onNodeWithText("Fitnessstudio", useUnmergedTree = true).performClick()
        rule.onNodeWithContentDescription(longDate(LocalDate.of(2026, 10, 1))).performScrollTo().performClick()
        assertTrue(LocalDate.of(2026, 10, 1) in store.days(id))
        rule.onNodeWithContentDescription(longDate(today.plusDays(1))).performClick()
        assertEquals(3, store.days(id).size) // Zukunft gesperrt

        // Neu geöffnete Datenbank liefert dasselbe
        assertEquals(store.entries, Store(RuntimeEnvironment.getApplication()).entries)

        rule.onNodeWithContentDescription("Kategorie löschen").performClick()
        rule.onNodeWithText("Löschen").performClick()
        rule.waitForIdle()
        assertTrue(store.categories.isEmpty() && store.entries.isEmpty())
    }

    @Test fun sicherung() {
        val id = store.addCategory("Sauna", 3)
        store.set(id, today, true)
        val json = store.export()
        store.deleteCategory(id)
        assertEquals(1, store.import(json))
        assertEquals(0, store.import(json))
        assertEquals(1, store.categories.size)
        assertThrows(Exception::class.java) {
            store.import("""{"format":"strichliste","categories":[{"name":"X","color":1,"days":["kaputt"]}]}""")
        }
        assertEquals(1, Store(RuntimeEnvironment.getApplication()).categories.size) // nichts halb importiert
    }

    private fun sample() {
        val r = java.util.Random(4)
        for ((i, n) in listOf("Fitnessstudio", "Joggen", "Haare geschnitten").withIndex()) {
            val id = store.addCategory(n, i)
            var d = LocalDate.of(2025, 2, 3)
            while (d <= today) {
                if (r.nextInt(100) < listOf(if (d.dayOfWeek.value in setOf(1, 3, 5)) 65 else 8, 15, 3)[i]) store.set(id, d, true)
                d = d.plusDays(1)
            }
        }
    }

    private fun screens(suffix: String) {
        sample(); start()
        shot("liste$suffix")
        rule.onNodeWithText("Fitnessstudio", useUnmergedTree = true).performClick()
        shot("statistik$suffix")
        rule.onNodeWithText("Nach Wochentag").performScrollTo()
        rule.onNodeWithContentDescription("Sonntag", substring = true).performScrollTo()
        shot("statistik2$suffix")
    }

    @Test fun hell() = screens("")
    @Test @Config(qualifiers = "+night") fun dunkel() = screens("-dunkel")
    @Test @Config(fontScale = 1.5f, qualifiers = "+w360dp") fun grosseSchrift() = screens("-gross")
}
