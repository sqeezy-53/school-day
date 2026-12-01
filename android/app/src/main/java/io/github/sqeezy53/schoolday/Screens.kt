package io.github.sqeezy53.schoolday

import android.os.Build
import androidx.compose.animation.*
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import org.json.JSONObject

private val russian = Locale.forLanguageTag("ru")
private val dateFormat = DateTimeFormatter.ofPattern("d MMMM", russian)

internal fun displayDate(date: String): String = LocalDate.parse(date).format(dateFormat)

@Composable
internal fun Modifier.guideOutline(shape: Shape): Modifier =
    border(2.dp, MaterialTheme.colorScheme.primary, shape)

@Composable
internal fun SchoolIcon(res: Int, label: String?, modifier: Modifier = Modifier) {
    Icon(painterResource(res), contentDescription = label, modifier = modifier)
}

@Composable
internal fun SchoolHeader(title: String, back: (() -> Unit)?, backpack: (() -> Unit)?) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().background(colors.surface)) {
        Box(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).background(Color(0xFF173728)))
        Row(
            Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)).padding(horizontal = 16.dp, vertical = 10.dp)
                .heightIn(min = 45.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (back != null) IconButton(onClick = back) { SchoolIcon(R.drawable.ic_back, "Назад") }
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
            if (backpack != null) {
                Button(onClick = backpack, shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)) {
                    SchoolIcon(R.drawable.ic_backpack, null, Modifier.size(22.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Рюкзак")
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DateButton(date: String, onDate: (String) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    TextButton(onClick = { open = true }) {
        SchoolIcon(R.drawable.ic_calendar, null, Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(displayDate(date))
    }
    if (open) {
        val selected = LocalDate.parse(date).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
        val state =
            rememberDatePickerState(
                initialSelectedDateMillis = selected,
                initialDisplayedMonthMillis = selected,
            )
        DatePickerDialog(
            onDismissRequest = { open = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        state.selectedDateMillis?.let {
                            onDate(
                                Instant.ofEpochMilli(it)
                                    .atOffset(ZoneOffset.UTC)
                                    .toLocalDate()
                                    .toString()
                            )
                        }
                        open = false
                    }
                ) {
                    Text("Выбрать")
                }
            },
            dismissButton = { TextButton(onClick = { open = false }) { Text("Отмена") } },
        ) {
            DatePicker(state, title = null)
        }
    }
}

@Composable
internal fun Toggle(title: String, value: Boolean, set: (Boolean) -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        trailingContent = { Switch(value, null) },
        modifier = Modifier.toggleable(value, role = Role.Switch, onValueChange = set),
        colors =
            ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    )
}

@Composable
internal fun EmptyState(icon: Int, title: String, description: String) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ) {
            SchoolIcon(icon, null, Modifier.padding(12.dp).size(28.dp))
        }
        Text(title, style = MaterialTheme.typography.titleMedium)
        if (description.isNotBlank())
            Text(
                description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
    }
}

@Composable
internal fun ScheduleScreen(
    modifier: Modifier,
    date: String,
    onDate: (String) -> Unit,
    day: JSONObject,
    lessons: List<JSONObject>,
    ends: JSONObject?,
    rooms: Boolean,
    tour: Int,
    onDay: () -> Unit,
    onWeek: () -> Unit,
    onAdd: () -> Unit,
    onEdit: (JSONObject) -> Unit,
    onDelete: (JSONObject) -> Unit,
) {
    val current = LocalDate.parse(date)
    val remote = day.optBoolean("remote")
    val minutes = day.optInt("short_minutes")
    val dateShape = RoundedCornerShape(9.dp)
    LazyColumn(
        modifier,
        contentPadding = PaddingValues(top = 4.dp, bottom = 12.dp),
    ) {
        item {
            PlannerBar(week = false, onMode = onWeek)
            Spacer(Modifier.height(13.dp))
            PaperDayTabs(current, onDate)
            HorizontalDivider()
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Box(Modifier.weight(1f).then(if (tour == 0) Modifier.guideOutline(dateShape) else Modifier)) {
                    DateButton(date, onDate)
                }
                TextButton(onClick = onDay,
                    modifier = if (tour == 1) Modifier.guideOutline(dateShape) else Modifier) {
                    Text(when {
                        remote -> "Дистант"
                        minutes > 0 -> "$minutes мин"
                        else -> "День"
                    })
                }
                TextButton(onClick = onAdd,
                    modifier = if (tour == 2) Modifier.guideOutline(dateShape) else Modifier) {
                    SchoolIcon(R.drawable.ic_add, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(2.dp))
                    Text("Урок")
                }
            }
            HorizontalDivider()
        }
        if (lessons.isEmpty())
            item {
                EmptyState(
                    R.drawable.ic_calendar,
                    "На эту дату уроков нет",
                    "Чтобы начать, нажмите «Урок».",
                )
            }
        itemsIndexed(lessons, key = { _, lesson -> lesson.getString("id") }) { index, lesson ->
            LessonRow(
                index + 1,
                lesson,
                ends?.optString(lesson.getString("id")).orEmpty(),
                rooms && !remote,
                { onEdit(lesson) },
                { onDelete(lesson) },
            )
        }
    }
}

