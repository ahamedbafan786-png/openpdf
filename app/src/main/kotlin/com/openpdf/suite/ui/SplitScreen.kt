package com.openpdf.suite.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.CallSplit
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.openpdf.suite.engine.AssemblyEngine
import com.tom_roush.pdfbox.pdmodel.PDDocument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

private enum class SplitMode(val label: String) {
    CUSTOM_RANGES("Custom Ranges"),
    FIXED_CHUNKS("Fixed Chunks"),
    EXTRACT_ALL("Extract All Pages"),
    REMOVE_PAGES("Remove Pages")
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SplitScreen(onNavigateBack: () -> Unit) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    var selectedUri by remember { mutableStateOf<Uri?>(null) }
    var selectedFileName by remember { mutableStateOf("") }
    var selectedFileSize by remember { mutableStateOf(0L) }
    var totalPages by remember { mutableIntStateOf(1) }

    var splitMode by remember { mutableStateOf(SplitMode.CUSTOM_RANGES) }
    var rangeSpec by remember { mutableStateOf("1") }
    var splitIntoSeparateFiles by remember { mutableStateOf(false) }
    var chunkSizeStr by remember { mutableStateOf("2") }
    var removeSpec by remember { mutableStateOf("") }

    var isProcessing by remember { mutableStateOf(false) }
    var outputFile by remember { mutableStateOf<File?>(null) }
    var outputIsZip by remember { mutableStateOf(false) }
    var resultSummary by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            selectedUri = uri
            selectedFileName = FileUtils.getFileName(context, uri)
            selectedFileSize = FileUtils.getFileSize(context, uri)
            outputFile = null
            errorMessage = null

