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
import androidx.compose.material.icons.automirrored.filled.TextSnippet
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.openpdf.suite.engine.OcrDocumentResult
import com.openpdf.suite.engine.OcrEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OcrScreen(onNavigateBack: () -> Unit) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    var selectedUri by remember { mutableStateOf<Uri?>(null) }
    var selectedFileName by remember { mutableStateOf("") }
    var selectedFileSize by remember { mutableStateOf(0L) }
    var ocrDpi by remember { mutableIntStateOf(200) }

    var isProcessing by remember { mutableStateOf(false) }
    var progressText by remember { mutableStateOf("Running offline ML Kit OCR...") }
    var ocrResult by remember { mutableStateOf<OcrDocumentResult?>(null) }
    var outputFile by remember { mutableStateOf<File?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            selectedUri = uri
            selectedFileName = FileUtils.getFileName(context, uri)
            selectedFileSize = FileUtils.getFileSize(context, uri)
            ocrResult = null
            outputFile = null
            errorMessage = null
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("OCR Searchable PDF", fontWeight = FontWeight.Bold) },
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
                emptyTitle = "Select Scanned PDF for OCR",
                subtitle = if (selectedUri != null) {
                    "Size: ${FileUtils.formatFileSize(selectedFileSize)} • 100% On-Device ML Kit"
                } else {
                    "Embeds an invisible searchable text layer offline"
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
                        text = "OCR Render Resolution",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(150, 200, 300).forEach { dpi ->
                            FilterChip(
                                selected = ocrDpi == dpi,
                                onClick = { ocrDpi = dpi },
                                label = { Text("$dpi DPI") },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    Text(
                        text = "Pages are rendered locally via PdfRenderer, recognized with bundled ML Kit Latin OCR, and written using RenderingMode.NEITHER.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Button(
                onClick = {
                    val uri = selectedUri ?: return@Button
                    isProcessing = true
                    errorMessage = null
                    ocrResult = null
                    outputFile = null
                    progressText = "Preparing PDF pages..."

                    coroutineScope.launch {
                        try {
                            val (result, target) = withContext(Dispatchers.IO) {
                                val srcFile = FileUtils.copyUriToCache(
                                    context,
                                    uri,
                                    "ocr_src_${System.currentTimeMillis()}.pdf"
                                )
                                val out = File(context.cacheDir, "searchable_${System.currentTimeMillis()}.pdf")
                                val docRes = FileOutputStream(out).use { fos ->
                                    OcrEngine.makeSearchablePdf(
                                        pdfFile = srcFile,
                                        output = fos,
                                        dpi = ocrDpi,
                                        onProgress = { cur, total ->
                                            coroutineScope.launch(Dispatchers.Main.immediate) {
                                                progressText = "Recognizing page $cur of $total offline..."
                                            }
                                        }
                                    )
                                }
                                Pair(docRes, out)
                            }
                            ocrResult = result
                            outputFile = target
                        } catch (e: Exception) {
                            errorMessage = e.localizedMessage ?: "OCR processing failed"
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
                Icon(imageVector = Icons.AutoMirrored.Filled.TextSnippet, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (isProcessing) "Recognizing Text..." else "Run Offline OCR",
                    style = MaterialTheme.typography.titleMedium
                )
            }

            ProcessingBanner(visible = isProcessing, message = progressText)
            ErrorBanner(errorMessage)

            val res = ocrResult
            val outFile = outputFile
            if (res != null && outFile != null) {
                OutputResultCard(
                    title = "Searchable PDF Created",
                    description = "Processed ${res.pagesProcessed} page(s), embedded ${res.totalWordsRecognized} recognized words (${FileUtils.formatFileSize(outFile.length())}).",
                    outputFile = outFile,
                    context = context
                )

                val previewText = res.extractedTextByPage.entries
                    .filter { it.value.isNotBlank() }
                    .joinToString("\n\n") { (p, txt) -> "--- Page $p ---\n$txt" }
                    .take(1500)

                if (previewText.isNotEmpty()) {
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
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "Recognized Text Preview",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                            )
                            Text(
                                text = previewText,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}
