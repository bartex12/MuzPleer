package com.example.muzpleer.ui.equalizer

import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.fragment.app.Fragment
import com.example.muzpleer.R
import com.example.muzpleer.audio.EqualizerManager
import com.example.muzpleer.databinding.FragmentEqualizerBinding
import com.example.muzpleer.ui.view.VerticalSliderView
import com.example.muzpleer.util.accentColor
import com.example.muzpleer.util.panelLightColor
import com.google.android.material.chip.Chip
import org.koin.android.ext.android.inject

/** Экран «Эквалайзер»: включение, пресеты, полосы, бас и объём. Все изменения сразу слышны. */
class EqualizerFragment : Fragment() {

    private var _binding: FragmentEqualizerBinding? = null
    private val binding get() = _binding!!
    private val eq: EqualizerManager by inject()

    private val sliders = mutableListOf<VerticalSliderView>()
    private val dbLabels = mutableListOf<TextView>()
    private val presetChips = mutableListOf<Chip>() // последний элемент - «Свой»

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentEqualizerBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        if (!eq.available) {
            binding.eqContent.visibility = View.GONE
            binding.tvUnavailable.visibility = View.VISIBLE
            return
        }
        val accent = requireContext().accentColor()
        binding.swEnabled.isChecked = eq.enabled
        binding.swEnabled.trackTintList = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(accent, Color.argb(120, 255, 255, 255))
        )
        binding.swEnabled.thumbTintList = ColorStateList.valueOf(Color.WHITE)
        binding.swEnabled.setOnCheckedChangeListener { _, on -> eq.setEnabled(on); updateEnabledLook() }

        buildPresetChips()
        buildBands()
        setupSeek(binding.sbBass, binding.tvBass, eq.bassSupported, { eq.bass }, { eq.setBass(it) }) {
            getString(R.string.eq_bass, it / 10)
        }
        setupSeek(binding.sbVirtualizer, binding.tvVirtualizer, eq.virtualizerSupported,
            { eq.virtualizerStrength }, { eq.setVirtualizer(it) }) {
            getString(R.string.eq_virtualizer, it / 10)
        }
        binding.btnReset.backgroundTintList = ColorStateList.valueOf(requireContext().panelLightColor())
        binding.btnReset.setOnClickListener {
            eq.reset()
            refreshAll()
        }
        updateEnabledLook()
    }

    private fun chipColors(): ColorStateList = ColorStateList(
        arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
        intArrayOf(requireContext().accentColor(), requireContext().panelLightColor())
    )

    private fun buildPresetChips() {
        binding.chipsPresets.removeAllViews()
        presetChips.clear()
        val names = eq.presetNames.map { translate(it) } + getString(R.string.eq_custom)
        for ((i, name) in names.withIndex()) {
            val chip = Chip(requireContext()).apply {
                text = name
                isCheckable = true
                isCheckedIconVisible = false
                chipBackgroundColor = chipColors()
                setTextColor(Color.WHITE)
                chipStrokeColor = ColorStateList.valueOf(Color.WHITE)
                chipStrokeWidth = resources.displayMetrics.density
                setOnClickListener {
                    //«Свой» - не пресет: просто оставляем полосы как есть
                    if (i < eq.presetNames.size) { eq.setPreset(i); refreshAll() } else refreshAll()
                }
            }
            presetChips.add(chip)
            binding.chipsPresets.addView(chip)
        }
        markPreset()
    }

    private fun markPreset() {
        val idx = if (eq.preset in eq.presetNames.indices) eq.preset else presetChips.size - 1
        presetChips.forEachIndexed { i, c -> c.isChecked = i == idx }
    }

    private fun buildBands() {
        val c = binding.bandsContainer
        c.removeAllViews()
        sliders.clear(); dbLabels.clear()
        val levels = eq.currentLevels()
        for (b in 0 until eq.bandCount) {
            val col = LinearLayout(requireContext()).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
            }
            val db = label(14f)
            val slider = VerticalSliderView(requireContext()).apply {
                min = eq.minLevel; max = eq.maxLevel
                value = levels.getOrElse(b) { 0 }
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
                onChange = { v ->
                    eq.setBandLevel(b, v)
                    db.text = dbText(v)
                    markPreset()
                }
            }
            db.text = dbText(slider.value)
            val hz = eq.centerFreqsHz.getOrElse(b) { 0 }
            col.addView(db)
            col.addView(slider)
            col.addView(label(12f).apply { text = if (hz >= 1000) "${hz / 1000f} кГц".replace(".0 ", " ") else "$hz Гц" })
            c.addView(col)
            sliders.add(slider); dbLabels.add(db)
        }
    }

    private fun label(sp: Float) = TextView(requireContext()).apply {
        setTextColor(Color.WHITE)
        textSize = sp
        gravity = Gravity.CENTER
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = 4; bottomMargin = 4 }
    }

    private fun dbText(mb: Int): String {
        val db = mb / 100
        return if (db > 0) "+$db" else "$db"
    }

    private fun refreshAll() {
        val levels = eq.currentLevels()
        sliders.forEachIndexed { i, s -> s.value = levels.getOrElse(i) { 0 }; dbLabels[i].text = dbText(s.value) }
        markPreset()
        binding.sbBass.progress = eq.bass
        binding.sbVirtualizer.progress = eq.virtualizerStrength
        binding.tvBass.text = getString(R.string.eq_bass, eq.bass / 10)
        binding.tvVirtualizer.text = getString(R.string.eq_virtualizer, eq.virtualizerStrength / 10)
    }

    private fun setupSeek(
        bar: SeekBar, label: TextView, supported: Boolean,
        get: () -> Int, set: (Int) -> Unit, text: (Int) -> String
    ) {
        if (!supported) {
            bar.visibility = View.GONE; label.visibility = View.GONE
            return
        }
        val accent = requireContext().accentColor()
        bar.progressTintList = ColorStateList.valueOf(accent)
        bar.thumbTintList = ColorStateList.valueOf(accent)
        bar.progress = get()
        label.text = text(get())
        bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                set(progress)
                label.text = text(progress)
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
    }

    //приглушаем органы управления, пока эквалайзер выключен (менять можно, звук не меняется)
    private fun updateEnabledLook() {
        val a = if (eq.enabled) 1f else 0.5f
        binding.chipsPresets.alpha = a
        binding.bandsContainer.alpha = a
        binding.sbBass.alpha = a
        binding.sbVirtualizer.alpha = a
    }

    private fun translate(name: String) = when (name) {
        "Normal" -> "Обычный"
        "Classical" -> "Классика"
        "Dance" -> "Танцы"
        "Flat" -> "Ровный"
        "Folk" -> "Фолк"
        "Heavy Metal" -> "Метал"
        "Hip Hop" -> "Хип-хоп"
        "Jazz" -> "Джаз"
        "Pop" -> "Поп"
        "Rock" -> "Рок"
        "FX Booster" -> "Усиление эффектов"
        else -> name
    }

    override fun onDestroyView() {
        sliders.clear(); dbLabels.clear(); presetChips.clear()
        _binding = null
        super.onDestroyView()
    }
}
