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
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter.ISO_LOCAL_TIME
import org.json.JSONObject
import kotlinx.coroutines.withTimeoutOrNull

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
                    statusBarStyle = SystemBarStyle.auto(0, 0) { dark },
                    navigationBarStyle = SystemBarStyle.auto(0, 0) { dark },
                )
            }
            val scheme = if (dark) nightColors else dayColors
            MaterialTheme(colorScheme = scheme, typography = moduleTypography, shapes = moduleShapes) {
                StartupScene(ready = !store.busy, animate = animate) { App(store) }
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

private val moduleShapes = Shapes(extraSmall = moduleShape, small = moduleShape, medium = moduleShape)

private val moduleTypography = Typography().let { base ->
    base.copy(
        headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.Bold),
        titleLarge = base.titleLarge.copy(fontWeight = FontWeight.Bold),
        titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    )
}

private val dayColors =
    lightColorScheme(
        primary = Color(0xFF343436),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFECECEE),
        onPrimaryContainer = Color(0xFF1C1C1D),
        secondary = Color(0xFF515154),
        secondaryContainer = Color(0xFFEDEDEF),
        onSecondaryContainer = Color(0xFF212123),
        background = Color.White,
        surface = Color.White,
        surfaceVariant = Color(0xFFF3F3F4),
        onSurface = Color(0xFF19191A),
        onSurfaceVariant = Color(0xFF545458),
        surfaceTint = Color(0xFF373739),
        surfaceContainer = Color(0xFFF3F3F4),
        surfaceContainerLow = Color(0xFFF8F8F9),
        surfaceContainerHigh = Color(0xFFECECEE),
        surfaceContainerHighest = Color(0xFFE7E7E9),
        outline = Color(0xFF77777A),
        outlineVariant = Color(0xFFE4E4E6),
    )
private val nightColors =
    darkColorScheme(
        primary = Color(0xFFE2E2E5),
        onPrimary = Color(0xFF222224),
        primaryContainer = Color(0xFF39393D),
        onPrimaryContainer = Color(0xFFF3F3F4),
        secondary = Color(0xFFCCCCD1),
        secondaryContainer = Color(0xFF353538),
        onSecondaryContainer = Color(0xFFF0F0F1),
        background = Color(0xFF18181A),
        surface = Color(0xFF18181A),
        surfaceVariant = Color(0xFF28282C),
        onSurface = Color(0xFFF4F4F5),
        onSurfaceVariant = Color(0xFFBEBEC3),
        surfaceTint = Color(0xFFE2E2E5),
        surfaceContainer = Color(0xFF28282B),
        surfaceContainerLow = Color(0xFF202022),
        surfaceContainerHigh = Color(0xFF333337),
        surfaceContainerHighest = Color(0xFF3B3B40),
        outline = Color(0xFF929297),
        outlineVariant = Color(0xFF3E3E43),
    )

internal fun JSONObject.list(key: String): List<JSONObject> {
    val a = optJSONArray(key) ?: return emptyList()
    return List(a.length()) { a.getJSONObject(it) }
}

internal fun JSONObject.value(name: String) = if (isNull(name)) "" else optString(name)

