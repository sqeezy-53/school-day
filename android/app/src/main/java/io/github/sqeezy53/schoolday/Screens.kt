package io.github.sqeezy53.schoolday

import android.animation.ValueAnimator
import androidx.compose.animation.*
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import org.json.JSONObject

private val dateFormat = DateTimeFormatter.ofPattern("d MMMM", russian)

internal fun displayDate(date: String): String = LocalDate.parse(date).format(dateFormat)

internal val moduleShape = RoundedCornerShape(20.dp)

@Composable
internal fun Modifier.fastPopupEntrance(): Modifier {
    val progress = remember { Animatable(if (ValueAnimator.areAnimatorsEnabled()) 0f else 1f) }
    LaunchedEffect(progress) {
        if (progress.value < 1f) progress.animateTo(1f, tween(125, easing = LinearOutSlowInEasing))
    }
    return graphicsLayer {
        val amount = progress.value
        alpha = 0.88f + 0.12f * amount
        scaleX = 0.98f + 0.02f * amount
        scaleY = scaleX
    }
}

@Composable
internal fun ModuleCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = moduleShape,
        color = colors.surface,
        border = BorderStroke(1.dp, colors.outlineVariant),
        content = content,
    )
}

@Composable
internal fun Modifier.guideOutline(shape: Shape): Modifier =
    border(2.dp, MaterialTheme.colorScheme.primary, shape)

@Composable
internal fun SchoolIcon(res: Int, label: String?, modifier: Modifier = Modifier) {
    Icon(painterResource(res), contentDescription = label, modifier = modifier)
}

@Composable
internal fun SchoolHeader(
    title: String,
    back: (() -> Unit)?,
    backpack: (() -> Unit)?,
    highlightBackpack: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().background(colors.surface)) {
        Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
        Row(
            Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                .padding(horizontal = 16.dp, vertical = 10.dp).heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (back != null) IconButton(onClick = back) { SchoolIcon(R.drawable.ic_back, "Назад") }
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
            if (backpack != null) {
                OutlinedButton(onClick = backpack, shape = moduleShape,
                    border = BorderStroke(1.dp, colors.outlineVariant),
                    modifier = Modifier.heightIn(min = 48.dp)
                        .then(if (highlightBackpack) Modifier.guideOutline(moduleShape) else Modifier),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) {
                    SchoolIcon(R.drawable.ic_backpack, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Рюкзак")
                }
            }
        }
    }
}

@Composable
internal fun DateButton(
    date: String,
    onDate: (String) -> Unit,
    modifier: Modifier = Modifier,
    prominent: Boolean = false,
    outlined: Boolean = false,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    val label: @Composable RowScope.() -> Unit = {
        if (outlined) {
            SchoolIcon(R.drawable.ic_calendar, null, Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
        }
        AnimatedContent(
            targetState = date,
            transitionSpec = { fadeIn(tween(190)) togetherWith fadeOut(tween(110)) },
            contentAlignment = Alignment.Center,
            label = "Дата",
        ) { shown ->
            Text(displayDate(shown), style = if (prominent) MaterialTheme.typography.headlineSmall
                else MaterialTheme.typography.titleMedium)
        }
    }
    if (outlined) {
        OutlinedButton(onClick = { open = true }, modifier = modifier.heightIn(min = 48.dp),
            shape = CircleShape, content = label)
    } else {
        TextButton(onClick = { open = true }, modifier = modifier.heightIn(min = 48.dp),
            contentPadding = PaddingValues(horizontal = 3.dp, vertical = 6.dp), content = label)
    }
    if (open) SchoolCalendar(date, onDate) { open = false }
}

@Composable
internal fun DateModule(
    date: String,
    onDate: (String) -> Unit,
    modifier: Modifier = Modifier,
    weekly: Boolean = false,
    prominent: Boolean = false,
) {
    val selected = LocalDate.parse(date)
    val step = if (weekly) 7L else 1L
    ModuleCard(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { onDate(selected.minusDays(step).toString()) }) {
                SchoolIcon(R.drawable.ic_previous, if (weekly) "Предыдущая неделя" else "Предыдущий день")
            }
            DateButton(date, onDate, Modifier.weight(1f), prominent)
            IconButton(onClick = { onDate(selected.plusDays(step).toString()) }) {
                SchoolIcon(R.drawable.ic_next, if (weekly) "Следующая неделя" else "Следующий день")
            }
        }
    }
}

