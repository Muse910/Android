/*
 * Copyright (c) 2026 Muse Browser
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.muse.browser

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import com.google.android.gms.tasks.Task
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.max
import kotlin.math.min

/**
 * On-device picture translation, Ascent-style: OCR the text drawn inside an
 * image, translate it, and paint the translation back over the original text.
 *
 * Uses ML Kit Text Recognition (script-specific recognizers for Japanese,
 * Korean and Chinese) and ML Kit Translation. Models are downloaded once by
 * Play services; when a model is missing or on-device translation fails, the
 * free online endpoint in [OnlineTranslator] is used instead.
 */
object PictureTranslator {

    private data class OcrBlock(val text: String, val rect: Rect)

    private const val MAX_OCR_DIMENSION = 1600

    private suspend fun <T> Task<T>.awaitTask(): T = suspendCancellableCoroutine { cont ->
        addOnSuccessListener { cont.resume(it) }
        addOnFailureListener { cont.resumeWithException(it) }
        addOnCanceledListener { cont.cancel() }
    }

    private fun recognizerFor(language: String): TextRecognizer = when (language) {
        "ja" -> TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build())
        "ko" -> TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build())
        "zh" -> TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
        else -> TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    /** Identifies the language of [text]; null when it cannot be determined. */
    private suspend fun identifyLanguage(text: String): String? {
        return try {
            val sample = text.take(400)
            val code = LanguageIdentification.getClient().identifyLanguage(sample).awaitTask()
            if (code == "und") null else code
        } catch (_: Exception) {
            null
        }
    }

    /** Translates plain text. Returns null when no translation could be produced. */
    suspend fun translateText(context: Context, text: String, sourceLang: String, targetLang: String): String? {
        if (text.isBlank()) return text
        val source = if (sourceLang == MusePrefs.SOURCE_AUTO) {
            identifyLanguage(text) ?: return OnlineTranslator.translate(text, sourceLang, targetLang)
        } else {
            sourceLang
        }
        if (source == targetLang) return text
        val sourceTag = TranslateLanguage.fromLanguageTag(source) ?: return OnlineTranslator.translate(text, source, targetLang)
        val targetTag = TranslateLanguage.fromLanguageTag(targetLang) ?: return null
        return try {
            val options = TranslatorOptions.Builder()
                .setSourceLanguage(sourceTag)
                .setTargetLanguage(targetTag)
                .build()
            val translator = Translation.getClient(options)
            try {
                translator.downloadModelIfNeeded(DownloadConditions.Builder().build()).awaitTask()
                translator.translate(text).awaitTask()
            } finally {
                translator.close()
            }
        } catch (_: Exception) {
            OnlineTranslator.translate(text, source, targetLang)
        }
    }

    private suspend fun recognizeBlocks(bitmap: Bitmap, sourceLang: String): List<OcrBlock> {
        // First pass with the Latin recognizer; if auto-detect is on and the
        // text turns out to be Japanese/Korean/Chinese, re-run with the
        // script-specific recognizer, which reads those scripts far better.
        val first = recognizeWith(bitmap, recognizerFor("en"))
        if (sourceLang != MusePrefs.SOURCE_AUTO) {
            return if (sourceLang in listOf("ja", "ko", "zh")) recognizeWith(bitmap, recognizerFor(sourceLang)) else first
        }
        val sample = first.joinToString(" ") { it.text }.take(400)
        val detected = identifyLanguage(sample)
        return if (detected in listOf("ja", "ko", "zh")) recognizeWith(bitmap, recognizerFor(detected!!)) else first
    }

    private suspend fun recognizeWith(bitmap: Bitmap, recognizer: TextRecognizer): List<OcrBlock> {
        return try {
            val result = recognizer.process(InputImage.fromBitmap(bitmap, 0)).awaitTask()
            result.textBlocks.mapNotNull { block ->
                val box = block.boundingBox
                if (block.text.isBlank() || box == null) null else OcrBlock(block.text.trim(), box)
            }
        } catch (_: Exception) {
            emptyList()
        } finally {
            try {
                recognizer.close()
            } catch (_: Exception) {
            }
        }
    }

    /**
     * Returns a copy of [bitmap] with every detected text block replaced by
     * its translation. When nothing is detected, or translation is disabled,
     * the (possibly downscaled) bitmap is returned unchanged.
     */
    suspend fun translateBitmap(context: Context, bitmap: Bitmap, sourceLang: String, targetLang: String): Bitmap {
        val scale = min(1f, MAX_OCR_DIMENSION / max(bitmap.width, bitmap.height).toFloat())
        val working = if (scale < 1f) {
            Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).toInt(), (bitmap.height * scale).toInt(), true)
        } else {
            bitmap
        }
        val blocks = recognizeBlocks(working, sourceLang)
        if (blocks.isEmpty()) return working
        val out = working.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(out)
        for (block in blocks) {
            val translated = translateText(context, block.text, sourceLang, targetLang) ?: continue
            if (translated.isBlank() || translated == block.text) continue
            paintTranslatedBlock(canvas, working, block, translated)
        }
        return out
    }

    private fun paintTranslatedBlock(canvas: Canvas, bitmap: Bitmap, block: OcrBlock, translated: String) {
        val rect = block.rect
        // Sample the background colour from the block corners so the repaint
        // blends with the speech bubble or panel behind the text.
        val bg = sampleBackground(bitmap, rect)
        val luminance = 0.299 * Color.red(bg) + 0.587 * Color.green(bg) + 0.114 * Color.blue(bg)
        val textColor = if (luminance > 128) Color.BLACK else Color.WHITE

        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = bg
            style = Paint.Style.FILL
        }
        val pad = 2f
        canvas.drawRoundRect(
            RectF(rect.left - pad, rect.top - pad, rect.right + pad, rect.bottom + pad),
            6f,
            6f,
            paint,
        )

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textColor
            textAlign = Paint.Align.CENTER
        }
        // Shrink the text until the wrapped lines fit inside the box.
        var textSize = rect.height() * 0.62f
        var lines = wrapText(translated, textPaint.apply { this.textSize = textSize }, (rect.width() * 0.94f))
        while (textSize > 10f && lines.size * textSize * 1.15f > rect.height() * 0.96f) {
            textSize *= 0.85f
            lines = wrapText(translated, textPaint.apply { this.textSize = textSize }, (rect.width() * 0.94f))
        }
        textPaint.textSize = textSize
        val lineHeight = textSize * 1.15f
        val totalHeight = lines.size * lineHeight
        var y = rect.centerY() - totalHeight / 2f + textSize * 0.85f
        for (line in lines) {
            canvas.drawText(line, rect.centerX().toFloat(), y, textPaint)
            y += lineHeight
        }
    }

    private fun sampleBackground(bitmap: Bitmap, rect: Rect): Int {
        val points = listOf(
            rect.left + 2 to rect.top + 2,
            rect.right - 3 to rect.top + 2,
            rect.left + 2 to rect.bottom - 3,
            rect.right - 3 to rect.bottom - 3,
            rect.centerX() to rect.top + 2,
        )
        var r = 0
        var g = 0
        var b = 0
        var count = 0
        for ((x, y) in points) {
            if (x in 0 until bitmap.width && y in 0 until bitmap.height) {
                val pixel = bitmap.getPixel(x, y)
                r += Color.red(pixel)
                g += Color.green(pixel)
                b += Color.blue(pixel)
                count++
            }
        }
        if (count == 0) return Color.WHITE
        return Color.rgb(r / count, g / count, b / count)
    }

    private fun wrapText(text: String, paint: Paint, maxWidth: Float): List<String> {
        val words = text.split(" ").filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        val lines = mutableListOf<String>()
        var current = StringBuilder()
        for (word in words) {
            val candidate = if (current.isEmpty()) word else "$current $word"
            if (paint.measureText(candidate) <= maxWidth || current.isEmpty()) {
                current = StringBuilder(candidate)
            } else {
                lines.add(current.toString())
                current = StringBuilder(word)
            }
        }
        if (current.isNotEmpty()) lines.add(current.toString())
        return lines
    }
}
