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

/**
 * Settings for Muse Browser's translation and reader features.
 * Defaults: detect the source language, translate into Arabic.
 */
object MusePrefs {

    private const val FILE = "muse_browser_prefs"
    private const val KEY_SOURCE_LANG = "source_lang"
    private const val KEY_TARGET_LANG = "target_lang"
    private const val KEY_PICTURE_TRANSLATION = "picture_translation"
    private const val KEY_READER_TRANSLATION = "reader_translation"
    private const val KEY_READER_MODE = "reader_mode"

    const val SOURCE_AUTO = "auto"
    const val TARGET_DEFAULT = "ar"
    const val MODE_STRIP = "strip"
    const val MODE_PAGED = "paged"

    /** BCP-47 codes ML Kit can OCR: latin covers English and Latin-script languages. */
    val SOURCE_LANGUAGES = listOf("auto", "ja", "ko", "zh", "en")
    val SOURCE_LANGUAGE_NAMES = listOf("تلقائي", "يابانية", "كورية", "صينية", "إنجليزية")

    val TARGET_LANGUAGES = listOf("ar", "en", "fr", "es", "de", "tr", "ur", "fa", "id", "ru", "hi", "pt")
    val TARGET_LANGUAGE_NAMES =
        listOf("العربية", "الإنجليزية", "الفرنسية", "الإسبانية", "الألمانية", "التركية", "الأردية", "الفارسية", "الإندونيسية", "الروسية", "الهندية", "البرتغالية")

    fun sourceLanguage(context: Context): String =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(KEY_SOURCE_LANG, SOURCE_AUTO) ?: SOURCE_AUTO

    fun setSourceLanguage(context: Context, code: String) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putString(KEY_SOURCE_LANG, code).apply()
    }

    fun targetLanguage(context: Context): String =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(KEY_TARGET_LANG, TARGET_DEFAULT) ?: TARGET_DEFAULT

    fun setTargetLanguage(context: Context, code: String) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putString(KEY_TARGET_LANG, code).apply()
    }

    fun pictureTranslationEnabled(context: Context): Boolean =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean(KEY_PICTURE_TRANSLATION, true)

    fun setPictureTranslationEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putBoolean(KEY_PICTURE_TRANSLATION, enabled).apply()
    }

    fun readerTranslationEnabled(context: Context): Boolean =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean(KEY_READER_TRANSLATION, true)

    fun setReaderTranslationEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putBoolean(KEY_READER_TRANSLATION, enabled).apply()
    }

    fun readerMode(context: Context): String =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(KEY_READER_MODE, MODE_STRIP) ?: MODE_STRIP

    fun setReaderMode(context: Context, mode: String) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putString(KEY_READER_MODE, mode).apply()
    }
}
