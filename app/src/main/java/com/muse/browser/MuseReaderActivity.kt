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
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.PagerSnapHelper
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

/**
 * Built-in manga/comic reader: a library of titles added by URL, chapter
 * lists scraped from the title page, long-strip or paged reading, chapter
 * downloads for offline reading, and the same picture translation as the
 * browser (applied to every page while reading, when enabled).
 *
 * Chapter scraping is intentionally generic — it looks for links whose text
 * or address mentions chapters — so it works with many reader sites, and a
 * URL with no chapter list is treated as a single-chapter title.
 */
class MuseReaderActivity : AppCompatActivity() {

    companion object {
        fun intent(context: Context): Intent = Intent(context, MuseReaderActivity::class.java)
    }

    private sealed interface Screen {
        data object Library : Screen
        data class Chapters(val manga: ReaderStore.Manga) : Screen
        data class Reader(val manga: ReaderStore.Manga, val chapter: ReaderStore.Chapter) : Screen
    }

    private var screen: Screen = Screen.Library
    private var library: MutableList<ReaderStore.Manga> = mutableListOf()
    private var loadJob: Job? = null

    private lateinit var headerTitle: TextView
    private lateinit var headerAddButton: Button
    private lateinit var headerSettingsButton: Button
    private lateinit var headerActionButton: Button
    private lateinit var content: LinearLayout
    private lateinit var statusText: TextView
    private lateinit var progressBar: ProgressBar

