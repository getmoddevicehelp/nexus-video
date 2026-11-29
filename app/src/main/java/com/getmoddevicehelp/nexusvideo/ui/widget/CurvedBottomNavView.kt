package com.getmoddevicehelp.nexusvideo.ui.widget

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.LayoutInflater
import android.widget.FrameLayout
import androidx.core.content.ContextCompat
import com.getmoddevicehelp.nexusvideo.R
import com.getmoddevicehelp.nexusvideo.databinding.ViewCurvedBottomNavBinding
import com.getmoddevicehelp.nexusvideo.domain.model.MainTab

class CurvedBottomNavView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    private val binding = ViewCurvedBottomNavBinding.inflate(
        LayoutInflater.from(context),
        this,
        true
    )

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#D90B1020")
    }

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
        color = Color.parseColor("#4D38BDF8")
    }

    private val curvePath = Path()
    private val strokePath = Path()

    private var onTabSelectedListener: ((MainTab) -> Unit)? = null
    private var selectedTab: MainTab = MainTab.RECENT

    init {
        setWillNotDraw(false)
        binding.navTabCloud.setOnClickListener { notifyTabSelected(MainTab.RECENT) }
        binding.navTabLocal.setOnClickListener { notifyTabSelected(MainTab.LOCAL) }
        binding.navTabDownloads.setOnClickListener { notifyTabSelected(MainTab.DOWNLOADS) }
        renderSelection()
    }

    fun setOnTabSelectedListener(listener: (MainTab) -> Unit) {
        onTabSelectedListener = listener
    }

    fun setSelectedTab(tab: MainTab) {
        if (selectedTab != tab) {
            selectedTab = tab
            renderSelection()
        }
    }

    fun setDownloadsCount(count: Int) {
        binding.tvNavDownloads.text = if (count > 0) {
            "${context.getString(R.string.tab_downloads)} ($count)"
        } else {
            context.getString(R.string.tab_downloads)
        }
    }

    private fun notifyTabSelected(tab: MainTab) {
        setSelectedTab(tab)
        onTabSelectedListener?.invoke(tab)
    }

    private fun renderSelection() {
        val activeColor = ContextCompat.getColor(context, R.color.text_primary)
        val inactiveColor = ContextCompat.getColor(context, R.color.text_secondary)

        val isCloud = selectedTab == MainTab.RECENT
        val isLocal = selectedTab == MainTab.LOCAL
        val isDownloads = selectedTab == MainTab.DOWNLOADS

        binding.navTabCloud.setBackgroundResource(
            if (isCloud) R.drawable.bg_speed_chip_selected else android.R.color.transparent
        )
        binding.tvNavCloud.setTextColor(if (isCloud) activeColor else inactiveColor)

        binding.navTabLocal.setBackgroundResource(
            if (isLocal) R.drawable.bg_speed_chip_selected else android.R.color.transparent
        )
        binding.tvNavLocal.setTextColor(if (isLocal) activeColor else inactiveColor)

        binding.navTabDownloads.setBackgroundResource(
            if (isDownloads) R.drawable.bg_speed_chip_selected else android.R.color.transparent
        )
        binding.tvNavDownloads.setTextColor(if (isDownloads) activeColor else inactiveColor)
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w > 0f && h > 0f) {
            val archHeight = (12f * resources.displayMetrics.density).coerceAtMost(h * 0.25f)
            curvePath.reset()
            curvePath.moveTo(0f, archHeight)
            curvePath.quadTo(w / 2f, 0f, w, archHeight)
            curvePath.lineTo(w, h)
            curvePath.lineTo(0f, h)
            curvePath.close()

            strokePath.reset()
            strokePath.moveTo(0f, archHeight)
            strokePath.quadTo(w / 2f, 0f, w, archHeight)

            canvas.drawPath(curvePath, fillPaint)
            canvas.drawPath(strokePath, strokePaint)
        }
        super.onDraw(canvas)
    }
}
