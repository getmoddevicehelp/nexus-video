package com.getmoddevicehelp.nexusvideo.ui.player

import android.annotation.SuppressLint
import android.content.Context
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import com.getmoddevicehelp.nexusvideo.domain.util.StreamUrlValidator
import kotlin.math.abs

class PlayerGestureController(
    context: Context,
    private val targetView: View,
    private val isLockedProvider: () -> Boolean,
    private val currentBrightnessProvider: () -> Float,
    private val currentVolumeFractionProvider: () -> Float,
    private val onSingleTap: () -> Unit,
    private val onDoubleTapSeek: (forward: Boolean) -> Unit,
    private val onBrightnessChanged: (newBrightness: Float) -> Unit,
    private val onVolumeChanged: (newVolumeFraction: Float) -> Unit,
    private val onGestureEnd: () -> Unit
) : View.OnTouchListener {

    private enum class DragMode {
        NONE,
        BRIGHTNESS,
        VOLUME
    }

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()

    private var dragMode = DragMode.NONE
    private var downX = 0f
    private var downY = 0f
    private var initialValue = 0f

    private val gestureDetector = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean = true

            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                onSingleTap()
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                if (isLockedProvider()) {
                    onSingleTap()
                    return true
                }
                val isRightHalf = e.x >= targetView.width / 2f
                onDoubleTapSeek(isRightHalf)
                return true
            }
        }
    )

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouch(v: View, event: MotionEvent): Boolean {
        gestureDetector.onTouchEvent(event)

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                dragMode = DragMode.NONE
            }

            MotionEvent.ACTION_MOVE -> {
                if (isLockedProvider()) return true

                val dx = event.x - downX
                val dy = event.y - downY

                if (dragMode == DragMode.NONE) {
                    if (abs(dy) > touchSlop && abs(dy) > abs(dx) * 1.2f) {
                        val width = targetView.width.toFloat().coerceAtLeast(1f)
                        if (downX < width / 2f) {
                            dragMode = DragMode.BRIGHTNESS
                            initialValue = currentBrightnessProvider()
                        } else {
                            dragMode = DragMode.VOLUME
                            initialValue = currentVolumeFractionProvider()
                        }
                    }
                }

                when (dragMode) {
                    DragMode.BRIGHTNESS -> {
                        val newBrightness = StreamUrlValidator.computeAdjustedBrightness(
                            startBrightness = initialValue,
                            deltaY = dy,
                            surfaceHeightPx = targetView.height.toFloat()
                        )
                        onBrightnessChanged(newBrightness)
                    }

                    DragMode.VOLUME -> {
                        val newVolume = StreamUrlValidator.computeAdjustedVolume(
                            startFraction = initialValue,
                            deltaY = dy,
                            surfaceHeightPx = targetView.height.toFloat()
                        )
                        onVolumeChanged(newVolume)
                    }

                    DragMode.NONE -> Unit
                }
            }

            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL -> {
                if (dragMode != DragMode.NONE) {
                    dragMode = DragMode.NONE
                    onGestureEnd()
                }
            }
        }
        return true
    }
}
