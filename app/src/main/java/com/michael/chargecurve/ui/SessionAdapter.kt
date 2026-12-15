package com.michael.chargecurve.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.michael.chargecurve.R
import com.michael.chargecurve.data.Session
import com.michael.chargecurve.databinding.ItemSessionBinding
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class SessionAdapter(
    private val onClick: (Session) -> Unit
) : ListAdapter<SessionWithStats, SessionAdapter.VH>(DIFF) {

    private val timeFmt = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault())

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val binding = ItemSessionBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return VH(binding)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        holder.bind(getItem(position))
    }

    inner class VH(private val binding: ItemSessionBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(item: SessionWithStats) {
            val session = item.session
            binding.tvTime.text = formatTimeSpan(session)
            val durationMs = (session.endTime ?: System.currentTimeMillis()) - session.startTime
            binding.tvDuration.text = formatDuration(durationMs)
            binding.tvCapacity.text = "${session.startCapacity}% → ${session.endCapacity ?: "…"}%"
            binding.tvStatus.text = binding.root.context.getString(
                if (session.endTime == null) R.string.session_ongoing else R.string.session_finished
            )
            item.stats?.let { s ->
                binding.tvMah.text = if (session.charging) {
                    "充电 · ${s.chargeMah.toInt()} mAh"
                } else {
                    "放电 · ${s.dischargeMah.toInt()} mAh"
                }
            } ?: run { binding.tvMah.text = if (session.charging) "充电" else "放电" }
            // 充电充满耗时（首次充到 100% 或电流为 0）
            val fullMs = session.fullChargeDurationMs
            if (session.charging && fullMs != null) {
                binding.tvFullCharge.visibility = View.VISIBLE
                binding.tvFullCharge.text = "充满耗时 ${formatDuration(fullMs)}"
            } else {
                binding.tvFullCharge.visibility = View.GONE
            }
            // 充电（绿色）/ 放电（橙色）用背景色区分
            binding.sessionCard.setCardBackgroundColor(
                ContextCompat.getColor(
                    binding.root.context,
                    if (session.charging) R.color.session_charge_bg else R.color.session_discharge_bg
                )
            )
            binding.root.setOnClickListener { onClick(session) }
        }
    }

    /** 时间跨度：同一天显示 "MM-dd HH:mm → HH:mm"，跨天显示完整起止 */
    private fun formatTimeSpan(session: Session): String {
        val dayTimeFmt = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault())
        val start = Date(session.startTime)
        val end = session.endTime?.let { Date(it) }
        if (end == null) {
            return dayTimeFmt.format(start)
        }
        val dayFmt = SimpleDateFormat("MM-dd", Locale.getDefault())
        if (dayFmt.format(start) == dayFmt.format(end)) {
            val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())
            return "${dayTimeFmt.format(start)} → ${timeFmt.format(end)}"
        }
        return "${dayTimeFmt.format(start)} → ${dayTimeFmt.format(end)}"
    }

    private fun formatDuration(ms: Long): String {
        val totalSec = ms / 1000
        val h = totalSec / 3600
        val m = (totalSec % 3600) / 60
        val s = totalSec % 60
        return if (h > 0) "${h}h ${m}m" else "${m}m ${s}s"
    }

    companion object {
        val DIFF = object : DiffUtil.ItemCallback<SessionWithStats>() {
            override fun areItemsTheSame(oldItem: SessionWithStats, newItem: SessionWithStats) =
                oldItem.session.id == newItem.session.id

            override fun areContentsTheSame(oldItem: SessionWithStats, newItem: SessionWithStats) =
                oldItem == newItem
        }
    }
}
