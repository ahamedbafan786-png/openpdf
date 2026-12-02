package com.openpdf.suite.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.BrandingWatermark
import androidx.compose.material.icons.automirrored.filled.CallSplit
import androidx.compose.material.icons.automirrored.filled.MergeType
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.automirrored.filled.TextSnippet
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Compress
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.filled.FormatListNumbered
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.ViewModule
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

data class ToolItem(
    val route: String,
    val title: String,
    val description: String,
    val icon: ImageVector,
    val accentColor: Color
)

data class ToolCategory(
    val title: String,
    val tools: List<ToolItem>
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(onNavigateToTool: (String) -> Unit) {
    val categories = listOf(
        ToolCategory(
            title = "Organize",
            tools = listOf(
                ToolItem(
                    route = "merge",
                    title = "Merge",
                    description = "Combine multiple PDF documents into one",
                    icon = Icons.AutoMirrored.Filled.MergeType,
                    accentColor = Color(0xFF8E24AA)
                ),
                ToolItem(
                    route = "split",
                    title = "Split & Remove",
                    description = "Multi-ranges, chunks, extract all, or remove pages",
                    icon = Icons.AutoMirrored.Filled.CallSplit,
                    accentColor = Color(0xFFFB8C00)
                ),
                ToolItem(
                    route = "organize",
                    title = "Organize Pages",
                    description = "Reorder, rotate +90°, or delete pages visually",
                    icon = Icons.Default.ViewModule,
                    accentColor = Color(0xFF00897B)
                )
            )
        ),
        ToolCategory(
            title = "Optimize",
            tools = listOf(
                ToolItem(
                    route = "compress",
                    title = "Compress",
                    description = "Reduce file size with 3 presets & downsampling",
                    icon = Icons.Default.Compress,
                    accentColor = Color(0xFF1E88E5)
                )
            )
        ),
        ToolCategory(
            title = "Convert",
            tools = listOf(
                ToolItem(
                    route = "image_to_pdf",
                    title = "Images to PDF",
                    description = "Convert JPEG/PNG photos to Fit, A4, or Letter PDF",
                    icon = Icons.Default.AddPhotoAlternate,
                    accentColor = Color(0xFF3949AB)
                ),
                ToolItem(
                    route = "pdf_to_image",
                    title = "PDF to Images",
                    description = "Render pages at 72/150/300 DPI as PNG or JPEG",
                    icon = Icons.Default.Image,
                    accentColor = Color(0xFF039BE5)
                ),
                ToolItem(
                    route = "scan",
                    title = "Scan to PDF",
                    description = "Camera or gallery capture with cleanup & crop",
                    icon = Icons.Default.DocumentScanner,
                    accentColor = Color(0xFF00ACC1)
                ),
                ToolItem(
                    route = "ocr",
                    title = "OCR PDF",
                    description = "Offline ML Kit text layer for searchable PDFs",
                    icon = Icons.AutoMirrored.Filled.TextSnippet,
                    accentColor = Color(0xFF5E35B1)
                )
            )
        ),
        ToolCategory(
            title = "Edit",
            tools = listOf(
                ToolItem(
                    route = "rotate",
                    title = "Rotate",
                    description = "Rotate all or selected page ranges 90°/180°/270°",
                    icon = Icons.AutoMirrored.Filled.RotateRight,
                    accentColor = Color(0xFFF4511E)
                ),
                ToolItem(
                    route = "crop",
                    title = "Crop",
                    description = "Visual crop box preview mapped to PDF cropBox",
                    icon = Icons.Default.Crop,
                    accentColor = Color(0xFF6D4C41)
                ),
                ToolItem(
                    route = "watermark",
                    title = "Watermark",
                    description = "Text/image stamp, 9-grid, opacity, angle & layer",
                    icon = Icons.AutoMirrored.Filled.BrandingWatermark,
                    accentColor = Color(0xFF7CB342)
                ),
                ToolItem(
                    route = "page_numbers",
                    title = "Page Numbers",
                    description = "6-anchor headers/footers with custom templates",
                    icon = Icons.Default.FormatListNumbered,
                    accentColor = Color(0xFF546E7A)
                ),
                ToolItem(
                    route = "sign",
                    title = "Sign PDF",
                    description = "Draw signature pad & stamp onto any PDF page",
                    icon = Icons.Default.Draw,
                    accentColor = Color(0xFFC0CA33)
                )
            )
        ),
        ToolCategory(
            title = "Security",
            tools = listOf(
                ToolItem(
                    route = "protect",
                    title = "Protect",
                    description = "AES-256 encryption with dual passwords & permissions",
                    icon = Icons.Default.Lock,
                    accentColor = Color(0xFFD81B60)
                ),
                ToolItem(
                    route = "unlock",
                    title = "Unlock",
                    description = "Remove password protection and restrictions",
                    icon = Icons.Default.LockOpen,
                    accentColor = Color(0xFF43A047)
                )
            )
        )
    )

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Shield,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(28.dp)
                        )
                        Spacer(modifier = Modifier.size(10.dp))
                        Column {
                            Text(
                                text = "OpenPDF Suite",
                                style = MaterialTheme.typography.titleLarge.copy(
                                    fontWeight = FontWeight.Bold
                                )
                            )
                            Text(
                                text = "100% Offline • Zero Network Permissions",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Shield,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(modifier = Modifier.size(12.dp))
                        Text(
                            text = "All 15 PDF tools run 100% locally on device. No internet permission, no telemetry, no cloud uploads.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }

            categories.forEach { category ->
                item(key = "header_${category.title}") {
                    Text(
                        text = category.title,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }

                val rows = category.tools.chunked(2)
                rows.forEachIndexed { rowIdx, pair ->
                    item(key = "${category.title}_row_$rowIdx") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            ToolCard(
                                tool = pair[0],
                                onClick = { onNavigateToTool(pair[0].route) },
                                modifier = Modifier.weight(1f)
                            )
                            if (pair.size > 1) {
                                ToolCard(
                                    tool = pair[1],
                                    onClick = { onNavigateToTool(pair[1].route) },
                                    modifier = Modifier.weight(1f)
                                )
                            } else {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(12.dp)) }
        }
    }
}

@Composable
fun ToolCard(
    tool: ToolItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier
            .height(156.dp)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(14.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = tool.accentColor.copy(alpha = 0.15f),
                modifier = Modifier.size(40.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = tool.icon,
                        contentDescription = tool.title,
                        tint = tool.accentColor,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            Column {
                Text(
                    text = tool.title,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontWeight = FontWeight.Bold
                    ),
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = tool.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    lineHeight = 15.sp
                )
            }
        }
    }
}
