package io.github.sqeezy53.schoolday

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

private val fileExchange = ReentrantLock()

internal fun syncAttachments(context: Context, existingOperation: Long? = null) = fileExchange.withLock {
    val operation = existingOperation ?: Core.lanBegin()
    try {
        val result = JSONObject(
            Core.lanCommand(context.filesDir.path, "files", "", operation, LanObserver { null })
        )
        if (result.has("error")) throw IOException(result.getString("error"))
    } finally {
        if (existingOperation == null) Core.lanEnd(operation)
    }
}

internal fun attachmentAction(context: Context, command: JSONObject): JSONObject {
    val result = JSONObject(Core.attachments(context.filesDir.path, command.toString()))
    if (result.has("error")) throw IOException(result.getString("error"))
    return result
}

private fun fileTitle(context: Context, uri: Uri): String =
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
        ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
        ?: uri.lastPathSegment?.substringAfterLast('/') ?: "Файл"

internal fun importAttachment(context: Context, owner: String, uri: Uri) {
    val file = File.createTempFile("attachment-", ".tmp", context.cacheDir)
    try {
        val name = fileTitle(context, uri)
        val input = context.contentResolver.openInputStream(uri) ?: throw IOException("Файл недоступен")
        input.use { stream ->
            file.outputStream().use { out ->
                val buffer = ByteArray(32 * 1024)
                var total = 0L
                while (true) {
                    val count = stream.read(buffer)
                    if (count < 0) break
                    total += count
                    if (total > 25L * 1024 * 1024) throw IOException("Размер файла превышает 25 МБ")
                    out.write(buffer, 0, count)
                }
            }
        }
        attachmentAction(context, obj("op" to "add", "owner" to owner, "name" to name, "path" to file.path))
    } finally {
        file.delete()
    }
}

@Composable
internal fun rememberAttachmentCatalog(context: Context): Map<String, List<JSONObject>> {
    val result by produceState<Map<String, List<JSONObject>>>(emptyMap(), context) {
        val index = File(context.filesDir, "attachments/index.json")
        var lastUpdate = -1L
        while (true) {
            val (stamp, catalog) = withContext(Dispatchers.IO) {
                val stamp = index.lastModified()
                stamp to if (stamp == lastUpdate) null else runCatching {
                    attachmentAction(context, obj("op" to "list")).list("files").groupBy { it.value("owner") }
                }.getOrNull()
            }
            if (catalog != null) {
                lastUpdate = stamp
                value = catalog
            }
            delay(1500)
        }
    }
    return result
}

internal fun taskAttachmentOwners(task: JSONObject): ArrayList<String> =
    arrayListOf(task.value("attachment_owner"), task.value("id").takeIf { task.optBoolean("linked") }.orEmpty())
        .filterTo(ArrayList()) { it.isNotBlank() }

