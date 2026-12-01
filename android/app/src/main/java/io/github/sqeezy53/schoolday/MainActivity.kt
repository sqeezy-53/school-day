package io.github.sqeezy53.schoolday

import android.animation.ValueAnimator
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.LocalTime
import org.json.JSONObject

class MainActivity : ComponentActivity() {
    private val store by viewModels<Store>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val animate = savedInstanceState == null && ValueAnimator.areAnimatorsEnabled()
        if (Build.VERSION.SDK_INT >= 31) {
            splashScreen.setOnExitAnimationListener { it.remove() }
        }
        setContent {
            val dark = store.dark
            SideEffect {
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.dark(0),
                    navigationBarStyle = SystemBarStyle.auto(0, 0) { dark },
                )
            }
            val context = LocalContext.current
            val scheme =
                when {
                    store.systemColors && Build.VERSION.SDK_INT >= 31 ->
                        if (dark) dynamicDarkColorScheme(context)
                        else dynamicLightColorScheme(context)
                    dark -> nightColors
                    else -> dayColors
                }
            MaterialTheme(colorScheme = scheme, typography = paperTypography) {
                if (animate) StartupScene(ready = !store.busy) { App(store) }
                else App(store)
            }
        }
    }
    override fun onStart() {
        super.onStart()
        store.setForeground(true)
    }

    override fun onStop() {
        store.setForeground(false)
        super.onStop()
    }

}

private val paperTypography = Typography().let { base ->
    base.copy(
        headlineSmall = base.headlineSmall.copy(fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold),
        titleLarge = base.titleLarge.copy(fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold),
        titleMedium = base.titleMedium.copy(fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold),
    )
}

private val dayColors =
    lightColorScheme(
        primary = Color(0xFF244637),
        onPrimary = Color(0xFFFFFBF2),
        primaryContainer = Color(0xFFE9E5D6),
        onPrimaryContainer = Color(0xFF1F3428),
        secondary = Color(0xFF516451),
        secondaryContainer = Color(0xFFDCE6D7),
        onSecondaryContainer = Color(0xFF233827),
        background = Color(0xFFF9F5EB),
        surface = Color(0xFFF9F5EB),
        onSurface = Color(0xFF262721),
        onSurfaceVariant = Color(0xFF5C5D52),
        surfaceContainer = Color(0xFFF0EADD),
        surfaceContainerLow = Color(0xFFF6F0E4),
        surfaceContainerHigh = Color(0xFFE9E3D5),
        outline = Color(0xFF797969),
        outlineVariant = Color(0xFFD3CCBC),
    )
private val nightColors =
    darkColorScheme(
        primary = Color(0xFFBCD7BE),
        onPrimary = Color(0xFF172F21),
        primaryContainer = Color(0xFF35493A),
        onPrimaryContainer = Color(0xFFDDEBDA),
        secondary = Color(0xFFBACCB7),
        secondaryContainer = Color(0xFF354738),
        onSecondaryContainer = Color(0xFFDBE9D7),
        background = Color(0xFF1D211C),
        surface = Color(0xFF1D211C),
        onSurface = Color(0xFFF0ECDF),
        onSurfaceVariant = Color(0xFFCDCDBE),
        surfaceContainer = Color(0xFF282D26),
        surfaceContainerLow = Color(0xFF222720),
        surfaceContainerHigh = Color(0xFF33392F),
        outline = Color(0xFFA1A293),
        outlineVariant = Color(0xFF51584C),
    )

internal fun JSONObject.list(key: String): List<JSONObject> {
    val a = optJSONArray(key) ?: return emptyList()
    return List(a.length()) { a.getJSONObject(it) }
}

internal fun JSONObject.value(name: String) = if (isNull(name)) "" else optString(name)

@Composable
private fun PaperNavigation(tabs: List<String>, icons: List<Int>, selected: Int, select: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.background(colors.surfaceContainerLow)) {
        HorizontalDivider()
        Row(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 8.dp, vertical = 5.dp).selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            tabs.forEachIndexed { index, label ->
                val active = selected == index
                val shape = RoundedCornerShape(12.dp)
                val color by animateColorAsState(
                    if (active) colors.onPrimary else colors.onSurface,
                    tween(180), label = "Цвет вкладки",
                )
                val fill by animateColorAsState(
                    if (active) colors.primary else colors.surfaceContainerLow,
                    tween(180), label = "Фон вкладки",
                )
                Column(
                    Modifier.weight(1f).clip(shape).background(fill)
                        .selectable(active, role = Role.Tab) { select(index) }
                        .heightIn(min = 52.dp).padding(horizontal = 3.dp, vertical = 5.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
                ) {
                    CompositionLocalProvider(LocalContentColor provides color) {
                        SchoolIcon(icons[index], null, Modifier.size(24.dp))
                        Text(label, style = MaterialTheme.typography.labelMedium, color = color)
                    }
                }
            }
        }
    }
}

