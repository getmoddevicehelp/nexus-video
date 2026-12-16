package com.getmoddevicehelp.nexusvideo.ui.widget

import android.content.Context
import android.transition.TransitionManager
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.getmoddevicehelp.nexusvideo.R
import com.getmoddevicehelp.nexusvideo.databinding.ItemSidebarFolderBinding
import com.getmoddevicehelp.nexusvideo.databinding.ViewExpandableSidebarBinding
import com.getmoddevicehelp.nexusvideo.domain.model.LocalFolderItem
import kotlin.math.roundToInt

class ExpandableGlassSidebar @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    private val binding = ViewExpandableSidebarBinding.inflate(
        LayoutInflater.from(context),
        this,
        true
    )

    private var isExpanded = true
    private var selectedFolderId: String? = null
    private var onFolderSelectedListener: ((LocalFolderItem?) -> Unit)? = null
    private var onAddFolderListener: (() -> Unit)? = null
    private var onCreateFolderListener: (() -> Unit)? = null
    private var onCreateSubfolderListener: (() -> Unit)? = null
    private var onAboutLegalListener: (() -> Unit)? = null

    private val folderAdapter = SidebarFolderAdapter { folder ->
        val nextSelection = if (selectedFolderId == folder.id) null else folder.id
        selectedFolderId = nextSelection
        notifyFolderAdapter()
        onFolderSelectedListener?.invoke(if (nextSelection == null) null else folder)
    }

    init {
        binding.rvSidebarFolders.apply {
            layoutManager = LinearLayoutManager(context)
            adapter = folderAdapter
        }

        binding.btnSidebarHeader.apply {
            contentDescription = context.getString(R.string.cd_sidebar_toggle)
            setOnClickListener { toggleExpanded() }
        }
        renderExpandedState(animate = false)

        binding.btnSidebarAddFolder.setOnClickListener {
            onAddFolderListener?.invoke()
        }

        binding.btnSidebarNewFolder.setOnClickListener {
            onCreateFolderListener?.invoke()
        }

        binding.btnSidebarNewSubfolder.setOnClickListener {
            onCreateSubfolderListener?.invoke()
        }

        binding.btnSidebarAboutLegal.setOnClickListener {
            onAboutLegalListener?.invoke()
        }
    }

    fun setOnFolderSelectedListener(listener: (LocalFolderItem?) -> Unit) {
        onFolderSelectedListener = listener
    }

    fun setOnAddFolderListener(listener: () -> Unit) {
        onAddFolderListener = listener
    }

    fun setOnCreateFolderListener(listener: () -> Unit) {
        onCreateFolderListener = listener
    }

    fun setOnCreateSubfolderListener(listener: () -> Unit) {
        onCreateSubfolderListener = listener
    }

    fun setOnAboutLegalListener(listener: () -> Unit) {
        onAboutLegalListener = listener
    }

    fun submitFolders(folders: List<LocalFolderItem>, activeFolderId: String?) {
        selectedFolderId = activeFolderId
        val ordered = orderHierarchy(folders)
        folderAdapter.submitList(ordered) {
            notifyFolderAdapter()
        }
        val hasFolders = ordered.isNotEmpty()
        binding.rvSidebarFolders.visibility = if (hasFolders) View.VISIBLE else View.GONE
        binding.tvSidebarEmpty.visibility = if (hasFolders) View.GONE else View.VISIBLE
    }

    private fun orderHierarchy(folders: List<LocalFolderItem>): List<LocalFolderItem> {
        val roots = folders.filter { it.parentFolderId == null }
        val byParent = folders.filter { it.parentFolderId != null }.groupBy { it.parentFolderId }
        val result = mutableListOf<LocalFolderItem>()
        roots.forEach { root ->
            result.add(root)
            byParent[root.id]?.forEach { child -> result.add(child) }
        }
        val includedIds = result.map { it.id }.toSet()
        folders.filterNot { it.id in includedIds }.forEach { result.add(it) }
        return result
    }

    private fun toggleExpanded() {
        isExpanded = !isExpanded
        renderExpandedState(animate = true)
    }

    private fun renderExpandedState(animate: Boolean) {
        if (animate) TransitionManager.beginDelayedTransition(binding.sidebarContainer)
        binding.sidebarBody.visibility = if (isExpanded) View.VISIBLE else View.GONE
        val actionVisibility = if (isExpanded) View.VISIBLE else View.GONE
        binding.btnSidebarNewFolder.visibility = actionVisibility
        binding.btnSidebarNewSubfolder.visibility = actionVisibility
        binding.btnSidebarAddFolder.visibility = actionVisibility
        binding.btnSidebarAboutLegal.visibility = actionVisibility
        binding.tvSidebarTitle.text = if (isExpanded) {
            context.getString(R.string.sidebar_title)
        } else {
            context.getString(R.string.app_name)
        }
    }

    private fun notifyFolderAdapter() {
        folderAdapter.selectedId = selectedFolderId
        folderAdapter.notifyDataSetChanged()
    }

    private class SidebarFolderAdapter(
        private val onClick: (LocalFolderItem) -> Unit
    ) : ListAdapter<LocalFolderItem, SidebarFolderAdapter.FolderViewHolder>(DiffCallback) {

        var selectedId: String? = null

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): FolderViewHolder {
            val itemBinding = ItemSidebarFolderBinding.inflate(
                LayoutInflater.from(parent.context),
                parent,
                false
            )
            return FolderViewHolder(itemBinding)
        }

        override fun onBindViewHolder(holder: FolderViewHolder, position: Int) {
            holder.bind(getItem(position), getItem(position).id == selectedId)
        }

        inner class FolderViewHolder(
            private val itemBinding: ItemSidebarFolderBinding
        ) : RecyclerView.ViewHolder(itemBinding.root) {

            fun bind(folder: LocalFolderItem, isSelected: Boolean) {
                val ctx = itemBinding.root.context
                val density = ctx.resources.displayMetrics.density
                val params = itemBinding.sidebarFolderRoot.layoutParams as ViewGroup.MarginLayoutParams
                params.marginStart = if (folder.parentFolderId != null) (20f * density).roundToInt() else 0
                itemBinding.sidebarFolderRoot.layoutParams = params

                itemBinding.tvSidebarFolderName.text = if (folder.parentFolderId != null) {
                    "↳ ${folder.name}"
                } else {
                    folder.name
                }
                itemBinding.tvSidebarFolderCount.text = folder.videoCount.toString()
                itemBinding.sidebarFolderRoot.setBackgroundResource(
                    if (isSelected) R.drawable.bg_speed_chip_selected else R.drawable.bg_glass_pill
                )
                itemBinding.tvSidebarFolderName.setTextColor(
                    ContextCompat.getColor(
                        ctx,
                        if (isSelected) R.color.nexus_cyan else R.color.text_primary
                    )
                )
                itemBinding.sidebarFolderRoot.setOnClickListener { onClick(folder) }
            }
        }

        private object DiffCallback : DiffUtil.ItemCallback<LocalFolderItem>() {
            override fun areItemsTheSame(
                oldItem: LocalFolderItem,
                newItem: LocalFolderItem
            ): Boolean = oldItem.id == newItem.id

            override fun areContentsTheSame(
                oldItem: LocalFolderItem,
                newItem: LocalFolderItem
            ): Boolean = oldItem == newItem
        }
    }
}
