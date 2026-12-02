package com.openpdf.suite.ui

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.openpdf.suite.engine.CropMargins
import com.openpdf.suite.engine.EditEngine
import com.tom_roush.pdfbox.pdmodel.PDDocument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CropScreen(onNavigateBack: () -> Unit) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    var selectedUri by remember { mutableStateOf<Uri?>(null) }
    var cachedPdfFile by remember { mutableStateOf<File?>(null) }
    var selectedFileName by remember { mutableStateOf("") }
    var totalPages by remember { mutableIntStateOf(1) }
    var previewPageIndex by remember { mutableIntStateOf(0) }
    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }

    var leftMargin by remember { mutableFloatStateOf(0.05f) }
    var topMargin by remember { mutableFloatStateOf(0.05f) }
    var rightMargin by remember { mutableFloatStateOf(0.05f) }
    var bottomMargin by remember { mutableFloatStateOf(0.05f) }

    var applyToAll by remember { mutableStateOf(true) }
    var pageRangeSpec by remember { mutableStateOf("1") }

    var isProcessing by remember { mutableStateOf(false) }
    var outputFile by remember { mutableStateOf<File?>(null) }
    var croppedCount by remember { mutableIntStateOf(0) }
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
                            "crop_src_${System.currentTimeMillis()}.pdf"
                        )
                        val pages = cacheFile.inputStream().use { ins ->
                            PDDocument.load(ins).use { it.numberOfPages }
                        }
                        Pair(cacheFile, pages)
                    }
                    cachedPdfFile = file
                    totalPages = count
                    previewPageIndex = 0
                    pageRangeSpec = if (count > 1) "1-$count" else "1"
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
                title = { Text("Crop PDF", fontWeight = FontWeight.Bold) },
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
                emptyTitle = "Select PDF to Crop",
                subtitle = if (selectedUri != null) "$totalPages pages • Interactive cropBox preview" else "Tap to choose a document",
                onClick = { launcher.launch(arrayOf("application/pdf")) }
            )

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
                                    if (previewPageIndex > 0) {
                                        previewPageIndex -= 1
                                        loadPreviewPage(file, previewPageIndex)
                                    }
                                },
                                enabled = previewPageIndex > 0
                            ) {
                                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Previous")
                            }
                            Text(
                                text = "Preview Page ${previewPageIndex + 1} / $totalPages",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                            )
                            IconButton(
                                onClick = {
                                    val file = cachedPdfFile ?: return@IconButton
                                    if (previewPageIndex < totalPages - 1) {
                                        previewPageIndex += 1
                                        loadPreviewPage(file, previewPageIndex)
                                    }
                                },
                                enabled = previewPageIndex < totalPages - 1
                            ) {
                                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Next")
                            }
                        }

                        val aspect = bmp.width.toFloat() / bmp.height.coerceAtLeast(1).toFloat()
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.75f)
                                .aspectRatio(aspect.coerceIn(0.4f, 2.5f))
                                .background(Color.White)
                        ) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = "Page preview",
                                contentScale = ContentScale.FillBounds,
                                modifier = Modifier.fillMaxSize()
                            )
                            val primaryColor = MaterialTheme.colorScheme.primary
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val l = leftMargin * size.width
                                val t = topMargin * size.height
                                val r = size.width * (1f - rightMargin)
                                val b = size.height * (1f - bottomMargin)
                                val shade = Color.Black.copy(alpha = 0.42f)

                                // Dim cropped-out borders
                                if (t > 0f) drawRect(shade, Offset.Zero, Size(size.width, t))
                                if (b < size.height) drawRect(shade, Offset(0f, b), Size(size.width, size.height - b))
                                if (l > 0f) drawRect(shade, Offset(0f, t), Size(l, (b - t).coerceAtLeast(0f)))
                                if (r < size.width) drawRect(shade, Offset(r, t), Size(size.width - r, (b - t).coerceAtLeast(0f)))

                                // Active crop frame
                                drawRect(
                                    color = primaryColor,
                                    topLeft = Offset(l, t),
                                    size = Size((r - l).coerceAtLeast(1f), (b - t).coerceAtLeast(1f)),
                                    style = Stroke(width = 4f)
                                )
                            }
                        }
                    }
                }
            }

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Crop Margins",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                        )
                        OutlinedButton(onClick = {
                            leftMargin = 0f
                            topMargin = 0f
                            rightMargin = 0f
                            bottomMargin = 0f
                        }) {
                            Text("Reset")
                        }
                    }

                    MarginSlider("Left", leftMargin) { newVal ->
                        leftMargin = newVal.coerceAtMost(0.9f - rightMargin)
                    }
                    MarginSlider("Top", topMargin) { newVal ->
                        topMargin = newVal.coerceAtMost(0.9f - bottomMargin)
                    }
                    MarginSlider("Right", rightMargin) { newVal ->
                        rightMargin = newVal.coerceAtMost(0.9f - leftMargin)
                    }
                    MarginSlider("Bottom", bottomMargin) { newVal ->
                        bottomMargin = newVal.coerceAtMost(0.9f - topMargin)
                    }

                    Text(
                        text = "Target Pages",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        FilterChip(
                            selected = applyToAll,
                            onClick = { applyToAll = true },
                            label = { Text("All Pages") }
                        )
                        FilterChip(
                            selected = !applyToAll,
                            onClick = { applyToAll = false },
                            label = { Text("Custom Range") }
                        )
                    }
                    if (!applyToAll) {
                        OutlinedTextField(
                            value = pageRangeSpec,
                            onValueChange = { pageRangeSpec = it },
                            label = { Text("Pages (e.g. 1,3-5)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            Button(
                onClick = {
                    val srcFile = cachedPdfFile ?: return@Button
                    isProcessing = true
                    errorMessage = null
                    outputFile = null

                    val margins = CropMargins(leftMargin, topMargin, rightMargin, bottomMargin)
                    val spec = if (applyToAll) "all" else pageRangeSpec

                    coroutineScope.launch {
                        try {
                            val (target, count) = withContext(Dispatchers.IO) {
                                val out = File(context.cacheDir, "cropped_${System.currentTimeMillis()}.pdf")
                                val pagesCropped = srcFile.inputStream().use { ins ->
                                    FileOutputStream(out).use { fos ->
                                        EditEngine.cropPdf(ins, margins, spec, fos)
                                    }
                                }
                                Pair(out, pagesCropped)
                            }
                            croppedCount = count
                            outputFile = target
                        } catch (e: Exception) {
                            errorMessage = e.localizedMessage ?: "Crop failed"
                        } finally {
                            isProcessing = false
                        }
                    }
                },
                enabled = cachedPdfFile != null && !isProcessing,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(imageVector = Icons.Default.Crop, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (isProcessing) "Cropping..." else "Apply Crop Box",
                    style = MaterialTheme.typography.titleMedium
                )
            }

            ProcessingBanner(visible = isProcessing, message = "Updating PDPage.cropBox bounds...")
            ErrorBanner(errorMessage)

            val outFile = outputFile
            if (outFile != null) {
                OutputResultCard(
                    title = "PDF Cropped",
                    description = "Applied crop box to $croppedCount page(s) (${FileUtils.formatFileSize(outFile.length())}).",
                    outputFile = outFile,
                    context = context
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun MarginSlider(label: String, value: Float, onValueChange: (Float) -> Unit) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(text = label, style = MaterialTheme.typography.bodySmall)
            Text(
                text = "${(value * 100f).roundToInt()}%",
                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold)
            )
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = 0f..0.45f
        )
    }
}