@Composable
private fun ModuleNavigation(tabs: List<String>, icons: List<Int>, selected: Int, select: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Box(
        Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            Modifier.widthIn(max = 440.dp).fillMaxWidth(),
            shape = RoundedCornerShape(29.dp),
            color = colors.surface,
            border = BorderStroke(1.dp, colors.outlineVariant),
            shadowElevation = 4.dp,
        ) {
            Row(
                Modifier.padding(5.dp).selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                tabs.forEachIndexed { index, label ->
                    val active = selected == index
                    val shape = RoundedCornerShape(23.dp)
                    val color by animateColorAsState(
                        if (active) colors.onPrimaryContainer else colors.onSurface,
                    tween(220), label = "Цвет вкладки",
                    )
                    val fill by animateColorAsState(
                        if (active) colors.primaryContainer else Color.Transparent,
                    tween(220), label = "Фон вкладки",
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
}

private data class Tab(val page: Int, val week: Boolean) {
    val stateKey get() = page * 2 + if (week) 1 else 0
}

@Composable
private fun ScreenFrame(
    title: String,
    busy: Boolean,
    modifier: Modifier = Modifier,
    back: (() -> Unit)? = null,
    backpack: (() -> Unit)? = null,
    highlightBackpack: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier) {
        SchoolHeader(title, back, backpack, highlightBackpack)
        Box(Modifier.weight(1f)) {
            Column(Modifier.fillMaxSize(), content = content)
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter))
        }
    }
}

@Composable
private fun App(store: Store) {
    val tabStates = rememberSaveableStateHolder()
    var clearCount by rememberSaveable { mutableIntStateOf(0) }

    var tour by rememberSaveable { mutableIntStateOf(if (store.hasSeenTour) -1 else 0) }
    var tourReturnTab by rememberSaveable { mutableIntStateOf(0) }
    var tourReturnWeek by rememberSaveable { mutableStateOf(false) }
    var guideDate by rememberSaveable { mutableStateOf(LocalDate.now().toString()) }
    var guidePopup by rememberSaveable { mutableStateOf(false) }
    val step = MobileStep.entries.getOrNull(tour)
    var page by rememberSaveable { mutableIntStateOf(0) }
    var date by rememberSaveable { mutableStateOf(LocalDate.now().toString()) }
    var form by rememberSaveable { mutableStateOf("") }
    var editing by rememberSaveable { mutableStateOf("{}") }
    var deletion by rememberSaveable { mutableStateOf("") }
    var week by rememberSaveable { mutableStateOf(false) }
    var backpack by rememberSaveable { mutableStateOf(false) }
    var template by rememberSaveable { mutableStateOf(false) }
    var openAttachment by rememberSaveable { mutableStateOf("") }
    val attachmentCatalog = rememberAttachmentCatalog(store.app)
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
    val day = remember(doc, date) { doc?.optJSONObject("days")?.optJSONObject(date) ?: JSONObject() }
    val allLessons = remember(doc) { doc?.list("lessons").orEmpty() }
    val lessons = remember(allLessons, date) { allLessons.filter { it.value("date") == date } }
    val view = store.view
    val tasks = remember(view) { view?.list("tasks").orEmpty() }
    fun closeTour() {
        tour = -1
        page = tourReturnTab
        week = tourReturnWeek
        guidePopup = false
        store.rememberTour()
    }
    fun advanceTour() {
        form = ""
        if (tour == MobileStep.entries.lastIndex) closeTour() else tour++
    }
    BackHandler(tour >= 0 || form.isNotEmpty() || page != 0 || week) {
        when {
            form.isNotEmpty() -> {
                if (form == "sync") store.cancelLan()
                form = ""
            }
            tour >= 0 -> closeTour()
            page != 0 -> page = 0
            else -> week = false
        }
    }
    LaunchedEffect(step) {
        if (step != null) {
            page = step.page
            week = false
        }
    }
    val tabs = listOf("Расписание", "ДЗ", "Настройки")
    val icons = listOf(R.drawable.ic_calendar, R.drawable.ic_tasks, R.drawable.ic_settings)
    val snackbars = remember { SnackbarHostState() }
    LaunchedEffect(store.message, store.canUndoCleanup, form) {
        if (store.message.isNotBlank() && form.isEmpty()) {
            val undoable = store.canUndoCleanup && store.message == "Выполненные задания удалены"
            if (undoable) {
                val result = snackbars.showSnackbar(store.message, actionLabel = "Вернуть", duration = SnackbarDuration.Long)
                if (result == SnackbarResult.ActionPerformed) store.undoCleanup()
            } else {
                withTimeoutOrNull(2_000) {
                    snackbars.showSnackbar(store.message, duration = SnackbarDuration.Indefinite)
                }
            }
        }
    }
    Scaffold(
        contentWindowInsets =
            ScaffoldDefaults.contentWindowInsets.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
        snackbarHost = { SnackbarHost(snackbars) },
        bottomBar = {
            if (form.isEmpty()) ModuleNavigation(tabs, icons, page) { selected ->
                if (tour >= 0) closeTour()
                page = selected
            }
        },
    ) { padding ->
        val viewport = Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)
        if (form.isNotEmpty()) {
            key(form, editing) {
                val item = remember { JSONObject(editing) }
                val motion = remember { Animatable(if (ValueAnimator.areAnimatorsEnabled()) 0f else 1f) }
                LaunchedEffect(motion) {
                    if (motion.value < 1f) motion.animateTo(1f, tween(175, easing = FastOutSlowInEasing))
                }
                val close = {
                    if (form == "sync") store.cancelLan()
                    form = ""
                }
                ScreenFrame(editorTitle(form, item), store.busy, viewport, back = close) {
                    Column(
                        Modifier.fillMaxSize().graphicsLayer {
                            val progress = motion.value
                            alpha = 0.82f + 0.18f * progress
                            translationY = 8.dp.toPx() * (1f - progress)
                        }.padding(horizontal = 16.dp)
                    ) {
                        when (form) {
                            "bells" -> BellEditor(item, store, close)
                            "sync" -> SyncScreen(store)
                            else -> Editor(
                                form, item, if (step == null) date else guideDate,
                                store, if (step == null) allLessons else emptyList(),
                                practice = step != null, close = close,
                            )
                        }
                    }
                }
            }
        } else {
            val tab = Tab(page, page == 0 && week)
            val motion = remember { Animatable(1f) }
            var displayedTab by remember { mutableStateOf(tab) }
            LaunchedEffect(tab) {
                if (displayedTab != tab && ValueAnimator.areAnimatorsEnabled()) {
                    motion.snapTo(0f)
                    displayedTab = tab
                    motion.animateTo(1f, tween(150, easing = FastOutSlowInEasing))
                } else {
                    displayedTab = tab
                    motion.snapTo(1f)
                }
            }
            Box(viewport.clipToBounds()) {
                ScreenFrame(
                    if (tab.page == 1) "Домашние задания" else tabs[tab.page],
                    store.busy,
                    Modifier.fillMaxSize().graphicsLayer {
                        alpha = 0.9f + 0.1f * motion.value
                        translationY = 5.dp.toPx() * (1f - motion.value)
                    },
                    backpack = if (tab.page == 0 && (doc != null || step != null)) {
                        {
                            if (step == null) backpack = true
                            else if (step == MobileStep.Backpack) guidePopup = true
                        }
                    } else null,
                    highlightBackpack = step == MobileStep.Backpack,
                ) {
                    if (step != null) MobileTour(step, ::advanceTour, ::closeTour)
                    tabStates.SaveableStateProvider(tab.stateKey) {
                        val content = Modifier.fillMaxSize().padding(horizontal = 16.dp)
                        when {
                            tab.page == 2 && step != null ->
                                Column(content) {
                                    ModuleCard(Modifier.guideOutline(moduleShape)) {
                                        PreferenceAction("Синхронизация", R.drawable.ic_sync, true) {
                                            guidePopup = true
                                        }
                                    }
                                }
                            tab.page == 2 ->
                                PreferencesScreen(
                                    content,
                                    store,
                                    canExport = doc != null && !store.busy,
                                    onGuide = {
                                        tourReturnTab = page
                                        tourReturnWeek = week
                                        guideDate = date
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
                            doc == null && step == null ->
                                Column(content) {
                                    EmptyState(R.drawable.ic_calendar, "Расписание не открыто", "")
                                    TextButton(onClick = store::load, enabled = !store.busy) {
                                        Text("Повторить")
                                    }
                                }
                            tab.page == 0 && tab.week && step == null ->
                                WeekScreen(content, date, { date = it }, allLessons,
                                    onDay = { date = it; week = false },
                                    onTemplate = { template = true }, store = store)
                            tab.page == 0 ->
                                ScheduleScreen(
                                    content,
                                    if (step == null) date else guideDate,
                                    { if (step == null) date = it else guideDate = it },
                                    if (step == null) day else JSONObject(),
                                    if (step == null) lessons else emptyList(),
                                    view?.optJSONObject("short_ends"),
                                    store.rooms,
                                    step,
                                    onDay = { open("day", if (step == null) day else JSONObject()) },
                                    canReorder = !store.busy,
                                    onReorder = { order -> store.reorderDay(date, lessons, order) },
                                    onWeek = { if (tour >= 0) closeTour(); week = true },
                                    onAdd = { open("lesson") },
                                    onEdit = { open("lesson", it) },
                                    attachmentCatalog = if (step == null) attachmentCatalog else emptyMap(),
                                    onAttachments = { openAttachment = it.toString() },
                                    onDelete = {
                                        deletion =
                                            obj("op" to "delete_lesson", "id" to it.getString("id")).toString()
                                    },
                                )
                            else ->
                                HomeworkScreen(
                                    content,
                                    if (step == null) tasks else emptyList(),
                                    step != null || !store.busy,
                                    onAdd = { open("task") },
                                    onClear = { clearCount = it },
                                    onEdit = { open("task", it) },
                                    attachmentCatalog = if (step == null) attachmentCatalog else emptyMap(),
                                    onAttachments = { openAttachment = it.toString() },
                                    onDone = { item, done ->
                                        store.edit(taskCommand("complete", item).put("done", done))
                                    },
                                    onDelete = { deletion = taskCommand("delete_task", it).toString() },
                                    highlightAdd = step == MobileStep.Homework,
                                )
                        }
                    }
                }
            }
        }
    }
    if (openAttachment.isNotEmpty()) {
        val file = remember(openAttachment) { JSONObject(openAttachment) }
        key(file.value("id")) {
            OpenAttachment(file, { openAttachment = "" }, store::attachmentError)
        }
    }
    if (guidePopup && step != null) {
        if (step == MobileStep.Backpack) {
            var packed by rememberSaveable { mutableStateOf(false) }
            AlertDialog(
                onDismissRequest = { guidePopup = false },
                title = { Text("Рюкзак") },
                text = { Toggle("География", packed) { packed = it } },
                confirmButton = { TextButton(onClick = { guidePopup = false }) { Text("Закрыть") } },
            )
        } else {
            AlertDialog(
                onDismissRequest = { guidePopup = false },
                title = { Text("Синхронизация") },
                text = { Text("На компьютере откройте «Подключить телефон», затем отсканируйте QR-код и сравните код на двух экранах.") },
                confirmButton = { TextButton(onClick = { guidePopup = false }) { Text("Понятно") } },
            )
        }
    }
    if (template) PlannerDialog(store, template = true, selectedDate = date) { template = false }
    if (backpack) PlannerDialog(store, template = false, selectedDate = date) { backpack = false }
    if (clearCount > 0)
        AlertDialog(
            onDismissRequest = { clearCount = 0 },
            modifier = Modifier.fastPopupEntrance(),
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
            modifier = Modifier.fastPopupEntrance(),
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
            modifier = Modifier.fastPopupEntrance(),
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

internal enum class MobileStep(val page: Int, val title: String, val hint: String) {
    Date(0, "Выбор даты", "Нажмите на дату, чтобы открыть календарь."),
    Lesson(0, "Новый урок", "Нажмите «Урок», чтобы заполнить форму."),
    Day(0, "Настройки дня", "Здесь можно включить дистант или сократить уроки."),
    Backpack(0, "Сбор рюкзака", "Отмечайте собранное напротив уроков и вещей."),
    Homework(1, "Домашнее задание", "Нажмите «Задание», чтобы записать домашнюю работу."),
    Sync(2, "Подключение компьютера", "Откройте синхронизацию, чтобы узнать, где найти QR-код."),
}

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
private fun MobileTour(step: MobileStep, next: () -> Unit, close: () -> Unit) {
    ElevatedCard(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        shape = moduleShape,
        colors =
            CardDefaults.elevatedCardColors(
                containerColor = MaterialTheme.colorScheme.secondaryContainer
            ),
    ) {
        Column(Modifier.padding(start = 12.dp, end = 10.dp, top = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(step.title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                Text("${step.ordinal + 1} / ${MobileStep.entries.size}", style = MaterialTheme.typography.labelSmall)
            }
            Text(step.hint, style = MaterialTheme.typography.bodySmall)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = close) { Text("Пропустить") }
                TextButton(onClick = next) {
                    Text(if (step == MobileStep.entries.last()) "Готово" else "Далее")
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
    lessons: List<JSONObject>,
    practice: Boolean,
    close: () -> Unit,
) {
    val opts = item.optJSONObject("options") ?: JSONObject()
    val lesson = kind == "lesson"
    val view = store.view
    val bellConfig = view?.optJSONObject("bells_config")
    val options = view?.optJSONObject("document")?.optJSONObject("days")
    var title by rememberSaveable { mutableStateOf(item.optString("title")) }
    var draftFiles by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    var removedFiles by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    var date by rememberSaveable { mutableStateOf(item.value("date").ifBlank { selected }) }
    val timing = remember(bellConfig, options, lessons, date) {
        if (lesson) suggestedLessonTime(bellConfig, lessons, date, options?.optJSONObject(date))
        else null
    }
    val bells = remember(timing) { timing?.list("bells").orEmpty() }
    val newLesson = lesson && item.value("id").isBlank()
    val wasFirst by rememberSaveable {
        mutableStateOf(lesson && !newLesson &&
            lessons.firstOrNull { it.value("date") == item.value("date") }?.value("id") == item.value("id"))
    }
    var start by rememberSaveable {
        mutableStateOf(if (newLesson) timing?.value("time") ?: "08:00" else item.value("time"))
    }
    var end by rememberSaveable {
        mutableStateOf(if (newLesson) timing?.value("end") ?: "08:40" else item.value("end"))
    }
    var automaticTime by rememberSaveable { mutableStateOf(newLesson) }
    var bellIndex by rememberSaveable {
        mutableIntStateOf(
            if (newLesson) timing?.optInt("index", -1) ?: -1
            else bells.indexOfFirst { it.value("time") == start && it.value("end") == end }
        )
    }
    var minutes by rememberSaveable { mutableLongStateOf(lessonDuration(start, end) ?: 40L) }
    var room by rememberSaveable { mutableStateOf(item.optString("room")) }
    val originalHomework = item.value("homework")
    var homework by rememberSaveable { mutableStateOf(originalHomework) }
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
    fun clearFormFeedback() {
        error = ""
        store.clearFeedback()
    }

    fun fillTime(times: JSONObject, index: Int) {
        start = times.value("time")
        end = times.value("end")
        bellIndex = index
        lessonDuration(start, end)?.let { minutes = it }
    }
    Column(
        Modifier.verticalScroll(rememberScrollState()).imePadding(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (practice) Text("Учебный режим. Записи не сохраняются.", style = MaterialTheme.typography.labelMedium)
        if (kind == "day") {
            Text(displayDate(date), style = MaterialTheme.typography.titleMedium)
            Toggle("Дистант", remote) {
                remote = it
                clearFormFeedback()
            }
            Toggle("Сокращённый день", short) {
                short = it
                clearFormFeedback()
            }
            if (short) Field("Минут на урок", mins) {
                mins = it
                clearFormFeedback()
            }
        } else {
            if (lesson) {
                LessonSubjectField(title, lessons, onTitle = {
                    title = it
                    clearFormFeedback()
                }) { name, cabinet ->
                    title = name
                    if (room.isBlank()) room = cabinet
                    clearFormFeedback()
                }
                DateButton(date, { selectedDate ->
                    if (selectedDate != date && (automaticTime || bellIndex >= 0)) {
                        suggestedLessonTime(
                            bellConfig, lessons, selectedDate, options?.optJSONObject(selectedDate),
                        )?.let { next ->
                            if (automaticTime) fillTime(next, next.optInt("index", -1))
                            else next.list("bells").getOrNull(bellIndex)?.let { fillTime(it, bellIndex) }
                        }
                    }
                    date = selectedDate
                    clearFormFeedback()
                }, outlined = true)
                LessonBellField(bells, bellIndex) { index ->
                    automaticTime = false
                    bellIndex = index
                    bells.getOrNull(index)?.let { fillTime(it, index) }
                    clearFormFeedback()
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Field("Начало", start.take(5), Modifier.weight(1f), singleLine = true) { value ->
                        start = value.take(5)
                        automaticTime = false
                        bellIndex = -1
                        clearFormFeedback()
                        parseLessonTime(start)?.let { from ->
                            val until = from.plusMinutes(minutes)
                            end = if (until > from) until.toString() else ""
                        }
                    }
                    Field("Конец", end.take(5), Modifier.weight(1f), singleLine = true) { value ->
                        end = value.take(5)
                        automaticTime = false
                        bellIndex = -1
                        clearFormFeedback()
                        lessonDuration(start, end)?.let { minutes = it }
                    }
                }

                if (wasFirst && date == item.value("date")) {
                    Text("Изменение начала сдвинет остальные уроки этого дня.",
                        style = MaterialTheme.typography.bodySmall)
                }
                Field("Кабинет", room, singleLine = true) {
                    room = it
                    clearFormFeedback()
                }
                Field("Домашнее задание", homework) {
                    homework = it
                    clearFormFeedback()
                }
                TextButton(onClick = { expanded = !expanded }) {
                    Text(if (expanded) "Свернуть" else "Дополнительно")
                }
                if (expanded) {
                    Field("Заметка", note) {
                        note = it
                        clearFormFeedback()
                    }
                    Field("Замена предмета", replacement) {
                        replacement = it
                        clearFormFeedback()
                    }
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
                    Field("Предмет", title) {
                        title = it
                        clearFormFeedback()
                    }
                    Toggle("Указать дату", dated) {
                        dated = it
                        clearFormFeedback()
                    }
                    if (dated) DateButton(date, {
                        date = it
                        clearFormFeedback()
                    }, outlined = true)
                } else {
                    Text(title)
                }
                Field("Текст задания", body) {
                    body = it
                    clearFormFeedback()
                }
                if (!practice) {
                    AttachmentDraft(
                        taskAttachmentOwners(item),
                        draftFiles,
                        removedFiles,
                        { draftFiles = ArrayList(it) },
                        { removedFiles = ArrayList(removedFiles + it) },
                        !store.busy,
                    )
                }
            }
        }
        val feedback = error.ifBlank { store.message }
        if (feedback.isNotBlank()) Text(feedback, color = MaterialTheme.colorScheme.error)

        Row {
            Button(
                enabled = practice || !store.busy,
                onClick = {
                    if (practice) {
                        close()
                        return@Button
                    }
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
                                        "homework" to homework.takeIf { it != originalHomework },
                                        "shift_from" to item.takeIf {
                                            wasFirst && date == item.value("date") &&
                                                LocalTime.parse(start.trim()) != LocalTime.parse(item.value("time"))
                                        },
                                        "lesson" to
                                            obj(
                                                "title" to if (title == item.value("title")) title else title.trim(),
                                                "date" to date,
                                                "time" to LocalTime.parse(start.trim()).format(ISO_LOCAL_TIME),
                                                "end" to LocalTime.parse(end.trim()).format(ISO_LOCAL_TIME),
                                                "room" to if (room == item.value("room")) room else room.trim(),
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
                    store.edit(cmd, files = draftFiles, removedFiles = removedFiles, saved = close)
                },
            ) {
                Text("Сохранить")
            }
            TextButton(onClick = close) { Text("Назад") }
        }
    }
}

private fun parseLessonTime(value: String): LocalTime? =
    runCatching { LocalTime.parse(value.trim()) }.getOrNull()

private fun lessonDuration(start: String, end: String): Long? {
    val from = parseLessonTime(start) ?: return null
    val until = parseLessonTime(end) ?: return null
    return Duration.between(from, until).toMinutes().takeIf { it > 0 }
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
