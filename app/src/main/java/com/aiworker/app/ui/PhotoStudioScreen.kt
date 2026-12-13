package com.aiworker.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color as AColor
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.RotateLeft
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.aiworker.app.studio.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Studio mein khuli ek photo. path = app ke andar ki copy. */
private class PhotoItem(val path: String, val name: String, val sourceBytes: Long, val preview: Bitmap,
                        val origW: Int, val origH: Int) {
    var mask: BackgroundRemover.Mask? = null
    val format: ImgFormat get() = ImgFormat.from(File(name).extension) ?: ImgFormat.JPG
}

private enum class PTab(val title: String) {
    SIZE("साइज़"), COMPRESS("Compress / Format"), CROP("Crop / घुमाओ"), ENHANCE("Enhance"),
    SCAN("Scan साफ़"), BG("Background"), PASSPORT("Passport"), OCR("OCR टेक्स्ट")
}

private const val PREVIEW_SIDE = 1280

/** v5 Photo Studio: resize, compress, crop, rotate, format, batch, passport, background, enhance, scan, OCR. */
@Composable
fun PhotoStudioScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val items = remember { mutableStateListOf<PhotoItem>() }
    var selected by remember { mutableIntStateOf(0) }
    var edit by remember { mutableStateOf(PhotoEdit()) }
    var output by remember { mutableStateOf(OutputSettings()) }
    var tab by remember { mutableStateOf(PTab.SIZE) }
    var after by remember { mutableStateOf<Bitmap?>(null) }
    var busy by remember { mutableStateOf<String?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    val results = remember { mutableStateListOf<StudioFile>() }
    var aspect by remember { mutableStateOf<Double?>(null) }
    var bgEngine by remember { mutableStateOf("") }
    // passport
    var ppSpec by remember { mutableStateOf(PassportMath.INDIA_PASSPORT) }
    var ppPaper by remember { mutableStateOf(PassportMath.PAPER_4X6) }
    var ppWhite by remember { mutableStateOf(true) }
    var ppBorder by remember { mutableStateOf(false) }
    var ppCopies by remember { mutableIntStateOf(0) }
    var ppCrop by remember { mutableStateOf<ImageMath.NRect?>(null) }
    // OCR
    var ocrScript by remember { mutableStateOf(OcrEngine.Script.AUTO) }
    var ocrText by remember { mutableStateOf("") }
    var checkedSize by remember { mutableStateOf("") }
    val save = rememberPublicSaver()

    val cur = items.getOrNull(selected)

    fun addFiles(paths: List<Pair<String, String>>) {
        if (paths.isEmpty()) return
        busy = "फ़ोटो खोल रहा हूँ…"
        scope.launch {
            withContext(Dispatchers.IO) {
                for ((path, name) in paths) {
                    val li = ImageIO.loadFile(path, PREVIEW_SIDE) ?: continue
                    val full = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    android.graphics.BitmapFactory.decodeFile(path, full)
                    val portrait = li.bitmap.height >= li.bitmap.width
                    val ow = maxOf(full.outWidth, full.outHeight).let { m -> if (portrait) minOf(full.outWidth, full.outHeight) else m }
                    val oh = maxOf(full.outWidth, full.outHeight).let { m -> if (portrait) m else minOf(full.outWidth, full.outHeight) }
                    withContext(Dispatchers.Main) { items += PhotoItem(path, name, File(path).length(), li.bitmap, ow, oh) }
                }
            }
            busy = null
        }
    }

    fun addUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        scope.launch {
            val copied = withContext(Dispatchers.IO) {
                uris.mapNotNull { u ->
                    runCatching {
                        val name = StudioFiles.displayName(ctx, u)
                        val ext = ImgFormat.from(File(name).extension)?.ext ?: "jpg"
                        val dest = StudioFiles.newFile(ctx, name, ext, StudioFiles.workDir(ctx))
                        StudioFiles.copyUri(ctx, u, dest).absolutePath to name
                    }.getOrNull()
                }
            }
            if (copied.size < uris.size) Toast.makeText(ctx, "कुछ फ़ोटो नहीं खुलीं", Toast.LENGTH_SHORT).show()
            addFiles(copied)
        }
    }

    LaunchedEffect(Unit) {
        val handed = StudioHandoff.takePhotos().filter { File(it).exists() }
        if (handed.isNotEmpty()) addFiles(handed.map { it to File(it).name })
    }

    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { addUris(it) }
    var camFile by remember { mutableStateOf<File?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val f = camFile
        if (ok && f != null && f.length() > 0) addFiles(listOf(f.absolutePath to f.name))
    }
    fun openCamera() {
        runCatching {
            val d = File(ctx.cacheDir, "shared").apply { mkdirs() }
            val f = File(d, "studio_cam_${System.currentTimeMillis()}.jpg")
            camFile = f
            camera.launch(StudioFiles.uriFor(ctx, f))
        }.onFailure { Toast.makeText(ctx, "कैमरा नहीं खुला", Toast.LENGTH_SHORT).show() }
    }
    fun pickGallery() = runCatching { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }

    // Preview dobara banao
    LaunchedEffect(cur, edit, cur?.mask, tab) {
        val c = cur ?: run { after = null; return@LaunchedEffect }
        delay(120)
        after = withContext(Dispatchers.Default) {
            runCatching { PhotoPipeline.apply(c.preview, edit, c.mask, withResize = false) }.getOrNull()
        }
    }

    fun ensureMask(c: PhotoItem, preferSelfie: Boolean = false, then: () -> Unit) {
        if (c.mask != null) { then(); return }
        busy = "बैकग्राउंड पहचान रहा हूँ (फ़ोन पर ही)…"
        job = scope.launch {
            try {
                val m = withContext(Dispatchers.Default) { BackgroundRemover.mask(c.preview, preferSelfie) }
                c.mask = m
                bgEngine = m.engine.labelHi
                then()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(ctx, "बैकग्राउंड नहीं हट पाया: ${e.message ?: ""}", Toast.LENGTH_LONG).show()
                edit = edit.copy(removeBg = false)
            } finally { busy = null }
        }
    }

    /** Saari (batch) photos export. after = save/share. */
    fun exportAll(afterExport: (List<StudioFile>) -> Unit) {
        if (items.isEmpty()) return
        val list = items.toList()
        val e = edit; val o = output
        job = scope.launch {
            val outs = ArrayList<StudioFile>()
            try {
                list.forEachIndexed { i, it ->
                    busy = if (list.size > 1) "फ़ोटो ${i + 1}/${list.size} बना रहा हूँ…" else "फ़ोटो बना रहा हूँ…"
                    val made = withContext(Dispatchers.Default) {
                        val full = ImageIO.loadFile(it.path) ?: return@withContext null
                        val mask = if (e.removeBg) (it.mask ?: BackgroundRemover.mask(full.bitmap)).also { m -> it.mask = m } else null
                        val (f, info) = PhotoPipeline.export(full.bitmap, e, mask, o, it.format) { fmt ->
                            StudioFiles.newFile(ctx, it.name.substringBeforeLast('.') + "_edited", fmt.ext)
                        }
                        StudioFile(f.absolutePath, f.name, (ImgFormat.from(f.extension) ?: ImgFormat.JPG).mime, "image") to info
                    }
                    if (made == null) Toast.makeText(ctx, "${it.name} नहीं खुली", Toast.LENGTH_SHORT).show()
                    else outs += made.first
                }
                results.addAll(0, outs)
                afterExport(outs)
            } catch (ex: kotlinx.coroutines.CancellationException) {
                throw ex
            } catch (ex: OutOfMemoryError) {
                Toast.makeText(ctx, "फ़ोटो बहुत बड़ी है, memory कम पड़ गई", Toast.LENGTH_LONG).show()
            } catch (ex: Exception) {
                Toast.makeText(ctx, "नहीं बन पाई: ${ex.message}", Toast.LENGTH_LONG).show()
            } finally { busy = null }
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (items.isEmpty()) {
            EmptyStudio(onGallery = { pickGallery() }, onCamera = { openCamera() }, onQuick = { t -> tab = t; pickGallery() })
        } else {
            // ---------- Batch thumbnails ----------
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (items.size > 1) "Batch: ${items.size} फ़ोटो — बदलाव सब पर लगेंगे" else cur?.name ?: "",
                    Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                TextButton(onClick = { pickGallery() }) { Icon(Icons.Filled.AddPhotoAlternate, null); Spacer(Modifier.width(4.dp)); Text("और") }
                TextButton(onClick = { items.clear(); selected = 0; edit = PhotoEdit(); results.clear(); ocrText = "" }) { Text("सब हटाओ") }
            }
            if (items.size > 1) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    itemsIndexed(items) { i, it ->
                        val img = remember(it) { it.preview.asImageBitmap() }
                        Box {
                            Image(img, null, Modifier.size(64.dp).clip(RoundedCornerShape(10.dp))
                                .border(if (i == selected) 3.dp else 0.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(10.dp))
                                .clickable { selected = i }, contentScale = ContentScale.Crop)
                            Icon(Icons.Filled.Close, "हटाओ", Modifier.align(Alignment.TopEnd).size(18.dp)
                                .clickable { items.removeAt(i); if (selected >= items.size) selected = maxOf(0, items.size - 1) },
                                tint = Color.White)
                        }
                    }
                }
            }

            // ---------- Preview ----------
            val c = cur
            if (c != null) {
                val previewMod = Modifier.fillMaxWidth().height(330.dp)
                when (tab) {
                    PTab.CROP -> {
                        val base = remember(c, edit.rotation, edit.flipH, edit.flipV, edit.removeBg, edit.bgColor, c.mask) {
                            PhotoPipeline.oriented(c.preview, edit, c.mask)
                        }
                        CropView(base, edit.crop, aspect, onRect = { edit = edit.copy(crop = it) }, modifier = previewMod)
                    }
                    PTab.PASSPORT -> {
                        val base = remember(c, edit.rotation, edit.flipH, edit.flipV) { PhotoPipeline.oriented(c.preview, edit.copy(removeBg = false), null) }
                        val r = ppCrop ?: ImageMath.centeredAspect(base.width, base.height, ppSpec.widthMm, ppSpec.heightMm).also { ppCrop = it }
                        CropView(base, r, ppSpec.widthMm / ppSpec.heightMm, onRect = { ppCrop = it }, modifier = previewMod)
                    }
                    else -> {
                        val a = after
                        if (a != null) BeforeAfterView(c.preview, a, previewMod) else BitmapView(c.preview, previewMod)
                    }
                }
                val (ow, oh) = PhotoPipeline.targetSize(
                    (c.origW * edit.crop.width).toInt().coerceAtLeast(1).let { if (edit.rotation % 180 == 0) it else (c.origH * edit.crop.width).toInt().coerceAtLeast(1) },
                    (c.origH * edit.crop.height).toInt().coerceAtLeast(1).let { if (edit.rotation % 180 == 0) it else (c.origW * edit.crop.height).toInt().coerceAtLeast(1) },
                    edit)
                Text("असली: ${c.origW}×${c.origH} • ${fmtSize(c.sourceBytes)}   →   नई: ~${ow}×${oh}" +
                    (output.targetBytes?.let { " • लक्ष्य ≤ ${fmtSize(it)}" } ?: "") +
                    if (maxOf(c.origW, c.origH) > ImageMath.MAX_WORKING_SIDE) "\n(बहुत बड़ी फ़ोटो: memory के लिए लंबी side ${ImageMath.MAX_WORKING_SIDE}px तक रखी जाती है)" else "",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            busy?.let { StudioBusyBar(it) { job?.cancel(); busy = null } }

            // ---------- Tabs ----------
            ScrollableTabRow(selectedTabIndex = tab.ordinal, edgePadding = 0.dp) {
                PTab.entries.forEach { t -> Tab(selected = tab == t, onClick = { tab = t }, text = { Text(t.title) }) }
            }

            when (tab) {
                PTab.SIZE -> SizeTab(edit) { edit = it }
                PTab.COMPRESS -> CompressTab(output, checkedSize, onOutput = { output = it; checkedSize = "" }) {
                    val c2 = cur ?: return@CompressTab
                    busy = "साइज़ जाँच रहा हूँ…"
                    job = scope.launch {
                        try {
                            checkedSize = withContext(Dispatchers.Default) {
                                val full = ImageIO.loadFile(c2.path) ?: return@withContext "फ़ोटो नहीं खुली"
                                val mask = if (edit.removeBg) c2.mask else null
                                val tmp = File(StudioFiles.workDir(ctx), "check_${System.currentTimeMillis()}")
                                val (f, info) = PhotoPipeline.export(full.bitmap, edit, mask, output, c2.format) { fmt -> File(tmp.path + "." + fmt.ext) }
                                f.delete()
                                "इस फ़ोटो का नतीजा: $info"
                            }
                        } finally { busy = null }
                    }
                }
                PTab.CROP -> CropTab(edit, aspect, onAspect = { a ->
                    aspect = a
                    val c2 = cur
                    if (a != null && c2 != null) {
                        val base = PhotoPipeline.oriented(c2.preview, edit, c2.mask)
                        edit = edit.copy(crop = ImageMath.centeredAspect(base.width, base.height, a, 1.0))
                    } else if (a == null) edit = edit.copy(crop = ImageMath.NRect.FULL)
                }) { edit = it }
                PTab.ENHANCE -> EnhanceTab(edit) { edit = it }
                PTab.SCAN -> ScanTab(edit) { edit = it }
                PTab.BG -> BgTab(edit, bgEngine) { ne ->
                    val c2 = cur
                    if (ne.removeBg && c2 != null && c2.mask == null) ensureMask(c2) { edit = ne } else edit = ne
                }
                PTab.PASSPORT -> PassportTab(ppSpec, ppPaper, ppWhite, ppBorder, ppCopies,
                    onSpec = { ppSpec = it; ppCrop = null }, onPaper = { ppPaper = it; ppCopies = 0 }, onWhite = { ppWhite = it },
                    onBorder = { ppBorder = it }, onCopies = { ppCopies = it }) {
                    val c2 = cur ?: return@PassportTab
                    val crop = ppCrop
                    val spec = ppSpec; val paper = ppPaper; val white = ppWhite; val border = ppBorder; val e0 = edit
                    busy = "पासपोर्ट फ़ोटो बना रहा हूँ…"
                    job = scope.launch {
                        try {
                            val outs = withContext(Dispatchers.Default) {
                                val full = ImageIO.loadFile(c2.path)?.bitmap ?: throw StudioException("फ़ोटो नहीं खुली")
                                var b = PhotoPipeline.oriented(full, e0.copy(removeBg = false), null)
                                if (white) {
                                    val m = BackgroundRemover.mask(b, preferSelfie = true)
                                    b = ImageOps.applyMask(b, m.values, m.width, m.height, AColor.WHITE)
                                }
                                b = ImageOps.crop(b, crop ?: ImageMath.centeredAspect(b.width, b.height, spec.widthMm, spec.heightMm))
                                val photo = ImageOps.passport(b, spec, 300, border)
                                val f1 = StudioFiles.newFile(ctx, "passport_${spec.widthMm.toInt()}x${spec.heightMm.toInt()}", "jpg")
                                ImageIO.write(photo, ImgFormat.JPG, 95, f1, 300)
                                val layout = PassportMath.layout(spec, paper)
                                val n = if (ppCopies <= 0) layout.capacity else ppCopies
                                val sheet = ImageOps.passportSheet(photo, layout, n)
                                val f2 = StudioFiles.newFile(ctx, "passport_sheet", "jpg")
                                ImageIO.write(sheet, ImgFormat.JPG, 95, f2, 300)
                                listOf(StudioFile(f1.absolutePath, f1.name, "image/jpeg", "image"),
                                    StudioFile(f2.absolutePath, f2.name, "image/jpeg", "image"))
                            }
                            results.addAll(0, outs)
                            Toast.makeText(ctx, "✅ पासपोर्ट फ़ोटो + प्रिंट शीट तैयार", Toast.LENGTH_SHORT).show()
                        } catch (e: kotlinx.coroutines.CancellationException) { throw e
                        } catch (e: Exception) {
                            Toast.makeText(ctx, "नहीं बन पाई: ${e.message}", Toast.LENGTH_LONG).show()
                        } finally { busy = null }
                    }
                }
                PTab.OCR -> OcrTab(ocrScript, ocrText, onScript = { ocrScript = it }, onText = { ocrText = it }) {
                    val c2 = cur ?: return@OcrTab
                    val e0 = edit
                    busy = "टेक्स्ट पढ़ रहा हूँ (ML Kit, फ़ोन पर ही)…"
                    job = scope.launch {
                        try {
                            ocrText = withContext(Dispatchers.Default) {
                                val full = ImageIO.loadFile(c2.path, 3000)?.bitmap ?: return@withContext ""
                                val b = PhotoPipeline.apply(full, e0.copy(scan = null, removeBg = false), null, withResize = false)
                                OcrEngine.recognize(b, ocrScript)
                            }.ifBlank { "(कोई टेक्स्ट नहीं मिला)" }
                        } catch (e: kotlinx.coroutines.CancellationException) { throw e
                        } catch (e: Exception) {
                            Toast.makeText(ctx, "OCR नहीं हो पाया: ${e.message}", Toast.LENGTH_LONG).show()
                        } finally { busy = null }
                    }
                }
            }

            // ---------- Actions ----------
            if (tab != PTab.PASSPORT && tab != PTab.OCR) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { exportAll { save(it) } }, enabled = busy == null, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Filled.Download, null); Spacer(Modifier.width(4.dp))
                        Text(if (items.size > 1) "सब Gallery में सेव" else "Gallery में सेव")
                    }
                    OutlinedButton(onClick = {
                        exportAll { outs -> if (outs.isNotEmpty()) runCatching { StudioFiles.share(ctx, outs.map { it.file }, "image/*") } }
                    }, enabled = busy == null, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Filled.Share, null); Spacer(Modifier.width(4.dp)); Text("शेयर")
                    }
                }
                TextButton(onClick = { edit = PhotoEdit(); output = OutputSettings(); aspect = null }) {
                    Icon(Icons.Filled.RestartAlt, null); Spacer(Modifier.width(4.dp)); Text("सारे बदलाव हटाओ")
                }
            }
            StudioResultList(results.toList(), onClear = { results.clear() })
        }
    }
}

