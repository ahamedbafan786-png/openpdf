package com.openpdf.suite.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.openpdf.suite.engine.ConvertEngine
import com.openpdf.suite.engine.ImageExportFormat
import com.openpdf.suite.engine.RenderedPageResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PdfToImageScreen(onNavigateBack: () -> Unit) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    var selectedUri by remember { mutableStateOf<Uri?>(null) }
    var selectedFileName by remember { mutableStateOf("") }
    var selectedFileSize by remember { mutableStateOf(0L) }

    var selectedDpi by remember { mutableIntStateOf(150) }
    var selectedFormat by remember { mutableStateOf(ImageExportFormat.PNG) }
    var jpegQuality by remember { mutableFloatStateOf(90f) }

    var isProcessing by remember { mutableStateOf(false) }
    var renderedPages by remember { mutableStateOf<List<RenderedPageResult>>(emptyList()) }
    var zipFile by remember { mutableStateOf<File?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            selectedUri = uri
            selectedFileName = FileUtils.getFileName(context, uri)
            selectedFileSize = FileUtils.getFileSize(context, uri)
            renderedPages = emptyList()
            zipFile = null
            errorMessage = null
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("PDF to Images", fontWeight = FontWeight.Bold) },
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
                emptyTitle = "Select PDF to Convert",
                subtitle = if (selectedUri != null) {
                    "Size: ${FileUtils.formatFileSize(selectedFileSize)}"
                } else {
                    "Tap to choose a PDF document"
                },
                onClick = { launcher.launch(arrayOf("application/pdf")) }
            )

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
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Render Resolution (DPI)",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(72, 150, 300).forEach { dpi ->
                            FilterChip(
                                selected = selectedDpi == dpi,
                                onClick = { selectedDpi = dpi },
                                label = { Text("$dpi DPI") },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    Text(
                        text = "Output Format",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ImageExportFormat.entries.forEach { fmt ->
                            FilterChip(
                                selected = selectedFormat == fmt,
                                onClick = { selectedFormat = fmt },
                                label = { Text(fmt.label) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    if (selectedFormat == ImageExportFormat.JPEG) {
                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("JPEG Quality", style = MaterialTheme.typography.bodySmall)
                                Text("${jpegQuality.roundToInt()}%", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall)
                            }
                            Slider(
                                value = jpegQuality,
                                onValueChange = { jpegQuality = it },
                                valueRange = 50f..100f
                            )
                        }
                    }
                }
            }

            Button(
                onClick = {
                    val uri = selectedUri ?: return@Button
                    isProcessing = true
                    errorMessage = null
                    renderedPages = emptyList()
                    zipFile = null

                    coroutineScope.launch {
                        try {
                            val (pages, archive) = withContext(Dispatchers.IO) {
                                val srcFile = FileUtils.copyUriToCache(
                                    context,
                                    uri,
                                    "pdf2img_src_${System.currentTimeMillis()}.pdf"
                                )
                                val outDir = File(context.cacheDir, "pdf_images_${System.currentTimeMillis()}")
                                val results = ConvertEngine.renderPdfPagesToFiles(
                                    pdfFile = srcFile,
                                    outputDir = outDir,
                                    dpi = selectedDpi,
                                    format = selectedFormat,
                                    jpegQuality = jpegQuality.roundToInt()
                                )
                                val zipTarget = File(context.cacheDir, "pages_${System.currentTimeMillis()}.zip")
                                FileOutputStream(zipTarget).use { fos ->
                                    ConvertEngine.packageFilesAsZip(results.map { it.file }, fos)
                                }
                                Pair(results, zipTarget)
                            }
                            renderedPages = pages
                            zipFile = archive
                        } catch (e: Exception) {
                            errorMessage = e.localizedMessage ?: "Failed to render PDF to images"
                        } finally {
                            isProcessing = false
                        }
                    }
                },
                enabled = selectedUri != null && !isProcessing,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(imageVector = Icons.Default.Image, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (isProcessing) "Rendering..." else "Render Pages to ${selectedFormat.extension.uppercase()}",
                    style = MaterialTheme.typography.titleMedium
                )
            }

            ProcessingBanner(visible = isProcessing, message = "Rasterizing PDF pages at $selectedDpi DPI...")
            ErrorBanner(errorMessage)

            val archive = zipFile
            if (archive != null && renderedPages.isNotEmpty()) {
                OutputResultCard(
                    title = "Rendered ${renderedPages.size} Page(s)",
                    description = "Exported at $selectedDpi DPI as ${selectedFormat.extension.uppercase()} • ZIP size: ${FileUtils.formatFileSize(archive.length())}.",
                    outputFile = archive,
                    isZip = true,
                    context = context
                )

                Text(
                    text = "Individual Pages",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                )

                renderedPages.forEach { page ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Page ${page.pageNumber} (${page.file.name})",
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
                                )
                                Text(
                                    text = "${page.widthPx}×${page.heightPx} px • ${FileUtils.formatFileSize(page.file.length())}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = { FileUtils.shareImage(context, page.file, selectedFormat.mimeType) }) {
                                Icon(Icons.Default.Share, contentDescription = "Share image")
                            }
                            IconButton(onClick = { FileUtils.openImage(context, page.file, selectedFormat.mimeType) }) {
                                Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = "View image")
                            }
                        }
                    }
                }

                OutlinedButton(
                    onClick = { FileUtils.shareZip(context, archive) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Archive, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Share All as ZIP")
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}
