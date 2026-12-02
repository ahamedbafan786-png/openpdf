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
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.openpdf.suite.engine.EditEngine
import com.tom_roush.pdfbox.pdmodel.PDDocument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RotateScreen(onNavigateBack: () -> Unit) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    var selectedUri by remember { mutableStateOf<Uri?>(null) }
    var selectedFileName by remember { mutableStateOf("") }
    var selectedFileSize by remember { mutableStateOf(0L) }
    var totalPages by remember { mutableIntStateOf(1) }

    var angleDegrees by remember { mutableIntStateOf(90) }
    var applyToAll by remember { mutableStateOf(true) }
    var pageRangeSpec by remember { mutableStateOf("1") }

    var isProcessing by remember { mutableStateOf(false) }
    var outputFile by remember { mutableStateOf<File?>(null) }
    var rotatedCount by remember { mutableIntStateOf(0) }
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
                totalPages = withContext(Dispatchers.IO) {
                    try {
                        context.contentResolver.openInputStream(uri)?.use { ins ->
                            PDDocument.load(ins).use { it.numberOfPages }
                        } ?: 1
                    } catch (_: Exception) {
                        1
                    }
                }
                pageRangeSpec = if (totalPages > 1) "1-$totalPages" else "1"
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Rotate PDF", fontWeight = FontWeight.Bold) },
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
                emptyTitle = "Select PDF to Rotate",
                subtitle = if (selectedUri != null) {
                    "Pages: $totalPages • Size: ${FileUtils.formatFileSize(selectedFileSize)}"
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
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Rotation Angle (Clockwise)",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        listOf(90, 180, 270).forEach { angle ->
                            FilterChip(
                                selected = angleDegrees == angle,
                                onClick = { angleDegrees = angle },
                                label = { Text("${angle}°") },
                                modifier = Modifier.weight(1f)
                            )
                        }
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
                    val uri = selectedUri ?: return@Button
                    isProcessing = true
                    errorMessage = null
                    outputFile = null

                    val spec = if (applyToAll) "all" else pageRangeSpec
                    coroutineScope.launch {
                        try {
                            val (target, count) = withContext(Dispatchers.IO) {
                                val out = File(context.cacheDir, "rotated_${System.currentTimeMillis()}.pdf")
                                val pagesRotated = context.contentResolver.openInputStream(uri)?.use { ins ->
                                    FileOutputStream(out).use { fos ->
                                        EditEngine.rotatePdf(ins, angleDegrees, spec, fos)
                                    }
                                } ?: throw IllegalStateException("Unable to open PDF")
                                Pair(out, pagesRotated)
                            }
                            rotatedCount = count
                            outputFile = target
                        } catch (e: Exception) {
                            errorMessage = e.localizedMessage ?: "Rotation failed"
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
                Icon(imageVector = Icons.AutoMirrored.Filled.RotateRight, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (isProcessing) "Rotating..." else "Rotate PDF ($angleDegrees°)",
                    style = MaterialTheme.typography.titleMedium
                )
            }

            ProcessingBanner(visible = isProcessing, message = "Updating page rotation attributes...")
            ErrorBanner(errorMessage)

            val outFile = outputFile
            if (outFile != null) {
                OutputResultCard(
                    title = "PDF Rotated",
                    description = "Rotated $rotatedCount page(s) by ${angleDegrees}° (${FileUtils.formatFileSize(outFile.length())}).",
                    outputFile = outFile,
                    context = context
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}
