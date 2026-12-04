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

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Free online translation fallback, used only when the on-device ML Kit model
 * is unavailable (no Play services, model download failed, or the language
 * pair is unsupported on-device). Calls the public Google Translate web
 * endpoint, which needs no API key. Returns null on any failure so callers
 * can keep the original text.
 */
object OnlineTranslator {

    suspend fun translate(text: String, sourceLang: String, targetLang: String): String? = withContext(Dispatchers.IO) {
        try {
            val sl = if (sourceLang == MusePrefs.SOURCE_AUTO) "auto" else sourceLang
            val encoded = URLEncoder.encode(text, "UTF-8")
            val endpoint =
                "https://translate.googleapis.com/translate_a/single?client=gtx&sl=$sl&tl=$targetLang&dt=t&q=$encoded"
            val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 10_000
                setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/126.0 Mobile Safari/537.36")
            }
            if (connection.responseCode != HttpURLConnection.HTTP_OK) return@withContext null
            val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            // Response shape: [[["translated","original",null,null,...]],...]
            val sentences = JSONArray(body).optJSONArray(0) ?: return@withContext null
            val out = StringBuilder()
            for (i in 0 until sentences.length()) {
                out.append(sentences.optJSONArray(i)?.optString(0) ?: "")
            }
            out.toString().ifBlank { null }
        } catch (_: Exception) {
            null
        }
    }
}
