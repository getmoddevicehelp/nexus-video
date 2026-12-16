package com.getmoddevicehelp.nexusvideo.ui.main

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.getmoddevicehelp.nexusvideo.R
import com.getmoddevicehelp.nexusvideo.databinding.ItemStreamHistoryBinding
import com.getmoddevicehelp.nexusvideo.domain.model.StreamFormat
import com.getmoddevicehelp.nexusvideo.domain.model.StreamMedia

class StreamHistoryAdapter(
    private val onPlayClicked: (StreamMedia) -> Unit,
    private val onDownloadClicked: (StreamMedia) -> Unit,
    private val onDeleteClicked: (StreamMedia) -> Unit
) : ListAdapter<StreamMedia, StreamHistoryAdapter.StreamViewHolder>(DiffCallback) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): StreamViewHolder {
        val binding = ItemStreamHistoryBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return StreamViewHolder(binding)
    }

    override fun onBindViewHolder(holder: StreamViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class StreamViewHolder(
        private val binding: ItemStreamHistoryBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(item: StreamMedia) {
            val ctx = binding.root.context
            binding.tvStreamTitle.text = item.title
            binding.tvStreamUrl.text = item.url

            when (item.format) {
                StreamFormat.HLS_M3U8 -> {
                    binding.tvFormatBadge.text = ctx.getString(R.string.badge_hls)
                    binding.tvFormatBadge.setBackgroundResource(R.drawable.bg_badge_hls)
                    binding.tvFormatBadge.setTextColor(
                        ContextCompat.getColor(ctx, R.color.nexus_violet)
                    )
                }

                StreamFormat.DASH_MPD -> {
                    binding.tvFormatBadge.text = "DASH"
                    binding.tvFormatBadge.setBackgroundResource(R.drawable.bg_badge_hls)
                    binding.tvFormatBadge.setTextColor(ContextCompat.getColor(ctx, R.color.nexus_violet))
                }

                StreamFormat.WEBM -> {
                    binding.tvFormatBadge.text = "WEBM"
                    binding.tvFormatBadge.setBackgroundResource(R.drawable.bg_badge_mp4)
                    binding.tvFormatBadge.setTextColor(ContextCompat.getColor(ctx, R.color.nexus_cyan))
                }

                StreamFormat.MP4 -> {
                    binding.tvFormatBadge.text = ctx.getString(R.string.badge_mp4)
                    binding.tvFormatBadge.setBackgroundResource(R.drawable.bg_badge_mp4)
                    binding.tvFormatBadge.setTextColor(
                        ContextCompat.getColor(ctx, R.color.nexus_cyan)
                    )
                }

                StreamFormat.STREAM -> {
                    binding.tvFormatBadge.text = ctx.getString(R.string.badge_stream)
                    binding.tvFormatBadge.setBackgroundResource(R.drawable.bg_badge_mp4)
                    binding.tvFormatBadge.setTextColor(
                        ContextCompat.getColor(ctx, R.color.nexus_cyan)
                    )
                }
            }

            binding.tvOfflineTag.visibility =
                if (item.isOfflineAvailable) View.VISIBLE else View.GONE

            binding.btnItemDownload.setImageResource(
                if (item.isOfflineAvailable) R.drawable.ic_download_done else R.drawable.ic_download
            )
            binding.btnItemDownload.isEnabled = !item.isOfflineAvailable
            binding.btnItemDownload.alpha = if (item.isOfflineAvailable) 0.55f else 1.0f

            binding.root.setOnClickListener { onPlayClicked(item) }
            binding.btnItemPlay.setOnClickListener { onPlayClicked(item) }
            binding.btnItemDownload.setOnClickListener { onDownloadClicked(item) }
            binding.btnItemDelete.setOnClickListener { onDeleteClicked(item) }
        }
    }

    private object DiffCallback : DiffUtil.ItemCallback<StreamMedia>() {
        override fun areItemsTheSame(oldItem: StreamMedia, newItem: StreamMedia): Boolean =
            oldItem.url == newItem.url

        override fun areContentsTheSame(oldItem: StreamMedia, newItem: StreamMedia): Boolean =
            oldItem == newItem
    }
}