@Composable
private fun EmptyStudio(onGallery: () -> Unit, onCamera: () -> Unit, onQuick: (PTab) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 24.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(Icons.Filled.PhotoFilter, null, Modifier.size(64.dp), tint = MaterialTheme.colorScheme.primary)
        Text("Photo Studio", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text("साइज़ बदलो, KB/MB तक छोटा करो, crop, घुमाओ, JPG/PNG/WebP, पासपोर्ट फ़ोटो, बैकग्राउंड हटाओ, स्कैन साफ़ करो, फ़ोटो से टेक्स्ट — सब फ़ोन पर ही।",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = onGallery) { Icon(Icons.Filled.PhotoLibrary, null); Spacer(Modifier.width(6.dp)); Text("गैलरी (एक या कई)") }
            OutlinedButton(onClick = onCamera) { Icon(Icons.Filled.PhotoCamera, null); Spacer(Modifier.width(6.dp)); Text("कैमरा") }
        }
        Text("सीधे शुरू करें", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        listOf(
            Triple(PTab.COMPRESS, "KB/MB तक छोटा करें (फ़ॉर्म के लिए)", Icons.Filled.Compress),
            Triple(PTab.PASSPORT, "पासपोर्ट साइज़ फ़ोटो + प्रिंट शीट", Icons.Filled.Badge),
            Triple(PTab.SCAN, "डॉक्यूमेंट स्कैन साफ़ करें", Icons.Filled.DocumentScanner),
            Triple(PTab.BG, "बैकग्राउंड हटाएँ / सफ़ेद करें", Icons.Filled.Wallpaper),
            Triple(PTab.OCR, "फ़ोटो से टेक्स्ट निकालें (हिंदी + English)", Icons.Filled.TextFields)
        ).forEach { (t, label, icon) ->
            OutlinedCard(onClick = { onQuick(t) }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(icon, null, tint = MaterialTheme.colorScheme.primary); Spacer(Modifier.width(12.dp)); Text(label)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SizeTab(e: PhotoEdit, onEdit: (PhotoEdit) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(ResizeMode.NONE to "असली साइज़", ResizeMode.PIXELS to "Pixels (px)", ResizeMode.PERCENT to "Percent %", ResizeMode.LONG_SIDE to "Resolution").forEach { (m, l) ->
                FilterChip(selected = e.resizeMode == m, onClick = { onEdit(e.copy(resizeMode = m)) }, label = { Text(l) })
            }
        }
        when (e.resizeMode) {
            ResizeMode.PIXELS -> {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumberField("Width px", e.width?.toString() ?: "", { onEdit(e.copy(width = it.toIntOrNull()?.coerceIn(1, 12000))) }, Modifier.weight(1f))
                    NumberField("Height px", e.height?.toString() ?: "", { onEdit(e.copy(height = it.toIntOrNull()?.coerceIn(1, 12000))) }, Modifier.weight(1f))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = e.keepAspect, onCheckedChange = { onEdit(e.copy(keepAspect = it)) })
                    Spacer(Modifier.width(8.dp)); Text("अनुपात (aspect ratio) बनाए रखें")
                }
            }
            ResizeMode.PERCENT -> {
                Text("${e.percent.toInt()}%")
                Slider(value = e.percent.toFloat(), onValueChange = { onEdit(e.copy(percent = it.toInt().toDouble())) }, valueRange = 5f..200f)
            }
            ResizeMode.LONG_SIDE -> {
                Text("लंबी side (resolution)")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(640 to "640 (छोटी)", 1280 to "1280 HD", 1920 to "1920 Full HD", 2560 to "2560 2K", 3840 to "3840 4K").forEach { (v, l) ->
                        FilterChip(selected = e.longSide == v, onClick = { onEdit(e.copy(longSide = v)) }, label = { Text(l) })
                    }
                }
            }
            ResizeMode.NONE -> Text("साइज़ वही रहेगा। Compress टैब में KB/MB और DPI चुन सकते हैं।", style = MaterialTheme.typography.bodySmall)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CompressTab(o: OutputSettings, checked: String, onOutput: (OutputSettings) -> Unit, onCheck: () -> Unit) {
    var targetText by remember { mutableStateOf(o.targetBytes?.let { (it / 1024).toString() } ?: "") }
    var unitMb by remember { mutableStateOf(false) }
    fun pushTarget(t: String, mb: Boolean) {
        val v = t.toDoubleOrNull()
        onOutput(o.copy(targetBytes = v?.takeIf { it > 0 }?.let { (if (mb) it * 1024 * 1024 else it * 1024).toLong() }))
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("फ़ॉर्मेट", style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(selected = o.format == null, onClick = { onOutput(o.copy(format = null)) }, label = { Text("जैसा है") })
            ImgFormat.entries.forEach { f -> FilterChip(selected = o.format == f, onClick = { onOutput(o.copy(format = f)) }, label = { Text(f.label) }) }
        }
        Text("Quality: ${o.quality}%" + if (o.format == ImgFormat.PNG) " (PNG lossless — quality का असर नहीं)" else "", style = MaterialTheme.typography.labelLarge)
        Slider(value = o.quality.toFloat(), onValueChange = { onOutput(o.copy(quality = it.toInt())) }, valueRange = 10f..100f,
            enabled = o.targetBytes == null && o.format != ImgFormat.PNG)
        Text("तय साइज़ तक छोटा करें (जैसे फ़ॉर्म के लिए 50 KB)", style = MaterialTheme.typography.labelLarge)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NumberField(if (unitMb) "MB तक" else "KB तक", targetText, { targetText = it; pushTarget(it, unitMb) }, Modifier.weight(1f), decimal = true)
            FilterChip(selected = !unitMb, onClick = { unitMb = false; pushTarget(targetText, false) }, label = { Text("KB") })
            FilterChip(selected = unitMb, onClick = { unitMb = true; pushTarget(targetText, true) }, label = { Text("MB") })
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("20", "50", "100", "200", "500").forEach { k ->
                AssistChip(onClick = { targetText = k; unitMb = false; pushTarget(k, false) }, label = { Text("$k KB") })
            }
            if (o.targetBytes != null) AssistChip(onClick = { targetText = ""; onOutput(o.copy(targetBytes = null)) }, label = { Text("हटाओ") })
        }
        if (o.targetBytes != null) Text("Quality अपने आप चुनी जाएगी; ज़रूरत हुई तो pixel साइज़ भी कम होगा। PNG चुना हो तो JPG बनेगी।",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("Resolution (DPI, प्रिंट के लिए)", style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(null to "बदलो मत", 72 to "72", 96 to "96", 150 to "150", 200 to "200", 300 to "300").forEach { (d, l) ->
                FilterChip(selected = o.dpi == d, onClick = { onOutput(o.copy(dpi = d)) }, label = { Text(l) })
            }
        }
        OutlinedButton(onClick = onCheck) { Icon(Icons.Filled.Straighten, null); Spacer(Modifier.width(6.dp)); Text("नतीजे का साइज़ जाँचें") }
        if (checked.isNotEmpty()) Text(checked, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CropTab(e: PhotoEdit, aspect: Double?, onAspect: (Double?) -> Unit, onEdit: (PhotoEdit) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("कोने खींचकर crop करें, बीच से खींचकर खिसकाएँ", style = MaterialTheme.typography.bodySmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf<Pair<Double?, String>>(null to "Free", 1.0 to "1:1", 4.0 / 3 to "4:3", 3.0 / 4 to "3:4", 16.0 / 9 to "16:9",
                9.0 / 16 to "9:16", 35.0 / 45 to "35:45 पासपोर्ट").forEach { (a, l) ->
                FilterChip(selected = aspect == a, onClick = { onAspect(a) }, label = { Text(l) })
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { onEdit(e.copy(rotation = ImageMath.normalizeDegrees(e.rotation - 90), crop = ImageMath.NRect.FULL)) }) {
                Icon(Icons.AutoMirrored.Filled.RotateLeft, null); Spacer(Modifier.width(4.dp)); Text("बाएँ")
            }
            OutlinedButton(onClick = { onEdit(e.copy(rotation = ImageMath.normalizeDegrees(e.rotation + 90), crop = ImageMath.NRect.FULL)) }) {
                Icon(Icons.AutoMirrored.Filled.RotateRight, null); Spacer(Modifier.width(4.dp)); Text("दाएँ")
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = e.flipH, onClick = { onEdit(e.copy(flipH = !e.flipH)) }, label = { Text("↔ उल्टा (flip)") })
            FilterChip(selected = e.flipV, onClick = { onEdit(e.copy(flipV = !e.flipV)) }, label = { Text("↕ ऊपर-नीचे") })
            TextButton(onClick = { onEdit(e.copy(crop = ImageMath.NRect.FULL)) }) { Text("Crop हटाओ") }
        }
    }
}

@Composable
private fun LabeledSlider(label: String, v: Float, range: ClosedFloatingPointRange<Float>, onV: (Float) -> Unit) {
    Column {
        Text("$label: ${v.toInt()}", style = MaterialTheme.typography.labelLarge)
        Slider(value = v, onValueChange = { onV(it.toInt().toFloat()) }, valueRange = range)
    }
}

@Composable
private fun EnhanceTab(e: PhotoEdit, onEdit: (PhotoEdit) -> Unit) {
    Column {
        LabeledSlider("Brightness (रोशनी)", e.brightness, -100f..100f) { onEdit(e.copy(brightness = it)) }
        LabeledSlider("Contrast", e.contrast, -100f..100f) { onEdit(e.copy(contrast = it)) }
        LabeledSlider("Saturation (रंग)", e.saturation, -100f..100f) { onEdit(e.copy(saturation = it)) }
        LabeledSlider("Sharpen (धार)", e.sharpen, 0f..100f) { onEdit(e.copy(sharpen = it)) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { onEdit(e.copy(brightness = 8f, contrast = 15f, saturation = 12f, sharpen = 35f)) }) {
                Icon(Icons.Filled.AutoFixHigh, null); Spacer(Modifier.width(4.dp)); Text("Auto बेहतर")
            }
            OutlinedButton(onClick = { onEdit(e.copy(brightness = 0f, contrast = 0f, saturation = 0f, sharpen = 0f)) }) { Text("Reset") }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ScanTab(e: PhotoEdit, onEdit: (PhotoEdit) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("स्कैन किए कागज़ को साफ़ करें (पहले Crop से किनारे हटा लें)", style = MaterialTheme.typography.bodySmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(selected = e.scan == null, onClick = { onEdit(e.copy(scan = null)) }, label = { Text("कुछ नहीं") })
            ImageOps.ScanMode.entries.forEach { m -> FilterChip(selected = e.scan == m, onClick = { onEdit(e.copy(scan = m)) }, label = { Text(m.label) }) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BgTab(e: PhotoEdit, engine: String, onEdit: (PhotoEdit) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(checked = e.removeBg, onCheckedChange = { onEdit(e.copy(removeBg = it)) })
            Spacer(Modifier.width(8.dp)); Text("बैकग्राउंड हटाओ")
        }
        Text("नया बैकग्राउंड", style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf<Pair<Int?, String>>(null to "Transparent (PNG)", AColor.WHITE to "सफ़ेद", AColor.rgb(214, 234, 255) to "हल्का नीला",
                AColor.rgb(220, 220, 220) to "ग्रे", AColor.BLACK to "काला").forEach { (c, l) ->
                FilterChip(selected = e.bgColor == c, onClick = { onEdit(e.copy(bgColor = c)) }, label = { Text(l) })
            }
        }
        Text("ML Kit से फ़ोन पर ही (इंटरनेट नहीं चाहिए)। पहले 'Subject segmentation' (कोई भी चीज़; Google Play services का मॉड्यूल), " +
            "न मिले तो 'Selfie segmentation' (सिर्फ़ इंसान/पोर्ट्रेट)। बाल/किनारे पूरी तरह साफ़ न हों, ऐसा हो सकता है।" +
            if (engine.isNotEmpty()) "\nअभी इस्तेमाल हुआ: $engine" else "",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PassportTab(
    spec: PassportMath.Spec, paper: PassportMath.Paper, white: Boolean, border: Boolean, copies: Int,
    onSpec: (PassportMath.Spec) -> Unit, onPaper: (PassportMath.Paper) -> Unit, onWhite: (Boolean) -> Unit,
    onBorder: (Boolean) -> Unit, onCopies: (Int) -> Unit, onMake: () -> Unit
) {
    val layout = remember(spec, paper) { PassportMath.layout(spec, paper) }
    val (pw, ph) = PassportMath.pxSize(spec, 300)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("चेहरे को फ़्रेम में रखें (कोने खींचें)। साइज़: ${spec.widthMm.toInt()}×${spec.heightMm.toInt()} mm = ${pw}×${ph} px @300 dpi",
            style = MaterialTheme.typography.bodySmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            PassportMath.SPECS.forEach { s -> FilterChip(selected = spec == s, onClick = { onSpec(s) }, label = { Text(s.name) }) }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(checked = white, onCheckedChange = onWhite); Spacer(Modifier.width(8.dp)); Text("सफ़ेद बैकग्राउंड (ML Kit)")
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(checked = border, onCheckedChange = onBorder); Spacer(Modifier.width(8.dp)); Text("हल्की बॉर्डर")
        }
        Text("प्रिंट शीट", style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            PassportMath.PAPERS.forEach { p -> FilterChip(selected = paper == p, onClick = { onPaper(p) }, label = { Text(p.name) }) }
        }
        val n = if (copies <= 0) layout.capacity else copies
        Text("कॉपी: $n (ज़्यादा से ज़्यादा ${layout.capacity} = ${layout.cols}×${layout.rows})")
        if (layout.capacity > 1) Slider(value = n.toFloat(), onValueChange = { onCopies(it.toInt()) }, valueRange = 1f..layout.capacity.toFloat(),
            steps = (layout.capacity - 2).coerceAtLeast(0))
        Button(onClick = onMake, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Filled.Badge, null); Spacer(Modifier.width(6.dp)); Text("पासपोर्ट फ़ोटो + शीट बनाओ") }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OcrTab(script: OcrEngine.Script, text: String, onScript: (OcrEngine.Script) -> Unit, onText: (String) -> Unit, onRun: () -> Unit) {
    val ctx = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OcrEngine.Script.entries.forEach { s -> FilterChip(selected = script == s, onClick = { onScript(s) }, label = { Text(s.labelHi) }) }
        }
        Button(onClick = onRun) { Icon(Icons.Filled.TextFields, null); Spacer(Modifier.width(6.dp)); Text("टेक्स्ट पढ़ो") }
        if (text.isNotEmpty()) {
            OutlinedTextField(value = text, onValueChange = onText, modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp), label = { Text("निकला टेक्स्ट") })
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("OCR", text))
                    Toast.makeText(ctx, "कॉपी हो गया", Toast.LENGTH_SHORT).show()
                }) { Icon(Icons.Filled.ContentCopy, null); Spacer(Modifier.width(4.dp)); Text("कॉपी") }
                OutlinedButton(onClick = {
                    val i = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, text)
                    runCatching { ctx.startActivity(android.content.Intent.createChooser(i, "Share").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }) { Icon(Icons.Filled.Share, null); Spacer(Modifier.width(4.dp)); Text("शेयर") }
            }
        }
    }
}