private data class PaperRoute(val page: Int, val week: Boolean, val form: String, val item: String) {
    val tabKey get() = page * 2 + if (week) 1 else 0
    val key get() = if (form.isEmpty()) "tab/$tabKey" else "form/$form/$item"
}

@Composable
private fun App(store: Store) {
    val tabStates = rememberSaveableStateHolder()
    var lastRoute by remember { mutableStateOf("") }
    var clearCount by rememberSaveable { mutableIntStateOf(0) }

    var tour by rememberSaveable { mutableIntStateOf(if (store.hasSeenTour) -1 else 0) }
    var tourReturnTab by rememberSaveable { mutableIntStateOf(0) }
    var page by rememberSaveable { mutableIntStateOf(0) }
    var date by rememberSaveable { mutableStateOf(LocalDate.now().toString()) }
    var form by rememberSaveable { mutableStateOf("") }
    var editing by rememberSaveable { mutableStateOf("{}") }
    var deletion by rememberSaveable { mutableStateOf("") }
    var week by rememberSaveable { mutableStateOf(false) }
    var backpack by rememberSaveable { mutableStateOf(false) }
    var template by rememberSaveable { mutableStateOf(false) }
    fun open(kind: String, item: JSONObject = JSONObject()) {
        store.clearFeedback()
        editing = item.toString()
        form = kind
    }
    val importing =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
            it?.let(store::inspect)
        }
    val exporting =
        rememberLauncherForActivityResult(
            ActivityResultContracts.CreateDocument("application/json")
        ) {
            it?.let(store::export)
        }

    val doc = store.view?.optJSONObject("document")
    val day = doc?.optJSONObject("days")?.optJSONObject(date) ?: JSONObject()
    val lessons =
        remember(doc, date) {
            doc?.list("lessons").orEmpty().filter { it.getString("date") == date }
        }
    val view = store.view
    val tasks = remember(view) { view?.list("tasks").orEmpty() }
    fun closeTour() {
        tour = -1
        page = tourReturnTab
        store.rememberTour()
    }
    BackHandler(tour >= 0 || form.isNotEmpty() || page != 0 || week) {
        when {
            tour >= 0 -> closeTour()
            form.isNotEmpty() -> {
                if (form == "sync") store.cancelLan()
                form = ""
            }
            page != 0 -> page = 0
            else -> week = false
        }
    }
    LaunchedEffect(tour) {
        if (tour >= 0) {
            page = tourTabs[tour]
            week = false
        }
    }
    val tabs = listOf("Расписание", "ДЗ", "Настройки")
    val icons = listOf(R.drawable.ic_calendar, R.drawable.ic_tasks, R.drawable.ic_settings)
    val snackbars = remember { SnackbarHostState() }
    LaunchedEffect(store.message, store.canUndoCleanup, form) {
        if (store.message.isNotBlank() && form.isEmpty()) {
            val undoable = store.canUndoCleanup && store.message == "Выполненные задания удалены"
            val result =
                snackbars.showSnackbar(
                    store.message,
                    actionLabel = if (undoable) "Вернуть" else null,
                    duration = if (undoable) SnackbarDuration.Long else SnackbarDuration.Short,
                )
            if (result == SnackbarResult.ActionPerformed) store.undoCleanup()
        }
    }
    fun addLesson() {
        val slot =
            view?.list("bells")?.firstOrNull { bell ->
                val start = LocalTime.parse(bell.getString("time"))
                val end = LocalTime.parse(bell.getString("end"))
                lessons.none { lesson ->
                    LocalTime.parse(lesson.getString("time")) < end &&
                        start < LocalTime.parse(lesson.getString("end"))
                }
            }
        open("lesson", slot ?: JSONObject())
    }
    Scaffold(
        topBar = {
            SchoolHeader(
                if (form.isNotEmpty()) editorTitle(form, JSONObject(editing))
                else if (page == 1) "Домашние задания" else tabs[page],
                back = if (form.isEmpty()) null else {
                    {
                        if (form == "sync") store.cancelLan()
                        form = ""
                    }
                },
                backpack = if (form.isEmpty() && page == 0 && doc != null) {
                    {
                        if (tour >= 0) closeTour()
                        backpack = true
                    }
                } else null,
            )
        },
        snackbarHost = { SnackbarHost(snackbars) },
        bottomBar = {
            if (form.isEmpty()) PaperNavigation(tabs, icons, page) { selected ->
                if (tour >= 0) closeTour()
                page = selected
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (tour >= 0)
                MobileTour(
                    tour,
                    { if (tour == tourTabs.lastIndex) closeTour() else tour++ },
                    ::closeTour,
                )
            if (store.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            val route = PaperRoute(page, page == 0 && week, form, if (form.isEmpty()) "" else editing)
            key(route.key) {
                val screen = route
                val motion = remember { Animatable(1f) }
                LaunchedEffect(route.key) {
                    if (lastRoute != route.key) {
                        val wasMounted = lastRoute.isNotEmpty()
                        lastRoute = route.key
                        if (wasMounted) {
                            motion.snapTo(0f)
                            motion.animateTo(1f, tween(if (route.form.isEmpty()) 155 else 120,
                                easing = FastOutSlowInEasing))
                        }
                    }
                }
                val body: @Composable () -> Unit = {
                    val content = Modifier.fillMaxSize().graphicsLayer {
                        val progress = motion.value
                        alpha = 0.72f + 0.28f * progress
                        translationY = if (screen.form.isEmpty()) 7.dp.toPx() * (1f - progress) else 0f
                    }.padding(horizontal = 16.dp)
                    when {
                        screen.form.isNotEmpty() ->
                            Column(content) {
                                when (screen.form) {
                                    "bells" -> BellEditor(JSONObject(screen.item), store) { form = "" }
                                    "sync" -> SyncScreen(store)
                                    else -> Editor(screen.form, JSONObject(screen.item), date, store) { form = "" }
                                }
                            }
                        screen.page == 2 ->
                            PreferencesScreen(
                                content,
                                store,
                                canExport = doc != null && !store.busy,
                                showDataTip = tour == 3,
                                onGuide = {
                                    tourReturnTab = page
                                    tour = 0
                                },
                                onImport = {
                                    importing.launch(
                                        arrayOf(
                                            "application/json",
                                            "text/plain",
                                            "application/octet-stream",
                                        )
                                    )
                                },
                                onExport = { exporting.launch("school-day.json") },
                                onBells = { view?.optJSONObject("bells_config")?.let { open("bells", it) } },
                                onSync = { open("sync") },
                            )
                        doc == null ->
                            Column(content) {
                                EmptyState(R.drawable.ic_calendar, "Расписание не открыто", "")
                                TextButton(onClick = store::load, enabled = !store.busy) {
                                    Text("Повторить")
                                }
                            }
                        screen.page == 0 && screen.week ->
                            WeekScreen(content, date, { date = it }, doc.list("lessons"),
                                onDay = { date = it; week = false },
                                onTemplate = { template = true }, store = store)
                        screen.page == 0 ->
                            ScheduleScreen(
                                content,
                                date,
                                { date = it },
                                day,
                                lessons,
                                view?.optJSONObject("short_ends"),
                                store.rooms,
                                tour,
                                onDay = { open("day", day) },
                                onWeek = { if (tour >= 0) closeTour(); week = true },
                                onAdd = ::addLesson,
                                onEdit = { open("lesson", it) },
                                onDelete = {
                                    deletion =
                                        obj("op" to "delete_lesson", "id" to it.getString("id")).toString()
                                },
                            )
                        else ->
                            HomeworkScreen(
                                content,
                                tasks,
                                !store.busy,
                                onAdd = { open("task") },
                                onClear = { clearCount = it },
                                onEdit = { open("task", it) },
                                onDone = { item, done ->
                                    store.edit(taskCommand("complete", item).put("done", done))
                                },
                                onDelete = { deletion = taskCommand("delete_task", it).toString() },
                            )
                    }
                }
                if (screen.form.isEmpty()) tabStates.SaveableStateProvider(screen.tabKey, body)
                else body()
            }
        }
    }
    if (template) PlannerDialog(store, template = true, selectedDate = date) { template = false }
    if (backpack) PlannerDialog(store, template = false, selectedDate = date) { backpack = false }
    if (clearCount > 0)
        AlertDialog(
            onDismissRequest = { clearCount = 0 },
            title = { Text("Очистить выполненные задания?") },
            text = { Text("Будет удалено заданий: $clearCount.") },
            confirmButton = {
                TextButton(
                    enabled = !store.busy,
                    onClick = {
                        store.edit(obj("op" to "clear_completed", "expected" to clearCount)) {
                            clearCount = 0
                        }
                    },
                ) {
                    Text("Удалить")
                }
            },
            dismissButton = { TextButton(onClick = { clearCount = 0 }) { Text("Отмена") } },
        )
    if (deletion != "")
        AlertDialog(
            onDismissRequest = { deletion = "" },
            title = { Text("Удалить запись?") },
            text = {
                Text(
                    if (JSONObject(deletion).optString("op") == "delete_lesson")
                        "При удалении урока будет удалено и привязанное ДЗ."
                    else "Задание будет удалено из списка."
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !store.busy,
                    onClick = { store.edit(JSONObject(deletion)) { deletion = "" } },
                ) {
                    Text("Удалить")
                }
            },
            dismissButton = { TextButton(onClick = { deletion = "" }) { Text("Отмена") } },
        )
    store.preview?.let { p ->
        AlertDialog(
            onDismissRequest = store::cancelImport,
            title = { Text("Заменить расписание?") },
            text = {
                Text(
                    "Уроков: ${p.getJSONObject("document").list("lessons").size}. Заданий: ${p.list("tasks").size}. Текущие данные будут сохранены в копии."
                )
            },
            confirmButton = {
                TextButton(enabled = !store.busy, onClick = store::importData) { Text("Заменить") }
            },
            dismissButton = { TextButton(onClick = store::cancelImport) { Text("Отмена") } },
        )
    }
}

private val tourTabs = intArrayOf(0, 0, 1, 2)
private val tourCards =
    listOf(
        "Выберите дату" to "Нажмите на дату, чтобы открыть календарь.",
        "Настройте день" to "В меню «День» можно включить дистант или сократить уроки.",
        "Добавьте задание" to "Нажмите «Задание», чтобы записать домашнюю работу.",
        "Перенесите расписание" to
            "В разделе «Данные» можно импортировать или экспортировать расписание.",
    )

private fun taskCommand(action: String, item: JSONObject) =
    obj("op" to action, "id" to item.getString("id"), "linked" to item.getBoolean("linked"))

private fun editorTitle(kind: String, item: JSONObject) =
    when (kind) {
        "day" -> "Настройки дня"
        "bells" -> "Расписание звонков"
        "sync" -> "Синхронизация"
        "lesson" -> if (item.has("id")) "Изменить урок" else "Новый урок"
        else -> if (item.has("id")) "Изменить задание" else "Новое задание"
    }

@Composable
private fun MobileTour(step: Int, next: () -> Unit, close: () -> Unit) {
    val (title, body) = tourCards[step]
    ElevatedCard(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        colors =
            CardDefaults.elevatedCardColors(
                containerColor = MaterialTheme.colorScheme.secondaryContainer
            ),
    ) {
        Column(Modifier.padding(start = 12.dp, end = 10.dp, top = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                Text("${step+1} / ${tourCards.size}", style = MaterialTheme.typography.labelSmall)
            }
            Text(body, style = MaterialTheme.typography.bodySmall)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = close) { Text("Пропустить") }
                TextButton(onClick = next) {
                    Text(if (step == tourCards.lastIndex) "Готово" else "Далее")
                }
            }
        }
    }
}

