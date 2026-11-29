package com.getmoddevicehelp.nexusvideo.ui.main

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.getmoddevicehelp.nexusvideo.databinding.ItemLocalVideoBinding
import com.getmoddevicehelp.nexusvideo.domain.model.LocalVideoItem
import java.util.Locale

class LocalVideosAdapter(
    private val onPlayClicked: (LocalVideoItem) -> Unit
) : ListAdapter<LocalVideoItem, LocalVideosAdapter.LocalVideoViewHolder>(DiffCallback) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): LocalVideoViewHolder {
        val binding = ItemLocalVideoBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return LocalVideoViewHolder(binding)
    }

    override fun onBindViewHolder(holder: LocalVideoViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class LocalVideoViewHolder(
        private val binding: ItemLocalVideoBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(item: LocalVideoItem) {
            binding.tvLocalVideoTitle.text = item.title
            val sizeLabel = formatBytes(item.sizeBytes)
            binding.tvLocalVideoMeta.text = if (sizeLabel.isNotEmpty()) {
                "${item.folderName} • $sizeLabel"
            } else {
                item.folderName
            }
            binding.root.setOnClickListener { onPlayClicked(item) }
            binding.btnLocalVideoPlay.setOnClickListener { onPlayClicked(item) }
        }

        private fun formatBytes(bytes: Long): String {
            if (bytes <= 0L) return ""
            val mb = bytes / (1024.0 * 1024.0)
            return if (mb >= 1024.0) {
                String.format(Locale.US, "%.1f GB", mb / 1024.0)
            } else {
                String.format(Locale.US, "%.1f MB", mb)
            }
        }
    }

    private object DiffCallback : DiffUtil.ItemCallback<LocalVideoItem>() {
        override fun areItemsTheSame(oldItem: LocalVideoItem, newItem: LocalVideoItem): Boolean =
            oldItem.uri == newItem.uri

        override fun areContentsTheSame(oldItem: LocalVideoItem, newItem: LocalVideoItem): Boolean =
            oldItem == newItem
    }
}
