package io.github.sqeezy53.schoolday

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Rect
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

    private fun find(label: String): List<AccessibilityNodeInfo> {
        val root = automation.rootInActiveWindow ?: return emptyList()
        val pending = ArrayDeque<AccessibilityNodeInfo>()
        val matches = mutableListOf<AccessibilityNodeInfo>()
        pending.add(root)
        while (pending.isNotEmpty()) {
            val node = pending.removeFirst()
            if (node.text?.toString() == label || node.contentDescription?.toString() == label) {
                matches.add(node)
            }
            for (index in 0 until node.childCount) {
                node.getChild(index)?.let(pending::add)
            }
        }
        return matches
    }

    private fun click(label: String, bottomBar: Boolean = false) {
        until {
            val matches = find(label)
            val targets = if (bottomBar) matches.sortedByDescending {
                Rect().apply { it.getBoundsInScreen(this) }.centerY()
            } else matches.asReversed()
            targets.any { match ->
                var node: AccessibilityNodeInfo? = match
                while (node != null && !node.isClickable) node = node.parent
                node?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
            }
        }
        // Keep screenshots after the screen transition and its header both settle.
        Thread.sleep(320)
    }

    private fun snap(name: String) {
        val image = checkNotNull(automation.takeScreenshot())
        val directory = File(app.filesDir, "qa-screenshots").apply { mkdirs() }
        File(directory, "110-$name.png").outputStream().use {
            assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    }

    private fun document() = JSONObject(File(app.filesDir, "lessons.json").readText())

    @Test
    fun plannerAndPaperDesign() {
        assertTrue("Only the separate QA profile", app.packageName.endsWith(".qa"))
        val source = document()
        val title = "Алгебра"
        val first = source.list("lessons").first { it.value("title") == title }
        val originalDate = LocalDate.parse(first.value("date"))
        val activity = instrumentation.startActivitySync(
            Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        try {
            until { find("Неделя").isNotEmpty() }
            if (find("Пропустить").isNotEmpty()) click("Пропустить")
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
            until { find("Урок").isNotEmpty() }
            click("Рюкзак")
            val lessonCheck = "$title, вещи к уроку"
            until { find("Что взять").isNotEmpty() && find(lessonCheck).isNotEmpty() }
            val lessonId = first.value("id")
            if (!packed(originalDate.toString(), lessonId)) click(lessonCheck)
            until { packed(originalDate.toString(), lessonId) }
            snap("backpack")
            click("Следующий день")
            until { find("Форма").isNotEmpty() }
            val tomorrow = LocalDate.now().plusDays(1).toString()
            if (!packed(tomorrow)) click("Форма")
            until { packed(tomorrow) }
            assertFalse(packed(tomorrow, lessonId))
            snap("backpack-next")
            automation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
            until { find("Урок").isNotEmpty() }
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
            click("Расписание", bottomBar = true)
            until { find("Урок").isNotEmpty() }
        } catch (failure: AssertionError) {
            snap("failure")
            throw failure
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
