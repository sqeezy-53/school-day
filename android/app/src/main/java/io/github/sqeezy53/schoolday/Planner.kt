package io.github.sqeezy53.schoolday

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.LocalTime
import org.json.JSONObject

private val weekdays = listOf("Понедельник", "Вторник", "Среда", "Четверг", "Пятница", "Суббота", "Воскресенье")
private val scopes = listOf("Всегда", "По предмету", "На дату")

@Composable
internal fun PlannerBar(week: Boolean, onMode: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(16.dp)
    Surface(shape = moduleShape, color = colors.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(3.dp).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            listOf("День", "Неделя").forEachIndexed { i, label ->
                val active = week == (i == 1)
                Surface(
                    modifier = Modifier.weight(1f).clip(shape).selectable(active, role = Role.Tab) {
                        if (!active) onMode()
                    },
                    color = if (active) colors.primaryContainer else colors.surfaceContainerLow,
                    contentColor = if (active) colors.onPrimaryContainer else colors.onSurface,
                ) {
                    Box(Modifier.heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
                        Text(label, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
}

@Composable
internal fun WeekScreen(
    modifier: Modifier,
    date: String,
    onDate: (String) -> Unit,
    lessons: List<JSONObject>,
    onDay: (String) -> Unit,
    onTemplate: () -> Unit,
    store: Store,
) {
    var repeatWeek by rememberSaveable { mutableStateOf(false) }
    val selected = LocalDate.parse(date)
    val monday = selected.minusDays((selected.dayOfWeek.value - 1).toLong())
    Column(modifier.verticalScroll(rememberScrollState()).padding(top = 4.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PlannerBar(week = true, onMode = { onDay(date) })
        DateModule(date, onDate, weekly = true, prominent = true)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onTemplate, modifier = Modifier.weight(1f)) { Text("Шаблон недели") }
            TextButton(modifier = Modifier.weight(1f), enabled = !store.busy, onClick = {
                store.clearFeedback()
                repeatWeek = true
            }) { Text("Повторять эту неделю") }
        }
        val byDate = remember(lessons) { lessons.groupBy { it.value("date") } }
        weekdays.forEachIndexed { index, name ->
            val day = monday.plusDays(index.toLong()).toString()
            ModuleCard {
                Column(Modifier.fillMaxWidth().clickable { onDay(day) }.padding(horizontal = 14.dp, vertical = 10.dp)) {
                    Text("$name · ${displayDate(day)}", style = MaterialTheme.typography.titleMedium)
                    val entries = byDate[day].orEmpty()
                    if (entries.isEmpty()) Text("Нет уроков", style = MaterialTheme.typography.bodySmall)
                    entries.forEach { lesson ->
                        val options = lesson.optJSONObject("options")
                        val title = options?.value("replacement").orEmpty().ifBlank { lesson.value("title") }
                        Text("${lesson.value("time").take(5)}  $title",
                            textDecoration = if (options?.optBoolean("cancelled") == true) TextDecoration.LineThrough else null)
                    }
                }
            }
        }
    }
    if (repeatWeek) AlertDialog(
        onDismissRequest = { repeatWeek = false },
        modifier = Modifier.fastPopupEntrance(),
        title = { Text("Повторять эту неделю?") },
        text = {
            Column {
                Text("Уроки выбранной недели заменят текущий шаблон.")
                PlannerFeedback(store)
            }
        },
        confirmButton = {
            TextButton(enabled = !store.busy, onClick = {
                store.edit(obj("op" to "repeat_week", "date" to date)) { repeatWeek = false }
            }) { Text("Сохранить шаблон") }
        },
        dismissButton = { TextButton(onClick = { repeatWeek = false }) { Text("Отмена") } },
    )
}

@Composable
internal fun PlannerDialog(store: Store, template: Boolean, selectedDate: String, close: () -> Unit) {
    var edit by rememberSaveable { mutableStateOf<String?>(null) }
    var removing by rememberSaveable { mutableStateOf<String?>(null) }
    var managing by rememberSaveable { mutableStateOf(false) }
    var date by rememberSaveable(selectedDate) { mutableStateOf(selectedDate) }
    var weekday by rememberSaveable(selectedDate) {
        mutableIntStateOf(LocalDate.parse(selectedDate).dayOfWeek.value - 1)
    }
    val view = store.view ?: return
    val plan = view.getJSONObject("document").optJSONObject("planner") ?: JSONObject()
    val kind = if (template) "weekly" else "pack"
    val entries = plan.keys().asSequence().mapNotNull { id ->
        plan.optJSONObject(id)?.takeIf { it.value("kind") == kind }?.let { id to it }
    }.sortedWith(compareBy({ it.second.optJSONObject("lesson")?.optInt("weekday") ?: 0 },
        { it.second.optJSONObject("lesson")?.value("time") ?: it.second.optJSONObject("item")?.value("label").orEmpty() })).toList()

    edit?.let { id ->
        val entry = plan.optJSONObject(id)
        PlannerEditor(store, template, id, entry, date, weekday, close = { edit = null })
        return
    }
    removing?.let { id ->
        AlertDialog(
            onDismissRequest = { removing = null },
            modifier = Modifier.fastPopupEntrance(),
            title = { Text("Удалить запись?") },
            text = { PlannerFeedback(store) },
            confirmButton = {
                TextButton(enabled = !store.busy, onClick = {
                    store.edit(obj("op" to "delete_plan", "id" to id)) { removing = null }
                }) { Text("Удалить") }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Отмена") } },
        )
        return
    }

    if (!template && !managing) {
        BackpackDialog(store, view, date, { date = it }, manage = { managing = true },
            add = { store.clearFeedback(); edit = "" }, close = close)
        return
    }

    AlertDialog(
        onDismissRequest = { if (template) close() else managing = false },
        modifier = Modifier.fastPopupEntrance(),
        title = { Text(if (template) "Шаблон недели" else "Вещи") },
        text = {
            Column(Modifier.heightIn(max = 430.dp).verticalScroll(rememberScrollState())) {
                if (template) PlannerChoice(weekdays, weekday) { weekday = it }
                val visible = if (template) entries.filter { it.second.optJSONObject("lesson")?.optInt("weekday") == weekday }
                    else entries
                if (template && visible.isEmpty()) Text("На этот день уроков пока нет")
                visible.forEach { (id, entry) ->
                    val lesson = entry.optJSONObject("lesson")
                    val item = entry.optJSONObject("item")
                    val label = lesson?.value("title") ?: item?.value("label").orEmpty()
                    val subtitle = if (lesson != null) {
                        "${lesson.value("time").take(5)}–${lesson.value("end").take(5)}"
                    } else when (val scope = item?.optJSONObject("scope")) {
                        null -> ""
                        else -> when (scope.value("scope")) {
                            "subject" -> scope.value("value")
                            "date" -> displayDate(scope.value("value"))
                            else -> "Всегда"
                        }
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).clickable(enabled = !store.busy) {
                            store.clearFeedback()
                            edit = id
                        }.padding(vertical = 8.dp)) {
                            Text(label)
                            Text(subtitle, style = MaterialTheme.typography.bodySmall)
                        }
                        TextButton(enabled = !store.busy, onClick = {
                            store.clearFeedback()
                            removing = id
                        }) { Text("Удалить") }
                    }
                    HorizontalDivider()
                }
                PlannerFeedback(store)
            }
        },
        confirmButton = {
            TextButton(enabled = !store.busy, onClick = { store.clearFeedback(); edit = "" }) {
                Text(if (template) "Добавить урок" else "Добавить вещь")
            }
        },
        dismissButton = { TextButton(onClick = { if (template) close() else managing = false }) {
            Text(if (template) "Закрыть" else "Назад")
        } },
    )
}

@Composable
private fun BackpackDialog(
    store: Store,
    view: JSONObject,
    date: String,
    selectDate: (String) -> Unit,
    manage: () -> Unit,
    add: () -> Unit,
    close: () -> Unit,
) {
    val result = remember(date) { mutableStateOf<Result<JSONObject>?>(null) }
    LaunchedEffect(view, date) { store.readBackpack(date) { result.value = it } }
    val bag = result.value?.getOrNull()
    AlertDialog(
        onDismissRequest = close,
        modifier = Modifier.fastPopupEntrance(),
        shape = RoundedCornerShape(30.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Рюкзак", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
                OutlinedButton(onClick = manage, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                    Text("Вещи")
                }
                TextButton(onClick = close, contentPadding = PaddingValues(4.dp)) {
                    Text("×", style = MaterialTheme.typography.titleLarge)
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                DateModule(date, selectDate)
                Text("Что взять", style = MaterialTheme.typography.titleMedium)
                val scroll = remember(date) { ScrollState(0) }
                Column(
                    Modifier.fillMaxWidth().animateContentSize(tween(115)).heightIn(max = 400.dp)
                        .verticalScroll(scroll),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (bag != null) {
                        val lessons = bag.list("lessons")
                        val items = bag.list("items")
                        if (lessons.isEmpty() && items.isEmpty()) Text("Список пуст", Modifier.padding(vertical = 6.dp))
                        lessons.forEach { lesson ->
                            val cancelled = lesson.optBoolean("cancelled")
                            val time = "${lesson.value("time").take(5)}–${lesson.value("end").take(5)}"
                            val title = lesson.value("title")
                            val done = lesson.optBoolean("done") && !cancelled
                            PackRow(
                                title, done, !store.busy && !cancelled,
                                subtitle = if (cancelled) "$time · Отменён" else time,
                                description = "$title, вещи к уроку",
                                crossedOut = cancelled || done,
                            ) {
                                store.edit(obj("op" to "mark_lesson_packed", "date" to date,
                                    "id" to lesson.value("id"), "done" to it))
                            }
                        }
                        items.forEach { item ->
                            val label = item.value("label")
                            val done = item.optBoolean("done")
                            PackRow(label, done, !store.busy) {
                                store.edit(obj("op" to "mark_packed", "date" to date,
                                    "label" to label, "done" to it))
                            }
                        }
                    } else if (result.value?.isFailure == true) {
                        Text("Не удалось открыть список")
                    }
                    PlannerFeedback(store)
                }
            }
        },
        confirmButton = {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(enabled = !store.busy, onClick = add, modifier = Modifier.weight(1f)) {
                    SchoolIcon(R.drawable.ic_add, null, Modifier.size(19.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Добавить")
                }
                OutlinedIconButton(onClick = close, modifier = Modifier.semantics { contentDescription = "Закрыть" },
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                    Text("×", style = MaterialTheme.typography.headlineSmall)
                }
            }
        },
    )
}

@Composable
private fun PackRow(
    title: String,
    done: Boolean,
    enabled: Boolean,
    subtitle: String? = null,
    description: String? = null,
    crossedOut: Boolean = done,
    toggle: (Boolean) -> Unit,
) {
    ModuleCard {
        Row(
            Modifier.fillMaxWidth()
                .semantics { if (description != null) contentDescription = description }
                .toggleable(done, enabled = enabled, role = Role.Checkbox, onValueChange = toggle)
                .heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = done, onCheckedChange = null, enabled = enabled)
            Column(Modifier.weight(1f)) {
                Text(title, textDecoration = if (crossedOut) TextDecoration.LineThrough else null)
                if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun PlannerEditor(
    store: Store,
    weekly: Boolean,
    id: String,
    entry: JSONObject?,
    nextDate: String,
    weekday: Int,
    close: () -> Unit,
) {
    val lesson = entry?.optJSONObject("lesson")
    val item = entry?.optJSONObject("item")
    val scope = item?.optJSONObject("scope")
    var label by rememberSaveable(id) { mutableStateOf(lesson?.value("title") ?: item?.value("label").orEmpty()) }
    var choice by rememberSaveable(id) {
        mutableIntStateOf(if (weekly) lesson?.optInt("weekday") ?: weekday else when (scope?.value("scope")) {
            "subject" -> 1
            "date" -> 2
            else -> 0
        })
    }
    val defaultSlot = remember(id, weekday) {
        val view = store.view
        val plan = view?.optJSONObject("document")?.optJSONObject("planner")
        val last = plan?.keys()?.asSequence()?.mapNotNull { plan.optJSONObject(it)?.optJSONObject("lesson") }
            ?.filter { it.optInt("weekday") == weekday }?.maxOfOrNull { it.value("end") }
        view?.list("bells")?.firstOrNull { last == null || it.value("time") >= last }
    }
    var start by rememberSaveable(id) { mutableStateOf(lesson?.value("time")?.take(5) ?: defaultSlot?.value("time")?.take(5) ?: "08:00") }
    var end by rememberSaveable(id) { mutableStateOf(lesson?.value("end")?.take(5) ?: defaultSlot?.value("end")?.take(5) ?: "08:40") }
    var room by rememberSaveable(id) { mutableStateOf(lesson?.value("room").orEmpty()) }
    var subject by rememberSaveable(id) { mutableStateOf(scope?.takeIf { it.value("scope") == "subject" }?.value("value").orEmpty()) }
    var date by rememberSaveable(id) {
        mutableStateOf(scope?.takeIf { it.value("scope") == "date" }?.value("value")
            ?: nextDate.ifBlank { LocalDate.now().plusDays(1).toString() })
    }
    val from = runCatching { LocalTime.parse(start.trim()) }.getOrNull()
    val until = runCatching { LocalTime.parse(end.trim()) }.getOrNull()
    AlertDialog(
        modifier = Modifier.fastPopupEntrance(),
        onDismissRequest = close,
        title = { Text(if (weekly) "Урок в шаблоне" else "Вещь для рюкзака") },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(label, { label = it }, label = { Text(if (weekly) "Предмет" else "Название") }, singleLine = true)
                PlannerChoice(if (weekly) weekdays else scopes, choice) { choice = it }
                if (weekly) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(start, { start = it }, Modifier.weight(1f), label = { Text("Начало") }, singleLine = true)
                        OutlinedTextField(end, { end = it }, Modifier.weight(1f), label = { Text("Конец") }, singleLine = true)
                    }
                    if (from == null || until == null || from >= until) Text("Укажите время в формате ЧЧ:ММ")
                    OutlinedTextField(room, { room = it }, label = { Text("Кабинет") }, singleLine = true)
                } else when (choice) {
                    1 -> OutlinedTextField(subject, { subject = it }, label = { Text("Для какого предмета") }, singleLine = true)
                    2 -> DateButton(date, { date = it }, outlined = true)
                }
                PlannerFeedback(store)
            }
        },
        confirmButton = {
            TextButton(enabled = !store.busy && label.isNotBlank() &&
                (if (weekly) from != null && until != null && from < until else choice != 1 || subject.isNotBlank()),
                onClick = {
                    val record = if (weekly) {
                        obj("kind" to "weekly", "lesson" to obj("weekday" to choice, "title" to label.trim(),
                            "time" to from?.format(java.time.format.DateTimeFormatter.ISO_LOCAL_TIME), "end" to until?.format(java.time.format.DateTimeFormatter.ISO_LOCAL_TIME), "room" to room.trim()))
                    } else {
                        val rule = when (choice) {
                            1 -> obj("scope" to "subject", "value" to subject.trim())
                            2 -> obj("scope" to "date", "value" to date)
                            else -> obj("scope" to "always")
                        }
                        obj("kind" to "pack", "item" to obj("label" to label.trim(), "scope" to rule))
                    }
                    store.edit(obj("op" to "save_plan", "id" to id.ifBlank { null }, "entry" to record), saved = close)
                }) { Text("Сохранить") }
        },
        dismissButton = { TextButton(onClick = close) { Text("Отмена") } },
    )
}

@Composable
private fun PlannerChoice(options: List<String>, index: Int, change: (Int) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { expanded = true }) { Text(options[index]) }
        DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
            options.forEachIndexed { i, label ->
                DropdownMenuItem(text = { Text(label) }, onClick = { change(i); expanded = false })
            }
        }
    }
}

@Composable
private fun PlannerFeedback(store: Store) {
    if (store.message.isNotBlank() && store.message != "Сохранено") {
        Text(store.message, color = MaterialTheme.colorScheme.error)
    }
}
