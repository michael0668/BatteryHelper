package com.michael.chargecurve.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import com.michael.chargecurve.R
import com.michael.chargecurve.data.SettingsPrefs
import com.michael.chargecurve.databinding.FragmentSettingsBinding

/** 设置页：采样频率配置 */
class SettingsFragment : Fragment() {

    private var _binding: FragmentSettingsBinding? = null
    private val binding get() = _binding!!

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentSettingsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        // 亮屏采样频率
        val onMs = SettingsPrefs.getScreenOnInterval(requireContext())
        binding.onGroup.check(
            when (onMs) {
                2000L -> R.id.on2s
                5000L -> R.id.on5s
                10000L -> R.id.on10s
                else -> R.id.on1s
            }
        )
        binding.onGroup.setOnCheckedChangeListener { _, checkedId ->
            val ms = when (checkedId) {
                R.id.on2s -> 2000L
                R.id.on5s -> 5000L
                R.id.on10s -> 10000L
                else -> 1000L
            }
            SettingsPrefs.setScreenOnInterval(requireContext(), ms)
        }

        // 息屏采样频率
        val offMs = SettingsPrefs.getScreenOffInterval(requireContext())
        binding.offGroup.check(
            when (offMs) {
                10000L -> R.id.off10s
                30000L -> R.id.off30s
                60000L -> R.id.off60s
                else -> R.id.off5s
            }
        )
        binding.offGroup.setOnCheckedChangeListener { _, checkedId ->
            val ms = when (checkedId) {
                R.id.off10s -> 10000L
                R.id.off30s -> 30000L
                R.id.off60s -> 60000L
                else -> 5000L
            }
            SettingsPrefs.setScreenOffInterval(requireContext(), ms)
        }

        // 双芯电池开关
        binding.dualCellSwitch.isChecked = SettingsPrefs.isDualCell(requireContext())
        binding.dualCellSwitch.setOnCheckedChangeListener { _, checked ->
            SettingsPrefs.setDualCell(requireContext(), checked)
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
