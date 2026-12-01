package com.study.zazatvremote.ui.ir

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.study.zazatvremote.core.ir.database.IrTvBrandSummary
import com.study.zazatvremote.databinding.ItemIrBrandBinding

class IrBrandAdapter(
    private val onSelect: (IrTvBrandSummary) -> Unit
) : ListAdapter<IrTvBrandSummary, IrBrandAdapter.Holder>(DiffCallback) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val binding = ItemIrBrandBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return Holder(binding)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class Holder(private val binding: ItemIrBrandBinding) : RecyclerView.ViewHolder(binding.root) {
        fun bind(item: IrTvBrandSummary) {
            binding.tvBrandName.text = item.brandName
            binding.tvBrandCodeCount.text = "${item.codeSetCount} bộ mã"
            binding.tvBrandPopularTag.visibility = if (item.popularRank <= 20) View.VISIBLE else View.GONE
            binding.root.setOnClickListener { onSelect(item) }
        }
    }

    private object DiffCallback : DiffUtil.ItemCallback<IrTvBrandSummary>() {
        override fun areItemsTheSame(oldItem: IrTvBrandSummary, newItem: IrTvBrandSummary): Boolean =
            oldItem.brandId == newItem.brandId

        override fun areContentsTheSame(oldItem: IrTvBrandSummary, newItem: IrTvBrandSummary): Boolean =
            oldItem == newItem
    }
}
