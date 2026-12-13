package com.aiworker.app.studio

import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper

/** Temporary probe: confirms Phase 2 libraries resolve and compile. */
internal object DepsProbe {
    fun touch(): List<Any> = listOf(
        Segmentation::class.java, SelfieSegmenterOptions.Builder().setDetectorMode(SelfieSegmenterOptions.SINGLE_IMAGE_MODE).build(),
        SubjectSegmentation::class.java, SubjectSegmenterOptions.Builder().enableForegroundConfidenceMask().build(),
        TextRecognition::class.java, TextRecognizerOptions.DEFAULT_OPTIONS, DevanagariTextRecognizerOptions.Builder().build(),
        PDFBoxResourceLoader::class.java, PDDocument::class.java, PDFTextStripper::class.java
    )
}
