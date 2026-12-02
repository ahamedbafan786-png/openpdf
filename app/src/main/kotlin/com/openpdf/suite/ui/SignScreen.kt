package com.openpdf.suite.ui

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint as AndroidPaint
import android.graphics.Path as AndroidPath
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.openpdf.suite.engine.EditEngine
import com.openpdf.suite.engine.SignaturePlacement
import com.tom_roush.pdfbox.pdmodel.PDDocument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.roundToInt

private enum class InkColor(val label: String, val composeColor: Color) {
    BLACK("Black", Color(0xFF111111)),
    BLUE("Blue", Color(0xFF0D47A1)),
    RED("Red", Color(0xFFB71C1C))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SignScreen(onNavigateBack: () -> Unit) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    var selectedUri by remember { mutableStateOf<Uri?>(null) }
    var cachedPdfFile by remember { mutableStateOf<File?>(null) }
    var selectedFileName by remember { mutableStateOf("") }
    var totalPages by remember { mutableIntStateOf(1) }
    var selectedPageIndex by remember { mutableIntStateOf(0) }
    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }

    val strokes = remember { mutableStateListOf<List<Offset>>() }
    val activeStroke = remember { mutableStateListOf<Offset>() }
    var padSize by remember { mutableStateOf(IntSize(600, 260)) }
    var inkColor by remember { mutableStateOf(InkColor.BLACK) }

    var xFraction by remember { mutableFloatStateOf(0.55f) }
    var yFromTopFraction by remember { mutableFloatStateOf(0.75f) }
    var widthFraction by remember { mutableFloatStateOf(0.30f) }

    var isProcessing by remember { mutableStateOf(false) }
    var outputFile by remember { mutableStateOf<File?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            previewBitmap?.let { if (!it.isRecycled) it.recycle() }
        }
    }

    fun loadPreviewPage(file: File, pageIndex: Int) {
        coroutineScope.launch {
            val bmp = withContext(Dispatchers.IO) {
                FileUtils.renderPdfPageBitmap(file, pageIndex, targetWidthPx = 720)
            }
            val old = previewBitmap
            previewBitmap = bmp
            old?.let { if (it !== bmp && !it.isRecycled) it.recycle() }
        }
    }

    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            selectedUri = uri
            selectedFileName = FileUtils.getFileName(context, uri)
            outputFile = null
            errorMessage = null

            coroutineScope.launch {
                try {
                    val (file, count) = withContext(Dispatchers.IO) {
                        val cacheFile = FileUtils.copyUriToCache(
                            context,
                            uri,
                            "sign_src_${System.currentTimeMillis()}.pdf"
                        )
                        val pages = cacheFile.inputStream().use { ins ->
                            PDDocument.load(ins).use { it.numberOfPages }
                        }
                        Pair(cacheFile, pages)
                    }
                    cachedPdfFile = file
                    totalPages = count
                    selectedPageIndex = 0
                    loadPreviewPage(file, 0)
                } catch (e: Exception) {
                    errorMessage = e.localizedMessage ?: "Failed to load PDF"
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Sign PDF", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back"
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            PdfPickerCard(
                selectedUri = selectedUri,
                fileName = selectedFileName,
                emptyTitle = "Select PDF to Sign",
                subtitle = if (selectedUri != null) {
                    "$totalPages pages • Draw signature & tap page to position"
                } else {
                    "Tap to choose a document"
                },
                onClick = { launcher.launch(arrayOf("application/pdf")) }
            )

            // Signature Pad
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Signature Pad",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            InkColor.entries.forEach { ink ->
                                Box(
                                    modifier = Modifier
                                        .size(26.dp)
                                        .clip(CircleShape)
                                        .background(ink.composeColor)
                                        .border(
                                            width = if (inkColor == ink) 3.dp else 1.dp,
                                            color = if (inkColor == ink) MaterialTheme.colorScheme.primary else Color.LightGray,
                                            shape = CircleShape
                                        )
                                        .clickable { inkColor = ink }
                                )
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(170.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0xFFFAFAFA))
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp))
                            .onSizeChanged { if (it.width > 0 && it.height > 0) padSize = it }
                            .pointerInput(Unit) {
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    down.consume()
                                    activeStroke.clear()
                                    activeStroke.add(down.position)
                                    while (true) {
                                        val event = awaitPointerEvent()
                                        val change = event.changes.firstOrNull { it.id == down.id }
                                            ?: event.changes.firstOrNull()
                                            ?: break
                                        if (!change.pressed) {
                                            change.consume()
                                            break
                                        }
                                        change.consume()
                                        activeStroke.add(change.position)
                                    }
                                    if (activeStroke.isNotEmpty()) {
                                        strokes.add(activeStroke.toList())
                                        activeStroke.clear()
                                    }
                                }
                            }
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val drawList = strokes + if (activeStroke.isNotEmpty()) listOf(activeStroke.toList()) else emptyList()
                            for (pts in drawList) {
                                if (pts.size == 1) {
                                    drawCircle(inkColor.composeColor, radius = 4f, center = pts.first())
                                } else if (pts.size > 1) {
                                    val path = Path().apply {
                                        moveTo(pts.first().x, pts.first().y)
                                        for (i in 1 until pts.size) {
                                            lineTo(pts[i].x, pts[i].y)
                                        }
                                    }
                                    drawPath(
                                        path = path,
                                        color = inkColor.composeColor,
                                        style = Stroke(width = 7f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                                    )
                                }
                            }
                        }
                        if (strokes.isEmpty() && activeStroke.isEmpty()) {
                            Text(
                                text = "Sign here with your finger",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.Gray,
                                modifier = Modifier.align(Alignment.Center)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = { if (strokes.isNotEmpty()) strokes.removeAt(strokes.lastIndex) },
                            enabled = strokes.isNotEmpty(),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Undo")
                        }
                        OutlinedButton(
                            onClick = { strokes.clear() },
                            enabled = strokes.isNotEmpty(),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Clear, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Clear")
                        }
                    }
                }
            }

            // Visual Placement Preview
            val bmp = previewBitmap
            if (bmp != null && !bmp.isRecycled) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = {
                                    val file = cachedPdfFile ?: return@IconButton
                                    if (selectedPageIndex > 0) {
                                        selectedPageIndex -= 1
                                        loadPreviewPage(file, selectedPageIndex)
                                    }
                                },
                                enabled = selectedPageIndex > 0
                            ) {
                                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Previous")
                            }
                            Text(
                                text = "Stamp on Page ${selectedPageIndex + 1} / $totalPages",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                            )
                            IconButton(
                                onClick = {
                                    val file = cachedPdfFile ?: return@IconButton
                                    if (selectedPageIndex < totalPages - 1) {
                                        selectedPageIndex += 1
                                        loadPreviewPage(file, selectedPageIndex)
                                    }
                                },
                                enabled = selectedPageIndex < totalPages - 1
                            ) {
                                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Next")
                            }
                        }

                        val aspect = bmp.width.toFloat() / bmp.height.coerceAtLeast(1).toFloat()
                        val padRatio = padSize.height.toFloat() / padSize.width.coerceAtLeast(1).toFloat()
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.78f)
                                .aspectRatio(aspect.coerceIn(0.4f, 2.5f))
                                .background(Color.White)
                                .pointerInput(padSize, aspect) {
                                    detectTapGestures { tap ->
                                        val boxWFrac = widthFraction.coerceIn(0.05f, 1f)
                                        val boxHFrac = (boxWFrac * padRatio * aspect).coerceIn(0.02f, 0.9f)
                                        xFraction = (tap.x / size.width.toFloat() - boxWFrac / 2f)
                                            .coerceIn(0f, (1f - boxWFrac).coerceAtLeast(0f))
                                        yFromTopFraction = (tap.y / size.height.toFloat() - boxHFrac / 2f)
                                            .coerceIn(0f, (1f - boxHFrac).coerceAtLeast(0f))
                                    }
                                }
                        ) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = "Target page",
                                contentScale = ContentScale.FillBounds,
                                modifier = Modifier.fillMaxSize()
                            )
                            val primaryColor = MaterialTheme.colorScheme.primary
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val boxW = size.width * widthFraction
                                val boxH = boxW * padRatio
                                val boxX = (xFraction * size.width).coerceIn(0f, (size.width - boxW).coerceAtLeast(0f))
                                val boxY = (yFromTopFraction * size.height).coerceIn(0f, (size.height - boxH).coerceAtLeast(0f))
                                drawRect(
                                    color = primaryColor.copy(alpha = 0.18f),
                                    topLeft = Offset(boxX, boxY),
                                    size = Size(boxW, boxH)
                                )
                                drawRect(
                                    color = primaryColor,
                                    topLeft = Offset(boxX, boxY),
                                    size = Size(boxW, boxH),
                                    style = Stroke(width = 3f)
                                )
                            }
                        }

                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Signature Width", style = MaterialTheme.typography.bodySmall)
                                Text("${(widthFraction * 100f).roundToInt()}%", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall)
                            }
                            Slider(
                                value = widthFraction,
                                onValueChange = { widthFraction = it },
                                valueRange = 0.12f..0.70f
                            )
                        }
                    }
                }
            }

            Button(
                onClick = {
                    val srcFile = cachedPdfFile ?: return@Button
                    if (strokes.isEmpty()) {
                        errorMessage = "Please draw your signature first."
                        return@Button
                    }
                    isProcessing = true
                    errorMessage = null
                    outputFile = null

                    val strokesSnapshot = strokes.map { it.toList() }
                    val sigBitmap = renderSignatureBitmap(
                        strokes = strokesSnapshot,
                        widthPx = padSize.width.coerceAtLeast(300),
                        heightPx = padSize.height.coerceAtLeast(120),
                        inkArgb = inkColor.composeColor.toArgb()
                    )
                    val placement = SignaturePlacement(
                        pageNumber = selectedPageIndex + 1,
                        xFraction = xFraction,
                        yFromTopFraction = yFromTopFraction,
                        widthFraction = widthFraction
                    )

                    coroutineScope.launch {
                        try {
                            val target = withContext(Dispatchers.IO) {
                                val out = File(context.cacheDir, "signed_${System.currentTimeMillis()}.pdf")
                                try {
                                    srcFile.inputStream().use { ins ->
                                        FileOutputStream(out).use { fos ->
                                            EditEngine.signPdf(ins, sigBitmap, placement, fos)
                                        }
                                    }
                                } finally {
                                    if (!sigBitmap.isRecycled) sigBitmap.recycle()
                                }
                                out
                            }
                            outputFile = target
                        } catch (e: Exception) {
                            errorMessage = e.localizedMessage ?: "Failed to sign PDF"
                        } finally {
                            isProcessing = false
                        }
                    }
                },
                enabled = cachedPdfFile != null && strokes.isNotEmpty() && !isProcessing,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(imageVector = Icons.Default.Draw, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (isProcessing) "Flattening Signature..." else "Stamp Signature on Page ${selectedPageIndex + 1}",
                    style = MaterialTheme.typography.titleMedium
                )
            }

            ProcessingBanner(visible = isProcessing, message = "Embedding transparent PNG signature XObject...")
            ErrorBanner(errorMessage)

            val outFile = outputFile
            if (outFile != null) {
                OutputResultCard(
                    title = "PDF Signed",
                    description = "Signature flattened onto page ${selectedPageIndex + 1} (${FileUtils.formatFileSize(outFile.length())}).",
                    outputFile = outFile,
                    context = context
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

private fun renderSignatureBitmap(
    strokes: List<List<Offset>>,
    widthPx: Int,
    heightPx: Int,
    inkArgb: Int
): Bitmap {
    val bmp = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(bmp)
    canvas.drawColor(AndroidColor.TRANSPARENT)

    val paint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
        color = inkArgb
        style = AndroidPaint.Style.STROKE
        strokeWidth = 7f
        strokeCap = AndroidPaint.Cap.ROUND
        strokeJoin = AndroidPaint.Join.ROUND
    }

    for (pts in strokes) {
        if (pts.size == 1) {
            paint.style = AndroidPaint.Style.FILL
            canvas.drawCircle(pts.first().x, pts.first().y, 4f, paint)
            paint.style = AndroidPaint.Style.STROKE
        } else if (pts.size > 1) {
            val path = AndroidPath().apply {
                moveTo(pts.first().x, pts.first().y)
                for (i in 1 until pts.size) {
                    lineTo(pts[i].x, pts[i].y)
                }
            }
            canvas.drawPath(path, paint)
        }
    }
    return bmp
}
