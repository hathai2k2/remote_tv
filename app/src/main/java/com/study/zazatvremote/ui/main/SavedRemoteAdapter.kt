package com.study.zazatvremote.ui.main

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.study.zazatvremote.R
import com.study.zazatvremote.databinding.ItemSavedRemoteBinding
import com.study.zazatvremote.domain.model.RemoteMode
import com.study.zazatvremote.domain.model.SavedTvRemote

class SavedRemoteAdapter(
    private val onOpen: (SavedTvRemote) -> Unit,
    private val onDelete: (SavedTvRemote) -> Unit
) : RecyclerView.Adapter<SavedRemoteAdapter.Holder>() {

    private val items = ArrayList<SavedTvRemote>()

    fun submitList(remotes: List<SavedTvRemote>) {
        items.clear()
        items.addAll(remotes)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val binding = ItemSavedRemoteBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return Holder(binding)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        holder.bind(items[position])
    }

    override fun getItemCount(): Int = items.size

    inner class Holder(private val binding: ItemSavedRemoteBinding) : RecyclerView.ViewHolder(binding.root) {
        fun bind(item: SavedTvRemote) {
            val ctx = binding.root.context
            binding.tvRemoteName.text = item.name
            when (item.mode) {
                RemoteMode.IR -> {
                    binding.tvModeBadge.text = "IR"
                    binding.tvModeBadge.setBackgroundColor(ContextCompat.getColor(ctx, R.color.badge_ir_bg))
                    binding.tvModeBadge.setTextColor(ContextCompat.getColor(ctx, R.color.badge_ir_text))
                    val proto = item.irKeys.values.firstOrNull()?.protocol?.displayName ?: "IR"
                    binding.tvRemoteSubtitle.text = "${item.brand} • $proto (${item.irKeys.size} phím)"
                }
                RemoteMode.HYBRID -> {
                    binding.tvModeBadge.text = "Wi-Fi + IR"
                    binding.tvModeBadge.setBackgroundColor(ContextCompat.getColor(ctx, R.color.badge_wifi_bg))
                    binding.tvModeBadge.setTextColor(ContextCompat.getColor(ctx, R.color.badge_wifi_text))
                    val proto = item.wifiProtocol?.displayName ?: "LAN"
                    binding.tvRemoteSubtitle.text =
                        "${item.wifiHost} • $proto + Hồng ngoại (${item.irKeys.size} phím)"
                }
                RemoteMode.WIFI -> {
                    binding.tvModeBadge.text = "Wi-Fi"
                    binding.tvModeBadge.setBackgroundColor(ContextCompat.getColor(ctx, R.color.badge_wifi_bg))
                    binding.tvModeBadge.setTextColor(ContextCompat.getColor(ctx, R.color.badge_wifi_text))
                    val proto = item.wifiProtocol?.displayName ?: "LAN"
                    val tokenStatus = if (!item.authToken.isNullOrBlank()) "Đã lưu khóa ghép đôi" else "Chưa lưu token"
                    binding.tvRemoteSubtitle.text = "${item.wifiHost}:${item.wifiPort ?: ""} • $proto • $tokenStatus"
                }
            }

            binding.root.setOnClickListener { onOpen(item) }
            binding.btnDeleteRemote.setOnClickListener { onDelete(item) }
        }
    }
}
