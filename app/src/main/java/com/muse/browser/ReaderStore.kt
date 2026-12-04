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
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * The reader library, kept as one JSON file in internal storage (no database
 * dependency). Downloaded chapters live under filesDir/muse_reader/<manga>/<chapter>/.
 */
object ReaderStore {

    data class Chapter(
        val id: String,
        val title: String,
        val url: String,
        val downloaded: Boolean = false,
        val imageUrls: List<String> = emptyList(),
    )

    data class Manga(
        val id: String,
        val title: String,
        val url: String,
        val chapters: List<Chapter>,
    )

    private const val LIBRARY_FILE = "muse_library.json"

    fun idFor(url: String): String {
        val digest = MessageDigest.getInstance("SHA-1").digest(url.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(16)
    }

    fun load(context: Context): MutableList<Manga> {
        return try {
            val file = File(context.filesDir, LIBRARY_FILE)
            if (!file.exists()) return mutableListOf()
            val root = JSONObject(file.readText())
            val mangas = mutableListOf<Manga>()
            val array = root.optJSONArray("manga") ?: return mutableListOf()
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                val chapters = mutableListOf<Chapter>()
                val chapterArray = obj.optJSONArray("chapters") ?: JSONArray()
                for (j in 0 until chapterArray.length()) {
                    val chapterObj = chapterArray.getJSONObject(j)
                    val urls = mutableListOf<String>()
                    val urlArray = chapterObj.optJSONArray("imageUrls") ?: JSONArray()
                    for (k in 0 until urlArray.length()) urls.add(urlArray.getString(k))
                    chapters.add(
                        Chapter(
                            id = chapterObj.getString("id"),
                            title = chapterObj.getString("title"),
                            url = chapterObj.getString("url"),
                            downloaded = chapterObj.optBoolean("downloaded", false),
                            imageUrls = urls,
                        ),
                    )
                }
                mangas.add(
                    Manga(
                        id = obj.getString("id"),
                        title = obj.getString("title"),
                        url = obj.getString("url"),
                        chapters = chapters,
                    ),
                )
            }
            mangas
        } catch (_: Exception) {
            mutableListOf()
        }
    }

    fun save(context: Context, mangas: List<Manga>) {
        try {
            val root = JSONObject()
            val array = JSONArray()
            for (manga in mangas) {
                val obj = JSONObject()
                    .put("id", manga.id)
                    .put("title", manga.title)
                    .put("url", manga.url)
                val chapterArray = JSONArray()
                for (chapter in manga.chapters) {
                    val urls = JSONArray()
                    chapter.imageUrls.forEach { urls.put(it) }
                    chapterArray.put(
                        JSONObject()
                            .put("id", chapter.id)
                            .put("title", chapter.title)
                            .put("url", chapter.url)
                            .put("downloaded", chapter.downloaded)
                            .put("imageUrls", urls),
                    )
                }
                obj.put("chapters", chapterArray)
                array.put(obj)
            }
            root.put("manga", array)
            File(context.filesDir, LIBRARY_FILE).writeText(root.toString())
        } catch (_: Exception) {
        }
    }

    fun chapterDir(context: Context, mangaId: String, chapterId: String): File =
        File(File(context.filesDir, "muse_reader/$mangaId"), chapterId).apply { mkdirs() }

    fun chapterMetaFile(context: Context, mangaId: String, chapterId: String): File =
        File(chapterDir(context, mangaId, chapterId), "meta.json")
}
