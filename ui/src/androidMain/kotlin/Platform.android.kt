package im.savy.app.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.OpenableColumns
import android.provider.Settings
import android.webkit.MimeTypeMap
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import im.savy.app.rooms.Attached
import im.savy.app.rooms.Attachments
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.io.files.Path

@Composable actual fun PhoneBar(dark: Boolean, pageDark: Boolean) {
    val activity = LocalActivity.current as? ComponentActivity ?: return
    // Android asks again whenever something of the phone changes (letters, night), and by the phone's own look: so it is told ours.
    fun wear() = activity.enableEdgeToEdge(SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }, SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { pageDark })
    SideEffect { wear() }
    // A screen made anew (other letters, turned) is dressed before it stands in its window, and the phone forgets it.
    val front = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
    androidx.compose.runtime.LaunchedEffect(front) { if (front) wear() }
}

@Composable actual fun ringAsk(then: () -> Unit): () -> Unit {
    val context = LocalContext.current; val back by rememberUpdatedState(then); var asked by remember { mutableLongStateOf(0) }
    val settings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { back() }
    fun open() { runCatching { settings.launch(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)) } }
    // Refused twice, Android answers for the person at once and shows nothing: then only its settings help.
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { may -> if (!may && SystemClock.elapsedRealtime() - asked < 400) open() else back() }
    val allowed = Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED
    return { if (allowed) open() else { asked = SystemClock.elapsedRealtime(); ask.launch(Manifest.permission.POST_NOTIFICATIONS) } }
}

@Composable actual fun micAsk(then: (Boolean) -> Unit): () -> Unit {
    val context = LocalContext.current; val back by rememberUpdatedState(then); var asked by remember { mutableLongStateOf(0) }
    fun has() = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED
    val settings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { back(has()) }
    // Refused twice, Android answers for the person at once and shows nothing: then only its settings help.
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { may ->
        if (!may && SystemClock.elapsedRealtime() - asked < 400) runCatching { settings.launch(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))) }.onFailure { back(false) } else back(may)
    }
    return { if (has()) back(true) else { asked = SystemClock.elapsedRealtime(); ask.launch(Manifest.permission.RECORD_AUDIO) } }
}

@Composable actual fun Awake() { val view = androidx.compose.ui.platform.LocalView.current; androidx.compose.runtime.DisposableEffect(view) { view.keepScreenOn = true; onDispose { view.keepScreenOn = false } } }

@Composable actual fun picker(into: Path, got: (List<Attached>, Boolean) -> Unit): Picker? {
    val context = LocalContext.current.applicationContext; val scope = rememberCoroutineScope(); val back by rememberUpdatedState(got)
    // The camera may cost the app its process: where the picture goes is kept.
    var shot by rememberSaveable { mutableStateOf("") }
    fun take(from: List<Uri>) { if (from.isNotEmpty()) scope.launch { val had = withContext(Dispatchers.IO) { from.take(Attachments.MOST).mapNotNull { runCatching { copied(context, it, File(into.toString())) }.getOrNull() } }; back(had, had.size == from.size) } }
    val photos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(Attachments.MOST), ::take)
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments(), ::take)
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken -> if (taken && shot.isNotEmpty()) take(listOf(Uri.parse(shot))) }
    return Picker(
        { runCatching { photos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) } },
        {
            val at = File(File(context.cacheDir, "camera").apply { mkdirs(); listFiles()?.forEach { it.delete() } }, "photo-${System.currentTimeMillis() / 1000}.jpg")
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", at); shot = uri.toString()
            try { camera.launch(uri) } catch (_: ActivityNotFoundException) { back(emptyList(), false) }
        },
        { runCatching { files.launch(arrayOf("*/*")) } },
    )
}

/** A picture straight from the camera is made as large as a screen can show; everything else comes as it is. */
private fun copied(context: Context, from: Uri, into: File): Attached? {
    val said = context.contentResolver
    var name = ""; var size = 0L
    said.query(from, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { if (it.moveToFirst()) { name = it.getString(0).orEmpty(); size = if (it.isNull(1)) 0 else it.getLong(1) } }
    var mime = said.getType(from) ?: "application/octet-stream"
    if (name.isEmpty()) name = "file" + (MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)?.let { ".$it" } ?: "")
    val at = File(into.apply { mkdirs() }, UUID.randomUUID().toString())
    if (mime in setOf("image/jpeg", "image/heic", "image/heif") && (size > 1_500_000 || mime != "image/jpeg")) {
        val picture = ImageDecoder.decodeBitmap(ImageDecoder.createSource(said, from)) { it, about, _ -> it.allocator = ImageDecoder.ALLOCATOR_SOFTWARE; smaller(it, about.size.width, about.size.height, 2560) }
        at.outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, 86, it) }
        mime = "image/jpeg"; name = name.substringBeforeLast('.') + ".jpg"
    } else (said.openInputStream(from) ?: return null).use { read -> at.outputStream().use { read.copyTo(it) } }
    return Attached(at.path, name, mime, at.length())
}

private fun smaller(it: ImageDecoder, width: Int, height: Int, most: Int) {
    val by = maxOf(width, height).toFloat() / most
    if (by > 1) it.setTargetSize((width / by).toInt().coerceAtLeast(1), (height / by).toInt().coerceAtLeast(1))
}

actual fun drawn(path: String, most: Int): ImageBitmap? = runCatching {
    val head = File(path).inputStream().use { it.readNBytes(600) }
    if (isDrawing(head)) File(path).takeIf { it.length() < 500_000 }!!.inputStream().use { com.caverock.androidsvg.SVG.setInternalEntitiesEnabled(false); com.caverock.androidsvg.SVG.getFromInputStream(it) }.run {
        // Without a size of its own a drawing has only the shape of its field.
        if (documentViewBox == null && (documentWidth <= 0 || documentHeight <= 0)) return@runCatching null
        if (documentViewBox == null) setDocumentViewBox(0f, 0f, documentWidth, documentHeight)
        val box = documentViewBox; val by = most / maxOf(box.width(), box.height()); documentWidth = box.width() * by; documentHeight = box.height() * by
        Bitmap.createBitmap(documentWidth.toInt().coerceAtLeast(1), documentHeight.toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888).also { renderToCanvas(android.graphics.Canvas(it)) }.asImageBitmap()
    // A small one is looked into (its corners): that needs memory a program can read.
    } else ImageDecoder.decodeBitmap(ImageDecoder.createSource(File(path))) { it, about, _ -> if (most <= 300) it.allocator = ImageDecoder.ALLOCATOR_SOFTWARE; smaller(it, about.size.width, about.size.height, most) }.asImageBitmap()
}.getOrNull()