@Composable
private fun LessonRow(
    number: Int,
    item: JSONObject,
    effectiveEnd: String,
    showRoom: Boolean,
    edit: () -> Unit,
    delete: () -> Unit,
) {
    val opts = item.optJSONObject("options") ?: JSONObject()
    val replacement = opts.optString("replacement")
    val cancelled = opts.optBoolean("cancelled")
    val end = effectiveEnd.ifBlank { item.getString("end") }
    val time = "${item.getString("time").take(5)}–${end.take(5)}"
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surface)) {
        Row(
            Modifier.fillMaxWidth().height(IntrinsicSize.Min).heightIn(min = 52.dp).clickable(onClick = edit),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(number.toString(), Modifier.padding(start = 4.dp, end = 9.dp), style = MaterialTheme.typography.titleMedium)
            Text(time, Modifier.widthIn(min = 76.dp).padding(end = 4.dp), style = MaterialTheme.typography.labelMedium)
            VerticalDivider(Modifier.fillMaxHeight().padding(vertical = 5.dp))
            Column(Modifier.weight(1f).padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    replacement.ifBlank { item.getString("title") },
                    style = MaterialTheme.typography.titleMedium,
                    textDecoration = if (cancelled) TextDecoration.LineThrough else null,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (cancelled) StatusTag("Отменён", true)
                    if (replacement.isNotBlank()) StatusTag("Замена · ${item.getString("title")}")
                    when (opts.optString("work")) {
                        "test" -> StatusTag("К/Р")
                        "independent" -> StatusTag("С/Р")
                    }
                }
                if (showRoom && item.value("room").isNotBlank())
                    Detail("Кабинет ${item.value("room")}")
                if (item.value("note").isNotBlank()) Detail(item.value("note"))
                if (item.value("homework").isNotBlank())
                    Detail(
                        (if (item.optBoolean("homework_completed")) "ДЗ выполнено: " else "ДЗ: ") +
                            item.value("homework")
                    )
            }
            RecordMenu(edit, delete)
        }
        HorizontalDivider()
    }
}

