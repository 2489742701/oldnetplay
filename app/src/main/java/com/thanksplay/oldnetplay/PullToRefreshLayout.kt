package com.thanksplay.oldnetplay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewConfiguration
import android.view.animation.Animation
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.view.animation.Transformation
import android.widget.FrameLayout

class PullToRefreshLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    private var targetView: View? = null
    private var refreshListener: OnRefreshListener? = null
    
    private var isRefreshing = false
    private var isBeingDragged = false
    private var startY = 0f
    private var currentY = 0f
    
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val maxPullDistance = dpToPx(80)
    private val triggerDistance = dpToPx(60)
    
    // 触发刷新的起始区域：屏幕顶部 100dp 区域
    // 只有从这个区域开始下拉才能触发刷新，避免误触
    // 这个区域足够小，不会影响页面正常滑动
    private val refreshTriggerZoneHeight = dpToPx(100)
    
    private var currentHeaderHeight = 0
    
    private val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val progressPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    
    private var arrowAngle = 0f
    private var isArrowUp = true
    private var rotationAngle = 0f
    
    private var canPullDown = true
    
    private val refreshHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val rotateRunnable = object : Runnable {
        override fun run() {
            if (isRefreshing) {
                rotationAngle += 8f
                if (rotationAngle >= 360) rotationAngle = 0f
                invalidate()
                refreshHandler.postDelayed(this, 16)
            }
        }
    }
    
    interface OnRefreshListener {
        fun onRefresh()
    }
    
    init {
        headerPaint.color = Color.parseColor("#4CAF50")
        headerPaint.style = Paint.Style.FILL
        
        arrowPaint.color = Color.WHITE
        arrowPaint.style = Paint.Style.FILL_AND_STROKE
        arrowPaint.strokeWidth = dpToPx(2).toFloat()
        
        textPaint.color = Color.WHITE
        textPaint.textSize = spToPx(12).toFloat()
        textPaint.textAlign = Paint.Align.CENTER
        
        progressPaint.color = Color.WHITE
        progressPaint.style = Paint.Style.STROKE
        progressPaint.strokeWidth = dpToPx(3).toFloat()
        progressPaint.strokeCap = Paint.Cap.ROUND
        
        setWillNotDraw(false)
    }
    
    fun setOnRefreshListener(listener: OnRefreshListener) {
        refreshListener = listener
    }
    
    fun setRefreshing(refreshing: Boolean) {
        if (refreshing && !isRefreshing) {
            isRefreshing = true
            animateHeaderTo(triggerDistance)
            startRotateAnimation()
        } else if (!refreshing && isRefreshing) {
            isRefreshing = false
            stopRotateAnimation()
            animateHeaderTo(0)
        }
    }
    
    fun setCanPullDown(canPull: Boolean) {
        canPullDown = canPull
    }
    
    fun setRefreshColor(color: Int) {
        headerPaint.color = color
        invalidate()
    }
    
    fun setRefreshColorHex(colorHex: String) {
        try {
            headerPaint.color = Color.parseColor(colorHex)
            invalidate()
        } catch (e: Exception) {
            headerPaint.color = Color.parseColor("#4CAF50")
            invalidate()
        }
    }
    
    private fun startRotateAnimation() {
        refreshHandler.post(rotateRunnable)
    }
    
    private fun stopRotateAnimation() {
        refreshHandler.removeCallbacks(rotateRunnable)
        rotationAngle = 0f
    }
    
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (childCount > 0) {
            targetView = getChildAt(0)
        }
    }
    
    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        stopRotateAnimation()
    }
    
    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (!canPullDown || isRefreshing) {
            return false
        }
        
        when (ev.action) {
            MotionEvent.ACTION_DOWN -> {
                startY = ev.y
                isBeingDragged = false
            }
            MotionEvent.ACTION_MOVE -> {
                currentY = ev.y
                val deltaY = currentY - startY
                
                // 检查触摸起始位置是否在屏幕顶部 100dp 区域内
                // 只有从这个区域开始下拉才能触发刷新
                val isInTriggerZone = startY < refreshTriggerZoneHeight
                
                if (deltaY > touchSlop && !canChildScrollUp() && isInTriggerZone) {
                    isBeingDragged = true
                    return true
                }
            }
        }
        
        return super.onInterceptTouchEvent(ev)
    }
    
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (!canPullDown) {
            return false
        }
        
        // 检查触摸起始位置是否在触发区域内（屏幕顶部 100dp）
        val isInTriggerZone = startY < refreshTriggerZoneHeight
        
        when (ev.action) {
            MotionEvent.ACTION_MOVE -> {
                currentY = ev.y
                val deltaY = (currentY - startY) * 0.5f
                
                // 只有在触发区域内才开始下拉刷新
                if (deltaY > 0 && !canChildScrollUp() && isInTriggerZone) {
                    currentHeaderHeight = Math.min(deltaY.toInt(), maxPullDistance)
                    
                    if (currentHeaderHeight >= triggerDistance && isArrowUp) {
                        isArrowUp = false
                        arrowAngle = 180f
                    } else if (currentHeaderHeight < triggerDistance && !isArrowUp) {
                        isArrowUp = true
                        arrowAngle = 0f
                    }
                    
                    invalidate()
                    return true
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (currentHeaderHeight >= triggerDistance) {
                    isRefreshing = true
                    animateHeaderTo(triggerDistance)
                    startRotateAnimation()
                    refreshListener?.onRefresh()
                } else {
                    animateHeaderTo(0)
                }
                isBeingDragged = false
                return true
            }
        }
        
        return super.onTouchEvent(ev)
    }
    
    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        
        if (currentHeaderHeight > 0) {
            val headerTop = 0f
            val headerBottom = currentHeaderHeight.toFloat()
            
            val path = Path()
            path.moveTo(0f, headerTop)
            path.lineTo(width.toFloat(), headerTop)
            path.lineTo(width.toFloat(), headerBottom - dpToPx(20))
            path.quadTo(width / 2f, headerBottom + dpToPx(10), 0f, headerBottom - dpToPx(20))
            path.close()
            
            canvas.drawPath(path, headerPaint)
            
            val centerX = width / 2f
            val centerY = currentHeaderHeight / 2f
            
            if (isRefreshing) {
                canvas.save()
                canvas.rotate(rotationAngle, centerX, centerY)
                
                val circleRadius = dpToPx(12)
                val rect = RectF(
                    centerX - circleRadius,
                    centerY - circleRadius,
                    centerX + circleRadius,
                    centerY + circleRadius
                )
                canvas.drawArc(rect, 0f, 270f, false, progressPaint)
                
                canvas.restore()
            } else {
                canvas.save()
                canvas.rotate(arrowAngle, centerX, centerY)
                
                val arrowSize = dpToPx(12)
                val arrowPath = Path()
                arrowPath.moveTo(centerX, centerY - arrowSize)
                arrowPath.lineTo(centerX - arrowSize, centerY + arrowSize / 2)
                arrowPath.lineTo(centerX + arrowSize, centerY + arrowSize / 2)
                arrowPath.close()
                canvas.drawPath(arrowPath, arrowPaint)
                
                canvas.restore()
            }
            
            val text = if (isRefreshing) "正在刷新..." else if (currentHeaderHeight >= triggerDistance) "松开刷新" else "下拉刷新"
            canvas.drawText(text, centerX, (currentHeaderHeight - dpToPx(12)).toFloat(), textPaint)
        }
    }
    
    private fun animateHeaderTo(targetHeight: Int) {
        val startHeight = currentHeaderHeight
        val diff = targetHeight - startHeight
        
        val animation = object : Animation() {
            override fun applyTransformation(interpolatedTime: Float, t: Transformation?) {
                currentHeaderHeight = (startHeight + diff * interpolatedTime).toInt()
                invalidate()
            }
        }
        
        animation.duration = 200
        animation.interpolator = DecelerateInterpolator()
        startAnimation(animation)
    }
    
    private fun canChildScrollUp(): Boolean {
        val target = targetView ?: return false
        
        if (target is ViewGroup) {
            return canViewScrollUp(target)
        }
        
        return target.canScrollVertically(-1)
    }
    
    private fun canViewScrollUp(view: View): Boolean {
        if (view.canScrollVertically(-1)) {
            return true
        }
        
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                val child = view.getChildAt(i)
                if (canViewScrollUp(child)) {
                    return true
                }
            }
        }
        
        return false
    }
    
    private fun dpToPx(dp: Int): Int {
        return (dp * resources.displayMetrics.density).toInt()
    }
    
    private fun spToPx(sp: Int): Int {
        return (sp * resources.displayMetrics.scaledDensity).toInt()
    }
}
