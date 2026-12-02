package io.github.sqeezy53.schoolday

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.AnnotatedString
import androidx.lifecycle.ViewModelProvider
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class PhoneSmokeTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun click(text: String) {
        val target = hasClickAction() and (hasText(text) or hasAnyDescendant(hasText(text)))
        ui.onAllNodes(target, useUnmergedTree = true).onLast().performSemanticsAction(
            SemanticsActions.OnClick
        ) {
            it()
        }
    }

    private fun editField(label: String, value: String) {
        val field = input(label)
        field.performScrollTo()
        field.performSemanticsAction(SemanticsActions.RequestFocus)
        field.performSemanticsAction(SemanticsActions.SetText) { it(AnnotatedString(value)) }
    }

    private fun input(label: String) = ui.onNode(
        (hasText(label) or hasAnyDescendant(hasText(label))) and hasSetTextAction(),
        useUnmergedTree = true,
    )

    private fun tab(label: String) = ui.onNode(
        hasText(label) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab),
    )

    @OptIn(ExperimentalTestApi::class)
    private fun screenshot(name: String, dialog: Boolean = false) {
        if (dialog && Build.VERSION.SDK_INT < 28) return
        val directory = File(ui.activity.filesDir, "qa-screenshots").apply { mkdirs() }
        val screen = if (dialog) ui.onNode(isDialog()) else ui.onRoot()
        File(directory, "$name.png").outputStream().use {
            assertTrue(
                screen
                    .captureToImage()
                    .asAndroidBitmap()
                    .compress(Bitmap.CompressFormat.PNG, 100, it)
            )
        }
    }

    @Test
    fun releaseScreenshots() {
        assertTrue(ui.activity.packageName.endsWith(".qa"))
        val model = ViewModelProvider(ui.activity)[Store::class.java]
        ui.waitUntil(10_000) { !model.busy && model.view != null }
        if (ui.onAllNodesWithText("Пропустить").fetchSemanticsNodes().isNotEmpty())
            click("Пропустить")
        assertTrue(model.view!!.getJSONObject("document").list("lessons").any { it.value("title") == "Алгебра" })
        screenshot("release-schedule")
        click("ДЗ")
        screenshot("release-homework")
        click("Настройки")
        screenshot("release-settings")
    }

    @Test
    fun isolatedPhoneProfile() {
        assertTrue("Use the separate QA package", ui.activity.packageName.endsWith(".qa"))
        val model = ViewModelProvider(ui.activity)[Store::class.java]
        ui.waitUntil(10000) { !model.busy && model.view != null }
        if (ui.onAllNodesWithText("Пропустить").fetchSemanticsNodes().isNotEmpty())
            click("Пропустить")
        val marker = System.currentTimeMillis().toString().takeLast(5)
        tab("Расписание").assertIsSelected()
        assertTrue(
            ui.activity.getDrawable(R.mipmap.ic_launcher)
                is android.graphics.drawable.AdaptiveIconDrawable
        )
        screenshot("Schedule")

        ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Урок"))
        click("Урок")
        editField("Предмет", "Проверка $marker")
        ui.onNodeWithText("Сохранить", useUnmergedTree = true).performScrollTo()
        click("Сохранить")
        ui.waitUntil(10000) {
            !model.busy &&
                model.view?.optJSONObject("document")?.list("lessons")?.any {
                    it.getString("title") == "Проверка $marker"
                } == true
        }
        tab("ДЗ").performClick()
        screenshot("Homework")
        click("Задание")
        val beforeTask = model.view!!.list("tasks").size
        ui.onNodeWithText("Сохранить", useUnmergedTree = true).performScrollTo()
        click("Сохранить")
        ui.waitUntil(10_000) { !model.busy && model.message == "Укажите предмет и текст задания" }
        assertEquals(beforeTask, model.view!!.list("tasks").size)
        editField("Предмет", "ДЗ $marker")
        editField("Текст задания", "Тестовое задание")
        ui.onNodeWithText("Укажите предмет и текст задания").assertDoesNotExist()
        val dateToggle = ui.onNodeWithText("Указать дату")
        dateToggle.assertIsOff()
        screenshot("homework-editor-rounded")
        dateToggle.performClick().assertIsOn()
        val todayLabel = displayDate(LocalDate.now().toString())
        ui.onNodeWithText(todayLabel).assertIsDisplayed()
        screenshot("homework-date-enabled")
        ui.activityRule.scenario.recreate()
        dateToggle.assertIsOn()
        input("Предмет").assertTextContains("ДЗ $marker")
        input("Текст задания").assertTextContains("Тестовое задание")
        dateToggle.performClick().assertIsOff()
        ui.onNodeWithText("Сохранить", useUnmergedTree = true).performScrollTo()
        click("Сохранить")
        ui.waitUntil(10000) {
            !model.busy &&
                model.view?.list("tasks")?.any { it.getString("title") == "ДЗ $marker" } == true
        }
        val pending = model.view!!.list("tasks").first { it.getString("title") == "ДЗ $marker" }
        ui.runOnIdle {
            model.edit(
                obj(
                    "op" to "complete",
                    "id" to pending.getString("id"),
                    "linked" to false,
                    "done" to true,
                )
            )
        }
        ui.waitUntil(10000) {
            !model.busy &&
                model.view!!.list("tasks").any {
                    it.getString("id") == pending.getString("id") && it.getBoolean("completed")
                }
        }
        ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Очистить выполненные"))
        click("Очистить выполненные")
        ui.onNodeWithText("Будет удалено заданий:", substring = true).assertExists()
        click("Удалить")
        ui.waitUntil(10000) { !model.busy && model.canUndoCleanup }
        click("Вернуть")
        ui.waitUntil(10000) {
            !model.busy &&
                !model.canUndoCleanup &&
                model.view!!.list("tasks").any { it.getString("id") == pending.getString("id") }
        }
        tab("Настройки").performClick()
        click("Оформление")
        if (model.dark) click("Тёмная тема")
        ui.waitUntil(10000) { !model.dark }
        screenshot("Settings")
        click("Тёмная тема")
        ui.waitUntil(10000) { model.dark }
        screenshot("Settings-Dark")
        click("Данные")
        ui.onNodeWithText("Создать резервную копию", useUnmergedTree = true).performScrollTo()
        click("Создать резервную копию")
        ui.waitUntil(10000) { !model.busy && model.message == "Резервная копия создана" }
        ui.onNodeWithText("Восстановить последнюю копию", useUnmergedTree = true).performScrollTo()
        click("Восстановить последнюю копию")
        ui.onNodeWithText("Заменить расписание?").assertExists()
        click("Заменить")
        ui.waitUntil(10000) { !model.busy && model.message == "Данные восстановлены" }
        click("Расписание")
        screenshot("Schedule-Dark")
    }

    @Test
    fun lessonEditorSuggestsSubjectRoomAndTimeAndSavesHomework() {
        assertTrue(ui.activity.packageName.endsWith(".qa"))
        val model = ViewModelProvider(ui.activity)[Store::class.java]
        ui.waitUntil(10_000) { !model.busy && model.view != null }
        if (ui.onAllNodesWithText("Пропустить").fetchSemanticsNodes().isNotEmpty()) click("Пропустить")
        val view = checkNotNull(model.view)
        val lessons = view.getJSONObject("document").list("lessons")
        val config = view.getJSONObject("bells_config")
        val today = LocalDate.now()
        val expected = checkNotNull(suggestedLessonTime(config, lessons, today.toString()))
        ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Урок"))
        click("Урок")
        input("Начало").assertTextContains(expected.getString("time").take(5))
        input("Конец").assertTextContains(expected.getString("end").take(5))

        fun date(from: LocalDate, to: LocalDate) {
            click(displayDate(from.toString()))
            val label = DateTimeFormatter.ofPattern("EEEE, d MMMM uuuu", Locale.forLanguageTag("ru")).format(to)
            ui.onNodeWithContentDescription(label).performClick()
            click("Выбрать")
        }
        val otherDay = today.plusDays(if (today.dayOfMonth < today.lengthOfMonth()) 1 else -1)
        date(today, otherDay)
        val forOtherDay = checkNotNull(suggestedLessonTime(config, lessons, otherDay.toString()))
        input("Начало").assertTextContains(forOtherDay.getString("time").take(5))
        date(otherDay, today)
        input("Начало").assertTextContains(expected.getString("time").take(5))

        editField("Предмет", "алг")
        screenshot("lesson-suggestions")
        click("Алгебра")
        input("Предмет").assertTextContains("Алгебра")
        val cabinet = lessons.last { it.value("title") == "Алгебра" }.value("room")
        input("Кабинет").assertTextContains(cabinet)

        editField("Кабинет", "99")
        editField("Предмет", "био")
        click("Биология")
        input("Кабинет").assertTextContains("99")

        val firstBell = view.list("bells").first()
        click("Урок по звонкам")
        click("Урок 1 · ${firstBell.getString("time").take(5)}")
        input("Начало").assertTextContains(firstBell.getString("time").take(5))
        input("Конец").assertTextContains(firstBell.getString("end").take(5))

        editField("Начало", "15:00")
        val expectedEnd = LocalTime.of(15, 0).plusMinutes(config.getLong("lesson_minutes")).toString()
        input("Конец").assertTextContains(expectedEnd)
        ui.onNodeWithText("Своё время").assertExists()
        editField("Конец", "15:20")
        editField("Начало", "16:00")
        input("Конец").assertTextContains("16:20")
        date(today, otherDay)
        input("Начало").assertTextContains("16:00")
        input("Конец").assertTextContains("16:20")
        date(otherDay, today)

        val marker = "Редактор QA " + System.currentTimeMillis()
        editField("Предмет", marker)
        editField("Домашнее задание", "Параграф 2")
        ui.onNodeWithText("Сохранить", useUnmergedTree = true).performScrollTo()
        click("Сохранить")
        ui.waitUntil(10_000) {
            !model.busy && model.view!!.getJSONObject("document").list("lessons").any {
                it.value("title") == marker && it.value("room") == "99" &&
                    it.value("time") == "16:00:00" && it.value("end") == "16:20:00" &&
                    it.value("homework") == "Параграф 2"
            }
        }
        tab("ДЗ").performClick()
        ui.onNodeWithText(marker).assertExists()
    }

    @Test
    fun tabTransitionSettlesAfterRapidChangesAndKeepsNavigationInPlace() {
        assertTrue(ui.activity.packageName.endsWith(".qa"))
        val model = ViewModelProvider(ui.activity)[Store::class.java]
        ui.waitUntil(10_000) { !model.busy && model.view != null }
        if (ui.onAllNodesWithText("Пропустить").fetchSemanticsNodes().isNotEmpty()) click("Пропустить")
        val initialBounds = tab("Расписание").fetchSemanticsNode().boundsInRoot
        ui.mainClock.autoAdvance = false
        try {
            repeat(3) {
                tab("ДЗ").performSemanticsAction(SemanticsActions.OnClick)
                ui.mainClock.advanceTimeBy(48)
                tab("Настройки").performSemanticsAction(SemanticsActions.OnClick)
                ui.mainClock.advanceTimeBy(48)
                tab("Расписание").performSemanticsAction(SemanticsActions.OnClick)
                ui.mainClock.advanceTimeBy(48)
            }
            ui.mainClock.advanceTimeBy(350)
            tab("Расписание").assertIsSelected()
            ui.onNodeWithText("Рюкзак").assertIsDisplayed()
            ui.onNodeWithText("Домашние задания").assertDoesNotExist()
            assertEquals(initialBounds, tab("Расписание").fetchSemanticsNode().boundsInRoot)
        } finally {
            ui.mainClock.autoAdvance = true
        }
    }

    @Test
    fun onboardingCalendarAndRoundedScreens() {
        assertTrue(ui.activity.packageName.endsWith(".qa"))
        val model = ViewModelProvider(ui.activity)[Store::class.java]
        ui.waitUntil(10_000) { !model.busy && model.view != null }
        if (ui.onAllNodesWithText("Пропустить").fetchSemanticsNodes().isNotEmpty()) click("Пропустить")
        val document = File(ui.activity.filesDir, "lessons.json")
        val before = document.readBytes()
        val dateLabel = displayDate(LocalDate.now().toString())
        val settings = ui.onNode(hasScrollToIndexAction())
        fun back() {
            ui.onNodeWithContentDescription("Назад").performSemanticsAction(SemanticsActions.OnClick)
        }
        click("Настройки")
        settings.performScrollToNode(hasText("О приложении"))
        click("О приложении")
        settings.performScrollToNode(hasText("Как пользоваться"))
        click("Как пользоваться")
        ui.onNodeWithText("1 / 6").assertIsDisplayed()
        screenshot("guide")
        click(dateLabel)
        ui.onNodeWithText("Выберите дату").assertIsDisplayed()
        screenshot("calendar-light", dialog = true)
        click("Отмена")
        click("Далее")
        ui.onNodeWithText("2 / 6").assertIsDisplayed()
        click("Урок")
        editField("Предмет", "Только для обучения")
        ui.onNodeWithText("Сохранить", useUnmergedTree = true).performScrollTo()
        click("Сохранить")
        click("Далее")
        ui.onNodeWithText("3 / 6").assertIsDisplayed()
        click("Настройки дня")
        click("Дистант")
        click("Сохранить")
        click("Далее")
        ui.onNodeWithText("4 / 6").assertIsDisplayed()
        click("Рюкзак")
        click("География")
        click("Закрыть")
        click("Далее")
        ui.onNodeWithText("5 / 6").assertIsDisplayed()
        click("Задание")
        editField("Предмет", "Только для обучения")
        editField("Текст задания", "Запись не сохраняется")
        ui.onNodeWithText("Сохранить", useUnmergedTree = true).performScrollTo()
        click("Сохранить")
        click("Далее")
        ui.onNodeWithText("6 / 6").assertIsDisplayed()
        click("Синхронизация")
        click("Понятно")
        click("Готово")
        assertArrayEquals(before, document.readBytes())

        ui.runOnIdle { model.theme(true); model.useSystemColors(false) }
        settings.performScrollToNode(hasText("Синхронизация"))
        click("Синхронизация")
        ui.onNodeWithText("Сканировать QR").assertIsDisplayed()
        ui.onNodeWithText("Код сопряжения").assertDoesNotExist()
        screenshot("sync-dark")
        click("Ввести код вручную")
        ui.onNodeWithText("Код сопряжения").assertIsDisplayed()
        back()

        settings.performScrollToNode(hasText("Расписание"))
        ui.onNode(hasText("Расписание") and hasClickAction() and
            SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .performSemanticsAction(SemanticsActions.OnClick)
        settings.performScrollToNode(hasText("Расписание звонков"))
        click("Расписание звонков")
        screenshot("bells-dark")
        back()
        tab("Расписание").performSemanticsAction(SemanticsActions.OnClick)
        click("Настройки дня")
        screenshot("day-dark")
        back()
        tab("ДЗ").performSemanticsAction(SemanticsActions.OnClick)
        click("Задание")
        click("Указать дату")
        screenshot("homework-date-dark")
        click(dateLabel)
        screenshot("calendar-dark", dialog = true)
        click("Ввести")
        editField("Дата (ДД.ММ.ГГГГ)", "31.02.2028")
        ui.onNodeWithText("Выбрать").assertIsNotEnabled()
        editField("Дата (ДД.ММ.ГГГГ)", "29.02.2028")
        click("Выбрать")
        ui.onNodeWithText(displayDate("2028-02-29")).assertIsDisplayed()
        back()
        assertArrayEquals(before, document.readBytes())
    }
}