@Composable
private fun PaperDayTabs(date: LocalDate, onDate: (String) -> Unit) {
    val monday = date.minusDays((date.dayOfWeek.value - 1).toLong())
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(top = 5.dp).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        listOf("Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Вс").forEachIndexed { index, label ->
            val day = monday.plusDays(index.toLong())
            val active = day == date
            val shape = RoundedCornerShape(9.dp)
            val raise by animateDpAsState(if (active) 5.dp else 0.dp,
                tween(155), label = "Подъём выбранного дня")
            val fill by animateColorAsState(if (active) colors.primary else colors.surfaceContainerHigh,
                tween(170), label = "Выбранный день")
            val ink by animateColorAsState(if (active) colors.onPrimary else colors.onSurface,
                tween(170), label = "Подпись дня")
            Surface(Modifier.weight(1f).graphicsLayer { translationY = -raise.toPx() }.clip(shape)
                .selectable(active, role = Role.Tab) {
                onDate(day.toString())
            }, color = fill, contentColor = ink) {
                Box(Modifier.heightIn(min = 42.dp), contentAlignment = Alignment.Center) {
                    Text(label, style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}

@Composable
private fun Detail(value: String) {
    Text(
        value,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun StatusTag(label: String, error: Boolean = false) {
    Surface(
        shape = RoundedCornerShape(7.dp),
        color =
            if (error) MaterialTheme.colorScheme.errorContainer
            else MaterialTheme.colorScheme.secondaryContainer,
        contentColor =
            if (error) MaterialTheme.colorScheme.onErrorContainer
            else MaterialTheme.colorScheme.onSecondaryContainer,
    ) {
        Text(
            label,
            Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
            style = MaterialTheme.typography.labelMedium,
        )
    }
}

@Composable
private fun RecordMenu(edit: () -> Unit, delete: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { SchoolIcon(R.drawable.ic_more, "Действия") }
        DropdownMenu(open, { open = false }) {
            DropdownMenuItem(
                text = { Text("Изменить") },
                onClick = {
                    open = false
                    edit()
                },
            )
            DropdownMenuItem(
                text = { Text("Удалить") },
                onClick = {
                    open = false
                    delete()
                },
            )
        }
    }
}

@Composable
internal fun HomeworkScreen(
    modifier: Modifier,
    tasks: List<JSONObject>,
    enabled: Boolean,
    onAdd: () -> Unit,
    onClear: (Int) -> Unit,
    onEdit: (JSONObject) -> Unit,
    onDone: (JSONObject, Boolean) -> Unit,
    onDelete: (JSONObject) -> Unit,
) {
    val (complete, pending) = remember(tasks) { tasks.partition { it.getBoolean("completed") } }
    LazyColumn(
        modifier,
        contentPadding = PaddingValues(top = 6.dp, bottom = 14.dp),
    ) {
        if (tasks.isEmpty())
            item {
                EmptyState(
                    R.drawable.ic_tasks,
                    "Заданий пока нет",
                    "Нажмите «Задание», чтобы записать домашнюю работу.",
                )
            }
        for ((title, group) in listOf("В работе" to pending, "Выполнено" to complete)) {
            if (group.isEmpty()) continue
            item {
                if (title == "Выполнено")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) { SectionLabel(title) }
                        TextButton(onClick = { onClear(group.size) }, enabled = enabled) {
                            Text("Очистить выполненные")
                        }
                    }
                else HorizontalDivider()
            }
            items(group, key = { it.getString("id") }) { task ->
                val done = task.getBoolean("completed")
                Surface(
                    shape = RoundedCornerShape(9.dp),
                    color = MaterialTheme.colorScheme.surface,
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Checkbox(done, { onDone(task, it) }, enabled = enabled)
                        Column(
                            Modifier.weight(1f).padding(top = 10.dp, bottom = 9.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Text(
                                task.getString("title"),
                                style = MaterialTheme.typography.titleMedium,
                            )
                            if (task.value("date").isNotEmpty())
                                Detail(displayDate(task.value("date")))
                            Text(
                                task.getString("body"),
                                style = MaterialTheme.typography.bodyMedium,
                                textDecoration = if (done) TextDecoration.LineThrough else null,
                            )
                        }
                        RecordMenu({ onEdit(task) }, { onDelete(task) })
                    }
                }
                HorizontalDivider()
            }
        }
        item {
            TextButton(onClick = onAdd, enabled = enabled) {
                SchoolIcon(R.drawable.ic_add, null, Modifier.size(18.dp))
                Spacer(Modifier.width(5.dp))
                Text("Задание")
            }
        }
    }
}

@Composable
private fun SectionLabel(title: String) {
    Text(
        title,
        Modifier.padding(start = 4.dp, top = 6.dp, bottom = 3.dp),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
    )
}

@Composable
internal fun PreferencesScreen(
    modifier: Modifier,
    store: Store,
    canExport: Boolean,
    showDataTip: Boolean,
    onGuide: () -> Unit,
    onImport: () -> Unit,
    onExport: () -> Unit,
    onBells: () -> Unit,
    onSync: () -> Unit,
) {
    var about by rememberSaveable { mutableStateOf(false) }
    var showDeviceId by rememberSaveable { mutableStateOf(false) }
    val list = rememberLazyListState()
    LaunchedEffect(showDataTip) { if (showDataTip) list.scrollToItem(4) }
    LazyColumn(
        modifier,
        state = list,
        contentPadding = PaddingValues(bottom = 16.dp),
    ) {
        item { HorizontalDivider() }
        item {
            PreferenceGroup("Оформление", R.drawable.ic_settings) {
                Toggle("Тёмная тема", store.dark, store::theme)
                if (Build.VERSION.SDK_INT >= 31) {
                    HorizontalDivider()
                    Toggle("Цвета системы", store.systemColors, store::useSystemColors)
                }
            }
        }
        item {
            PreferenceGroup("Расписание", R.drawable.ic_calendar) {
                Toggle("Показывать кабинеты", store.rooms, store::showRooms)
                HorizontalDivider()
                PreferenceAction("Расписание звонков", R.drawable.ic_calendar, canExport, onBells)
            }
        }
        item {
            PreferenceAction("Синхронизация", R.drawable.ic_sync, !store.busy, onSync)
            HorizontalDivider()
            ListItem(
                headlineContent = { Text("Компьютер") },
                leadingContent = { SchoolIcon(R.drawable.ic_computer, null) },
                trailingContent = {
                    Text(if (store.lanPaired) "Подключён" else "Не подключён",
                        style = MaterialTheme.typography.labelMedium)
                },
                colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.clickable(enabled = !store.busy, onClick = onSync),
            )
            HorizontalDivider()
        }
        item {
            PreferenceGroup("Данные", R.drawable.ic_import, showDataTip) {
                PreferenceAction(
                    "Импорт расписания и ДЗ",
                    R.drawable.ic_import,
                    !store.busy,
                    onImport,
                )
                HorizontalDivider()
                PreferenceAction(
                    "Экспорт расписания и ДЗ",
                    R.drawable.ic_export,
                    canExport,
                    onExport,
                )
                HorizontalDivider()
                PreferenceAction(
                    "Создать резервную копию",
                    R.drawable.ic_add,
                    canExport,
                    store::backup,
                )
                HorizontalDivider()
                PreferenceAction(
                    "Восстановить последнюю копию",
                    R.drawable.ic_import,
                    store.canRestoreBackup && !store.busy,
                    store::inspectBackup,
                )
            }
        }
        item {
            PreferenceGroup("О приложении", R.drawable.ic_info) {
                PreferenceAction("Как пользоваться", R.drawable.ic_info, true, onGuide)
                HorizontalDivider()
                ListItem(
                    headlineContent = { Text("School Day") },
                    supportingContent = { Text(BuildConfig.VERSION_NAME) },
                    colors =
                        ListItemDefaults.colors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                        ),
                    modifier = Modifier.clickable { about = true },
                )
            }
        }
    }
    if (about)
        AlertDialog(
            onDismissRequest = {
                about = false
                showDeviceId = false
            },
            title = { Text("School Day") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Версия ${BuildConfig.VERSION_NAME}")
                    if (showDeviceId) Text(store.deviceId)
                    else
                        TextButton(onClick = { showDeviceId = true }) {
                            Text("Идентификатор устройства")
                        }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        about = false
                        showDeviceId = false
                    }
                ) {
                    Text("Готово")
                }
            },
        )
}

