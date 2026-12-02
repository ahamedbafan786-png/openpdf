package com.openpdf.suite.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.automirrored.filled.BrandingWatermark
import androidx.compose.material.icons.filled.Image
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
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.openpdf.suite.engine.EditEngine
import com.openpdf.suite.engine.WatermarkLayer
import com.openpdf.suite.engine.WatermarkOptions
import com.openpdf.suite.engine.WatermarkPosition
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.roundToInt

private enum class WatermarkColorPreset(val label: String, val r: Int, val g: Int, val b: Int) {
    GRAY("Gray", 120, 120, 120),
    RED("Red", 211, 47, 47),
    BLUE("Blue", 25, 118, 210),
    BLACK("Black", 20, 20, 20)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WatermarkScreen(onNavigateBack: () -> Unit) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    var selectedUri by remember { mutableStateOf<Uri?>(null) }
    var selectedFileName by remember { mutableStateOf("") }
    var selectedFileSize by remember { mutableStateOf(0L) }

    var isImageMode by remember { mutableStateOf(false) }
    var watermarkText by remember { mutableStateOf("CONFIDENTIAL") }
    var imageBytes by remember { mutableStateOf<ByteArray?>(null) }
    var imageName by remember { mutableStateOf("") }
    var colorPreset by remember { mutableStateOf(WatermarkColorPreset.GRAY) }

    var fontSize by remember { mutableFloatStateOf(44f) }
    var opacity by remember { mutableFloatStateOf(0.35f) }
    var rotationDegrees by remember { mutableFloatStateOf(45f) }
    var position by remember { mutableStateOf(WatermarkPosition.CENTER) }
    var layer by remember { mutableStateOf(WatermarkLayer.OVER_CONTENT) }
    var pageRangeSpec by remember { mutableStateOf("all") }

