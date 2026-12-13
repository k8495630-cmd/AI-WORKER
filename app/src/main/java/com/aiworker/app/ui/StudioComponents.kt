package com.aiworker.app.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.aiworker.app.studio.ImageMath
import com.aiworker.app.studio.StudioFile
import com.aiworker.app.studio.StudioFiles
import com.aiworker.app.studio.fmtSize
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Chat se Studio mein file bhejne ke liye (chat result card -> "Studio में खोलें").
 * Studio screen khulte hi inhe le leti hai.
 */
object StudioHandoff {
    var photoPaths: List<String> = emptyList()
    var pdfPaths: List<String> = emptyList()
    fun takePhotos(): List<String> = photoPaths.also { photoPaths = emptyList() }
    fun takePdfs(): List<String> = pdfPaths.also { pdfPaths = emptyList() }
}

/** Bitmap ko aspect bachakar fit karne ka rect (container ke andar). */
fun fitRect(imgW: Int, imgH: Int, box: Size): Rect {
    if (imgW <= 0 || imgH <= 0 || box.width <= 0f || box.height <= 0f) return Rect(Offset.Zero, box)
    val f = min(box.width / imgW, box.height / imgH)
    val w = imgW * f; val h = imgH * f
    val l = (box.width - w) / 2; val t = (box.height - h) / 2
    return Rect(l, t, l + w, t + h)
}

