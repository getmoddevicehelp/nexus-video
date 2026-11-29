package com.getmoddevicehelp.nexusvideo.ui.main

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.getmoddevicehelp.nexusvideo.databinding.ItemSavedLinkBinding
import com.getmoddevicehelp.nexusvideo.domain.model.SavedLinkItem

class SavedLinksAdapter(
    private val onPlayClicked: (SavedLinkItem) -> Unit,
    private val onDeleteClicked: (SavedLinkItem) -> Unit
) : ListAdapter<SavedLinkItem, SavedLinksAdapter.SavedLinkViewHolder>(DiffCallback) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): SavedLinkViewHolder {
        val binding = ItemSavedLinkBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return SavedLinkViewHolder(binding)
    }

    override fun onBindViewHolder(holder: SavedLinkViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class SavedLinkViewHolder(
        private val binding: ItemSavedLinkBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(item: SavedLinkItem) {
            binding.tvSavedLinkTitle.text = item.title
            binding.tvSavedLinkUrl.text = item.url
            binding.root.setOnClickListener { onPlayClicked(item) }
            binding.btnSavedLinkPlay.setOnClickListener { onPlayClicked(item) }
            binding.btnSavedLinkDelete.setOnClickListener { onDeleteClicked(item) }
        }
    }

    private object DiffCallback : DiffUtil.ItemCallback<SavedLinkItem>() {
        override fun areItemsTheSame(oldItem: SavedLinkItem, newItem: SavedLinkItem): Boolean =
            oldItem.id == newItem.id

        override fun areContentsTheSame(oldItem: SavedLinkItem, newItem: SavedLinkItem): Boolean =
            oldItem == newItem
    }
}
