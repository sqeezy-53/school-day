package io.github.sqeezy53.schoolday

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.time.LocalDate

class PlannerPhoneTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext
    private val automation get() = instrumentation.uiAutomation

    private fun until(predicate: () -> Boolean) {
        val deadline = android.os.SystemClock.uptimeMillis() + 10_000
        while (android.os.SystemClock.uptimeMillis() < deadline) {
            if (predicate()) return
            Thread.sleep(80)
        }
        assertTrue("Наступило время ожидания", predicate())
    }

    private fun nodes(): List<AccessibilityNodeInfo> {
        val root = automation.rootInActiveWindow ?: return emptyList()
        val pending = ArrayDeque<AccessibilityNodeInfo>()
        val matches = mutableListOf<AccessibilityNodeInfo>()
        pending.add(root)
        while (pending.isNotEmpty()) {
            val node = pending.removeFirst()
            matches.add(node)
            for (index in 0 until node.childCount) {
                node.getChild(index)?.let(pending::add)
            }
        }
        return matches
    }

    private fun find(label: String) = nodes().filter {
        it.text?.toString() == label || it.contentDescription?.toString() == label
    }

    private fun click(label: String, bottomBar: Boolean = false, arrived: (() -> Boolean)? = null) {
        until {
            if (arrived?.invoke() == true) return@until true
            val matches = find(label).filter { it.isVisibleToUser }
            val targets = if (bottomBar) matches.filter {
                val root = automation.rootInActiveWindow ?: return@filter false
                val screen = Rect().apply { root.getBoundsInScreen(this) }
                val bounds = Rect().apply { it.getBoundsInScreen(this) }
                bounds.centerY() >= screen.bottom - screen.height() / 6
            } else matches.asReversed()
            val clicked = targets.any { match ->
                var node: AccessibilityNodeInfo? = match
                while (node != null && !node.isClickable) node = node.parent
                node?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
            }
            if (!clicked) return@until false
            // Let the screen and its animated header settle before checking accessibility nodes.
            Thread.sleep(360)
            arrived?.invoke() ?: true
        }
    }

    private fun snap(name: String) {
        val image = automation.takeScreenshot() ?: checkNotNull(
            ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand("screencap -p")).use {
                BitmapFactory.decodeStream(it)
            }
        )
        val directory = File(app.filesDir, "qa-screenshots").apply { mkdirs() }
        try {
            File(directory, "modules-$name.png").outputStream().use {
                assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        } finally {
            image.recycle()
        }
    }

    private fun document() = JSONObject(File(app.filesDir, "lessons.json").readText())

    private fun reveal(label: String) {
        until {
            if (find(label).any { it.isVisibleToUser }) return@until true
            nodes().any { it.isScrollable && it.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) }
            false
        }
    }

    private fun fill(label: String, value: String) {
        until {
            val fields = nodes().filter { field ->
                field.isVisibleToUser && field.actionList.any {
                    it.id == AccessibilityNodeInfo.ACTION_SET_TEXT
                }
            }
            val described = fields.firstOrNull { field ->
                listOf(field.hintText, field.text, field.contentDescription).any { it?.contains(label) == true }
            }
            val caption = find(label).firstOrNull { it.isVisibleToUser }
            val target = described ?: if (caption != null) {
                val location = Rect().apply { caption.getBoundsInScreen(this) }
                fields.minByOrNull { field ->
                    val bounds = Rect().apply { field.getBoundsInScreen(this) }
                    kotlin.math.abs(bounds.centerY() - location.centerY()) +
                        kotlin.math.abs(bounds.left - location.left)
                }
            } else fields.singleOrNull()
            target?.performAction(
                AccessibilityNodeInfo.ACTION_SET_TEXT,
                Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
                },
            ) == true
        }
    }

    private fun selectedDay(label: String) = find(label).any { node ->
        generateSequence(node) { it.parent }.any { it.isSelected }
    }

    @Test
    fun plannerAndModularDesign() {
        assertTrue("Only the separate QA profile", app.packageName.endsWith(".qa"))
        val source = document()
        val title = "Алгебра"
        val first = source.list("lessons").first { it.value("title") == title }
        val originalDate = LocalDate.parse(first.value("date"))
        val weekdays = listOf("Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Вс")
        val now = LocalDate.now()
        val display = app.getSharedPreferences("display", 0)
        val previousDark = if (display.contains("dark")) display.getBoolean("dark", false) else null
        assertTrue(display.edit().putBoolean("dark", false).commit())
        val activity = instrumentation.startActivitySync(
            Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        try {
            until { find("Неделя").isNotEmpty() }
            Thread.sleep(320)
            if (find("Пропустить").isNotEmpty()) click("Пропустить")
            val weekOffset = java.time.temporal.ChronoUnit.WEEKS.between(
                now.minusDays((now.dayOfWeek.value - 1).toLong()),
                originalDate.minusDays((originalDate.dayOfWeek.value - 1).toLong()),
            ).toInt()
            if (weekOffset != 0) {
                click("Неделя")
                repeat(kotlin.math.abs(weekOffset)) {
                    click(if (weekOffset < 0) "Предыдущая неделя" else "Следующая неделя")
                }
                click("День")
            }
            val originalWeekday = weekdays[originalDate.dayOfWeek.value - 1]
            val otherWeekday = weekdays[originalDate.dayOfWeek.value % weekdays.size]
            click(otherWeekday) { selectedDay(otherWeekday) }
            click(originalWeekday) { selectedDay(originalWeekday) }
            until { find(title).isNotEmpty() }
            snap("schedule")
            click("Неделя")
            until { find("Шаблон недели").isNotEmpty() }
            snap("week")
            click("Повторять эту неделю")
            click("Сохранить шаблон")
            until {
                document().list("lessons").any {
                    it.value("title") == title && it.value("date") == originalDate.plusWeeks(1).toString() &&
                        it.value("homework").isEmpty()
                }
            }
            click("День")
            until { find("Рюкзак").isNotEmpty() }
            click("Рюкзак")
            val lessonCheck = "$title, вещи к уроку"
            until {
                find("Что взять").isNotEmpty() && find(lessonCheck).isNotEmpty() &&
                    find("Биология, вещи к уроку").isNotEmpty()
            }
            assertTrue(find("Уроки").isEmpty())
            val lessonId = first.value("id")
            if (!packed(originalDate.toString(), lessonId)) click(lessonCheck)
            until { packed(originalDate.toString(), lessonId) }
            Thread.sleep(150)
            snap("backpack")
            click("Следующий день")
            until { find("Форма").isNotEmpty() }
            assertTrue(find(lessonCheck).isEmpty())
            val tomorrow = originalDate.plusDays(1).toString()
            if (!packed(tomorrow)) click("Форма")
            until { packed(tomorrow) }
            assertFalse(packed(tomorrow, lessonId))
            snap("backpack-next")
            automation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
            until { find("Рюкзак").isNotEmpty() }
            click("ДЗ")
            until { find("Домашние задания").isNotEmpty() }
            snap("homework")
            click("Задание")
            until { find("Сохранить").isNotEmpty() }
            snap("task-editor")
            automation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
            until { find("Домашние задания").isNotEmpty() }
            click("Настройки")
            until { find("Оформление").isNotEmpty() }
            snap("settings")
            click("Оформление")
            click("Тёмная тема")
            click("Расписание", bottomBar = true) { find("Рюкзак").isNotEmpty() }
            snap("schedule-dark")
        } catch (failure: AssertionError) {
            snap("failure")
            throw failure
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
            display.edit().apply {
                if (previousDark == null) remove("dark") else putBoolean("dark", previousDark)
            }.commit()
        }
    }

    @Test
    fun realDeviceFormsAndTabs() {
        assertTrue(app.packageName.endsWith(".qa"))
        val display = app.getSharedPreferences("display", 0)
        display.edit().putBoolean("dark", false).putBoolean("tour_seen", false).commit()
        val activity = instrumentation.startActivitySync(
            Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        try {
            until { find("Пропустить").isNotEmpty() }
            snap("guide")
            click("Пропустить")
            val date = displayDate(LocalDate.now().toString())
            click(date) { find("Выберите дату").isNotEmpty() }
            snap("calendar-light")
            click("Отмена")
            shellOutput("dumpsys gfxinfo ${app.packageName} reset")
            repeat(3) {
                click("ДЗ", bottomBar = true) { find("Домашние задания").isNotEmpty() }
                click("Настройки", bottomBar = true) { find("Оформление").isNotEmpty() }
                click("Расписание", bottomBar = true) { find("Рюкзак").isNotEmpty() }
            }
            File(app.filesDir, "qa-screenshots/tab-frames.txt")
                .writeText(shellOutput("dumpsys gfxinfo ${app.packageName}"))
            click("Настройки", bottomBar = true) { find("Оформление").isNotEmpty() }
            click("Оформление")
            click("Тёмная тема")
            reveal("Синхронизация")
            click("Синхронизация") { find("Сканировать QR").isNotEmpty() }
            snap("sync-dark")
            click("Ввести код вручную") { find("Код сопряжения").isNotEmpty() }
            automation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
            click("Расписание", bottomBar = true) { find("Рюкзак").isNotEmpty() }
            click("Настройки дня") { find("Дистант").isNotEmpty() }
            snap("day-dark")
            automation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
            click("ДЗ", bottomBar = true) { find("Домашние задания").isNotEmpty() }
            click("Задание") { find("Указать дату").isNotEmpty() }
            click("Указать дату") { find(date).isNotEmpty() }
            snap("homework-date-dark")
            click(date) { find("Выберите дату").isNotEmpty() }
            snap("calendar-dark")
            click("Отмена")
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
        }
    }

    private fun shellOutput(command: String) =
        ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand(command))
            .bufferedReader().use { it.readText() }

    @Test
    fun wifiExchangeFromUi() {
        assertTrue(app.packageName.endsWith(".qa"))
        val work = File(app.filesDir, "qa-lan")
        val code = File(work, "invite").readText().trim()
        val marker = File(work, "marker").readText().trim()
        val title = "Урок с телефона $marker"
        val homework = "Задание с телефона $marker"
        val activity = instrumentation.startActivitySync(
            Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        try {
            until { find("Рюкзак").isNotEmpty() }
            if (find("Пропустить").isNotEmpty()) click("Пропустить")
            reveal("Урок")
            click("Урок") { find("Новый урок").isNotEmpty() }
            fill("Предмет", title)
            reveal("Домашнее задание")
            fill("Домашнее задание", homework)
            reveal("Сохранить")
            click("Сохранить") { find("Рюкзак").isNotEmpty() }
            val lesson = document().list("lessons").first { it.value("title") == title }
            assertEquals(homework, lesson.value("homework"))
            click("Рюкзак") { find("Что взять").isNotEmpty() }
            val entry = "$title, вещи к уроку"
            reveal(entry)
            click(entry)
            until { packed(lesson.value("date"), lesson.value("id")) }
            snap("workflow-backpack")
            automation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
            click("Настройки", bottomBar = true) { find("Оформление").isNotEmpty() }
            reveal("Синхронизация")
            click("Синхронизация") { find("Сканировать QR").isNotEmpty() }
            click("Ввести код вручную") { find("Код сопряжения").isNotEmpty() }
            fill("Код сопряжения", code)
            click("Подключить компьютер") { find("Код совпадает").isNotEmpty() }
            val confirmation = nodes().mapNotNull { it.text?.toString() }
                .distinct().single { it.matches(Regex("[0-9]{8}")) }
            File(work, "verification").writeText(confirmation)
            until { File(work, "approval").isFile }
            assertEquals(confirmation, File(work, "approval").readText().trim())
            click("Код совпадает") { find("Синхронизировать").isNotEmpty() }
            until { File(work, "sync").isFile }
            click("Синхронизировать") { find("Применить").isNotEmpty() }
            click("Применить")
            until {
                document().list("lessons").any {
                    it.value("title") == "Урок с ПК $marker" && it.value("homework") == "Задание с ПК $marker"
                }
            }
            val bitmap = checkNotNull(automation.takeScreenshot())
            try {
                File(work, "synced.png").outputStream().use {
                    assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
                }
            } finally {
                bitmap.recycle()
            }
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
        }
    }

    private fun packed(date: String, lessonId: String? = null): Boolean {
        val planner = document().optJSONObject("planner") ?: return false
        return planner.keys().asSequence().any { key ->
            val entry = planner.getJSONObject(key)
            val matches = if (lessonId == null) {
                entry.value("kind") == "mark" && entry.value("label") == "форма"
            } else {
                entry.value("kind") == "lesson_mark" && entry.value("lesson") == lessonId
            }
            matches && entry.value("date") == date && entry.optBoolean("done", true)
        }
    }
}