/** Pehle / Baad: beech ki line kheench kar dono dekho. */
@Composable
fun BeforeAfterView(before: Bitmap, after: Bitmap, modifier: Modifier = Modifier) {
    val b = remember(before) { before.asImageBitmap() }
    val a = remember(after) { after.asImageBitmap() }
    var split by remember { mutableFloatStateOf(0.5f) }
    Box(modifier
        .clip(RoundedCornerShape(16.dp))
        .background(checkerColor())
        .pointerInput(Unit) {
            detectDragGestures { change, _ ->
                if (this.size.width > 0) split = (change.position.x / this.size.width).coerceIn(0f, 1f)
            }
        }
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val ra = fitRect(a.width, a.height, this.size)
            val rb = fitRect(b.width, b.height, this.size)
            val splitX = this.size.width * split
            clipRect(left = 0f, top = 0f, right = splitX, bottom = this.size.height) {
                drawImage(b, srcOffset = androidx.compose.ui.unit.IntOffset.Zero, srcSize = IntSize(b.width, b.height),
                    dstOffset = androidx.compose.ui.unit.IntOffset(rb.left.toInt(), rb.top.toInt()),
                    dstSize = IntSize(rb.width.toInt(), rb.height.toInt()))
            }
            clipRect(left = splitX, top = 0f, right = this.size.width, bottom = this.size.height) {
                drawImage(a, srcOffset = androidx.compose.ui.unit.IntOffset.Zero, srcSize = IntSize(a.width, a.height),
                    dstOffset = androidx.compose.ui.unit.IntOffset(ra.left.toInt(), ra.top.toInt()),
                    dstSize = IntSize(ra.width.toInt(), ra.height.toInt()))
            }
            drawLine(Color.White, Offset(splitX, 0f), Offset(splitX, this.size.height), strokeWidth = 4f)
            drawCircle(Color.White, 18f, Offset(splitX, this.size.height / 2))
        }
        Text("पहले", Modifier.align(Alignment.TopStart).padding(8.dp).background(Color(0x99000000), RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 2.dp), color = Color.White, style = MaterialTheme.typography.labelMedium)
        Text("बाद", Modifier.align(Alignment.TopEnd).padding(8.dp).background(Color(0x99000000), RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 2.dp), color = Color.White, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun checkerColor(): Color = MaterialTheme.colorScheme.surfaceVariant

/** Sirf ek photo dikhao (fit). */
@Composable
fun BitmapView(bmp: Bitmap, modifier: Modifier = Modifier) {
    val img = remember(bmp) { bmp.asImageBitmap() }
    Image(img, null, modifier.clip(RoundedCornerShape(16.dp)).background(checkerColor()), contentScale = ContentScale.Fit)
}

/**
 * Crop: photo par rect; kone (corner) kheencho to size badle, beech se kheencho to rect khiske.
 * aspect = null -> free, warna w/h lock.
 */
@Composable
fun CropView(
    bmp: Bitmap,
    rect: ImageMath.NRect,
    aspect: Double?,
    onRect: (ImageMath.NRect) -> Unit,
    modifier: Modifier = Modifier
) {
    val img = remember(bmp) { bmp.asImageBitmap() }
    var box by remember { mutableStateOf(Size.Zero) }
    val cur by rememberUpdatedState(rect)
    val asp by rememberUpdatedState(aspect)
    var handle by remember { mutableIntStateOf(-1) } // 0 TL,1 TR,2 BL,3 BR,4 move
    val handleTouch = with(LocalDensity.current) { 28.dp.toPx() }
    Box(modifier.clip(RoundedCornerShape(16.dp)).background(checkerColor()).clipToBounds()
        .onSizeChanged { box = Size(it.width.toFloat(), it.height.toFloat()) }
        .pointerInput(bmp) {
            detectDragGestures(
                onDragStart = { p ->
                    val ir = fitRect(img.width, img.height, box)
                    val r = cur
                    val pts = listOf(
                        Offset(ir.left + r.left * ir.width, ir.top + r.top * ir.height),
                        Offset(ir.left + r.right * ir.width, ir.top + r.top * ir.height),
                        Offset(ir.left + r.left * ir.width, ir.top + r.bottom * ir.height),
                        Offset(ir.left + r.right * ir.width, ir.top + r.bottom * ir.height)
                    )
                    val near = pts.indexOfFirst { (it - p).getDistance() < handleTouch * 1.6f }
                    handle = if (near >= 0) near else 4
                },
                onDragEnd = { handle = -1 },
                onDrag = { change, drag ->
                    change.consume()
                    val ir = fitRect(img.width, img.height, box)
                    val dx = drag.x / max(1f, ir.width); val dy = drag.y / max(1f, ir.height)
                    val r = cur
                    var n = when (handle) {
                        0 -> r.copy(left = r.left + dx, top = r.top + dy)
                        1 -> r.copy(right = r.right + dx, top = r.top + dy)
                        2 -> r.copy(left = r.left + dx, bottom = r.bottom + dy)
                        3 -> r.copy(right = r.right + dx, bottom = r.bottom + dy)
                        else -> {
                            val mx = dx.coerceIn(-r.left, 1f - r.right); val my = dy.coerceIn(-r.top, 1f - r.bottom)
                            ImageMath.NRect(r.left + mx, r.top + my, r.right + mx, r.bottom + my)
                        }
                    }
                    n = n.clamped(0.05f)
                    val a = asp
                    if (a != null && handle in 0..3) n = ImageMath.lockAspect(n, img.width, img.height, a, 1.0)
                    onRect(n)
                }
            )
        }
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val ir = fitRect(img.width, img.height, this.size)
            drawImage(img, srcOffset = androidx.compose.ui.unit.IntOffset.Zero, srcSize = IntSize(img.width, img.height),
                dstOffset = androidx.compose.ui.unit.IntOffset(ir.left.toInt(), ir.top.toInt()),
                dstSize = IntSize(ir.width.toInt(), ir.height.toInt()))
            val r = cur
            val cr = Rect(ir.left + r.left * ir.width, ir.top + r.top * ir.height, ir.left + r.right * ir.width, ir.top + r.bottom * ir.height)
            val shade = Color(0x99000000)
            drawRect(shade, Offset(ir.left, ir.top), Size(ir.width, cr.top - ir.top))
            drawRect(shade, Offset(ir.left, cr.bottom), Size(ir.width, ir.bottom - cr.bottom))
            drawRect(shade, Offset(ir.left, cr.top), Size(cr.left - ir.left, cr.height))
            drawRect(shade, Offset(cr.right, cr.top), Size(ir.right - cr.right, cr.height))
            drawRect(Color.White, cr.topLeft, cr.size, style = Stroke(3f))
            // 3x3 grid
            for (k in 1..2) {
                val x = cr.left + cr.width * k / 3; val y = cr.top + cr.height * k / 3
                drawLine(Color(0x88FFFFFF), Offset(x, cr.top), Offset(x, cr.bottom), 1.5f)
                drawLine(Color(0x88FFFFFF), Offset(cr.left, y), Offset(cr.right, y), 1.5f)
            }
            listOf(cr.topLeft, Offset(cr.right, cr.top), Offset(cr.left, cr.bottom), cr.bottomRight).forEach {
                drawCircle(Color.White, 14f, it)
            }
        }
    }
}

/** Haath se signature: ungli se likho, "हो गया" par transparent bitmap. */
@Composable
fun SignaturePadDialog(onDismiss: () -> Unit, onDone: (Bitmap) -> Unit) {
    val strokes = remember { mutableStateListOf<List<Offset>>() }
    var current by remember { mutableStateOf<List<Offset>>(emptyList()) }
    var padSize by remember { mutableStateOf(IntSize.Zero) }
    var inkColor by remember { mutableStateOf(Color(0xFF0B1F8A)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("सिग्नेचर बनाएँ") },
        text = {
            Column {
                Box(Modifier.fillMaxWidth().height(200.dp).clip(RoundedCornerShape(12.dp)).background(Color.White)
                    .onSizeChanged { padSize = it }
                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(12.dp))
                    .pointerInput(Unit) {
                        detectDragGestures(
                            onDragStart = { current = listOf(it) },
                            onDragEnd = { if (current.size > 1) strokes += current; current = emptyList() },
                            onDragCancel = { current = emptyList() },
                            onDrag = { ch, _ -> ch.consume(); current = current + ch.position }
                        )
                    }) {
                    Canvas(Modifier.fillMaxSize()) {
                        (strokes + listOf(current)).forEach { pts ->
                            if (pts.size > 1) {
                                val p = Path().apply { moveTo(pts[0].x, pts[0].y); pts.drop(1).forEach { lineTo(it.x, it.y) } }
                                drawPath(p, inkColor, style = Stroke(6f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                            }
                        }
                    }
                    if (strokes.isEmpty() && current.isEmpty())
                        Text("यहाँ उँगली से साइन करें", Modifier.align(Alignment.Center), color = Color.Gray)
                }
                Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { strokes.clear() }) { Text("मिटाओ") }
                }
                Row {
                    listOf(Color(0xFF0B1F8A) to "नीला", Color.Black to "काला", Color(0xFF0A7A2F) to "हरा").forEach { (c, n) ->
                        FilterChip(selected = inkColor == c, onClick = { inkColor = c }, label = { Text(n) }, modifier = Modifier.padding(end = 6.dp))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = strokes.isNotEmpty(), onClick = {
                renderSignature(strokes.toList(), padSize, inkColor)?.let(onDone)
            }) { Text("हो गया") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("रद्द") } }
    )
}

/** Strokes -> tight transparent bitmap (2x resolution). */
private fun renderSignature(strokes: List<List<Offset>>, pad: IntSize, color: Color): Bitmap? {
    val all = strokes.flatten()
    if (all.isEmpty() || pad.width <= 0) return null
    val minX = max(0f, all.minOf { it.x } - 10f); val minY = max(0f, all.minOf { it.y } - 10f)
    val maxX = min(pad.width.toFloat(), all.maxOf { it.x } + 10f); val maxY = min(pad.height.toFloat(), all.maxOf { it.y } + 10f)
    val scale = 2f
    val w = max(2, ((maxX - minX) * scale).toInt()); val h = max(2, ((maxY - minY) * scale).toInt())
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val c = android.graphics.Canvas(bmp)
    val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        style = android.graphics.Paint.Style.STROKE; strokeWidth = 6f * scale
        strokeCap = android.graphics.Paint.Cap.ROUND; strokeJoin = android.graphics.Paint.Join.ROUND
        this.color = android.graphics.Color.argb((color.alpha * 255).toInt(), (color.red * 255).toInt(), (color.green * 255).toInt(), (color.blue * 255).toInt())
    }
    strokes.forEach { pts ->
        if (pts.size > 1) {
            val path = android.graphics.Path()
            path.moveTo((pts[0].x - minX) * scale, (pts[0].y - minY) * scale)
            pts.drop(1).forEach { path.lineTo((it.x - minX) * scale, (it.y - minY) * scale) }
            c.drawPath(path, p)
        }
    }
    return bmp
}

/**
 * Public folder (Gallery/Downloads) mein save: Android 9 ya purane par pehle storage permission maangta hai.
 * @return save(files, isImage) function
 */
@Composable
fun rememberPublicSaver(): (List<StudioFile>) -> Unit {
    val ctx = LocalContext.current
    var pending by remember { mutableStateOf<List<StudioFile>>(emptyList()) }
    fun doSave(c: Context, files: List<StudioFile>) {
        var ok = 0
        files.forEach { f ->
            val uri = if (f.kind == "image") StudioFiles.saveToGallery(c, f.file, f.mime) else StudioFiles.saveToDownloads(c, f.file, f.mime)
            if (uri != null) ok++
        }
        val where = if (files.all { it.kind == "image" }) "Gallery (Pictures/AI Worker)" else "Downloads/AI Worker (फ़ोटो Gallery में)"
        Toast.makeText(c, if (ok == files.size) "✅ $ok फ़ाइल $where में सेव" else "⚠️ ${files.size - ok} फ़ाइल सेव नहीं हुई", Toast.LENGTH_LONG).show()
    }
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) doSave(ctx, pending) else Toast.makeText(ctx, "सेव करने के लिए स्टोरेज की अनुमति चाहिए", Toast.LENGTH_LONG).show()
        pending = emptyList()
    }
    return { files ->
        if (files.isNotEmpty()) {
            if (StudioFiles.needsLegacyWritePermission &&
                ContextCompat.checkSelfPermission(ctx, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                pending = files
                perm.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            } else doSave(ctx, files)
        }
    }
}

