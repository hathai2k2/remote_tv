package com.study.zazatvremote.ui.connect

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.study.zazatvremote.core.wifi.discovery.DiscoveredWifiTv
import com.study.zazatvremote.databinding.ItemNearbyTvBannerBinding

class NearbyTvBannerAdapter(
    private val onConnectWifi: (DiscoveredWifiTv) -> Unit,
    private val onCheckIr: (DiscoveredWifiTv) -> Unit
) : RecyclerView.Adapter<NearbyTvBannerAdapter.Holder>() {

    private val items = ArrayList<DiscoveredWifiTv>()

    fun submitList(tvs: List<DiscoveredWifiTv>) {
        items.clear()
        items.addAll(tvs)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val binding = ItemNearbyTvBannerBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return Holder(binding)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        holder.bind(items[position])
    }

    override fun getItemCount(): Int = items.size

    inner class Holder(private val binding: ItemNearbyTvBannerBinding) : RecyclerView.ViewHolder(binding.root) {
        fun bind(tv: DiscoveredWifiTv) {
            binding.tvNearbyTvTitle.text = tv.friendlyName
            val autoIrNote = if (!tv.renderingControlUrl.isNullOrBlank()) " • Hỗ trợ tự Check IR" else ""
            binding.tvNearbyTvMeta.text = "${tv.host}:${tv.port} • ${tv.protocol.displayName}$autoIrNote"
            binding.btnNearbyConnectWifi.setOnClickListener { onConnectWifi(tv) }
            binding.btnNearbyCheckIr.setOnClickListener { onCheckIr(tv) }
        }
    }
}