            coroutineScope.launch {
                val pages = withContext(Dispatchers.IO) {
                    try {
                        context.contentResolver.openInputStream(uri)?.use { inStream ->
                            PDDocument.load(inStream).use { it.numberOfPages }
                        } ?: 1
                    } catch (_: Exception) {
                        1
                    }
                }
                totalPages = pages
                rangeSpec = if (pages > 1) "1-$pages" else "1"
                removeSpec = if (pages > 1) "$pages" else ""
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Split & Remove Pages", fontWeight = FontWeight.Bold) },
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
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            PdfPickerCard(
                selectedUri = selectedUri,
                fileName = selectedFileName,
                emptyTitle = "Select PDF to Split",
                subtitle = if (selectedUri != null) {
                    "Total Pages: $totalPages • Size: ${FileUtils.formatFileSize(selectedFileSize)}"
                } else {
                    "Tap to choose a document"
                },
                onClick = { launcher.launch(arrayOf("application/pdf")) }
            )

            Text(
                text = "Split Mode",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SplitMode.entries.forEach { mode ->
                    FilterChip(
                        selected = splitMode == mode,
                        onClick = {
                            splitMode = mode
                            errorMessage = null
                            outputFile = null
                        },
                        label = { Text(mode.label) }
                    )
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
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    when (splitMode) {
                        SplitMode.CUSTOM_RANGES -> {
                            Text(
                                text = "Custom Multi-Ranges (1..$totalPages)",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                            )
                            OutlinedTextField(
                                value = rangeSpec,
                                onValueChange = { rangeSpec = it },
                                label = { Text("Page ranges (e.g. 1-3,5,7-9)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { splitIntoSeparateFiles = !splitIntoSeparateFiles }
                            ) {
                                Checkbox(
                                    checked = splitIntoSeparateFiles,
                                    onCheckedChange = { splitIntoSeparateFiles = it }
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Export each range as a separate PDF (ZIP)",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }

                        SplitMode.FIXED_CHUNKS -> {
                            Text(
                                text = "Split Every N Pages (1..$totalPages)",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                            )
                            OutlinedTextField(
                                value = chunkSizeStr,
                                onValueChange = { chunkSizeStr = it.filter { ch -> ch.isDigit() } },
                                label = { Text("Pages per chunk") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                            )
                            Text(
                                text = "Exports all chunks packaged into an offline ZIP archive.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        SplitMode.EXTRACT_ALL -> {
                            Text(
                                text = "Extract Every Page ($totalPages pages)",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                            )
                            Text(
                                text = "Creates $totalPages individual single-page PDFs bundled in a ZIP archive for quick sharing.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        SplitMode.REMOVE_PAGES -> {
                            Text(
                                text = "Pages to Remove (1..$totalPages)",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                            )
                            OutlinedTextField(
                                value = removeSpec,
                                onValueChange = { removeSpec = it },
                                label = { Text("Pages to delete (e.g. 2,4-6)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Text(
                                text = "All other pages will be kept in their original order.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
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
                    outputFile = null

                    coroutineScope.launch {
                        try {
                            val (file, isZip, summary) = withContext(Dispatchers.IO) {
                                context.contentResolver.openInputStream(uri)?.use { inStream ->
                                    when (splitMode) {
                                        SplitMode.CUSTOM_RANGES -> {
                                            if (splitIntoSeparateFiles) {
                                                val target = File(context.cacheDir, "split_parts_${System.currentTimeMillis()}.zip")
                                                val parts = FileOutputStream(target).use { out ->
                                                    AssemblyEngine.splitByRangesAsZip(inStream, rangeSpec, out)
                                                }
                                                Triple(
                                                    target,
                                                    true,
                                                    "Exported $parts PDF files into ZIP (${FileUtils.formatFileSize(target.length())})."
                                                )
                                            } else {
                                                val target = File(context.cacheDir, "split_${System.currentTimeMillis()}.pdf")
                                                val count = FileOutputStream(target).use { out ->
                                                    AssemblyEngine.splitByRanges(inStream, rangeSpec, out)
                                                }
                                                Triple(
                                                    target,
                                                    false,
                                                    "Extracted $count pages ($rangeSpec) • ${FileUtils.formatFileSize(target.length())}."
                                                )
                                            }
                                        }

                                        SplitMode.FIXED_CHUNKS -> {
                                            val chunkSize = chunkSizeStr.toIntOrNull()
                                                ?: throw IllegalArgumentException("Enter a valid chunk size >= 1.")
                                            val target = File(context.cacheDir, "chunks_${System.currentTimeMillis()}.zip")
                                            val chunks = FileOutputStream(target).use { out ->
                                                AssemblyEngine.splitByChunkSizeAsZip(inStream, chunkSize, out)
                                            }
                                            Triple(
                                                target,
                                                true,
                                                "Split into $chunks chunk PDFs (max $chunkSize pages each) • ${FileUtils.formatFileSize(target.length())}."
                                            )
                                        }

                                        SplitMode.EXTRACT_ALL -> {
                                            val target = File(context.cacheDir, "all_pages_${System.currentTimeMillis()}.zip")
                                            val pages = FileOutputStream(target).use { out ->
                                                AssemblyEngine.extractAllPagesAsZip(inStream, out)
                                            }
                                            Triple(
                                                target,
                                                true,
                                                "Extracted all $pages pages as individual PDFs • ${FileUtils.formatFileSize(target.length())}."
                                            )
                                        }

                                        SplitMode.REMOVE_PAGES -> {
                                            val target = File(context.cacheDir, "trimmed_${System.currentTimeMillis()}.pdf")
                                            val remaining = FileOutputStream(target).use { out ->
                                                AssemblyEngine.removePages(inStream, removeSpec, out)
                                            }
                                            Triple(
                                                target,
                                                false,
                                                "Removed pages ($removeSpec). $remaining pages remaining • ${FileUtils.formatFileSize(target.length())}."
                                            )
                                        }
                                    }
                                } ?: throw IllegalStateException("Unable to read source PDF")
                            }
                            outputFile = file
                            outputIsZip = isZip
                            resultSummary = summary
                        } catch (e: Exception) {
                            errorMessage = e.localizedMessage ?: "Split operation failed"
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
                Icon(imageVector = Icons.AutoMirrored.Filled.CallSplit, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (isProcessing) "Processing..." else when (splitMode) {
                        SplitMode.CUSTOM_RANGES -> "Extract Ranges"
                        SplitMode.FIXED_CHUNKS -> "Split into Chunks"
                        SplitMode.EXTRACT_ALL -> "Extract All Pages"
                        SplitMode.REMOVE_PAGES -> "Remove Selected Pages"
                    },
                    style = MaterialTheme.typography.titleMedium
                )
            }

            ProcessingBanner(
                visible = isProcessing,
                message = "Rebuilding PDF pages & catalog offline..."
            )

            ErrorBanner(errorMessage)

            val outFile = outputFile
            if (outFile != null) {
                OutputResultCard(
                    title = if (splitMode == SplitMode.REMOVE_PAGES) "Pages Removed" else "Split Completed",
                    description = resultSummary,
                    outputFile = outFile,
                    isZip = outputIsZip,
                    context = context
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}
