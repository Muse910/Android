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
import android.graphics.BitmapFactory
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Minimal HTTP + image helper for the Translate and Reader features.
 * Uses plain HttpURLConnection so the features do not depend on the app's
 * networking stack. Bitmaps are downscaled on decode and cached on disk.
 */
object ImageFetcher {

    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Mobile Safari/537.36"

    private val memoryCache = object : LruCache<String, Bitmap>(8 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    private val imgSrcPattern = Regex("""<img[^>]*?(?:src|data-src)\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val linkPattern = Regex("""<a\b[^>]*?href\s*=\s*["']([^"']+)["'][^>]*>(.*?)</a>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val titlePattern = Regex("""<title>(.*?)</title>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val tagStripPattern = Regex("""<[^>]+>""")

    private fun sha1(input: String): String {
        val digest = MessageDigest.getInstance("SHA-1").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun cacheFile(context: Context, url: String, suffix: String = ".jpg"): File {
        val dir = File(context.cacheDir, "muse_img").apply { mkdirs() }
        return File(dir, sha1(url) + suffix)
    }

    suspend fun fetchHtml(url: String): String? = withContext(Dispatchers.IO) {
        try {
            val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 20_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept-Language", "en-US,en;q=0.9")
            }
            if (connection.responseCode != HttpURLConnection.HTTP_OK) return@withContext null
            connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (_: Exception) {
            null
        }
    }

    fun resolveUrl(base: String, relative: String): String? {
        return try {
            URL(URL(base), relative).toString()
        } catch (_: Exception) {
            null
        }
    }

    /** Image URLs found in [html], resolved against [baseUrl], icons/logos filtered out. */
    fun extractImageUrls(html: String, baseUrl: String): List<String> {
        val found = linkedSetOf<String>()
        for (match in imgSrcPattern.findAll(html)) {
            val raw = match.groupValues[1].trim()
            if (raw.isEmpty() || raw.startsWith("data:") || raw.endsWith(".svg", ignoreCase = true)) continue
            val lower = raw.lowercase()
            if (listOf("logo", "icon", "favicon", "avatar", "emoji").any { lower.contains(it) }) continue
            val resolved = if (raw.startsWith("http")) raw else resolveUrl(baseUrl, raw) ?: continue
            found.add(resolved)
        }
        return found.toList()
    }

    /** (url, link text) pairs from anchor tags in [html]. */
    fun extractLinks(html: String, baseUrl: String): List<Pair<String, String>> {
        val found = linkedSetOf<Pair<String, String>>()
        for (match in linkPattern.findAll(html)) {
            val rawHref = match.groupValues[1].trim()
            if (rawHref.isEmpty() || rawHref.startsWith("#") || rawHref.startsWith("javascript:")) continue
            val text = decodeEntities(tagStripPattern.replace(match.groupValues[2], " ")).trim().replace(Regex("\\s+"), " ")
            val resolved = if (rawHref.startsWith("http")) rawHref else resolveUrl(baseUrl, rawHref) ?: continue
            found.add(resolved to text)
        }
        return found.toList()
    }

    fun extractTitle(html: String): String? {
        val raw = titlePattern.find(html)?.groupValues?.getOrNull(1) ?: return null
        val clean = decodeEntities(tagStripPattern.replace(raw, " ")).trim()
        if (clean.isEmpty()) return null
        return clean.split(" | ", " - ").firstOrNull { it.isNotBlank() }?.trim() ?: clean
    }

    private fun decodeEntities(text: String): String =
        text.replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'").replace("&lt;", "<")
            .replace("&gt;", ">").replace("&nbsp;", " ")

    /** Downloads and downscales an image, using the disk + memory cache when available. */
    suspend fun downloadBitmap(context: Context, url: String, maxWidth: Int = 1400): Bitmap? = withContext(Dispatchers.IO) {
        memoryCache.get(url)?.let { return@withContext it }
        val file = cacheFile(context, url)
        if (file.exists()) {
            decodeScaled(file, maxWidth)?.let {
                memoryCache.put(url, it)
                return@withContext it
            }
            file.delete()
        }
        try {
            val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 20_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", USER_AGENT)
            }
            if (connection.responseCode != HttpURLConnection.HTTP_OK) return@withContext null
            val bytes = connection.inputStream.use { it.readBytes() }
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            if (options.outWidth <= 0 || options.outHeight <= 0) return@withContext null
            var sample = 1
            while (options.outWidth / sample > maxWidth) sample *= 2
            val decodeOptions = BitmapFactory.Options().apply { inSampleSize = sample }
            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOptions) ?: return@withContext null
            try {
                FileOutputStream(file).use { out -> bitmap.compress(Bitmap.CompressFormat.JPEG, 88, out) }
            } catch (_: Exception) {
            }
            memoryCache.put(url, bitmap)
            bitmap
        } catch (_: Exception) {
            null
        }
    }

    private fun decodeScaled(file: File, maxWidth: Int): Bitmap? {
        return try {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, options)
            if (options.outWidth <= 0) return null
            var sample = 1
            while (options.outWidth / sample > maxWidth) sample *= 2
            BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
        } catch (_: Exception) {
            null
        }
    }
}
