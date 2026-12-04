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
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Translates the pictures of the page the user was browsing: every image on
 * the page is OCR'd and repainted with its translation (see
 * [PictureTranslator]). Tap a page to switch between the translated and the
 * original image. Plain page text is translated by the browser's built-in
 * page translation, reachable from the overflow menu.
 */
class MuseTranslateActivity : AppCompatActivity() {

    companion object {
        private const val EXTRA_URL = "extra_url"

        fun intent(context: Context, url: String): Intent =
            Intent(context, MuseTranslateActivity::class.java).putExtra(EXTRA_URL, url)
    }

    private data class PageItem(val original: Bitmap, val translated: Bitmap?, var showingTranslated: Boolean = true)

    private val pages = mutableListOf<PageItem>()
    private lateinit var adapter: PagesAdapter
    private lateinit var statusText: TextView
    private lateinit var progressBar: ProgressBar

    private fun Context.dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val url = intent.getStringExtra(EXTRA_URL).orEmpty()
        if (url.isEmpty()) {
            finish()
            return
        }

        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(8))
        }
        val title = TextView(this).apply {
            text = "ترجمة صور الصفحة"
            textSize = 18f
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val settingsButton = Button(this).apply {
            text = "الإعدادات"
            setOnClickListener { startActivity(MuseSettingsActivity.intent(this@MuseTranslateActivity)) }
        }
        val closeButton = Button(this).apply {
            text = "إغلاق"
            setOnClickListener { finish() }
        }
        header.addView(title)
        header.addView(settingsButton)
        header.addView(closeButton)

        statusText = TextView(this).apply {
            text = "جاري تحميل الصفحة…"
            setPadding(dp(12), dp(4), dp(12), dp(4))
        }
        progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = true
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val hint = TextView(this).apply {
            text = "اضغط على أي صورة للتبديل بين الترجمة والأصل. لترجمة نص الصفحة نفسه، استخدم زر الترجمة في قائمة المتصفح."
            setPadding(dp(12), dp(4), dp(12), dp(8))
            setTextColor(Color.GRAY)
        }

        val recycler = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@MuseTranslateActivity)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        adapter = PagesAdapter()
        recycler.adapter = adapter

        root.addView(header)
        root.addView(progressBar)
        root.addView(statusText)
        root.addView(hint)
        root.addView(recycler)
        setContentView(root)

        translatePage(url)
    }

    private fun translatePage(url: String) {
        lifecycleScope.launch {
            val html = withContext(Dispatchers.IO) { ImageFetcher.fetchHtml(url) }
            if (html == null) {
                statusText.text = "تعذّر تحميل الصفحة. تحقّق من الاتصال وحاول مجدداً."
                progressBar.visibility = View.GONE
                return@launch
            }
            val imageUrls = ImageFetcher.extractImageUrls(html, url)
            if (imageUrls.isEmpty()) {
                statusText.text = "لا توجد صور في هذه الصفحة."
                progressBar.visibility = View.GONE
                return@launch
            }
            statusText.text = "وجدت ${imageUrls.size} صورة — جاري الترجمة…"
            val source = MusePrefs.sourceLanguage(this@MuseTranslateActivity)
            val target = MusePrefs.targetLanguage(this@MuseTranslateActivity)
            val translatePictures = MusePrefs.pictureTranslationEnabled(this@MuseTranslateActivity)
            var done = 0
            for (imageUrl in imageUrls) {
                val bitmap = withContext(Dispatchers.IO) { ImageFetcher.downloadBitmap(this@MuseTranslateActivity, imageUrl) }
                if (bitmap == null || bitmap.width < 200 || bitmap.height < 200) continue
                val translated = if (translatePictures) {
                    withContext(Dispatchers.IO) {
                        runCatching { PictureTranslator.translateBitmap(this@MuseTranslateActivity, bitmap, source, target) }.getOrNull()
                    }
                } else {
                    null
                }
                pages.add(PageItem(bitmap, translated, showingTranslated = translated != null))
                done++
                withContext(Dispatchers.Main) {
                    adapter.notifyItemInserted(pages.size - 1)
                    statusText.text = "تمت ترجمة $done من ${imageUrls.size} صورة"
                }
            }
            progressBar.visibility = View.GONE
            if (pages.isEmpty()) statusText.text = "لم أجد صوراً قابلة للترجمة في هذه الصفحة."
        }
    }

    private inner class PagesAdapter : RecyclerView.Adapter<PagesAdapter.PageViewHolder>() {

        inner class PageViewHolder(val layout: LinearLayout) : RecyclerView.ViewHolder(layout) {
            val image: ImageView = ImageView(this@MuseTranslateActivity).apply {
                adjustViewBounds = true
                scaleType = ImageView.ScaleType.FIT_CENTER
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            }
            val caption: TextView = TextView(this@MuseTranslateActivity).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(4), 0, dp(16))
                setTextColor(Color.GRAY)
            }

            init {
                layout.orientation = LinearLayout.VERTICAL
                layout.addView(image)
                layout.addView(caption)
            }
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PageViewHolder {
            val layout = LinearLayout(parent.context).apply { orientation = LinearLayout.VERTICAL }
            return PageViewHolder(layout)
        }

        override fun onBindViewHolder(holder: PageViewHolder, position: Int) {
            val item = pages[position]
            holder.image.setImageBitmap(if (item.showingTranslated) item.translated ?: item.original else item.original)
            holder.caption.text = "صفحة ${position + 1} — ${if (item.showingTranslated) "مترجمة، اضغط لعرض الأصل" else "الأصل، اضغط لعرض الترجمة"}"
            holder.image.setOnClickListener {
                item.showingTranslated = !item.showingTranslated
                notifyItemChanged(position)
            }
        }

        override fun getItemCount(): Int = pages.size
    }
}
