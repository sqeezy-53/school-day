package io.github.sqeezy53.schoolday

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject

internal fun suggestedLessonTime(
    config: JSONObject?,
    lessons: List<JSONObject>,
    date: String,
    options: JSONObject? = null,
): JSONObject? {
    if (config == null) return null
    val day = lessons.filter { it.value("date") == date }
    return runCatching {
        call(
            "[]".encodeToByteArray(),
            obj("op" to "suggest_lesson_time", "config" to config, "lessons" to JSONArray(day),
                "options" to (options ?: JSONObject())),
        )
    }.getOrNull()
}

@Composable
internal fun LessonSubjectField(
    title: String,
    lessons: List<JSONObject>,
    onTitle: (String) -> Unit,
    onSuggestion: (String, String) -> Unit,
) {
    val subjects = remember(lessons) {
        lessons.asReversed().asSequence()
            .map { it.value("title").trim() to it.value("room") }
            .filter { (name, _) -> name.isNotEmpty() }
            .distinctBy { (name, _) -> name.lowercase() }
            .toList()
    }
    var focused by remember { mutableStateOf(false) }
    var showSuggestions by remember { mutableStateOf(false) }
    OutlinedTextField(
        title,
        onValueChange = { onTitle(it); showSuggestions = true },
        label = { Text("Предмет") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused },
    )
    val prefix = title.trim()
    if (focused && showSuggestions && prefix.isNotEmpty()) {
        val matches = remember(subjects, prefix) {
            subjects.asSequence().filter { (name, _) -> name.startsWith(prefix, ignoreCase = true) }
                .take(6).toList()
        }
        if (matches.isNotEmpty()) {
            ModuleCard {
                Column {
                    matches.forEach { (name, room) ->
                        Column(
                            Modifier.fillMaxWidth()
                                .clickable {
                                    showSuggestions = false
                                    onSuggestion(name, room)
                                }
                                .heightIn(min = 48.dp)
                                .padding(horizontal = 14.dp, vertical = 7.dp),
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Text(name, style = MaterialTheme.typography.bodyLarge)
                            if (room.isNotBlank()) {
                                Text("Кабинет $room", style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LessonBellField(bells: List<JSONObject>, index: Int, onChoice: (Int) -> Unit) {
    if (bells.isEmpty()) return
    var expanded by remember { mutableStateOf(false) }
    fun label(index: Int): String {
        val bell = bells.getOrNull(index) ?: return "Своё время"
        return "Урок ${index + 1} · ${bell.value("time").take(5)}"
    }
    ExposedDropdownMenuBox(expanded, onExpandedChange = { expanded = it }) {
        OutlinedTextField(
            value = label(index),
            onValueChange = {},
            modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
            readOnly = true,
            singleLine = true,
            label = { Text("Урок по звонкам") },
            trailingIcon = {
                SchoolIcon(
                    R.drawable.ic_dropdown,
                    null,
                    Modifier.rotate(if (expanded) 180f else 0f),
                )
            },
        )
        ExposedDropdownMenu(expanded, onDismissRequest = { expanded = false }) {
            for (choice in -1 until bells.size) {
                DropdownMenuItem(
                    text = { Text(label(choice)) },
                    onClick = {
                        expanded = false
                        onChoice(choice)
                    },
                )
            }
        }
    }
}
