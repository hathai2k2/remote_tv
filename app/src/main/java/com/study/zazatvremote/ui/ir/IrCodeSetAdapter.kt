package com.study.zazatvremote.ui.ir

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.study.zazatvremote.core.ir.database.IndexedCodeSet
import com.study.zazatvremote.databinding.ItemIrBrandBinding

class IrCodeSetAdapter(
    private val activeIndexProvider: () -> Int,
    private val onSelect: (IndexedCodeSet) -> Unit
) : ListAdapter<IndexedCodeSet, IrCodeSetAdapter.Holder>(DiffCallback) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val binding = ItemIrBrandBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return Holder(binding)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class Holder(private val binding: ItemIrBrandBinding) : RecyclerView.ViewHolder(binding.root) {
        fun bind(item: IndexedCodeSet) {
            val isCurrent = item.index == activeIndexProvider()
            val prefix = if (isCurrent) "✓ " else ""
            binding.tvBrandName.text = "$prefix#${item.index + 1} • ${item.codeSet.label}"
            binding.tvBrandPopularTag.text = item.codeSet.protocol.displayName
            binding.tvBrandPopularTag.visibility = View.VISIBLE
            binding.tvBrandCodeCount.text = "${item.codeSet.keys.size}/26 phím"
            binding.root.setOnClickListener { onSelect(item) }
        }
    }

    private object DiffCallback : DiffUtil.ItemCallback<IndexedCodeSet>() {
        override fun areItemsTheSame(oldItem: IndexedCodeSet, newItem: IndexedCodeSet): Boolean =
            oldItem.codeSet.codeSetId == newItem.codeSet.codeSetId

        override fun areContentsTheSame(oldItem: IndexedCodeSet, newItem: IndexedCodeSet): Boolean =
            oldItem == newItem
    }
}
