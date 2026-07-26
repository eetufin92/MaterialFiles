/*
 * Copyright (c) 2026 eetufin92 <eetufin92@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.settings

import android.content.Context
import android.widget.Button
import androidx.preference.Preference
import androidx.preference.PreferenceViewHolder
import me.zhanghai.android.files.R

class SearchCacheDatabasePreference(
    context: Context,
    val serverId: Long,
    val serverName: String,
    val rowCount: Int,
    private val onClearClicked: (SearchCacheDatabasePreference) -> Unit
) : Preference(context) {

    init {
        title = serverName
        summary = "$rowCount distinct items"
        widgetLayoutResource = R.layout.preference_widget_clear_index
        isSelectable = false
    }

    override fun onBindViewHolder(holder: PreferenceViewHolder) {
        super.onBindViewHolder(holder)
        val clearButton = holder.findViewById(R.id.clear_button) as? Button
        clearButton?.setOnClickListener {
            onClearClicked(this)
        }
    }
}
