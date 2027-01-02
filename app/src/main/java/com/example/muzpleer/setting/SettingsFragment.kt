package com.example.muzpleer.setting

import androidx.preference.PreferenceFragmentCompat
import android.os.Bundle
import androidx.navigation.fragment.findNavController
import com.example.muzpleer.R


class SettingsFragment : PreferenceFragmentCompat() {

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.preferences, rootKey)
        //пункты, перенесённые из бокового меню: открывают свои экраны (заголовок тулбара ставит MainActivity)
        findPreference<androidx.preference.Preference>("pref_splash_image")?.setOnPreferenceClickListener {
            findNavController().navigate(R.id.splashImageFragment); true
        }
        findPreference<androidx.preference.Preference>("pref_sleep_timer")?.setOnPreferenceClickListener {
            SleepTimerDialog.show(this); true
        }
        findPreference<androidx.preference.Preference>("pref_duplicates")?.setOnPreferenceClickListener {
            findNavController().navigate(R.id.duplicatesFragment); true
        }
        //плейлисты и избранное - в файл и обратно (окна выбора файла и диалоги ведёт MainActivity)
        findPreference<androidx.preference.Preference>("pref_export_data")?.setOnPreferenceClickListener {
            (requireActivity() as com.example.muzpleer.MainActivity).startDataExport(); true
        }
        findPreference<androidx.preference.Preference>("pref_import_data")?.setOnPreferenceClickListener {
            (requireActivity() as com.example.muzpleer.MainActivity).startDataImport(); true
        }
    }

    override fun onResume() {
        super.onResume()
        //коротко показываем, какая картинка выбрана
        val spec = com.example.muzpleer.util.SplashImage.load(requireContext())
        findPreference<androidx.preference.Preference>("pref_splash_image")?.setSummary(
            when (spec.mode) {
                com.example.muzpleer.util.SplashImage.MODE_CUSTOM -> R.string.pref_splash_image_summary_custom
                com.example.muzpleer.util.SplashImage.MODE_BACKGROUND -> R.string.pref_splash_image_summary_background
                else -> R.string.pref_splash_image_summary_default
            }
        )
    }

    override fun onViewCreated(view: android.view.View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        //пока таймер идёт, под заголовком пункта: «Музыка прекратится в чч:мм:сс»
        com.example.muzpleer.util.SleepTimer.remaining.observe(viewLifecycleOwner) { left ->
            val pref = findPreference<androidx.preference.Preference>("pref_sleep_timer")
            val end = com.example.muzpleer.util.SleepTimer.endWall
            pref?.summary = if (left != null && end != null)
                getString(R.string.sleep_timer_summary_active, com.example.muzpleer.util.SleepTimer.formatEnd(end))
            else null
        }
    }
    //так  как нет view, viewLifecycleOwner и Lifecycle.State.RESUMED не работают
}