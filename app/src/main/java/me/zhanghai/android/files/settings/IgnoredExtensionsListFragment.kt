/*
 * Copyright (c) 2026 eetufin92 <eetufin92@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.settings

import android.os.Bundle
import android.widget.EditText
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.preference.Preference
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import me.zhanghai.android.files.R
import me.zhanghai.android.files.ui.PreferenceFragmentCompat
import me.zhanghai.android.files.util.dpToDimensionPixelSize
import me.zhanghai.android.files.util.valueCompat

class IgnoredExtensionsListFragment : PreferenceFragmentCompat() {
    override fun onCreatePreferencesFix(savedInstanceState: Bundle?, rootKey: String?) {}

    override fun onActivityCreated(savedInstanceState: Bundle?) {
        super.onActivityCreated(savedInstanceState)

        val activity = requireActivity() as AppCompatActivity
        activity.setTitle(R.string.settings_remote_file_indexing_ignored_extensions_title)

        Settings.REMOTE_FILE_INDEXING_IGNORED_EXTENSIONS.observe(viewLifecycleOwner) {
            onIgnoredExtensionsChanged(it)
        }
    }

    private fun onIgnoredExtensionsChanged(extensions: Set<String>) {
        var preferenceScreen = preferenceScreen
        val context = requireContext()
        if (preferenceScreen == null) {
            preferenceScreen = preferenceManager.createPreferenceScreen(context)
            setPreferenceScreen(preferenceScreen)
        } else {
            preferenceScreen.removeAll()
        }

        val addPreference = Preference(context).apply {
            title = context.getString(R.string.settings_add_extension)
            setIcon(R.drawable.add_icon_white_24dp)
            setOnPreferenceClickListener {
                showAddExtensionDialog()
                true
            }
        }
        preferenceScreen.addPreference(addPreference)

        for (extension in extensions.sorted()) {
            val preference = Preference(context).apply {
                title = extension
                setOnPreferenceClickListener {
                    showRemoveExtensionDialog(extension)
                    true
                }
            }
            preferenceScreen.addPreference(preference)
        }
    }

    private fun showAddExtensionDialog() {
        val context = requireContext()
        val editText = EditText(context).apply {
            setSingleLine()
        }
        val layout = FrameLayout(context).apply {
            val padding = context.dpToDimensionPixelSize(24)
            setPadding(padding, 0, padding, 0)
            addView(editText)
        }

        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.settings_add_extension_title)
            .setView(layout)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val newExtension = editText.text.toString().trim().removePrefix(".")
                if (newExtension.isNotEmpty()) {
                    val currentExtensions = Settings.REMOTE_FILE_INDEXING_IGNORED_EXTENSIONS.valueCompat
                    Settings.REMOTE_FILE_INDEXING_IGNORED_EXTENSIONS.putValue(currentExtensions + newExtension)
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showRemoveExtensionDialog(extension: String) {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.settings_remove_extension_title)
            .setMessage(getString(R.string.settings_remove_extension_message, extension))
            .setPositiveButton(R.string.delete) { _, _ ->
                val currentExtensions = Settings.REMOTE_FILE_INDEXING_IGNORED_EXTENSIONS.valueCompat
                Settings.REMOTE_FILE_INDEXING_IGNORED_EXTENSIONS.putValue(currentExtensions - extension)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }
}