/** Bani hui files ki list: khol / share / save. */
@Composable
fun StudioResultList(files: List<StudioFile>, onClear: (() -> Unit)? = null) {
    val ctx = LocalContext.current
    val save = rememberPublicSaver()
    if (files.isEmpty()) return
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("✅ तैयार फ़ाइलें (${files.size})", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                if (onClear != null) TextButton(onClick = onClear) { Text("हटाएँ") }
            }
            files.forEach { f ->
                Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (f.kind == "pdf") Icons.Filled.PictureAsPdf else Icons.Filled.Image, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    Column(Modifier.weight(1f)) {
                        Text(f.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                        Text(fmtSize(f.size), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { runCatching { StudioFiles.open(ctx, f.file, f.mime) } }, Modifier.size(36.dp)) { Icon(Icons.AutoMirrored.Filled.OpenInNew, "खोलें", Modifier.size(18.dp)) }
                    IconButton(onClick = { runCatching { StudioFiles.share(ctx, listOf(f.file), f.mime) } }, Modifier.size(36.dp)) { Icon(Icons.Filled.Share, "शेयर", Modifier.size(18.dp)) }
                    IconButton(onClick = { save(listOf(f)) }, Modifier.size(36.dp)) { Icon(Icons.Filled.Download, "सेव", Modifier.size(18.dp)) }
                }
            }
            if (files.size > 1) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                Button(onClick = { save(files) }) { Icon(Icons.Filled.Download, null); Spacer(Modifier.width(4.dp)); Text("सब सेव") }
                OutlinedButton(onClick = {
                    val mime = if (files.all { it.kind == "pdf" }) "application/pdf" else if (files.all { it.kind == "image" }) "image/*" else "*/*"
                    runCatching { StudioFiles.share(ctx, files.map { it.file }, mime) }
                }) { Icon(Icons.Filled.Share, null); Spacer(Modifier.width(4.dp)); Text("सब शेयर") }
            }
        }
    }
}

/** Kaam chal raha hai: progress line + rokne ka button. */
@Composable
fun StudioBusyBar(text: String, onStop: (() -> Unit)?) {
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(10.dp))
            Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            if (onStop != null) TextButton(onClick = onStop) { Text("रोकें") }
        }
    }
}

/** Number wala chhota text field. */
@Composable
fun NumberField(label: String, value: String, onValue: (String) -> Unit, modifier: Modifier = Modifier, decimal: Boolean = false) {
    OutlinedTextField(
        value = value,
        onValueChange = { v -> onValue(v.filter { it.isDigit() || (decimal && it == '.') }.take(7)) },
        label = { Text(label) }, singleLine = true, modifier = modifier,
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
            keyboardType = if (decimal) androidx.compose.ui.text.input.KeyboardType.Decimal else androidx.compose.ui.text.input.KeyboardType.Number)
    )
}

@Suppress("unused")
private fun Float.near(o: Float) = abs(this - o) < 0.001f
