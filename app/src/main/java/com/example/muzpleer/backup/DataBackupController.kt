package com.example.muzpleer.backup

import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.example.muzpleer.R
import com.example.muzpleer.backup.DataBackupManager.BackupData
import com.example.muzpleer.backup.DataBackupManager.BackupFormatException
import com.example.muzpleer.backup.DataBackupManager.ImportMode
import com.example.muzpleer.backup.DataBackupManager.ImportResult
import kotlinx.coroutines.launch
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Пункты шторки «Сохранить данные в файл» и «Загрузить данные из файла»: выбор файла, диалоги и итог.
 * Создаётся при создании активности (до её запуска), потому что регистрирует обработчики выбора файла.
 * [onImported] вызывается после загрузки, чтобы активность обновила списки.
 */
class DataBackupController(
    private val activity: AppCompatActivity,
    private val onImported: (result: ImportResult, mode: ImportMode) -> Unit
) : KoinComponent {

    private val manager: DataBackupManager by inject()

    private val exportLauncher = activity.registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri -> if (uri != null) doExport(uri) }

    private val importLauncher = activity.registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) doRead(uri) }

    fun startExport() {
        val date = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        exportLauncher.launch("muzpleer_data_$date.json")
    }

    fun startImport() {
        activity.lifecycleScope.launch {
            if (manager.libraryIsEmpty()) {
                //песни из файла ищутся среди найденных на телефоне, пока список пуст - искать нечего
                AlertDialog.Builder(activity)
                    .setTitle(R.string.backup_import_title)
                    .setMessage(R.string.backup_library_empty)
                    .setPositiveButton(android.R.string.ok, null)
                    .show()
            } else {
                importLauncher.launch(arrayOf("*/*"))
            }
        }
    }

    private fun doExport(uri: android.net.Uri) {
        activity.lifecycleScope.launch {
            try {
                val (playlists, favorites) = manager.export(uri)
                toast(activity.getString(R.string.backup_saved, playlists, favorites))
            } catch (e: Exception) {
                toast(activity.getString(R.string.backup_save_failed))
            }
        }
    }

    private fun doRead(uri: android.net.Uri) {
        activity.lifecycleScope.launch {
            try {
                showModeDialog(manager.read(uri))
            } catch (e: BackupFormatException) {
                toast(e.message ?: activity.getString(R.string.backup_read_failed))
            } catch (e: Exception) {
                toast(activity.getString(R.string.backup_read_failed))
            }
        }
    }

    private fun showModeDialog(data: BackupData) {
        AlertDialog.Builder(activity)
            .setTitle(R.string.backup_import_title)
            .setMessage(activity.getString(R.string.backup_mode_message, data.playlists.size, data.songsInPlaylists, data.favorites.size))
            .setPositiveButton(R.string.backup_mode_add) { _, _ -> doImport(data, ImportMode.ADD) }
            .setNeutralButton(R.string.backup_mode_replace) { _, _ -> confirmReplace(data) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun confirmReplace(data: BackupData) {
        AlertDialog.Builder(activity)
            .setTitle(R.string.backup_mode_replace)
            .setMessage(R.string.backup_replace_confirm)
            .setPositiveButton(R.string.backup_mode_replace) { _, _ -> doImport(data, ImportMode.REPLACE) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun doImport(data: BackupData, mode: ImportMode) {
        activity.lifecycleScope.launch {
            try {
                val result = manager.import(data, mode)
                onImported(result, mode)
                showResult(result)
            } catch (e: Exception) {
                toast(activity.getString(R.string.backup_import_failed))
            }
        }
    }

    private fun showResult(r: ImportResult) {
        val lines = mutableListOf<String>()
        lines.add(activity.getString(R.string.backup_result_playlists, r.playlistsCreated))
        if (r.playlistsMerged > 0) lines.add(activity.getString(R.string.backup_result_merged, r.playlistsMerged))
        lines.add(activity.getString(R.string.backup_result_songs, r.songsAdded))
        lines.add(activity.getString(R.string.backup_result_favorites, r.favoritesAdded))
        if (r.missing.isNotEmpty()) {
            lines.add("")
            lines.add(activity.getString(R.string.backup_result_missing, r.missing.size))
            r.missing.take(MAX_MISSING_SHOWN).forEach { lines.add("• $it") }
            if (r.missing.size > MAX_MISSING_SHOWN) {
                lines.add(activity.getString(R.string.backup_result_more, r.missing.size - MAX_MISSING_SHOWN))
            }
        }
        AlertDialog.Builder(activity)
            .setTitle(R.string.backup_result_title)
            .setMessage(lines.joinToString("\n"))
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    private fun toast(text: String) = Toast.makeText(activity, text, Toast.LENGTH_LONG).show()

    private companion object {
        const val MAX_MISSING_SHOWN = 10
    }
}
