package io.github.sqeezy53.schoolday

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.time.format.TextStyle
import java.util.Locale

internal val russian = Locale.forLanguageTag("ru")
private val monthFormat = DateTimeFormatter.ofPattern("LLLL uuuu", russian)
private val fullDate = DateTimeFormatter.ofPattern("EEEE, d MMMM uuuu", russian)
private val typedDate = DateTimeFormatter.ofPattern("d.M.uuuu").withResolverStyle(ResolverStyle.STRICT)

@Composable
internal fun SchoolCalendar(initialDate: String, onDate: (String) -> Unit, close: () -> Unit) {
    var selected by rememberSaveable { mutableStateOf(initialDate) }
    var visibleMonth by rememberSaveable { mutableStateOf(YearMonth.from(LocalDate.parse(initialDate)).toString()) }
    var manual by rememberSaveable { mutableStateOf(false) }
    var input by rememberSaveable { mutableStateOf("") }
    val today = LocalDate.now()
    val month = YearMonth.parse(visibleMonth)
    val draft = if (manual) {
        runCatching { LocalDate.parse(input.trim(), typedDate) }.getOrNull()?.takeIf { it.year in 1..9999 }
    } else LocalDate.parse(selected)
    val colors = MaterialTheme.colorScheme
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            Modifier.padding(horizontal = 10.dp, vertical = 16.dp).widthIn(max = 440.dp).fillMaxWidth()
                .fastPopupEntrance(),
            shape = MaterialTheme.shapes.extraLarge,
            color = colors.surface,
            border = BorderStroke(1.dp, colors.outlineVariant),
        ) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(Modifier.fillMaxWidth().padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Выберите дату", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    TextButton(onClick = {
                        if (!manual) input = LocalDate.parse(selected).format(typedDate)
                        if (manual && draft != null) {
                            selected = draft.toString()
                            visibleMonth = YearMonth.from(draft).toString()
                        }
                        manual = !manual
                    }) { Text(if (manual) "Календарь" else "Ввести") }
                }
                if (manual) {
                    OutlinedTextField(
                        value = input,
                        onValueChange = { input = it },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                        label = { Text("Дата (ДД.ММ.ГГГГ)") },
                        singleLine = true,
                        isError = input.isNotEmpty() && draft == null,
                    )
                } else {
                    ModuleCard {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                enabled = month.year > 1 || month.monthValue > 1,
                                onClick = { visibleMonth = month.minusMonths(1).toString() },
                            ) { SchoolIcon(R.drawable.ic_previous, "Предыдущий месяц") }
                            Text(
                                month.format(monthFormat).replaceFirstChar { it.titlecase(russian) },
                                Modifier.weight(1f),
                                style = MaterialTheme.typography.titleMedium,
                                textAlign = TextAlign.Center,
                            )
                            IconButton(
                                enabled = month.year < 9999 || month.monthValue < 12,
                                onClick = { visibleMonth = month.plusMonths(1).toString() },
                            ) { SchoolIcon(R.drawable.ic_next, "Следующий месяц") }
                        }
                    }
                    CalendarDays(month, selected, today) { selected = it }
                }
                FlowRow(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
                    verticalArrangement = Arrangement.Center,
                ) {
                    TextButton(onClick = {
                        selected = today.toString()
                        visibleMonth = YearMonth.from(today).toString()
                        if (manual) input = today.format(typedDate)
                    }) { Text("Сегодня") }
                    TextButton(onClick = close) { Text("Отмена") }
                    FilledTonalButton(enabled = draft != null, onClick = {
                        draft?.let { onDate(it.toString()) }
                        close()
                    }) { Text("Выбрать") }
                }
            }
        }
    }
}

@Composable
private fun CalendarDays(month: YearMonth, selected: String, today: LocalDate, choose: (String) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val first = month.atDay(1)
    val offset = first.dayOfWeek.value - 1
    val rows = (offset + month.lengthOfMonth() + 6) / 7
    Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row {
            DayOfWeek.entries.forEach { day ->
                val label = day.getDisplayName(TextStyle.SHORT, russian).replaceFirstChar { it.titlecase(russian) }
                Box(Modifier.weight(1f).heightIn(min = 32.dp), contentAlignment = Alignment.Center) {
                    Text(label, style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
                }
            }
        }
        repeat(rows) { week ->
            Row {
                repeat(7) { column ->
                    val number = week * 7 + column - offset + 1
                    val cell = Modifier.weight(1f).heightIn(min = 44.dp)
                    if (number !in 1..month.lengthOfMonth()) {
                        Spacer(cell)
                    } else {
                        val day = month.atDay(number)
                        val chosen = day.toString() == selected
                        Box(
                            cell.clip(CircleShape)
                                .selectable(chosen, role = Role.RadioButton) { choose(day.toString()) }
                                .semantics { contentDescription = day.format(fullDate) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Surface(
                                modifier = Modifier.size(36.dp),
                                shape = CircleShape,
                                color = if (chosen) scheme.primary else scheme.surface,
                                contentColor = if (chosen) scheme.onPrimary else scheme.onSurface,
                                border = if (!chosen && day == today) BorderStroke(1.dp, scheme.primary) else null,
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(number.toString(), Modifier.clearAndSetSemantics {},
                                        style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