@Composable
private fun Editor(
    kind: String,
    item: JSONObject,
    selected: String,
    store: Store,
    close: () -> Unit,
) {
    val opts = item.optJSONObject("options") ?: JSONObject()
    var title by rememberSaveable { mutableStateOf(item.optString("title")) }
    var date by rememberSaveable { mutableStateOf(item.value("date").ifBlank { selected }) }
    var start by rememberSaveable { mutableStateOf(item.optString("time", "08:00").take(5)) }
    var end by rememberSaveable { mutableStateOf(item.optString("end", "08:40").take(5)) }
    var room by rememberSaveable { mutableStateOf(item.optString("room")) }
    var note by rememberSaveable { mutableStateOf(item.optString("note")) }
    var replacement by rememberSaveable { mutableStateOf(opts.optString("replacement")) }
    var work by rememberSaveable { mutableStateOf(opts.optString("work", "regular")) }
    var cancelled by rememberSaveable { mutableStateOf(opts.optBoolean("cancelled")) }
    var body by rememberSaveable { mutableStateOf(item.optString("body")) }
    var dated by rememberSaveable { mutableStateOf(item.value("date").isNotBlank()) }
    var remote by rememberSaveable { mutableStateOf(item.optBoolean("remote")) }
    var short by rememberSaveable { mutableStateOf(item.has("short_minutes")) }
    var mins by rememberSaveable { mutableStateOf(item.optInt("short_minutes", 30).toString()) }
    var expanded by rememberSaveable { mutableStateOf(opts.length() > 0 || note.isNotBlank()) }
    var error by rememberSaveable { mutableStateOf("") }
    val linked = item.optBoolean("linked")
    fun lessonTime(field: String, value: String): String {
        val previous = item.value(field)
        if (previous.isNotEmpty() && value == previous.take(5)) return previous
        return LocalTime.parse(value).format(java.time.format.DateTimeFormatter.ISO_LOCAL_TIME)
    }
    Column(
        Modifier.verticalScroll(rememberScrollState()).imePadding(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (kind == "day") {
            Text(displayDate(date), style = MaterialTheme.typography.titleMedium)
            Toggle("Дистант", remote) { remote = it }
            Toggle("Сокращённый день", short) { short = it }
            if (short) Field("Минут на урок", mins) { mins = it }
        } else {
            if (!linked) Field("Предмет", title) { title = it } else Text(title)
            if (kind == "lesson") {
                DateButton(date) { date = it }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Field("Начало", start, Modifier.weight(1f), singleLine = true) { start = it }
                    Field("Конец", end, Modifier.weight(1f), singleLine = true) { end = it }
                }

                Field("Кабинет", room) { room = it }
                TextButton(onClick = { expanded = !expanded }) {
                    Text(if (expanded) "Свернуть отметки" else "Заметка и отметки")
                }
                if (expanded) {
                    Field("Заметка", note) { note = it }
                    Field("Замена предмета", replacement) { replacement = it }
                    Toggle("Урок отменён", cancelled) { cancelled = it }
                    listOf(
                            "regular" to "Обычный урок",
                            "test" to "Контрольная",
                            "independent" to "Самостоятельная",
                        )
                        .forEach { (key, label) ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(work == key, { work = key })
                                Text(label)
                            }
                        }
                }
            } else {
                if (!linked) {
                    Toggle("Указать дату", dated) { dated = it }
                    if (dated) DateButton(date) { date = it }
                }
                Field("Текст задания", body) { body = it }
            }
        }
        val feedback = error.ifBlank { store.message }
        if (feedback.isNotBlank()) Text(feedback, color = MaterialTheme.colorScheme.error)

        Row {
            Button(
                enabled = !store.busy,
                onClick = {
                    val id = item.value("id").ifBlank { null }
                    val cmd =
                        try {
                            when (kind) {
                                "day" -> {
                                    val n =
                                        if (short) mins.toInt().also { require(it in 1..1439) }
                                        else null
                                    obj(
                                        "op" to "day",
                                        "date" to date,
                                        "options" to obj("remote" to remote, "short_minutes" to n),
                                    )
                                }
                                "lesson" ->
                                    obj(
                                        "op" to "save_lesson",
                                        "id" to id,
                                        "lesson" to
                                            obj(
                                                "title" to title,
                                                "date" to date,
                                                "time" to lessonTime("time", start),
                                                "end" to lessonTime("end", end),
                                                "room" to room,
                                                "note" to note,
                                                "options" to
                                                    obj(
                                                        "work" to work,
                                                        "cancelled" to cancelled,
                                                        "replacement" to replacement,
                                                    ),
                                            ),
                                    )
                                else ->
                                    if (linked)
                                        obj("op" to "linked_text", "id" to id, "body" to body)
                                    else
                                        obj(
                                            "op" to "save_task",
                                            "id" to id,
                                            "title" to title,
                                            "date" to (if (dated) date else null),
                                            "body" to body,
                                        )
                            }
                        } catch (e: Exception) {
                            error = "Проверьте время или длительность урока"
                            return@Button
                        }
                    store.edit(cmd, close)
                },
            ) {
                Text("Сохранить")
            }
            TextButton(onClick = close) { Text("Назад") }
        }
    }
}

@Composable
private fun Field(
    title: String,
    text: String,
    modifier: Modifier = Modifier.fillMaxWidth(),
    singleLine: Boolean = false,
    set: (String) -> Unit,
) {
    OutlinedTextField(
        value = text,
        onValueChange = set,
        label = { Text(title) },
        modifier = modifier,
        singleLine = singleLine,
    )
}
