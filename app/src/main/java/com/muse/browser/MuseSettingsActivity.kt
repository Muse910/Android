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
import android.graphics.Color
import android.os.Bundle
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat

/** Settings for picture translation and the built-in manga reader. */
class MuseSettingsActivity : AppCompatActivity() {

    companion object {
        fun intent(context: Context): Intent = Intent(context, MuseSettingsActivity::class.java)
    }

    private fun Context.dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = ScrollView(this)
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(20))
        }

        val title = TextView(this).apply {
            text = "إعدادات الترجمة والقارئ"
            textSize = 20f
            setPadding(0, 0, 0, dp(16))
        }
        column.addView(title)

        column.addView(label("لغة المصدر (لغة المانجا)"))
        val sourceSpinner = spinner(MusePrefs.SOURCE_LANGUAGE_NAMES, MusePrefs.SOURCE_LANGUAGES.indexOf(MusePrefs.sourceLanguage(this))) { position ->
            MusePrefs.setSourceLanguage(this, MusePrefs.SOURCE_LANGUAGES[position])
        }
        column.addView(sourceSpinner)

        column.addView(label("الترجمة إلى"))
        val targetSpinner = spinner(MusePrefs.TARGET_LANGUAGE_NAMES, MusePrefs.TARGET_LANGUAGES.indexOf(MusePrefs.targetLanguage(this))) { position ->
            MusePrefs.setTargetLanguage(this, MusePrefs.TARGET_LANGUAGES[position])
        }
        column.addView(targetSpinner)

        val pictureSwitch = SwitchCompat(this).apply {
            text = "ترجمة النص داخل الصور"
            isChecked = MusePrefs.pictureTranslationEnabled(this@MuseSettingsActivity)
            setOnCheckedChangeListener { _, checked -> MusePrefs.setPictureTranslationEnabled(this@MuseSettingsActivity, checked) }
            setPadding(0, dp(16), 0, dp(8))
        }
        column.addView(pictureSwitch)

        val readerSwitch = SwitchCompat(this).apply {
            text = "ترجمة صفحات القارئ تلقائياً"
            isChecked = MusePrefs.readerTranslationEnabled(this@MuseSettingsActivity)
            setOnCheckedChangeListener { _, checked -> MusePrefs.setReaderTranslationEnabled(this@MuseSettingsActivity, checked) }
            setPadding(0, 0, 0, dp(8))
        }
        column.addView(readerSwitch)

        column.addView(label("طريقة القراءة"))
        val modeNames = listOf("شريط طويل", "صفحة صفحة")
        val modeValues = listOf(MusePrefs.MODE_STRIP, MusePrefs.MODE_PAGED)
        val modeSpinner = spinner(modeNames, modeValues.indexOf(MusePrefs.readerMode(this))) { position ->
            MusePrefs.setReaderMode(this, modeValues[position])
        }
        column.addView(modeSpinner)

        val note = TextView(this).apply {
            text = "الترجمة تعمل على الجهاز بنماذج ML Kit (ياباني/كوري/صيني/إنجليزي ← عربي وغيرها). تُنزَّل النماذج مرة واحدة عند أول استخدام وتحتاج اتصالاً بالإنترنت حينها؛ وإن تعذّر ذلك تُستخدم خدمة ترجمة مجانية على الإنترنت."
            setTextColor(Color.GRAY)
            setPadding(0, dp(16), 0, dp(16))
        }
        column.addView(note)

        val backButton = Button(this).apply {
            text = "رجوع"
            setOnClickListener { finish() }
        }
        column.addView(backButton)

        root.addView(column)
        setContentView(root)
    }

    private fun label(text: String): TextView = TextView(this).apply {
        this.text = text
        textSize = 16f
        setPadding(0, dp(12), 0, dp(4))
    }

    private fun spinner(entries: List<String>, selected: Int, onSelect: (Int) -> Unit): Spinner {
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, entries).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
        return Spinner(this).apply {
            this.adapter = adapter
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            setSelection(maxOf(0, selected))
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: AdapterView<*>, view: android.view.View?, position: Int, id: Long) = onSelect(position)
                override fun onNothingSelected(parent: AdapterView<*>) = Unit
            }
        }
    }
}
