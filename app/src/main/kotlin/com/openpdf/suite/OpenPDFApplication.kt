package com.openpdf.suite

import android.app.Application
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader

class OpenPDFApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        PDFBoxResourceLoader.init(applicationContext)
    }
}
