/*
 * Copyright (c) 2026 eetufin92 <eetufin92@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.settings

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.AppDatabase
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.ui.PreferenceFragmentCompat
import me.zhanghai.android.files.util.valueCompat

class SearchCacheDatabasesListFragment : PreferenceFragmentCompat() {
    override fun onCreatePreferencesFix(savedInstanceState: Bundle?, rootKey: String?) {}

    override fun onActivityCreated(savedInstanceState: Bundle?) {
        super.onActivityCreated(savedInstanceState)

        val activity = requireActivity() as AppCompatActivity
        activity.setTitle(R.string.settings_manage_search_caches_title)

        loadDatabases()
    }

    private fun loadDatabases() {
        val context = requireContext()
        lifecycleScope.launch {
            val storages = Settings.STORAGES.valueCompat
            val databases = mutableListOf<SearchCacheDatabasePreference>()

            withContext(Dispatchers.IO) {
                for (storage in storages) {
                    val id = storage.id
                    val dbFile = application.getDatabasePath("materialfiles_cache_$id.db")
                    if (dbFile.exists()) {
                        val count = AppDatabase.getInstance(id).fileCacheDao().getCount()
                        databases.add(
                            SearchCacheDatabasePreference(
                                context,
                                id,
                                storage.getName(context),
                                count
                            ) { pref ->
                                showClearDialog(pref)
                            }
                        )
                    }
                }
            }

            rebuildPreferences(databases)
        }
    }

    private fun rebuildPreferences(databases: List<SearchCacheDatabasePreference>) {
        var preferenceScreen = preferenceScreen
        val context = requireContext()
        if (preferenceScreen == null) {
            preferenceScreen = preferenceManager.createPreferenceScreen(context)
            setPreferenceScreen(preferenceScreen)
        } else {
            preferenceScreen.removeAll()
        }

        if (databases.isEmpty()) {
            val emptyPref = androidx.preference.Preference(context).apply {
                summary = getString(R.string.settings_manage_search_caches_empty)
                isSelectable = false
            }
            preferenceScreen.addPreference(emptyPref)
        } else {
            for (pref in databases) {
                preferenceScreen.addPreference(pref)
            }
        }
    }

    private fun showClearDialog(preference: SearchCacheDatabasePreference) {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.settings_clear_index_title)
            .setMessage(getString(R.string.settings_clear_index_message, preference.serverName))
            .setPositiveButton(R.string.delete) { _, _ ->
                lifecycleScope.launch {
                    withContext(Dispatchers.IO) {
                        AppDatabase.deleteDatabase(preference.serverId)
                    }
                    loadDatabases() // Reload the list
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }
}