    var isProcessing by remember { mutableStateOf(false) }
    var outputFile by remember { mutableStateOf<File?>(null) }
    var stampedPages by remember { mutableIntStateOf(0) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val pdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            selectedUri = uri
            selectedFileName = FileUtils.getFileName(context, uri)
            selectedFileSize = FileUtils.getFileSize(context, uri)
            outputFile = null
            errorMessage = null
        }
    }

    val imageLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            imageName = FileUtils.getFileName(context, uri)
            coroutineScope.launch {
                try {
                    imageBytes = withContext(Dispatchers.IO) {
                        FileUtils.readImageBytesUpright(context, uri)
                    }
                    errorMessage = null
                } catch (e: Exception) {
                    errorMessage = e.localizedMessage ?: "Failed to read image"
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Add Watermark", fontWeight = FontWeight.Bold) },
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
                emptyTitle = "Select PDF to Watermark",
                subtitle = if (selectedUri != null) {
                    "Size: ${FileUtils.formatFileSize(selectedFileSize)}"
                } else {
                    "Tap to browse local storage"
                },
                onClick = { pdfLauncher.launch(arrayOf("application/pdf")) }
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
                        text = "Watermark Type",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        FilterChip(
                            selected = !isImageMode,
                            onClick = { isImageMode = false },
                            label = { Text("Text") }
                        )
                        FilterChip(
                            selected = isImageMode,
                            onClick = { isImageMode = true },
                            label = { Text("Image") }
                        )
                    }

                    if (!isImageMode) {
                        OutlinedTextField(
                            value = watermarkText,
                            onValueChange = { watermarkText = it },
                            label = { Text("Watermark Text") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )

                        Text(
                            text = "Color",
                            style = MaterialTheme.typography.labelLarge
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            WatermarkColorPreset.entries.forEach { preset ->
                                val selected = colorPreset == preset
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .background(Color(preset.r, preset.g, preset.b))
                                        .border(
                                            width = if (selected) 3.dp else 1.dp,
                                            color = if (selected) MaterialTheme.colorScheme.primary else Color.LightGray,
                                            shape = CircleShape
                                        )
                                        .clickable { colorPreset = preset }
                                )
                            }
                        }

                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Font Size", style = MaterialTheme.typography.bodySmall)
                                Text("${fontSize.roundToInt()} pt", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall)
                            }
                            Slider(
                                value = fontSize,
                                onValueChange = { fontSize = it },
                                valueRange = 14f..96f
                            )
                        }
                    } else {
                        OutlinedButton(
                            onClick = { imageLauncher.launch(arrayOf("image/*")) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(imageVector = Icons.Default.Image, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(if (imageBytes != null) "Selected: $imageName" else "Pick Watermark Image")
                        }
                    }

                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Opacity", style = MaterialTheme.typography.bodySmall)
                            Text("${(opacity * 100).roundToInt()}%", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall)
                        }
                        Slider(
                            value = opacity,
                            onValueChange = { opacity = it },
                            valueRange = 0.05f..1.0f
                        )
                    }

                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Rotation Angle", style = MaterialTheme.typography.bodySmall)
                            Text("${rotationDegrees.roundToInt()}°", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall)
                        }
                        Slider(
                            value = rotationDegrees,
                            onValueChange = { rotationDegrees = it },
                            valueRange = -90f..90f
                        )
                    }

                    Text(
                        text = "9-Grid Position",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                    )
                    val gridRows = listOf(
                        listOf(WatermarkPosition.TOP_LEFT, WatermarkPosition.TOP_CENTER, WatermarkPosition.TOP_RIGHT),
                        listOf(WatermarkPosition.CENTER_LEFT, WatermarkPosition.CENTER, WatermarkPosition.CENTER_RIGHT),
                        listOf(WatermarkPosition.BOTTOM_LEFT, WatermarkPosition.BOTTOM_CENTER, WatermarkPosition.BOTTOM_RIGHT)
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        gridRows.forEach { rowItems ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                rowItems.forEach { pos ->
                                    val selected = position == pos
                                    Surface(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(40.dp)
                                            .clickable { position = pos },
                                        shape = RoundedCornerShape(8.dp),
                                        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                                        border = BorderStroke(
                                            1.dp,
                                            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                                        )
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text(
                                                text = pos.label.replace("Top ", "T ").replace("Center ", "C ").replace("Bottom ", "B "),
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Text(
                        text = "Layer",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        WatermarkLayer.entries.forEach { lyr ->
                            FilterChip(
                                selected = layer == lyr,
                                onClick = { layer = lyr },
                                label = { Text(lyr.label) }
                            )
                        }
                    }

                    OutlinedTextField(
                        value = pageRangeSpec,
                        onValueChange = { pageRangeSpec = it },
                        label = { Text("Page Range (\"all\" or \"1-3,5\")") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            Button(
                onClick = {
                    val uri = selectedUri ?: return@Button
                    isProcessing = true
                    errorMessage = null
                    outputFile = null

                    val options = WatermarkOptions(
                        text = if (!isImageMode) watermarkText else null,
                        imageBytes = if (isImageMode) imageBytes else null,
                        fontSize = fontSize,
                        red = colorPreset.r,
                        green = colorPreset.g,
                        blue = colorPreset.b,
                        opacity = opacity,
                        rotationDegrees = rotationDegrees,
                        position = position,
                        layer = layer,
                        pageRangeSpec = pageRangeSpec.ifBlank { "all" }
                    )

                    coroutineScope.launch {
                        try {
                            val (target, count) = withContext(Dispatchers.IO) {
                                val out = File(context.cacheDir, "watermarked_${System.currentTimeMillis()}.pdf")
                                val pages = context.contentResolver.openInputStream(uri)?.use { ins ->
                                    FileOutputStream(out).use { fos ->
                                        EditEngine.addWatermark(ins, options, fos)
                                    }
                                } ?: throw IllegalStateException("Unable to read PDF")
                                Pair(out, pages)
                            }
                            stampedPages = count
                            outputFile = target
                        } catch (e: Exception) {
                            errorMessage = e.localizedMessage ?: "Watermark failed"
                        } finally {
                            isProcessing = false
                        }
                    }
                },
                enabled = selectedUri != null && !isProcessing &&
                    ((!isImageMode && watermarkText.isNotBlank()) || (isImageMode && imageBytes != null)),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(imageVector = Icons.AutoMirrored.Filled.BrandingWatermark, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (isProcessing) "Applying Watermark..." else "Apply Watermark",
                    style = MaterialTheme.typography.titleMedium
                )
            }

            ProcessingBanner(visible = isProcessing, message = "Composing watermark graphics state...")
            ErrorBanner(errorMessage)

            val outFile = outputFile
            if (outFile != null) {
                OutputResultCard(
                    title = "Watermark Applied",
                    description = "Applied watermark to $stampedPages page(s) (${FileUtils.formatFileSize(outFile.length())}).",
                    outputFile = outFile,
                    context = context
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}