@Composable
private fun PreferenceGroup(
    title: String,
    icon: Int,
    spotlight: Boolean = false,
    body: @Composable ColumnScope.() -> Unit,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    val expanded = open || spotlight
    val shape = RoundedCornerShape(8.dp)
    Column(if (spotlight) Modifier.guideOutline(shape) else Modifier) {
        ListItem(
            headlineContent = { Text(title) },
            leadingContent = { SchoolIcon(icon, null) },
            trailingContent = { Text(if (expanded) "−" else "›") },
            colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.toggleable(expanded, role = Role.Button) { open = it },
        )
        HorizontalDivider()
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(tween(210)) + fadeIn(tween(155)),
            exit = shrinkVertically(tween(175)) + fadeOut(tween(120)),
            label = "Раздел настроек",
        ) {
            Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow),
                content = body)
            HorizontalDivider()
        }
    }
}

@Composable
private fun PreferenceAction(title: String, icon: Int, enabled: Boolean, action: () -> Unit) {
    ListItem(
        headlineContent = {
            Text(
                title,
                color =
                    if (enabled) LocalContentColor.current
                    else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        leadingContent = { SchoolIcon(icon, null) },
        trailingContent = { SchoolIcon(R.drawable.ic_next, null) },
        colors =
            ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.clickable(enabled = enabled, onClick = action),
    )
}
