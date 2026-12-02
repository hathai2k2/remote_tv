package com.study.zazatvremote.ui.wifi

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.study.zazatvremote.core.wifi.discovery.DiscoveredWifiTv
import com.study.zazatvremote.databinding.ItemDiscoveredTvBinding

class DiscoveredTvAdapter(
    private val onSelect: (DiscoveredWifiTv) -> Unit
) : RecyclerView.Adapter<DiscoveredTvAdapter.Holder>() {

    private val items = ArrayList<DiscoveredWifiTv>()

    fun clear() {
        items.clear()
        notifyDataSetChanged()
    }

    fun addDevice(tv: DiscoveredWifiTv) {
        val existingIdx = items.indexOfFirst { it.host == tv.host }
        if (existingIdx >= 0) {
            items[existingIdx] = tv
            notifyItemChanged(existingIdx)
        } else {
            items.add(tv)
            notifyItemInserted(items.lastIndex)
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val binding = ItemDiscoveredTvBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return Holder(binding)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        holder.bind(items[position])
    }

    override fun getItemCount(): Int = items.size

    inner class Holder(private val binding: ItemDiscoveredTvBinding) : RecyclerView.ViewHolder(binding.root) {
        fun bind(tv: DiscoveredWifiTv) {
            val modelSuffix = if (tv.modelName.isNotBlank()) " (${tv.modelName})" else ""
            binding.tvDiscoveredName.text = "${tv.friendlyName}$modelSuffix"
            binding.tvDiscoveredMeta.text = "${tv.host}:${tv.port} • ${tv.protocol.displayName}"
            binding.btnSelectDiscoveredTv.setOnClickListener { onSelect(tv) }
            binding.root.setOnClickListener { onSelect(tv) }
        }
    }
}
