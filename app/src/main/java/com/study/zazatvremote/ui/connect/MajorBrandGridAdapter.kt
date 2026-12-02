package com.study.zazatvremote.ui.connect

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.study.zazatvremote.core.wifi.discovery.DiscoveredWifiTv
import com.study.zazatvremote.databinding.ItemMajorBrandCardBinding
import com.study.zazatvremote.domain.model.MajorBrandEntry

class MajorBrandGridAdapter(
    private val entries: List<MajorBrandEntry>,
    private val irCountLookup: (String) -> Int,
    private val onSelectBrand: (MajorBrandEntry) -> Unit
) : RecyclerView.Adapter<MajorBrandGridAdapter.Holder>() {

    private var discoveredTvs: List<DiscoveredWifiTv> = emptyList()

    fun updateDiscoveredTvs(tvs: List<DiscoveredWifiTv>) {
        discoveredTvs = tvs
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val binding = ItemMajorBrandCardBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return Holder(binding)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        holder.bind(entries[position])
    }

    override fun getItemCount(): Int = entries.size

    inner class Holder(private val binding: ItemMajorBrandCardBinding) : RecyclerView.ViewHolder(binding.root) {
        fun bind(entry: MajorBrandEntry) {
            val accent = runCatching { Color.parseColor(entry.accentHex) }.getOrDefault(Color.parseColor("#60A5FA"))
            val badgeBg = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.argb(42, Color.red(accent), Color.green(accent), Color.blue(accent)))
                setStroke(2, accent)
            }
            binding.tvBrandMonogram.background = badgeBg
            binding.tvBrandMonogram.text = entry.shortBadge
            binding.tvBrandMonogram.setTextColor(accent)

            binding.tvBrandCardName.text = entry.displayName

            val matched = SmartConnectActionBuilder.filterMatchingTvs(entry, discoveredTvs)
            val subtitle = SmartConnectActionBuilder.buildCardSubtitle(
                entry = entry,
                discoveredTvs = discoveredTvs,
                irCodeSetCount = irCountLookup(entry.irBrandId)
            )
            binding.tvBrandCardMeta.text = subtitle
            if (matched.isNotEmpty()) {
                binding.tvBrandCardMeta.setTextColor(Color.parseColor("#4ADE80"))
                binding.cardMajorBrand.strokeColor = accent
            } else {
                binding.tvBrandCardMeta.setTextColor(Color.parseColor("#94A3B8"))
                binding.cardMajorBrand.strokeColor = Color.parseColor("#313B57")
            }

            binding.root.setOnClickListener { onSelectBrand(entry) }
        }
    }
}
