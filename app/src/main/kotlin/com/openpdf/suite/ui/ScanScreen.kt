package com.openpdf.suite.ui

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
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
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.openpdf.suite.engine.ConvertEngine
import com.openpdf.suite.engine.CropMargins
import com.openpdf.suite.engine.ImageToPdfOptions
import com.openpdf.suite.engine.PageOrientation
import com.openpdf.suite.engine.PdfPageSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.roundToInt

private data class ScannedPage(
    val sourceFile: File,
    val label: String,
    val brightness: Float = 8f,
    val contrast: Float = 1.25f,
    val grayscale: Boolean = false,
    val cropMargin: Float = 0.0f
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScanScreen(onNavigateBack: () -> Unit) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    val scannedPages = remember { mutableStateListOf<ScannedPage>() }
    var activeIndex by remember { mutableIntStateOf(0) }
    var pendingCameraFile by remember { mutableStateOf<File?>(null) }
    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }

    var isProcessing by remember { mutableStateOf(false) }
    var outputFile by remember { mutableStateOf<File?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            previewBitmap?.let { if (!it.isRecycled) it.recycle() }
        }
    }

    val activePage = scannedPages.getOrNull(activeIndex)

    LaunchedEffect(
        activeIndex,
        scannedPages.size,
        activePage?.brightness,
        activePage?.contrast,
        activePage?.grayscale,
        activePage?.cropMargin
    ) {
        val current = scannedPages.getOrNull(activeIndex)
        if (current == null) {
            val old = previewBitmap
            previewBitmap = null
            old?.let { if (!it.isRecycled) it.recycle() }
            return@LaunchedEffect
        }
        val enhanced = withContext(Dispatchers.IO) {
            try {
                val raw = FileUtils.decodeSampledBitmap(current.sourceFile, maxDimensionPx = 1000)
                    ?: return@withContext null
                try {
                    val m = current.cropMargin.coerceIn(0f, 0.35f)
                    ConvertEngine.enhanceScannedBitmap(
                        source = raw,
                        brightness = current.brightness,
                        contrast = current.contrast,
                        grayscale = current.grayscale,
                        cropMargins = if (m > 0f) CropMargins(m, m, m, m) else null
                    )
                } finally {
                    if (!raw.isRecycled) raw.recycle()
                }
            } catch (_: Throwable) {
                null
            }
        }
        val old = previewBitmap
        previewBitmap = enhanced
        old?.let { if (it !== enhanced && !it.isRecycled) it.recycle() }
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success: Boolean ->
        val file = pendingCameraFile
        if (success && file != null && file.exists() && file.length() > 0L) {
            coroutineScope.launch {
                withContext(Dispatchers.IO) {
                    FileUtils.normalizeImageFileExif(file)
                }
                scannedPages.add(ScannedPage(sourceFile = file, label = "Scan ${scannedPages.size + 1}"))
                activeIndex = scannedPages.lastIndex
                outputFile = null
                errorMessage = null
            }
        }
    }

    val galleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            coroutineScope.launch {
                try {
                    val imported = withContext(Dispatchers.IO) {
                        uris.mapIndexed { idx, uri ->
                            val bytes = FileUtils.readImageBytesUpright(context, uri)
                            val target = FileUtils.createTempImageFile(context, "scan_gallery_$idx")
                            target.writeBytes(bytes)
                            ScannedPage(sourceFile = target, label = FileUtils.getFileName(context, uri))
                        }
                    }
                    scannedPages.addAll(imported)
                    activeIndex = scannedPages.lastIndex
                    outputFile = null
                    errorMessage = null
                } catch (e: Exception) {
                    errorMessage = e.localizedMessage ?: "Failed to import gallery images"
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Scan to PDF", fontWeight = FontWeight.Bold) },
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = {
                        try {
                            val file = FileUtils.createTempImageFile(context, "cam_scan")
                            pendingCameraFile = file
                            val uri = FileUtils.getProviderUri(context, file)
                            cameraLauncher.launch(uri)
                        } catch (e: Exception) {
                            errorMessage = e.localizedMessage ?: "Camera unavailable on this device; use Gallery."
                        }
                    },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Default.CameraAlt, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Camera")
                }
                OutlinedButton(
                    onClick = { galleryLauncher.launch(arrayOf("image/*")) },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Default.PhotoLibrary, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Gallery")
                }
            }

            if (scannedPages.isEmpty()) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = Icons.Default.DocumentScanner,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(44.dp)
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = "Capture or Import Document Pages",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                        )
                        Text(
                            text = "Apply brightness, contrast, B&W filter, and edge crop cleanup completely offline.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    itemsIndexed(scannedPages) { idx, page ->
                        val selected = idx == activeIndex
                        Card(
                            modifier = Modifier.clickable { activeIndex = idx },
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(
                                if (selected) 2.dp else 1.dp,
                                if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                            )
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Page ${idx + 1}",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                                )
                                IconButton(
                                    onClick = {
                                        scannedPages.removeAt(idx)
                                        if (activeIndex >= scannedPages.size) {
                                            activeIndex = (scannedPages.size - 1).coerceAtLeast(0)
                                        }
                                    },
                                    modifier = Modifier.size(24.dp)
                                ) {
                                    Icon(
                                        Icons.Default.DeleteOutline,
                                        contentDescription = "Remove scan",
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                val bmp = previewBitmap
                if (bmp != null && !bmp.isRecycled) {
                    val aspect = bmp.width.toFloat() / bmp.height.coerceAtLeast(1).toFloat()
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(aspect.coerceIn(0.4f, 2.2f))
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color.White)
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "Scan preview",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }

                if (activePage != null) {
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
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Cleanup & Enhancement (Page ${activeIndex + 1})",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                                )
                                OutlinedButton(onClick = {
                                    scannedPages[activeIndex] = activePage.copy(
                                        brightness = 18f,
                                        contrast = 1.65f,
                                        grayscale = true
                                    )
                                }) {
                                    Text("Doc B&W")
                                }
                            }

                            Column {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("Brightness", style = MaterialTheme.typography.bodySmall)
                                    Text("${activePage.brightness.roundToInt()}", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall)
                                }
                                Slider(
                                    value = activePage.brightness,
                                    onValueChange = { v -> scannedPages[activeIndex] = activePage.copy(brightness = v) },
                                    valueRange = -60f..80f
                                )
                            }

                            Column {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("Contrast", style = MaterialTheme.typography.bodySmall)
                                    Text(String.format(java.util.Locale.US, "%.2fx", activePage.contrast), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall)
                                }
                                Slider(
                                    value = activePage.contrast,
                                    onValueChange = { v -> scannedPages[activeIndex] = activePage.copy(contrast = v) },
                                    valueRange = 0.7f..2.5f
                                )
                            }

                            Column {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("Edge Crop Cleanup", style = MaterialTheme.typography.bodySmall)
                                    Text("${(activePage.cropMargin * 100).roundToInt()}%", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall)
                                }
                                Slider(
                                    value = activePage.cropMargin,
                                    onValueChange = { v -> scannedPages[activeIndex] = activePage.copy(cropMargin = v) },
                                    valueRange = 0f..0.25f
                                )
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        scannedPages[activeIndex] = activePage.copy(grayscale = !activePage.grayscale)
                                    }
                            ) {
                                Checkbox(
                                    checked = activePage.grayscale,
                                    onCheckedChange = { g -> scannedPages[activeIndex] = activePage.copy(grayscale = g) }
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("Grayscale document mode")
                            }
                        }
                    }
                }

                Button(
                    onClick = {
                        isProcessing = true
                        errorMessage = null
                        outputFile = null
                        val snapshot = scannedPages.toList()

                        coroutineScope.launch {
                            try {
                                val target = withContext(Dispatchers.IO) {
                                    val encodedPages = snapshot.map { page ->
                                        val raw = FileUtils.decodeSampledBitmap(page.sourceFile, maxDimensionPx = 2400)
                                            ?: throw IllegalStateException("Failed to decode scan image ${page.label}")
                                        val m = page.cropMargin.coerceIn(0f, 0.35f)
                                        val enhanced = try {
                                            ConvertEngine.enhanceScannedBitmap(
                                                source = raw,
                                                brightness = page.brightness,
                                                contrast = page.contrast,
                                                grayscale = page.grayscale,
                                                cropMargins = if (m > 0f) CropMargins(m, m, m, m) else null
                                            )
                                        } finally {
                                            if (!raw.isRecycled) raw.recycle()
                                        }
                                        try {
                                            FileUtils.bitmapToJpegBytes(enhanced, quality = 90)
                                        } finally {
                                            if (!enhanced.isRecycled) enhanced.recycle()
                                        }
                                    }

                                    val out = File(context.cacheDir, "scanned_${System.currentTimeMillis()}.pdf")
                                    FileOutputStream(out).use { fos ->
                                        ConvertEngine.imagesToPdf(
                                            imageBytesList = encodedPages,
                                            options = ImageToPdfOptions(
                                                pageSize = PdfPageSize.A4,
                                                orientation = PageOrientation.PORTRAIT,
                                                marginPts = 16f
                                            ),
                                            output = fos
                                        )
                                    }
                                    out
                                }
                                outputFile = target
                            } catch (e: Exception) {
                                errorMessage = e.localizedMessage ?: "Failed to export scan to PDF"
                            } finally {
                                isProcessing = false
                            }
                        }
                    },
                    enabled = !isProcessing && scannedPages.isNotEmpty(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Default.PictureAsPdf, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (isProcessing) "Generating PDF..." else "Export Scan to PDF (${scannedPages.size} pages)",
                        style = MaterialTheme.typography.titleMedium
                    )
                }
            }

            ProcessingBanner(visible = isProcessing, message = "Enhancing scans & building PDF pages...")
            ErrorBanner(errorMessage)

            val outFile = outputFile
            if (outFile != null) {
                OutputResultCard(
                    title = "Scan Exported to PDF",
                    description = "Saved ${scannedPages.size} enhanced scan page(s) (${FileUtils.formatFileSize(outFile.length())}).",
                    outputFile = outFile,
                    context = context
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}
