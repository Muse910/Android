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
import android.net.Uri
import android.view.View
import android.widget.LinearLayout
import com.duckduckgo.app.browser.menu.TopInContextSection
import com.duckduckgo.codegen.annotations.PriorityKey
import com.duckduckgo.common.ui.view.MenuItemView
import com.duckduckgo.common.ui.view.MenuItemViewSize
import com.duckduckgo.di.scopes.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import javax.inject.Inject
import com.duckduckgo.mobile.android.R as DesignSystemR

/**
 * Muse Browser's rows at the top of the browser overflow menu: translate the
 * pictures of the current page, open the built-in manga reader, and open the
 * translation/reader settings. Mirrors the built-in page-translation menu
 * section; the host menu invokes [onClick] to dismiss itself after a tap.
 */
@ContributesIntoMap(AppScope::class)
@PriorityKey(MuseMenuSection.PRIORITY)
class MuseMenuSection @Inject constructor() : TopInContextSection {

    override fun getView(url: Uri, context: Context, onClick: () -> Unit): View {
        val container = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        container.addView(
            row(context, "ترجمة صور الصفحة", DesignSystemR.drawable.ic_globe_24) {
                onClick()
                context.startActivity(MuseTranslateActivity.intent(context, url.toString()))
            },
        )
        container.addView(
            row(context, "Muse Reader — قارئ المانجا", DesignSystemR.drawable.ic_bookmarks_24) {
                onClick()
                context.startActivity(MuseReaderActivity.intent(context))
            },
        )
        container.addView(
            row(context, "إعدادات الترجمة والقارئ", DesignSystemR.drawable.ic_settings_24) {
                onClick()
                context.startActivity(MuseSettingsActivity.intent(context))
            },
        )
        return container
    }

    private fun row(context: Context, label: String, iconRes: Int, onTap: () -> Unit): View {
        return MenuItemView(context).apply {
            setSize(MenuItemViewSize.MEDIUM)
            label(label)
            setIcon(iconRes)
            setOnClickListener { onTap() }
        }
    }

    companion object {
        const val PRIORITY = 190
    }
}