@Composable
internal fun AttachmentLink(files: List<JSONObject>, open: (JSONObject) -> Unit) {
    for (file in files) key(file.value("id")) {
        Row(
            Modifier.clip(moduleShape).clickable { open(file) }.padding(vertical = 5.dp, horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            SchoolIcon(R.drawable.ic_attachment, null, Modifier.size(16.dp))
            Text(file.value("name"), maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
internal fun AttachmentDraft(
    owners: List<String>,
    uris: List<String>,
    removed: List<String>,
    changed: (List<String>) -> Unit,
    remove: (String) -> Unit,
    enabled: Boolean,
) {
    val chooser = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) {
        changed((uris + it.map(Uri::toString)).distinct())
    }
    val context = LocalContext.current
    AttachmentFiles(owners, removed, remove.takeIf { enabled })
    for (uri in uris) key(uri) {
        val name by produceState("Файл", uri) {
            value = withContext(Dispatchers.IO) {
                runCatching { fileTitle(context, Uri.parse(uri)) }.getOrDefault("Файл")
            }
        }
        AttachmentRow(name, onRemove = { if (enabled) changed(uris - uri) })
    }
    TextButton(onClick = { chooser.launch(arrayOf("*/*")) }, enabled = enabled,
        contentPadding = PaddingValues(horizontal = 8.dp)) {
        SchoolIcon(R.drawable.ic_attachment, null, Modifier.size(17.dp))
        Spacer(Modifier.width(6.dp))
        Text("Добавить вложение")
    }
}

@Composable
internal fun OpenAttachment(file: JSONObject, close: () -> Unit, onError: (String) -> Unit) {
    val context = LocalContext.current
    val currentClose by rememberUpdatedState(close)
    val report by rememberUpdatedState(onError)
    var path by remember { mutableStateOf("") }
    LaunchedEffect(file.value("id")) {
        try {
            val owner = file.value("owner")
            val id = file.value("id")
            val resolved = withContext(Dispatchers.IO) {
                fun find() = attachmentAction(context, obj("op" to "list", "owner" to owner))
                    .list("files").firstOrNull { it.value("id") == id }
                    ?: throw IOException("Вложение уже удалено")
                val cached = find().value("path")
                if (cached.isNotBlank()) cached else {
                    attachmentAction(context, obj("op" to "request", "id" to id))
                    syncAttachments(context)
                    find().value("path").ifBlank { throw IOException("Файл пока недоступен") }
                }
            }
            if (file.optBoolean("image")) path = resolved
            else {
                openExternal(context, resolved, file.value("name"))
                currentClose()
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            report(failure.localizedMessage ?: "Не удалось открыть вложение")
            currentClose()
        }
    }
    if (path.isNotBlank()) AttachmentPhoto(file.value("name"), path, close)
}

@Composable
private fun AttachmentFiles(
    owners: List<String>,
    removed: List<String> = emptyList(),
    remove: ((String) -> Unit)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var files by remember(owners) { mutableStateOf<List<JSONObject>>(emptyList()) }
    var downloading by remember(owners) { mutableStateOf<String?>(null) }
    var error by remember(owners) { mutableStateOf("") }
    var photo by remember(owners) { mutableStateOf<JSONObject?>(null) }
    suspend fun reload() {
        files = withContext(Dispatchers.IO) {
            owners.flatMap { owner ->
                attachmentAction(context, obj("op" to "list", "owner" to owner)).list("files")
            }.distinctBy { it.value("id") }.sortedBy { it.value("name").lowercase() }
        }
    }
    LaunchedEffect(owners) {
        while (owners.isNotEmpty()) {
            if (downloading == null) {
                try { reload() } catch (failure: IOException) {
                    error = failure.localizedMessage ?: "Не удалось открыть вложения"
                }
            }
            delay(1800)
        }
    }
    for (file in files) {
        val id = file.value("id")
        if (id in removed) continue
        val path = file.value("path")
        val name = file.value("name")
        AttachmentRow(
            name,
            onOpen = if (path.isBlank()) null else ({
                if (file.optBoolean("image")) photo = file
                else runCatching { openExternal(context, path, name) }
                    .onFailure { error = "Не удалось открыть файл" }
            }),
            onRemove = remove?.let { { it(id) } },
            download = if (path.isNotBlank()) null else ({
                if (downloading == null) {
                    downloading = id
                    error = ""
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) {
                                attachmentAction(context, obj("op" to "request", "id" to id))
                                syncAttachments(context)
                            }
                            reload()
                            if (files.none { it.value("id") == id && it.value("path").isNotBlank() }) {
                                error = "Файл пока недоступен. Подключите устройство, где он сохранён"
                            }
                        } catch (failure: IOException) {
                            error = failure.localizedMessage ?: "Не удалось скачать вложение"
                        } finally {
                            downloading = null
                        }
                    }
                }
            }),
        )
    }
    if (downloading != null) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (error.isNotBlank()) Text(error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    photo?.let { AttachmentPhoto(it.value("name"), it.value("path")) { photo = null } }
}

@Composable
private fun AttachmentRow(
    name: String,
    onOpen: (() -> Unit)? = null,
    onRemove: (() -> Unit)? = null,
    download: (() -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 40.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f).clip(moduleShape)
                .then(if (onOpen == null) Modifier else Modifier.clickable(onClick = onOpen))
                .padding(vertical = 7.dp, horizontal = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SchoolIcon(R.drawable.ic_attachment, null, Modifier.size(16.dp))
            Text(name, maxLines = 2, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium)
        }
        if (download != null) TextButton(onClick = download) { Text("Скачать") }
        if (onRemove != null) IconButton(onClick = onRemove) {
            SchoolIcon(R.drawable.ic_close, "Убрать вложение")
        }
    }
}

private fun openExternal(context: Context, path: String, name: String) {
    val file = File(path)
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.attachments", file, name)
    val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase())
        ?: "application/octet-stream"
    val open = Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(open, name))
}

@Composable
private fun AttachmentPhoto(name: String, path: String, close: () -> Unit) {
    val loaded by produceState<Result<Bitmap>?>(null, path) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(path, options)
                var sample = 1
                while (maxOf(options.outWidth, options.outHeight) / sample > 2400) sample *= 2
                BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
                    ?: throw IOException("Изображение недоступно")
            }
        }
    }
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = Color(0xFF151517), contentColor = Color.White) {
            Column(Modifier.systemBarsPadding()) {
                Row(Modifier.fillMaxWidth().padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = close) { SchoolIcon(R.drawable.ic_close, "Закрыть фото") }
                    Text(name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleMedium)

                }
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().clipToBounds(),
                    contentAlignment = Alignment.Center) {
                    val bitmap = loaded?.getOrNull()
                    if (bitmap == null) {
                        if (loaded == null) CircularProgressIndicator(color = Color.White)
                        else Text("Изображение недоступно")
                    } else {
                        val viewportWidth = constraints.maxWidth.toFloat()
                        val viewportHeight = constraints.maxHeight.toFloat()
                        val fit = minOf(viewportWidth / bitmap.width, viewportHeight / bitmap.height)
                        Image(
                            bitmap.asImageBitmap(), name,
                            Modifier.fillMaxSize().pointerInput(path, viewportWidth, viewportHeight) {
                                detectTransformGestures { centroid, offset, scale, _ ->
                                    val next = (zoom * scale).coerceIn(1f, 4f)
                                    val ratio = next / zoom
                                    val center = Offset(viewportWidth / 2f, viewportHeight / 2f)
                                    val moved = pan * ratio + (centroid - center) * (1f - ratio) + offset
                                    val edgeX = ((bitmap.width * fit * next - viewportWidth) / 2f).coerceAtLeast(0f)
                                    val edgeY = ((bitmap.height * fit * next - viewportHeight) / 2f).coerceAtLeast(0f)
                                    pan = Offset(moved.x.coerceIn(-edgeX, edgeX), moved.y.coerceIn(-edgeY, edgeY))
                                    zoom = next
                                }
                            }.graphicsLayer {
                                scaleX = zoom
                                scaleY = zoom
                                translationX = pan.x
                                translationY = pan.y
                            },
                            contentScale = ContentScale.Fit,
                        )
                    }
                }
            }
        }
    }
}
