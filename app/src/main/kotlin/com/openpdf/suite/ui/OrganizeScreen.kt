package com.openpdf.suite.ui

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.openpdf.suite.engine.AssemblyEngine
import com.openpdf.suite.engine.PageSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

private data class OrganizePageItem(
    val pageNumber: Int,
    val rotationDegrees: Int = 0,
    val thumbnail: Bitmap? = null
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OrganizeScreen(onNavigateBack: () -> Unit) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    var selectedUri by remember { mutableStateOf<Uri?>(null) }
    var cachedPdfFile by remember { mutableStateOf<File?>(null) }
    var selectedFileName by remember { mutableStateOf("") }
    var isLoadingThumbnails by remember { mutableStateOf(false) }

    val pageItems = remember { mutableStateListOf<OrganizePageItem>() }
    var isProcessing by remember { mutableStateOf(false) }
    var outputFile by remember { mutableStateOf<File?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            pageItems.forEach { it.thumbnail?.let { bmp -> if (!bmp.isRecycled) bmp.recycle() } }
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
            isLoadingThumbnails = true

            pageItems.forEach { it.thumbnail?.let { bmp -> if (!bmp.isRecycled) bmp.recycle() } }
            pageItems.clear()

            coroutineScope.launch {
                try {
                    val (copiedFile, thumbs) = withContext(Dispatchers.IO) {
                        val cacheFile = FileUtils.copyUriToCache(
                            context,
                            uri,
                            "organize_src_${System.currentTimeMillis()}.pdf"
                        )
                        val rendered = FileUtils.renderAllPageThumbnails(cacheFile, thumbWidthPx = 280)
                        Pair(cacheFile, rendered)
                    }
                    cachedPdfFile = copiedFile
                    thumbs.forEachIndexed { idx, bmp ->
                        pageItems.add(OrganizePageItem(pageNumber = idx + 1, thumbnail = bmp))
                    }
                    if (thumbs.isEmpty()) {
                        errorMessage = "Could not render pages from this PDF."
                    }
                } catch (e: Exception) {
                    errorMessage = e.localizedMessage ?: "Failed to load PDF pages"
                } finally {
                    isLoadingThumbnails = false
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Organize PDF", fontWeight = FontWeight.Bold) },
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
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Spacer(modifier = Modifier.height(4.dp))
                PdfPickerCard(
                    selectedUri = selectedUri,
                    fileName = selectedFileName,
                    emptyTitle = "Select PDF to Organize",
                    subtitle = if (selectedUri != null) {
                        "${pageItems.size} active pages • Reorder, rotate, or remove"
                    } else {
                        "Tap to browse local storage"
                    },
                    onClick = { launcher.launch(arrayOf("application/pdf")) }
                )
            }

            if (isLoadingThumbnails) {
                item {
                    ProcessingBanner(visible = true, message = "Rendering page thumbnails with PdfRenderer...")
                }
            }

            itemsIndexed(pageItems, key = { _, item -> item.pageNumber }) { index, item ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(76.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color.White)
                                .padding(4.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            val bmp = item.thumbnail
                            if (bmp != null && !bmp.isRecycled) {
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = "Page ${item.pageNumber}",
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .graphicsLayer {
                                            rotationZ = item.rotationDegrees.toFloat()
                                        }
                                )
                            } else {
                                Text("P${item.pageNumber}", style = MaterialTheme.typography.labelMedium)
                            }
                        }

                        Spacer(modifier = Modifier.width(12.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Position ${index + 1}",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                            )
                            Text(
                                text = "Original Page ${item.pageNumber}" +
                                    if (item.rotationDegrees != 0) " • +${item.rotationDegrees}°" else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        IconButton(
                            onClick = {
                                if (index > 0) {
                                    val moved = pageItems.removeAt(index)
                                    pageItems.add(index - 1, moved)
                                }
                            },
                            enabled = index > 0
                        ) {
                            Icon(imageVector = Icons.Default.ArrowUpward, contentDescription = "Move up")
                        }

                        IconButton(
                            onClick = {
                                if (index < pageItems.size - 1) {
                                    val moved = pageItems.removeAt(index)
                                    pageItems.add(index + 1, moved)
                                }
                            },
                            enabled = index < pageItems.size - 1
                        ) {
                            Icon(imageVector = Icons.Default.ArrowDownward, contentDescription = "Move down")
                        }

                        IconButton(
                            onClick = {
                                pageItems[index] = item.copy(
                                    rotationDegrees = (item.rotationDegrees + 90) % 360
                                )
                            }
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.RotateRight,
                                contentDescription = "Rotate +90°"
                            )
                        }

                        IconButton(
                            onClick = {
                                if (pageItems.size > 1) {
                                    val removed = pageItems.removeAt(index)
                                    removed.thumbnail?.let { if (!it.isRecycled) it.recycle() }
                                } else {
                                    errorMessage = "At least 1 page must remain in the PDF."
                                }
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Default.DeleteOutline,
                                contentDescription = "Delete page",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }

            if (pageItems.isNotEmpty()) {
                item {
                    Button(
                        onClick = {
                            val srcFile = cachedPdfFile ?: return@Button
                            isProcessing = true
                            errorMessage = null
                            outputFile = null

                            val specs = pageItems.map { PageSpec(it.pageNumber, it.rotationDegrees) }
                            coroutineScope.launch {
                                try {
                                    val target = withContext(Dispatchers.IO) {
                                        val out = File(context.cacheDir, "organized_${System.currentTimeMillis()}.pdf")
                                        srcFile.inputStream().use { inStream ->
                                            FileOutputStream(out).use { outStream ->
                                                AssemblyEngine.organizePdf(inStream, specs, outStream)
                                            }
                                        }
                                        out
                                    }
                                    outputFile = target
                                } catch (e: Exception) {
                                    errorMessage = e.localizedMessage ?: "Failed to organize PDF"
                                } finally {
                                    isProcessing = false
                                }
                            }
                        },
                        enabled = !isProcessing && pageItems.isNotEmpty(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(imageVector = Icons.Default.Save, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (isProcessing) "Exporting..." else "Export Organized PDF (${pageItems.size} pages)",
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                }
            }

            item {
                ProcessingBanner(visible = isProcessing, message = "Rebuilding PDF page tree...")
                ErrorBanner(errorMessage)
            }

            val outFile = outputFile
            if (outFile != null) {
                item {
                    OutputResultCard(
                        title = "Organized PDF Ready",
                        description = "Saved ${pageItems.size} pages in your custom order (${FileUtils.formatFileSize(outFile.length())}).",
                        outputFile = outFile,
                        isZip = false,
                        context = context
                    )
                }
            }

            item { Spacer(modifier = Modifier.height(16.dp)) }
        }
    }
}
