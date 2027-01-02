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
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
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
    private val prefs by lazy { Prefs(RuntimeEnvironment.getApplication()) }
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

    private fun clickInDialog(text: String) {
        dialogNode { n -> SemanticsActions.OnClick in n.config && n.config.getOrNull(SemanticsProperties.Text)?.any { it.text == text } == true }
            .config[SemanticsActions.OnClick].action!!()
        tick()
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

    private fun start() = rule.setContent { AppTheme { Root(store, prefs, today) } }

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
        clickInDialog("Speichern")
        rule.mainClock.autoAdvance = true
        val id = store.categories.single().id
        fun days() = store.of(id).map { it.day }

        rule.onNodeWithText("Heute").performClick()
        rule.onNodeWithText("Heute").performClick()
        rule.onNodeWithText("Gestern").performClick()
        assertEquals(listOf(today.minusDays(1), today, today), days())
        rule.onNodeWithText("Heute 2×").assertExists()
        shot("meldung")
        rule.onNodeWithText("Rückgängig").performClick()
        rule.waitForIdle()
        assertEquals(listOf(today, today), days())

        rule.onNodeWithText("Datum").performClick()
        shot("datum", true)
        rule.onNodeWithText("Eintragen").performClick()
        assertEquals(today.minusDays(2), days().first())

        // Notiz direkt aus der Meldung heraus
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        rule.onNodeWithText("Notiz").performClick()
        tick()
        dialogNode { SemanticsActions.SetText in it.config }.config[SemanticsActions.SetText].action!!(AnnotatedString("Beintraining"))
        tick()
        save(ShadowDialog.getLatestDialog().window!!.decorView, "notiz")
        clickInDialog("Speichern")
        rule.mainClock.autoAdvance = true
        assertEquals("Beintraining", store.of(id).first().note)

        rule.onNodeWithText("Fitnessstudio", useUnmergedTree = true).performClick()
        val first = longDate(LocalDate.of(2026, 10, 1))
        scrollTo("Nach Wochentag")
        rule.onNodeWithContentDescription(first).performClick()
        assertEquals(LocalDate.of(2026, 10, 1), days().first())
        rule.onNodeWithContentDescription(longDate(today.plusDays(1))).performClick()
        assertEquals(4, days().size) // Zukunft gesperrt
        rule.onNodeWithContentDescription(longDate(today)).performSemanticsAction(SemanticsActions.OnClick) // Meldung kann ihn verdecken
        shot("tag", true)
        rule.onNodeWithText("Weiterer Eintrag").performClick()
        rule.waitForIdle()
        assertEquals(3, days().count { it == today })

        rule.onNodeWithContentDescription("Kategorie löschen").performClick()
        rule.onNodeWithText("Löschen").performClick()
        rule.waitForIdle()
        assertTrue(store.categories.isEmpty() && store.entries.isEmpty())
    }

    @Test fun zeitraumUmstellen() {
        val id = store.addCategory("Sauna", 3)
        for (d in listOf("2024-05-01", "2025-12-01", "2026-01-15", "2026-10-01")) store.add(id, LocalDate.parse(d))
        start()
        rule.onNodeWithText("Sauna", useUnmergedTree = true).performClick()
        rule.onNodeWithText("3×").assertExists()
        rule.onNodeWithText("Jahr").performClick()
        rule.onNodeWithText("2×").assertExists()
        rule.onNodeWithText("Alles").performClick()
        rule.onNodeWithText("4×").assertExists()
        rule.onNodeWithText("Von/Bis").performClick()
        rule.onNodeWithText("Von 01.05.2024").assertExists()
        assertEquals(PeriodKind.CUSTOM, Prefs(RuntimeEnvironment.getApplication()).period.kind) // gemerkt
    }

    @Test fun heatmapTippen() {
        val id = store.addCategory("Sauna", 3)
        store.add(id, today, "mit Ina")
        start()
        rule.onNodeWithText("Sauna", useUnmergedTree = true).performClick()
        rule.onNodeWithContentDescription("Heatmap", substring = true).performTouchInput {
            // letzte Spalte, Zeile Mittwoch
            val cell = 18.dp.toPx()
            click(Offset(width - cell / 2, height - cell * 4.5f))
        }
        rule.onNodeWithText(longDate(today)).assertExists()
        rule.onNode(hasText("mit Ina") and hasAnyAncestor(isDialog())).assertExists()
    }

    @Test fun erinnerungEinstellen() {
        start()
        rule.onNodeWithContentDescription("Menü").performClick()
        rule.onNodeWithText("Erinnerung").performClick()
        rule.onNodeWithText("Erinnern").performClick()
        rule.onNodeWithContentDescription("Mehr Tage").performClick()
        rule.onNodeWithText("Nach 8 Tagen").assertExists()
        shot("erinnerung", true)
        assertTrue(prefs.reminderOn)
    }

    private fun scrollTo(text: String) { rule.onNodeWithTag("detail").performScrollToNode(hasText(text)) }

    @Test fun zielAnlegen() {
        start()
        rule.mainClock.autoAdvance = false
        rule.onNodeWithText("Kategorie").performClick()
        tick()
        dialogNode { SemanticsActions.SetText in it.config }.config[SemanticsActions.SetText].action!!(AnnotatedString("Joggen"))
        tick()
        clickInDialog("Mindestens")
        clickInDialog("pro Monat")
        save(ShadowDialog.getLatestDialog().window!!.decorView, "ziel")
        clickInDialog("Speichern")
        rule.mainClock.autoAdvance = true
        assertEquals(Goal(2, GoalUnit.MONTH), store.categories.single().goal)
        rule.onNodeWithText("0 von 2 diesen Monat", substring = true).assertExists()
        rule.onNodeWithText("Heute").performClick()
        rule.onNodeWithText("Heute").performClick()
        rule.onNodeWithText("2 von 2 diesen Monat · Ziel erreicht", substring = true).assertExists()
    }

    @Test fun obergrenzeAnlegen() {
        start()
        rule.mainClock.autoAdvance = false
        rule.onNodeWithText("Kategorie").performClick()
        tick()
        dialogNode { SemanticsActions.SetText in it.config }.config[SemanticsActions.SetText].action!!(AnnotatedString("Fast Food"))
        tick()
        clickInDialog("Höchstens")
        save(ShadowDialog.getLatestDialog().window!!.decorView, "grenze-dialog")
        clickInDialog("Speichern")
        rule.mainClock.autoAdvance = true
        assertEquals(Goal(2, GoalUnit.WEEK, atMost = true), store.categories.single().goal)
        rule.onNodeWithText("0 von 2 diese Woche · noch 2× frei", substring = true).assertExists()
        rule.onNodeWithText("Heute").performClick()
        rule.onNodeWithText("Heute").performClick()
        rule.onNodeWithText("2 von 2 diese Woche · Grenze erreicht", substring = true).assertExists()
        rule.onNodeWithText("Grenze für diese Woche erreicht", substring = true).assertExists()
        rule.onNodeWithText("Heute 2×").performClick() // gesperrt wird nie
        rule.onNodeWithText("3 von 2 diese Woche · 1× darüber", substring = true).assertExists()
        assertEquals(3, store.entries.values.flatten().size)
        shot("grenze-meldung")
    }

    private fun grenzen(suffix: String) {
        for ((i, n) in listOf(1, 2, 3, 14).withIndex()) {
            val id = store.addCategory(listOf("Fast Food", "Alkohol", "Süßigkeiten", "Kaffee")[i], i * 2 + 1, Goal(if (i == 3) 12 else 2, GoalUnit.WEEK, atMost = true))
            for (w in 1L..8L) repeat((w % 4).toInt()) { store.add(id, today.minusWeeks(w)) }
            repeat(n) { store.add(id, today) }
        }
        start()
        shot("grenzen$suffix")
        rule.onNodeWithText("Süßigkeiten", useUnmergedTree = true).performClick()
        rule.onNodeWithText("Ziel: höchstens 2× pro Woche").assertExists()
        rule.onNodeWithText("Eingehalten in", substring = true).assertExists()
        shot("grenzstatistik$suffix")
    }

    @Test fun grenzenHell() = grenzen("")
    @Test @Config(qualifiers = "+night") fun grenzenDunkel() = grenzen("-dunkel")

    private fun syncDialog(name: String, account: Account?, connecting: Boolean = false, error: String? = null) {
        var open by mutableStateOf(false)
        rule.setContent {
            AppTheme {
                if (open) SyncDialogContent(account, false, connecting, false, error, java.time.Instant.parse("2027-01-02T09:12:00Z"), { _, _ -> }, {}, {}, {}, {})
            }
        }
        rule.mainClock.autoAdvance = false // Textfeld im Dialog, siehe ablauf()
        open = true
        androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        tick()
        save(ShadowDialog.getLatestDialog().window!!.decorView, name)
    }

    @Test fun syncVerbunden() = syncDialog("sync-ok", Account("https://cloud.example.de", "rolf", "", "rolf"))
    @Test fun syncWartet() = syncDialog("sync-wartet", null, connecting = true)
    @Test @Config(qualifiers = "+night") fun syncNeu() = syncDialog("sync-neu", null)
    @Test fun syncFehler() = syncDialog(
        "sync-fehler", Account("https://cloud.example.de", "rolf", "", "rolf"), error = "Anmeldung nicht mehr gültig. Bitte trennen und neu verbinden."
    )

    private fun tag(d: LocalDate) = rule.onNode(
        hasText(d.format(java.time.format.DateTimeFormatter.ofPattern("EEEE, d. MMMM yyyy", java.util.Locale.GERMAN)), substring = true) and hasAnyAncestor(isDialog())
    )

    @Test fun vonBis() {
        val id = store.addCategory("Urlaub", 2, Goal(3, GoalUnit.MONTH, atMost = true))
        store.add(id, today.minusDays(4), "schon da")
        start()
        rule.onNodeWithText("Datum").performClick()
        rule.onNodeWithText("Von–bis").performClick()
        rule.onNodeWithText("Ersten Tag antippen").assertExists()
        tag(today.minusDays(6)).performClick()
        tag(today.minusDays(1)).performClick()
        rule.onNodeWithText("1 davon schon eingetragen", substring = true).assertExists()
        shot("vonbis", true)
        rule.onNodeWithText("5 Tage eintragen").performClick()
        rule.waitForIdle()
        assertEquals((6L downTo 1L).map { today.minusDays(it) }, store.of(id).map { it.day })
        rule.onNodeWithText("1 Tag war schon eingetragen", substring = true).assertExists()
        rule.onNodeWithText("um 3× überschritten", substring = true).assertExists()
        shot("vonbis-meldung")
        rule.onNodeWithText("Rückgängig").performClick()
        rule.waitForIdle()
        assertEquals(listOf("schon da"), store.of(id).map { it.note })
    }

    @Test @Config(qualifiers = "+w360dp-h640dp-night") fun vonBisKleinerBildschirm() {
        store.addCategory("Urlaub", 2); start()
        rule.onNodeWithText("Datum").performClick()
        shot("eintag-klein", true)
        rule.onNodeWithText("Ein Tag").assertIsDisplayed()
        rule.onNodeWithText("Eintragen").assertIsDisplayed()
        rule.onNodeWithText("Von–bis").performClick()
        shot("vonbis-klein", true)
        rule.onNodeWithText("Abbrechen").assertIsDisplayed()
    }

    private fun vergleich(suffix: String) {
        sample(); start()
        rule.onNodeWithText("Fitnessstudio", useUnmergedTree = true).performClick()
        scrollTo("Mit Kategorie vergleichen")
        rule.onNodeWithText("Mit Kategorie vergleichen").performClick()
        rule.onNodeWithText("Joggen").performClick()
        scrollTo("Vergleich beenden")
        rule.onNodeWithText("Beide am selben Tag", substring = true).assertExists()
        shot("vergleich$suffix")
        rule.onNodeWithContentDescription("Heatmap", substring = true).performTouchInput {
            val cell = 18.dp.toPx()
            click(Offset(width - cell / 2, height - cell * 4.5f))
        }
        rule.onNodeWithText("Fitnessstudio eintragen").assertExists()
        shot("vergleichtag$suffix", true)
    }

    @Test fun vergleichHell() = vergleich("")
    @Test @Config(qualifiers = "+night") fun vergleichDunkel() = vergleich("-dunkel")

    private fun widget(name: String) {
        sample()
        val context = RuntimeEnvironment.getApplication()
        val root = android.view.LayoutInflater.from(context).inflate(R.layout.widget, null) as ViewGroup
        root.removeView(root.findViewById(R.id.widget_list)) // Zeilen statt über die Liste direkt einhängen
        for (c in store.categories) root.addView(Widget.row(context, c, store.of(c.id), today).apply(context, root))
        val d = context.resources.displayMetrics.density
        fun px(dp: Int) = View.MeasureSpec.makeMeasureSpec((dp * d).toInt(), View.MeasureSpec.EXACTLY)
        root.measure(px(230), px(210))
        root.layout(0, 0, root.measuredWidth, root.measuredHeight)
        save(root, name)
    }

    @Test fun widgetHell() = widget("widget")
    @Test @Config(qualifiers = "+night") fun widgetDunkel() = widget("widget-dunkel")

    private fun sample() {
        val r = java.util.Random(4)
        for ((i, n) in listOf("Fitnessstudio", "Joggen", "Haare geschnitten").withIndex()) {
            val id = store.addCategory(n, i, listOf(Goal(3, GoalUnit.WEEK), Goal(80, GoalUnit.YEAR), null)[i])
            var d = LocalDate.of(2025, 2, 3)
            while (d <= today) {
                if (r.nextInt(100) < listOf(if (d.dayOfWeek.value in setOf(1, 3, 5)) 65 else 8, 15, 3)[i]) repeat(1 + if (r.nextInt(8) == 0) 1 + r.nextInt(2) else 0) { store.add(id, d, if (r.nextInt(12) == 0) "Mit Alex, neue Bestzeit" else "") }
                d = d.plusDays(1)
            }
        }
    }

    private fun screens(suffix: String) {
        sample(); start()
        shot("liste$suffix")
        rule.onNodeWithText("Fitnessstudio", useUnmergedTree = true).performClick()
        shot("statistik$suffix")
        scrollTo("Kalender")
        shot("kalender$suffix")
        scrollTo("Einträge")
        shot("statistik2$suffix")
    }

    @Test fun hell() = screens("")
    @Test @Config(qualifiers = "+night") fun dunkel() = screens("-dunkel")
    @Test @Config(fontScale = 1.5f, qualifiers = "+w360dp") fun grosseSchrift() = screens("-gross")
}