@Composable
internal fun Toggle(
    title: String,
    value: Boolean,
    set: (Boolean) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = CircleShape,
        color = colors.surfaceContainer,
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Row(
            Modifier.fillMaxWidth()
                .toggleable(value, role = Role.Switch, onValueChange = set)
                .heightIn(min = 56.dp)
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Switch(checked = value, onCheckedChange = null)
        }
    }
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
    tour: MobileStep?,
    onDay: () -> Unit,
    canReorder: Boolean,
    onReorder: (List<String>) -> Unit,
    onWeek: () -> Unit,
    onAdd: () -> Unit,
    onEdit: (JSONObject) -> Unit,
    attachmentCatalog: Map<String, List<JSONObject>>,
    onAttachments: (JSONObject) -> Unit,
    onDelete: (JSONObject) -> Unit,
) {
    val byId = remember(lessons) { lessons.associateBy { it.getString("id") } }
    val ids = remember(byId) { byId.keys.toList() }
    val reorder = rememberLessonReorder(ids)
    LaunchedEffect(canReorder, ids) {
        if (canReorder) reorder.reset(ids)
    }
    val current = LocalDate.parse(date)
    val remote = day.optBoolean("remote")
    val minutes = day.optInt("short_minutes")
    Box(modifier.clipToBounds()) {
        LazyColumn(
            Modifier.fillMaxSize(),
            state = reorder.list,
            contentPadding = PaddingValues(top = 4.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                PlannerBar(week = false, onMode = onWeek)
                Spacer(Modifier.height(12.dp))
                WeekdayTabs(current, onDate)
                Spacer(Modifier.height(8.dp))
                DateModule(date, onDate, if (tour == MobileStep.Date) Modifier.guideOutline(moduleShape) else Modifier,
                    prominent = true)
                TextButton(
                    onClick = onDay,
                    modifier = if (tour == MobileStep.Day) Modifier.guideOutline(moduleShape) else Modifier,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    SchoolIcon(R.drawable.ic_day, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(when {
                        remote -> "Дистант"
                        minutes > 0 -> "$minutes мин"
                        else -> "Настройки дня"
                    })
                }
            }
            if (tour == MobileStep.Lesson) item {
                AddLessonButton(onAdd, Modifier.guideOutline(CircleShape))
            }
            if (lessons.isEmpty() && tour == null)
                item {
                    EmptyState(
                        R.drawable.ic_calendar,
                        "На эту дату уроков нет",
                        "Чтобы начать, нажмите «Урок».",
                    )
                }
            itemsIndexed(reorder.order, key = { _, id -> id }) { index, id ->
                val lesson = byId.getValue(id)
                LessonRow(
                    reorderRow(reorder, id, index, canReorder && tour == null, onReorder),
                    index + 1,
                    lesson,
                    ends?.optString(lesson.getString("id")).orEmpty(),
                    rooms && !remote,
                    { onEdit(lesson) },
                    { onDelete(lesson) },
                    attachmentCatalog,
                    onAttachments,
                )
            }
            if (tour != MobileStep.Lesson) item { AddLessonButton(onAdd) }
        }
        val active = reorder.dragged
        if (active != null) {
            val lesson = byId.getValue(active)
            LessonRow(
                Modifier.fillMaxWidth().graphicsLayer {
                    translationY = reorder.top - reorder.list.layoutInfo.viewportStartOffset
                    shape = moduleShape
                    shadowElevation = 6.dp.toPx()
                }.clearAndSetSemantics {},
                reorder.order.indexOf(active) + 1,
                lesson,
                ends?.optString(active).orEmpty(),
                rooms && !remote,
                {}, {},
                attachmentCatalog,
                {},
            )
        }
    }
}

@Composable
private fun AddLessonButton(add: () -> Unit, modifier: Modifier = Modifier) {
    FilledTonalButton(onClick = add, modifier = modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        SchoolIcon(R.drawable.ic_add, null, Modifier.size(18.dp))
        Spacer(Modifier.width(4.dp))
        Text("Урок")
    }
}

@Composable
private fun LessonRow(
    modifier: Modifier,
    number: Int,
    item: JSONObject,
    effectiveEnd: String,
    showRoom: Boolean,
    edit: () -> Unit,
    delete: () -> Unit,
    attachmentCatalog: Map<String, List<JSONObject>>,
    onAttachments: (JSONObject) -> Unit,
) {
    val opts = item.optJSONObject("options") ?: JSONObject()
    val replacement = opts.optString("replacement")
    val cancelled = opts.optBoolean("cancelled")
    val end = effectiveEnd.ifBlank { item.getString("end") }
    val time = "${item.getString("time").take(5)}–${end.take(5)}"
    val colors = MaterialTheme.colorScheme
    ModuleCard(modifier) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 60.dp).clickable(onClick = edit).padding(start = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Surface(shape = RoundedCornerShape(12.dp), color = colors.surfaceContainerHigh) {
                Box(Modifier.sizeIn(minWidth = 34.dp, minHeight = 34.dp).padding(horizontal = 4.dp),
                    contentAlignment = Alignment.Center) {
                    Text(number.toString(), style = MaterialTheme.typography.titleMedium)
                }
            }
            Column(Modifier.weight(1f).padding(vertical = 9.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    replacement.ifBlank { item.getString("title") },
                    style = MaterialTheme.typography.titleMedium,
                    textDecoration = if (cancelled) TextDecoration.LineThrough else null,
                )
                Text(time, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                val work = opts.optString("work")
                if (cancelled || replacement.isNotBlank() || work == "test" || work == "independent") {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (cancelled) StatusTag("Отменён", true)
                        if (replacement.isNotBlank()) StatusTag("Замена · ${item.getString("title")}")
                        when (work) {
                            "test" -> StatusTag("К/Р")
                            "independent" -> StatusTag("С/Р")
                        }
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
                val owners = listOf(item.value("id"), item.value("homework_id")).filter(String::isNotBlank)
                AttachmentLink(owners.flatMap { attachmentCatalog[it].orEmpty() }, onAttachments)
            }
            RecordMenu(edit, delete)
        }
    }
}

@Composable
private fun WeekdayTabs(date: LocalDate, onDate: (String) -> Unit) {
    val monday = date.minusDays((date.dayOfWeek.value - 1).toLong())
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(top = 5.dp).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        listOf("Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Вс").forEachIndexed { index, label ->
            val day = monday.plusDays(index.toLong())
            val active = day == date
            val shape = RoundedCornerShape(16.dp)
            val raise by animateDpAsState(if (active) 5.dp else 0.dp,
                tween(230), label = "Подъём выбранного дня")
            val fill by animateColorAsState(if (active) colors.primaryContainer else colors.surface,
                tween(220), label = "Выбранный день")
            Box(
                modifier = Modifier.weight(1f).graphicsLayer { translationY = -raise.toPx() }
                    .clip(shape).background(fill).border(1.dp, colors.outlineVariant, shape)
                    .selectable(active, role = Role.Tab) { onDate(day.toString()) }
                    .heightIn(min = 48.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, style = MaterialTheme.typography.labelLarge, color = colors.onSurface)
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
    attachmentCatalog: Map<String, List<JSONObject>>,
    onAttachments: (JSONObject) -> Unit,
    onDone: (JSONObject, Boolean) -> Unit,
    onDelete: (JSONObject) -> Unit,
    highlightAdd: Boolean = false,
) {
    val (complete, pending) = remember(tasks) { tasks.partition { it.getBoolean("completed") } }
    LazyColumn(
        modifier,
        contentPadding = PaddingValues(top = 6.dp, bottom = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (tasks.isEmpty() && !highlightAdd)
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
            }
            items(group, key = { it.getString("id") }) { task ->
                val done = task.getBoolean("completed")
                ModuleCard {
                    Row(
                        Modifier.fillMaxWidth().padding(start = 14.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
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
                            val owners = taskAttachmentOwners(task)
                            AttachmentLink(owners.flatMap { attachmentCatalog[it].orEmpty() }, onAttachments)
                        }
                        Checkbox(done, { onDone(task, it) }, enabled = enabled)
                        RecordMenu({ onEdit(task) }, { onDelete(task) })
                    }
                }
            }
        }
        item {
            FilledTonalButton(onClick = onAdd, enabled = enabled,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .then(if (highlightAdd) Modifier.guideOutline(CircleShape) else Modifier)) {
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
    onGuide: () -> Unit,
    onImport: () -> Unit,
    onExport: () -> Unit,
    onBells: () -> Unit,
    onSync: () -> Unit,
) {
    var about by rememberSaveable { mutableStateOf(false) }
    var privacy by rememberSaveable { mutableStateOf(false) }
    LazyColumn(
        modifier,
        contentPadding = PaddingValues(top = 4.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            PreferenceGroup("Оформление", R.drawable.ic_settings) {
                Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Toggle("Тёмная тема", store.dark, store::theme)

                }
            }
        }
        item {
            PreferenceGroup("Расписание", R.drawable.ic_calendar) {
                Box(Modifier.padding(8.dp)) {
                    Toggle("Показывать кабинеты", store.rooms, store::showRooms)
                }
                HorizontalDivider()
                PreferenceAction("Расписание звонков", enabled = canExport, action = onBells)
            }
        }
        item {
            ModuleCard {
                PreferenceAction(
                    "Синхронизация", R.drawable.ic_sync, !store.busy,
                    subtitle = if (store.lanPaired) "Компьютер подключён" else "Подключить компьютер",
                    action = onSync,
                )
            }
        }
        item {
            PreferenceGroup("Данные", R.drawable.ic_import) {
                PreferenceAction(
                    "Импорт расписания и ДЗ",
                    enabled = !store.busy,
                    action = onImport,
                )
                HorizontalDivider()
                PreferenceAction(
                    "Экспорт расписания и ДЗ",
                    enabled = canExport,
                    action = onExport,
                )
                HorizontalDivider()
                PreferenceAction(
                    "Создать резервную копию",
                    enabled = canExport,
                    action = store::backup,
                )
                HorizontalDivider()
                PreferenceAction(
                    "Восстановить последнюю копию",
                    enabled = store.canRestoreBackup && !store.busy,
                    action = store::inspectBackup,
                )
            }
        }
        item {
            PreferenceGroup("О приложении", R.drawable.ic_info) {
                PreferenceAction("Как пользоваться", enabled = true, action = onGuide)
                HorizontalDivider()
                PreferenceAction("Политика конфиденциальности", enabled = true) { privacy = true }
                HorizontalDivider()
                ListItem(
                    headlineContent = { Text("Школьный день") },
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
    if (privacy) {
        val context = androidx.compose.ui.platform.LocalContext.current
        val policy = remember(context) {
            context.assets.open("PRIVACY.txt").bufferedReader().use { it.readText() }
        }
        AlertDialog(
            onDismissRequest = { privacy = false },
            title = { Text("Политика конфиденциальности") },
            text = { Text(policy, Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) },
            confirmButton = { TextButton(onClick = { privacy = false }) { Text("Закрыть") } },
        )
    }
    if (about)
        AlertDialog(
            modifier = Modifier.fastPopupEntrance(),
            onDismissRequest = { about = false },
            title = { Text("Школьный день") },
            text = { Text("Версия ${BuildConfig.VERSION_NAME}") },
            confirmButton = {
                TextButton(
                    onClick = {
                        about = false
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
    ModuleCard(if (spotlight) Modifier.guideOutline(moduleShape) else Modifier) {
        Column {
            ListItem(
                headlineContent = { Text(title) },
                leadingContent = { SchoolIcon(icon, null) },
                trailingContent = {
                    SchoolIcon(R.drawable.ic_next, null,
                        Modifier.size(20.dp).rotate(if (expanded) 90f else 0f))
                },
                colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.toggleable(expanded, role = Role.Button) { open = it },
            )
            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically(tween(235)) + fadeIn(tween(185)),
                exit = shrinkVertically(tween(195)) + fadeOut(tween(135)),
                label = "Раздел настроек",
            ) {
                Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow)) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    body()
                }
            }
        }
    }
}

@Composable
internal fun PreferenceAction(
    title: String,
    icon: Int? = null,
    enabled: Boolean,
    subtitle: String? = null,
    action: () -> Unit,
) {
    ListItem(
        headlineContent = {
            Text(
                title,
                color =
                    if (enabled) LocalContentColor.current
                    else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        supportingContent = subtitle?.let { { Text(it) } },
        leadingContent = icon?.let { { SchoolIcon(it, null) } },
        trailingContent = icon?.let { { SchoolIcon(R.drawable.ic_next, null) } },
        colors =
            ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.clickable(enabled = enabled, onClick = action),
    )
}
