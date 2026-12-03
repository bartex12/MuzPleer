package com.example.muzpleer.ui.equalizer

import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.fragment.app.Fragment
import com.example.muzpleer.MainActivity
import com.example.muzpleer.R
import com.example.muzpleer.audio.EqualizerManager
import com.example.muzpleer.databinding.FragmentEqualizerBinding
import com.example.muzpleer.ui.view.KnobView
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
    private val presetChips = mutableListOf<Chip>() // первый элемент - «Свой»
    //заголовок экрана, с которого пришли (список, плеер...): вернём его при уходе
    private var previousTitle = ""

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentEqualizerBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        if (previousTitle.isEmpty()) previousTitle = (activity as? MainActivity)?.getCurrentTitle() ?: ""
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
        setupKnob(binding.colBass, binding.knobBass, eq.bassSupported, eq.bass) { eq.setBass(it) }
        setupKnob(binding.colVirtualizer, binding.knobVirtualizer, eq.virtualizerSupported, eq.virtualizerStrength) {
            eq.setVirtualizer(it)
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
        //«Свой» крайний слева: пользователь сразу видит, что чип включился, когда начал двигать полосы
        val names = listOf(getString(R.string.eq_custom)) + eq.presetNames.map { translate(it) }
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
                    //«Свой» - не пресет: полосы остаются как есть
                    eq.setPreset(i - 1)
                    refreshAll()
                }
            }
            presetChips.add(chip)
            binding.chipsPresets.addView(chip)
        }
        markPreset()
    }

    private fun markPreset() {
        val idx = if (eq.preset in eq.presetNames.indices) eq.preset + 1 else 0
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
        binding.knobBass.value = eq.bass
        binding.knobVirtualizer.value = eq.virtualizerStrength
    }

    private fun setupKnob(col: View, knob: KnobView, supported: Boolean, initial: Int, set: (Int) -> Unit) {
        if (!supported) {
            col.visibility = View.INVISIBLE
            return
        }
        knob.value = initial
        knob.onChange = set
    }

    //приглушаем органы управления, пока эквалайзер выключен (менять можно, звук не меняется)
    private fun updateEnabledLook() {
        val a = if (eq.enabled) 1f else 0.5f
        binding.chipsPresets.alpha = a
        binding.bandsContainer.alpha = a
        binding.colBass.alpha = a
        binding.colVirtualizer.alpha = a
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

    override fun onResume() {
        super.onResume()
        showTitle()
        //экран, с которого пришли (например, список плейлиста), может поставить свой заголовок позже
        view?.post { if (_binding != null) showTitle() }
    }

    private fun showTitle() {
        (activity as? MainActivity)?.updateToolbarTitle(getString(R.string.equalizer))
    }

    override fun onDestroyView() {
        if (previousTitle.isNotEmpty()) (activity as? MainActivity)?.updateToolbarTitle(previousTitle)
        sliders.clear(); dbLabels.clear(); presetChips.clear()
        _binding = null
        super.onDestroyView()
    }
}
