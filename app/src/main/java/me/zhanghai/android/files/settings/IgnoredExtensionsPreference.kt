/*
 * Copyright (c) 2026 eetufin92 <eetufin92@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.settings

import android.content.Context
import android.util.AttributeSet
import androidx.annotation.AttrRes
import androidx.annotation.StyleRes
import androidx.lifecycle.Observer
import androidx.preference.Preference
import me.zhanghai.android.files.R
import me.zhanghai.android.files.util.createIntent

class IgnoredExtensionsPreference : Preference {
    private val observer = Observer<Set<String>> { onIgnoredExtensionsChanged(it) }

    constructor(context: Context) : super(context)

    constructor(context: Context, attrs: AttributeSet?) : super(context, attrs)

    constructor(context: Context, attrs: AttributeSet?, @AttrRes defStyleAttr: Int) : super(
        context, attrs, defStyleAttr
    )

    constructor(
        context: Context,
        attrs: AttributeSet?,
        @AttrRes defStyleAttr: Int,
        @StyleRes defStyleRes: Int
    ) : super(context, attrs, defStyleAttr, defStyleRes)

    init {
        isPersistent = false
    }

    override fun onAttached() {
        super.onAttached()
        Settings.REMOTE_FILE_INDEXING_IGNORED_EXTENSIONS.observeForever(observer)
    }

    override fun onDetached() {
        super.onDetached()
        Settings.REMOTE_FILE_INDEXING_IGNORED_EXTENSIONS.removeObserver(observer)
    }

    private fun onIgnoredExtensionsChanged(extensions: Set<String>) {
        summary = if (extensions.isNotEmpty()) {
            extensions.sorted().joinToString(", ")
        } else {
            context.getString(R.string.settings_remote_file_indexing_ignored_extensions_empty)
        }
    }

    override fun onClick() {
        context.startActivity(IgnoredExtensionsListActivity::class.createIntent())
    }
}
