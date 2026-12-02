package com.openpdf.suite

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.openpdf.suite.ui.CompressScreen
import com.openpdf.suite.ui.CropScreen
import com.openpdf.suite.ui.HomeScreen
import com.openpdf.suite.ui.ImageToPdfScreen
import com.openpdf.suite.ui.MergeScreen
import com.openpdf.suite.ui.OcrScreen
import com.openpdf.suite.ui.OrganizeScreen
import com.openpdf.suite.ui.PageNumbersScreen
import com.openpdf.suite.ui.PdfToImageScreen
import com.openpdf.suite.ui.ProtectScreen
import com.openpdf.suite.ui.RotateScreen
import com.openpdf.suite.ui.ScanScreen
import com.openpdf.suite.ui.SignScreen
import com.openpdf.suite.ui.SplitScreen
import com.openpdf.suite.ui.UnlockScreen
import com.openpdf.suite.ui.WatermarkScreen
import com.openpdf.suite.ui.theme.OpenPDFTheme
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        PDFBoxResourceLoader.init(applicationContext)

        enableEdgeToEdge()
        setContent {
            OpenPDFTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    AppNavigation()
                }
            }
        }
    }
}

@Composable
fun AppNavigation() {
    val navController = rememberNavController()

    NavHost(
        navController = navController,
        startDestination = "home"
    ) {
        composable("home") {
            HomeScreen(
                onNavigateToTool = { route ->
                    navController.navigate(route)
                }
            )
        }
        composable("compress") {
            CompressScreen(onNavigateBack = { navController.popBackStack() })
        }
        composable("protect") {
            ProtectScreen(onNavigateBack = { navController.popBackStack() })
        }
        composable("unlock") {
            UnlockScreen(onNavigateBack = { navController.popBackStack() })
        }
        composable("merge") {
            MergeScreen(onNavigateBack = { navController.popBackStack() })
        }
        composable("split") {
            SplitScreen(onNavigateBack = { navController.popBackStack() })
        }
        composable("organize") {
            OrganizeScreen(onNavigateBack = { navController.popBackStack() })
        }
        composable("rotate") {
            RotateScreen(onNavigateBack = { navController.popBackStack() })
        }
        composable("crop") {
            CropScreen(onNavigateBack = { navController.popBackStack() })
        }
        composable("watermark") {
            WatermarkScreen(onNavigateBack = { navController.popBackStack() })
        }
        composable("page_numbers") {
            PageNumbersScreen(onNavigateBack = { navController.popBackStack() })
        }
        composable("sign") {
            SignScreen(onNavigateBack = { navController.popBackStack() })
        }
        composable("image_to_pdf") {
            ImageToPdfScreen(onNavigateBack = { navController.popBackStack() })
        }
        composable("pdf_to_image") {
            PdfToImageScreen(onNavigateBack = { navController.popBackStack() })
        }
        composable("scan") {
            ScanScreen(onNavigateBack = { navController.popBackStack() })
        }
        composable("ocr") {
            OcrScreen(onNavigateBack = { navController.popBackStack() })
        }
    }
}
