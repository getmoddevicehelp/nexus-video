package com.getmoddevicehelp.nexusvideo.ui.main

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.getmoddevicehelp.nexusvideo.R
import com.getmoddevicehelp.nexusvideo.databinding.ItemDownloadBinding
import com.getmoddevicehelp.nexusvideo.domain.model.DownloadItemUi
import com.getmoddevicehelp.nexusvideo.domain.model.DownloadStatus
import com.getmoddevicehelp.nexusvideo.domain.model.StreamFormat

class DownloadsAdapter(
    private val onPlayClicked: (DownloadItemUi) -> Unit,
    private val onPauseResumeClicked: (DownloadItemUi) -> Unit,
    private val onRemoveClicked: (DownloadItemUi) -> Unit
) : ListAdapter<DownloadItemUi, DownloadsAdapter.DownloadViewHolder>(DiffCallback) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): DownloadViewHolder {
        val binding = ItemDownloadBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return DownloadViewHolder(binding)
    }

    override fun onBindViewHolder(holder: DownloadViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class DownloadViewHolder(
        private val binding: ItemDownloadBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(item: DownloadItemUi) {
            val ctx = binding.root.context
            binding.tvDownloadTitle.text = item.title
            binding.tvDownloadMeta.text = item.url

            when (item.format) {
                StreamFormat.HLS_M3U8 -> {
                    binding.tvDownloadFormatBadge.text = ctx.getString(R.string.badge_hls)
                    binding.tvDownloadFormatBadge.setBackgroundResource(R.drawable.bg_badge_hls)
                    binding.tvDownloadFormatBadge.setTextColor(
                        ContextCompat.getColor(ctx, R.color.nexus_violet)
                    )
                }

                StreamFormat.DASH_MPD -> {
                    binding.tvDownloadFormatBadge.text = "DASH"
                    binding.tvDownloadFormatBadge.setBackgroundResource(R.drawable.bg_badge_hls)
                    binding.tvDownloadFormatBadge.setTextColor(ContextCompat.getColor(ctx, R.color.nexus_violet))
                }

                StreamFormat.WEBM -> {
                    binding.tvDownloadFormatBadge.text = "WEBM"
                    binding.tvDownloadFormatBadge.setBackgroundResource(R.drawable.bg_badge_mp4)
                    binding.tvDownloadFormatBadge.setTextColor(ContextCompat.getColor(ctx, R.color.nexus_cyan))
                }

                StreamFormat.MP4 -> {
                    binding.tvDownloadFormatBadge.text = ctx.getString(R.string.badge_mp4)
                    binding.tvDownloadFormatBadge.setBackgroundResource(R.drawable.bg_badge_mp4)
                    binding.tvDownloadFormatBadge.setTextColor(
                        ContextCompat.getColor(ctx, R.color.nexus_cyan)
                    )
                }

                StreamFormat.STREAM -> {
                    binding.tvDownloadFormatBadge.text = ctx.getString(R.string.badge_stream)
                    binding.tvDownloadFormatBadge.setBackgroundResource(R.drawable.bg_badge_mp4)
                    binding.tvDownloadFormatBadge.setTextColor(
                        ContextCompat.getColor(ctx, R.color.nexus_cyan)
                    )
                }
            }

            when (item.status) {
                DownloadStatus.QUEUED -> {
                    binding.tvDownloadStatus.text = ctx.getString(R.string.status_queued)
                    binding.tvDownloadStatus.setTextColor(
                        ContextCompat.getColor(ctx, R.color.nexus_amber)
                    )
                    binding.progressDownload.visibility = View.VISIBLE
                    binding.progressDownload.isIndeterminate = true
                    binding.btnDownloadPauseResume.visibility = View.VISIBLE
                    binding.btnDownloadPauseResume.setImageResource(R.drawable.ic_pause)
                }

                DownloadStatus.DOWNLOADING -> {
                    val pct = item.progressPercent.coerceIn(0, 100)
                    binding.tvDownloadStatus.text =
                        ctx.getString(R.string.status_downloading, pct)
                    binding.tvDownloadStatus.setTextColor(
                        ContextCompat.getColor(ctx, R.color.nexus_cyan)
                    )
                    binding.progressDownload.visibility = View.VISIBLE
                    binding.progressDownload.isIndeterminate = false
                    binding.progressDownload.progress = pct
                    binding.btnDownloadPauseResume.visibility = View.VISIBLE
                    binding.btnDownloadPauseResume.setImageResource(R.drawable.ic_pause)
                }

                DownloadStatus.PAUSED -> {
                    binding.tvDownloadStatus.text = ctx.getString(R.string.status_paused)
                    binding.tvDownloadStatus.setTextColor(
                        ContextCompat.getColor(ctx, R.color.nexus_amber)
                    )
                    binding.progressDownload.visibility = View.VISIBLE
                    binding.progressDownload.isIndeterminate = false
                    binding.progressDownload.progress = item.progressPercent.coerceIn(0, 100)
                    binding.btnDownloadPauseResume.visibility = View.VISIBLE
                    binding.btnDownloadPauseResume.setImageResource(R.drawable.ic_play_arrow)
                }

                DownloadStatus.COMPLETED -> {
                    binding.tvDownloadStatus.text = ctx.getString(R.string.status_completed)
                    binding.tvDownloadStatus.setTextColor(
                        ContextCompat.getColor(ctx, R.color.nexus_emerald)
                    )
                    binding.progressDownload.visibility = View.GONE
                    binding.btnDownloadPauseResume.visibility = View.GONE
                }

                DownloadStatus.FAILED -> {
                    binding.tvDownloadStatus.text = ctx.getString(R.string.status_failed)
                    binding.tvDownloadStatus.setTextColor(
                        ContextCompat.getColor(ctx, R.color.nexus_rose)
                    )
                    binding.progressDownload.visibility = View.GONE
                    binding.btnDownloadPauseResume.visibility = View.VISIBLE
                    binding.btnDownloadPauseResume.setImageResource(R.drawable.ic_play_arrow)
                }

                DownloadStatus.REMOVING -> {
                    binding.tvDownloadStatus.text = ctx.getString(R.string.status_removing)
                    binding.tvDownloadStatus.setTextColor(
                        ContextCompat.getColor(ctx, R.color.text_muted)
                    )
                    binding.progressDownload.visibility = View.GONE
                    binding.btnDownloadPauseResume.visibility = View.GONE
                }
            }

            binding.btnDownloadPlay.setOnClickListener { onPlayClicked(item) }
            binding.btnDownloadPauseResume.setOnClickListener { onPauseResumeClicked(item) }
            binding.btnDownloadRemove.setOnClickListener { onRemoveClicked(item) }
        }
    }

    private object DiffCallback : DiffUtil.ItemCallback<DownloadItemUi>() {
        override fun areItemsTheSame(oldItem: DownloadItemUi, newItem: DownloadItemUi): Boolean =
            oldItem.id == newItem.id

        override fun areContentsTheSame(oldItem: DownloadItemUi, newItem: DownloadItemUi): Boolean =
            oldItem == newItem
    }
}