    private fun Context.dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        library = ReaderStore.load(this)

        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(8))
        }
        headerTitle = TextView(this).apply {
            text = "Muse Reader"
            textSize = 18f
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        headerAddButton = Button(this).apply {
            text = "+ إضافة"
            setOnClickListener { showAddMangaDialog() }
        }
        headerSettingsButton = Button(this).apply {
            text = "الإعدادات"
            setOnClickListener { startActivity(MuseSettingsActivity.intent(this@MuseReaderActivity)) }
        }
        headerActionButton = Button(this).apply {
            visibility = View.GONE
        }
        header.addView(headerTitle)
        header.addView(headerAddButton)
        header.addView(headerSettingsButton)
        header.addView(headerActionButton)

        progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = true
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        statusText = TextView(this).apply {
            setPadding(dp(12), dp(4), dp(12), dp(4))
            setTextColor(Color.GRAY)
        }
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        root.addView(header)
        root.addView(progressBar)
        root.addView(statusText)
        root.addView(content)
        setContentView(root)
        showLibrary()
    }

    override fun onBackPressed() {
        when (screen) {
            is Screen.Library -> super.onBackPressed()
            is Screen.Chapters -> showLibrary()
            is Screen.Reader -> {
                val chapters = screen as Screen.Reader
                showChapters(chapters.manga)
            }
        }
    }

    override fun onDestroy() {
        loadJob?.cancel()
        super.onDestroy()
    }

    // ---- Library ----

    private fun showLibrary() {
        screen = Screen.Library
        headerTitle.text = "Muse Reader"
        headerAddButton.visibility = View.VISIBLE
        headerActionButton.visibility = View.GONE
        statusText.text = if (library.isEmpty()) "مكتبتك فارغة — اضغط \"+ إضافة\" والصق رابط صفحة مانجا." else "${library.size} عنوان في المكتبة"
        progressBar.visibility = View.GONE
        content.removeAllViews()
        val recycler = RecyclerView(this).apply { layoutManager = LinearLayoutManager(this@MuseReaderActivity) }
        recycler.adapter = SimpleListAdapter(
            items = library.map { it.title to "${it.chapters.size} فصل" },
            onClick = { position -> showChapters(library[position]) },
            onDelete = { position ->
                library.removeAt(position)
                ReaderStore.save(this, library)
                showLibrary()
            },
        )
        content.addView(recycler, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    private fun showAddMangaDialog() {
        val input = EditText(this).apply {
            hint = "https://… صفحة المانجا"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        }
        AlertDialog.Builder(this)
            .setTitle("إضافة مانجا")
            .setMessage("الصق رابط صفحة المانجا (صفحة قائمة الفصول).")
            .setView(input)
            .setPositiveButton("إضافة") { _, _ ->
                val url = input.text.toString().trim()
                if (url.isNotEmpty()) addManga(url)
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun addManga(url: String) {
        statusText.text = "جاري جلب قائمة الفصول…"
        progressBar.visibility = View.VISIBLE
        lifecycleScope.launch {
            val html = withContext(Dispatchers.IO) { ImageFetcher.fetchHtml(url) }
            progressBar.visibility = View.GONE
            if (html == null) {
                statusText.text = "تعذّر تحميل الرابط. تحقّق من الاتصال والرابط."
                return@launch
            }
            val title = ImageFetcher.extractTitle(html) ?: run {
                try {
                    java.net.URL(url).host
                } catch (_: Exception) {
                    url
                }
            }
            val chapters = parseChapters(html, url)
            val manga = ReaderStore.Manga(ReaderStore.idFor(url), title, url, chapters)
            val existing = library.indexOfFirst { it.id == manga.id }
            if (existing >= 0) library[existing] = manga else library.add(manga)
            ReaderStore.save(this@MuseReaderActivity, library)
            statusText.text = "تمت إضافة \"$title\" — ${chapters.size} فصل"
            Toast.makeText(this@MuseReaderActivity, "تمت الإضافة: $title", Toast.LENGTH_SHORT).show()
            showLibrary()
        }
    }

    /** Chapter links: anchors whose text or address mentions a chapter/episode. */
    private fun parseChapters(html: String, baseUrl: String): List<ReaderStore.Chapter> {
        val chapterPattern = Regex("""chapter|ch\.?\s*\d|episode|الفصل|الحلقة""", RegexOption.IGNORE_CASE)
        val numberPattern = Regex("""\d+(?:\.\d+)?""")
        val found = linkedMapOf<String, String>()
        for ((href, text) in ImageFetcher.extractLinks(html, baseUrl)) {
            if (chapterPattern.containsMatchIn(text) || chapterPattern.containsMatchIn(href)) {
                found[href] = text.ifBlank { href }
            }
        }
        val sorted = found.entries.sortedBy { (_, text) -> numberPattern.find(text)?.value?.toDoubleOrNull() ?: Double.MAX_VALUE }
        val chapters = sorted.map { (href, text) ->
            ReaderStore.Chapter(ReaderStore.idFor(href), text.take(120), href)
        }
        return chapters.ifEmpty {
            listOf(ReaderStore.Chapter(ReaderStore.idFor(baseUrl), "الفصل 1", baseUrl))
        }
    }

    // ---- Chapters ----

    private fun showChapters(manga: ReaderStore.Manga) {
        screen = Screen.Chapters(manga)
        headerTitle.text = manga.title
        headerAddButton.visibility = View.GONE
        headerActionButton.visibility = View.GONE
        statusText.text = "${manga.chapters.size} فصل"
        progressBar.visibility = View.GONE
        content.removeAllViews()
        val recycler = RecyclerView(this).apply { layoutManager = LinearLayoutManager(this@MuseReaderActivity) }
        recycler.adapter = SimpleListAdapter(
            items = manga.chapters.map { it.title to if (it.downloaded) "تم التحميل ✓ — يعمل دون اتصال" else "اضغط للقراءة" },
            onClick = { position -> showReader(manga, manga.chapters[position]) },
            onDelete = null,
        )
        content.addView(recycler, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    // ---- Reader ----

    private fun showReader(manga: ReaderStore.Manga, chapter: ReaderStore.Chapter) {
        screen = Screen.Reader(manga, chapter)
        loadJob?.cancel()
        headerTitle.text = chapter.title
        headerAddButton.visibility = View.GONE
        headerActionButton.visibility = View.VISIBLE
        headerActionButton.text = if (chapter.downloaded) "تم التحميل ✓" else "تحميل الفصل"
        headerActionButton.setOnClickListener {
            if (!chapter.downloaded) downloadChapter(manga, chapter)
        }
        statusText.text = "جاري تحميل الصفحات…"
        progressBar.visibility = View.VISIBLE
        content.removeAllViews()

        val translateSwitch = SwitchCompat(this).apply {
            text = "ترجمة الصفحات"
            isChecked = MusePrefs.readerTranslationEnabled(this@MuseReaderActivity)
            setOnCheckedChangeListener { _, checked ->
                MusePrefs.setReaderTranslationEnabled(this@MuseReaderActivity, checked)
                showReader(manga, chapter)
            }
        }
        val modeButton = Button(this).apply {
            text = if (MusePrefs.readerMode(this@MuseReaderActivity) == MusePrefs.MODE_PAGED) "صفحات ← شريط" else "شريط ← صفحات"
            setOnClickListener {
                val next = if (MusePrefs.readerMode(this@MuseReaderActivity) == MusePrefs.MODE_PAGED) MusePrefs.MODE_STRIP else MusePrefs.MODE_PAGED
                MusePrefs.setReaderMode(this@MuseReaderActivity, next)
                showReader(manga, chapter)
            }
        }
        val toolbar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(4), dp(12), dp(4))
        }
        toolbar.addView(translateSwitch, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        toolbar.addView(modeButton)

        val recycler = RecyclerView(this)
        val paged = MusePrefs.readerMode(this) == MusePrefs.MODE_PAGED
        recycler.layoutManager = LinearLayoutManager(this, if (paged) LinearLayoutManager.HORIZONTAL else LinearLayoutManager.VERTICAL, false)
        if (paged) PagerSnapHelper().attachToRecyclerView(recycler)
        val pageAdapter = PageAdapter(manga, chapter)
        recycler.adapter = pageAdapter

        content.addView(toolbar)
        content.addView(recycler, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        loadJob = lifecycleScope.launch {
            val imageUrls = withContext(Dispatchers.IO) { resolveChapterImages(manga, chapter) }
            progressBar.visibility = View.GONE
            if (imageUrls.isEmpty()) {
                statusText.text = "لم أجد صوراً في هذه الصفحة."
                return@launch
            }
            statusText.text = "${imageUrls.size} صفحة" + if (MusePrefs.readerTranslationEnabled(this@MuseReaderActivity)) " — الترجمة مفعّلة" else ""
            pageAdapter.setPages(imageUrls)
        }
    }

    /** Image URLs for a chapter: from the download folder when offline, else scraped from the chapter page. */
    private suspend fun resolveChapterImages(manga: ReaderStore.Manga, chapter: ReaderStore.Chapter): List<String> {
        if (chapter.downloaded) {
            val meta = ReaderStore.chapterMetaFile(this, manga.id, chapter.id)
            if (meta.exists()) {
                return try {
                    val urls = mutableListOf<String>()
                    val array = JSONObject(meta.readText()).optJSONArray("images") ?: JSONArray()
                    for (i in 0 until array.length()) urls.add(array.getString(i))
                    urls
                } catch (_: Exception) {
                    emptyList()
                }
            }
        }
        val html = ImageFetcher.fetchHtml(chapter.url) ?: return emptyList()
        return ImageFetcher.extractImageUrls(html, chapter.url)
    }

    private fun downloadChapter(manga: ReaderStore.Manga, chapter: ReaderStore.Chapter) {
        headerActionButton.text = "جاري التحميل…"
        headerActionButton.isEnabled = false
        lifecycleScope.launch {
            val imageUrls = withContext(Dispatchers.IO) { resolveChapterImages(manga, chapter) }
            if (imageUrls.isEmpty()) {
                Toast.makeText(this@MuseReaderActivity, "لم أجد صوراً للتحميل", Toast.LENGTH_SHORT).show()
                headerActionButton.text = "تحميل الفصل"
                headerActionButton.isEnabled = true
                return@launch
            }
            val dir = ReaderStore.chapterDir(this@MuseReaderActivity, manga.id, chapter.id)
            var saved = 0
            for ((index, imageUrl) in imageUrls.withIndex()) {
                val bitmap = withContext(Dispatchers.IO) { ImageFetcher.downloadBitmap(this@MuseReaderActivity, imageUrl) }
                if (bitmap == null || bitmap.width < 250 || bitmap.height < 250) continue
                withContext(Dispatchers.IO) {
                    try {
                        FileOutputStream(File(dir, "img_$index.jpg")).use { out ->
                            bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
                        }
                        saved++
                    } catch (_: Exception) {
                    }
                }
                statusText.text = "تحميل الفصل: $saved / ${imageUrls.size}"
            }
            withContext(Dispatchers.IO) {
                val meta = JSONObject().put("images", JSONArray().apply { imageUrls.forEach { put(it) } })
                ReaderStore.chapterMetaFile(this@MuseReaderActivity, manga.id, chapter.id).writeText(meta.toString())
            }
            val updated = chapter.copy(downloaded = true, imageUrls = imageUrls)
            val mangaIndex = library.indexOfFirst { it.id == manga.id }
            if (mangaIndex >= 0) {
                val chapters = library[mangaIndex].chapters.toMutableList()
                val chapterIndex = chapters.indexOfFirst { it.id == chapter.id }
                if (chapterIndex >= 0) chapters[chapterIndex] = updated
                library[mangaIndex] = library[mangaIndex].copy(chapters = chapters)
                ReaderStore.save(this@MuseReaderActivity, library)
            }
            Toast.makeText(this@MuseReaderActivity, "تم تحميل الفصل ($saved صفحة) — يعمل دون اتصال", Toast.LENGTH_SHORT).show()
            showChapters(library[mangaIndex])
        }
    }

    /** Loads one page bitmap: from the download folder, the cache, or the network, translated when enabled. */
    private suspend fun loadPageBitmap(manga: ReaderStore.Manga, chapter: ReaderStore.Chapter, imageUrl: String, index: Int): Bitmap? {
        val translate = MusePrefs.readerTranslationEnabled(this)
        if (chapter.downloaded) {
            val file = File(ReaderStore.chapterDir(this, manga.id, chapter.id), "img_$index.jpg")
            if (translate) {
                val translatedFile = File(ReaderStore.chapterDir(this, manga.id, chapter.id), "t_$index.jpg")
                if (translatedFile.exists()) return BitmapFactory.decodeFile(translatedFile.absolutePath)
                val original = BitmapFactory.decodeFile(file.absolutePath) ?: return null
                val translated = runCatching {
                    PictureTranslator.translateBitmap(this, original, MusePrefs.sourceLanguage(this), MusePrefs.targetLanguage(this))
                }.getOrNull() ?: return original
                try {
                    FileOutputStream(translatedFile).use { out -> translated.compress(Bitmap.CompressFormat.JPEG, 88, out) }
                } catch (_: Exception) {
                }
                return translated
            }
            return BitmapFactory.decodeFile(file.absolutePath)
        }
        val original = ImageFetcher.downloadBitmap(this, imageUrl, 1080) ?: return null
        if (!translate) return original
        val translatedFile = ImageFetcher.cacheFile(this, imageUrl, "_t.jpg")
        if (translatedFile.exists()) return BitmapFactory.decodeFile(translatedFile.absolutePath)
        val translated = runCatching {
            PictureTranslator.translateBitmap(this, original, MusePrefs.sourceLanguage(this), MusePrefs.targetLanguage(this))
        }.getOrNull() ?: return original
        try {
            FileOutputStream(translatedFile).use { out -> translated.compress(Bitmap.CompressFormat.JPEG, 88, out) }
        } catch (_: Exception) {
        }
        return translated
    }

    private inner class PageAdapter(
        private val manga: ReaderStore.Manga,
        private val chapter: ReaderStore.Chapter,
    ) : RecyclerView.Adapter<PageAdapter.PageViewHolder>() {

        private var pages: List<String> = emptyList()

        fun setPages(urls: List<String>) {
            pages = urls
            notifyDataSetChanged()
        }

        inner class PageViewHolder(val image: ImageView) : RecyclerView.ViewHolder(image) {
            var job: Job? = null
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PageViewHolder {
            val image = ImageView(parent.context).apply {
                adjustViewBounds = true
                scaleType = ImageView.ScaleType.FIT_CENTER
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            }
            return PageViewHolder(image)
        }

        override fun onBindViewHolder(holder: PageViewHolder, position: Int) {
            holder.job?.cancel()
            holder.image.setImageBitmap(null)
            holder.image.setBackgroundColor(Color.LTGRAY)
            val url = pages[position]
            holder.job = lifecycleScope.launch {
                val bitmap = withContext(Dispatchers.IO) { loadPageBitmap(manga, chapter, url, position) }
                if (bitmap == null || bitmap.width < 250 || bitmap.height < 250) return@launch
                if (holder.bindingAdapterPosition == position) {
                    holder.image.setBackgroundColor(Color.TRANSPARENT)
                    holder.image.setImageBitmap(bitmap)
                }
            }
        }

        override fun onViewRecycled(holder: PageViewHolder) {
            holder.job?.cancel()
            holder.image.setImageBitmap(null)
            super.onViewRecycled(holder)
        }

        override fun getItemCount(): Int = pages.size
    }

    /** Two-line text rows with an optional delete button. */
    private inner class SimpleListAdapter(
        private val items: List<Pair<String, String>>,
        private val onClick: (Int) -> Unit,
        private val onDelete: ((Int) -> Unit)?,
    ) : RecyclerView.Adapter<SimpleListAdapter.RowHolder>() {

        inner class RowHolder(val layout: LinearLayout) : RecyclerView.ViewHolder(layout) {
            val title: TextView = TextView(this@MuseReaderActivity).apply {
                textSize = 16f
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            val subtitle: TextView = TextView(this@MuseReaderActivity).apply {
                setTextColor(Color.GRAY)
            }
            val delete: Button? = if (onDelete != null) Button(this@MuseReaderActivity).apply { text = "✕" } else null

            init {
                layout.orientation = LinearLayout.VERTICAL
                layout.setPadding(dp(16), dp(12), dp(16), dp(12))
                val top = LinearLayout(this@MuseReaderActivity).apply { orientation = LinearLayout.HORIZONTAL }
                top.addView(title)
                delete?.let { top.addView(it) }
                layout.addView(top)
                layout.addView(subtitle)
            }
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RowHolder {
            val layout = LinearLayout(parent.context).apply { orientation = LinearLayout.VERTICAL }
            return RowHolder(layout)
        }

        override fun onBindViewHolder(holder: RowHolder, position: Int) {
            holder.title.text = items[position].first
            holder.subtitle.text = items[position].second
            holder.layout.setOnClickListener { onClick(position) }
            holder.delete?.setOnClickListener { onDelete?.invoke(position) }
        }

        override fun getItemCount(): Int = items.size
    }
}
