package com.example.overlay

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.DisplayMetrics
import android.util.TypedValue
import android.view.Display
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.Surface
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import com.example.R
import com.example.data.db.ConfiguredApplication
import com.example.data.db.UserSettings
import com.example.util.AppIconBitmapCache
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Manages the WindowManager TYPE_APPLICATION_OVERLAY floating launcher.
 *
 * Design rules:
 * - Single overlay window guaranteed (no duplicates).
 * - Lightweight native Android Views for ultra-low RAM usage.
 * - Default right-side edge dock, freely draggable and edge-snapping.
 * - Collapsed state: compact circular Asif's Method logo.
 * - Expanded state: strictly VERTICAL stack with max 3 app icons above and 3 below central logo.
 * - Pagination controls appear only when > 6 configured apps exist.
 * - ZERO sequence numbers, ZERO value labels, ZERO toast notifications on the overlay.
 * - Single tap on central logo silently resets all sequences AND toggles expand/collapse.
 * - Long press on any app icon silently executes next sequential paste for that app.
 */
class FloatingOverlayManager(
    context: Context,
    private val iconCache: AppIconBitmapCache,
    private val onAppLongPressed: (packageName: String) -> Unit,
    private val onHubResetTapped: () -> Unit,
    private val onPositionCommitted: (dockSide: String, yFraction: Float) -> Unit
) {
    private val appContext = context.applicationContext
    private val windowManager =
        appContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val touchSlop = ViewConfiguration.get(appContext).scaledTouchSlop

    private var rootView: LinearLayout? = null
    private var topContainer: LinearLayout? = null
    private var bottomContainer: LinearLayout? = null
    private var hubView: FrameLayout? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var isAttached = false

    private var apps: List<ConfiguredApplication> = emptyList()
    private var settings: UserSettings = UserSettings()
    private var isExpanded = false
    private var currentPage = 0

    private var lastHubSizePx = 0
    private var snapAnimator: ValueAnimator? = null

    fun show() {
        mainHandler.post {
            if (isAttached) {
                refreshLayout()
                return@post
            }
            val lp = createLayoutParams()
            val container = buildRootView()
            layoutParams = lp
            rootView = container
            try {
                windowManager.addView(container, lp)
                isAttached = true
                applySettingsVisuals()
                renderShortcutColumn()
                positionFromSettings()
            } catch (_: Exception) {
                rootView = null
                layoutParams = null
                isAttached = false
            }
        }
    }

    fun hide() {
        mainHandler.post {
            snapAnimator?.cancel()
            snapAnimator = null
            val view = rootView ?: return@post
            if (isAttached) {
                try {
                    windowManager.removeView(view)
                } catch (_: Exception) {
                }
            }
            isAttached = false
            isExpanded = false
            rootView = null
            topContainer = null
            bottomContainer = null
            hubView = null
            layoutParams = null
        }
    }

    fun updateApps(newApps: List<ConfiguredApplication>) {
        mainHandler.post {
            apps = newApps
            val totalPages = pageCount()
            if (currentPage >= totalPages) {
                currentPage = (totalPages - 1).coerceAtLeast(0)
            }
            if (isAttached && isExpanded) {
                renderShortcutColumn()
                clampWithinScreen()
            }
        }
    }

    fun updateSettings(newSettings: UserSettings) {
        mainHandler.post {
            val dockChanged = settings.dockSide != newSettings.dockSide
            val yChanged = abs(settings.buttonYFraction - newSettings.buttonYFraction) > 0.01f
            settings = newSettings
            if (!isAttached) return@post
            applySettingsVisuals()
            if (isExpanded) {
                renderShortcutColumn()
            }
            if (dockChanged || yChanged) {
                positionFromSettings()
            } else {
                clampWithinScreen()
            }
        }
    }

    fun onConfigurationChanged() {
        mainHandler.post {
            if (!isAttached) return@post
            positionFromSettings()
        }
    }

    private fun pageCount(): Int {
        if (apps.isEmpty()) return 1
        return ceil(apps.size / PAGE_CAPACITY.toDouble()).toInt()
    }

    private fun createLayoutParams(): WindowManager.LayoutParams {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        return WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 0
            y = 300
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildRootView(): LinearLayout {
        val root = LinearLayout(appContext).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            clipChildren = false
            clipToPadding = false
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }

        val top = LinearLayout(appContext).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            clipChildren = false
            clipToPadding = false
        }

        val hub = createHubButton()

        val bottom = LinearLayout(appContext).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            clipChildren = false
            clipToPadding = false
        }

        root.addView(top)
        root.addView(hub)
        root.addView(bottom)

        topContainer = top
        hubView = hub
        bottomContainer = bottom
        return root
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun createHubButton(): FrameLayout {
        val hubSize = dp(settings.buttonSizeDp.coerceIn(38, 64))
        lastHubSizePx = hubSize

        val container = FrameLayout(appContext).apply {
            layoutParams = LinearLayout.LayoutParams(hubSize, hubSize).apply {
                setMargins(0, dp(4), 0, dp(4))
            }
            contentDescription = appContext.getString(R.string.cd_floating_hub)
            background = createHubBackground()
            elevation = dp(8).toFloat()
        }

        val logo = ImageView(appContext).apply {
            val inset = dp(4)
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            ).apply {
                setMargins(inset, inset, inset, inset)
            }
            setImageResource(R.drawable.asif_logo_foreground_1798646147553)
            scaleType = ImageView.ScaleType.CENTER_CROP
            clipToOutline = true
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#090F1F"))
            }
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
        }

        container.addView(logo)

        var downRawX = 0f
        var downRawY = 0f
        var startX = 0
        var startY = 0
        var isDragging = false

        container.setOnTouchListener { view, event ->
            val lp = layoutParams ?: return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    snapAnimator?.cancel()
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startX = lp.x
                    startY = lp.y
                    isDragging = false
                    if (settings.animationsEnabled) {
                        view.animate().scaleX(0.92f).scaleY(0.92f).setDuration(90).start()
                    }
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    if (!isDragging && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                        isDragging = true
                    }
                    if (isDragging) {
                        val (screenW, screenH) = getDisplayDimensions()
                        val viewW = rootView?.width?.coerceAtLeast(hubSize) ?: hubSize
                        val viewH = rootView?.height?.coerceAtLeast(hubSize) ?: hubSize
                        lp.x = (startX + dx.roundToInt()).coerceIn(0, (screenW - viewW).coerceAtLeast(0))
                        lp.y = (startY + dy.roundToInt()).coerceIn(dp(24), (screenH - viewH - dp(24)).coerceAtLeast(dp(24)))
                        safeUpdateLayout(lp)
                    }
                    true
                }

                MotionEvent.ACTION_UP -> {
                    if (settings.animationsEnabled) {
                        view.animate().scaleX(1f).scaleY(1f).setDuration(140)
                            .setInterpolator(OvershootInterpolator(1.6f)).start()
                    }
                    if (isDragging) {
                        snapToNearestEdgeAndSave()
                    } else {
                        performSubtleHaptic(view, strong = false)
                        onHubResetTapped()
                        toggleExpanded()
                    }
                    true
                }

                MotionEvent.ACTION_CANCEL -> {
                    if (settings.animationsEnabled) {
                        view.animate().scaleX(1f).scaleY(1f).setDuration(120).start()
                    }
                    true
                }

                else -> false
            }
        }

        return container
    }

    private fun toggleExpanded() {
        val oldHubCenterY = getCurrentHubCenterY()
        isExpanded = !isExpanded
        renderShortcutColumn()
        rootView?.post {
            recenterAroundHubY(oldHubCenterY)
            clampWithinScreen()
        }
    }

    private fun renderShortcutColumn() {
        val top = topContainer ?: return
        val bottom = bottomContainer ?: return
        top.removeAllViews()
        bottom.removeAllViews()

        if (!isExpanded || apps.isEmpty()) {
            top.visibility = View.GONE
            bottom.visibility = View.GONE
            return
        }

        top.visibility = View.VISIBLE
        bottom.visibility = View.VISIBLE

        val totalPages = pageCount()
        val pageStart = currentPage * PAGE_CAPACITY
        val pageApps = apps.subList(
            pageStart.coerceAtMost(apps.size),
            (pageStart + PAGE_CAPACITY).coerceAtMost(apps.size)
        )

        // Strictly max 3 app icons above and max 3 below the central hub logo.
        val aboveApps = pageApps.take(MAX_PER_SIDE)
        val belowApps = pageApps.drop(MAX_PER_SIDE).take(MAX_PER_SIDE)

        if (totalPages > 1) {
            top.addView(createPageButton(isNext = false))
        }
        aboveApps.forEachIndexed { idx, app ->
            top.addView(createAppIconView(app, revealOrder = aboveApps.size - idx))
        }

        belowApps.forEachIndexed { idx, app ->
            bottom.addView(createAppIconView(app, revealOrder = idx + 1))
        }
        if (totalPages > 1) {
            bottom.addView(createPageButton(isNext = true))
        }
    }

    private fun createAppIconView(app: ConfiguredApplication, revealOrder: Int): View {
        val sizePx = dp(settings.iconSizeDp.coerceIn(30, 52))
        val frame = FrameLayout(appContext).apply {
            layoutParams = LinearLayout.LayoutParams(sizePx, sizePx).apply {
                setMargins(0, dp(3), 0, dp(3))
            }
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#CC0F1629"))
                setStroke(dp(1), Color.parseColor("#8838BDF8"))
            }
            elevation = dp(5).toFloat()
            contentDescription = app.appLabel
            isLongClickable = true
            isClickable = true
        }

        val iconView = ImageView(appContext).apply {
            val inset = dp(4)
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            ).apply {
                setMargins(inset, inset, inset, inset)
            }
            scaleType = ImageView.ScaleType.FIT_CENTER
            val bmp = iconCache.getCached(app.packageName) ?: iconCache.loadIconBlocking(app.packageName)
            if (bmp != null) {
                setImageBitmap(bmp)
            } else {
                setImageResource(R.drawable.ic_notification_logo)
                setColorFilter(Color.parseColor("#38BDF8"))
            }
        }
        frame.addView(iconView)

        // Subtle entrance transition when expanding
        if (settings.animationsEnabled) {
            frame.alpha = 0f
            frame.scaleX = 0.6f
            frame.scaleY = 0.6f
            frame.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .setStartDelay((revealOrder * 22L).coerceAtMost(90L))
                .setDuration(150L)
                .setInterpolator(DecelerateInterpolator())
                .start()
        }

        // Silent sequential paste on LONG PRESS ONLY (no toasts, no numbers, no labels).
        frame.setOnLongClickListener { view ->
            performSubtleHaptic(view, strong = true)
            if (settings.animationsEnabled) {
                view.animate().scaleX(0.84f).scaleY(0.84f).setDuration(75)
                    .withEndAction {
                        view.animate().scaleX(1.06f).scaleY(1.06f).setDuration(100)
                            .withEndAction {
                                view.animate().scaleX(1f).scaleY(1f).setDuration(90).start()
                            }.start()
                    }.start()
            }
            onAppLongPressed(app.packageName)
            true
        }

        // Subtle tap bounce without triggering paste (paste requires intentional long-press).
        frame.setOnClickListener { view ->
            if (settings.animationsEnabled) {
                view.animate().scaleX(0.92f).scaleY(0.92f).setDuration(70)
                    .withEndAction {
                        view.animate().scaleX(1f).scaleY(1f).setDuration(110).start()
                    }.start()
            }
        }

        return frame
    }

    private fun createPageButton(isNext: Boolean): View {
        val btnSize = dp(26)
        val view = ImageView(appContext).apply {
            layoutParams = LinearLayout.LayoutParams(btnSize, btnSize).apply {
                setMargins(0, dp(2), 0, dp(2))
            }
            setPadding(dp(4), dp(4), dp(4), dp(4))
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#B30F1629"))
                setStroke(dp(1), Color.parseColor("#668B5CF6"))
            }
            setImageResource(
                if (isNext) android.R.drawable.arrow_down_float
                else android.R.drawable.arrow_up_float
            )
            setColorFilter(Color.parseColor("#E2E8F0"))
            contentDescription = appContext.getString(
                if (isNext) R.string.cd_page_next else R.string.cd_page_prev
            )
            setOnClickListener {
                val pages = pageCount()
                if (pages > 1) {
                    currentPage = if (isNext) (currentPage + 1) % pages else (currentPage - 1 + pages) % pages
                    renderShortcutColumn()
                    rootView?.post { clampWithinScreen() }
                }
            }
        }
        return view
    }

    private fun applySettingsVisuals() {
        val root = rootView ?: return
        val hub = hubView ?: return
        root.alpha = settings.buttonOpacity.coerceIn(0.35f, 1.0f)

        val hubSize = dp(settings.buttonSizeDp.coerceIn(38, 64))
        if (hubSize != lastHubSizePx) {
            lastHubSizePx = hubSize
            hub.layoutParams = (hub.layoutParams as LinearLayout.LayoutParams).apply {
                width = hubSize
                height = hubSize
            }
            hub.requestLayout()
        }
        hub.background = createHubBackground()
    }

    private fun createHubBackground(): GradientDrawable {
        return GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(
                Color.parseColor("#38BDF8"),
                Color.parseColor("#8B5CF6")
            )
        ).apply {
            shape = GradientDrawable.OVAL
        }
    }

    private fun positionFromSettings() {
        val lp = layoutParams ?: return
        val (screenW, screenH) = getDisplayDimensions()
        val hubSize = dp(settings.buttonSizeDp.coerceIn(38, 64))
        val viewW = rootView?.measuredWidth?.takeIf { it > 0 } ?: (hubSize + dp(8))
        val viewH = rootView?.height?.takeIf { it > 0 } ?: (hubSize + dp(16))

        val edgePadding = dp(6)
        lp.x = if (settings.dockSide == UserSettings.DOCK_LEFT) {
            edgePadding
        } else {
            (screenW - viewW - edgePadding).coerceAtLeast(edgePadding)
        }
        val maxY = (screenH - viewH - dp(32)).coerceAtLeast(dp(32))
        lp.y = (screenH * settings.buttonYFraction.coerceIn(0.08f, 0.88f)).roundToInt()
            .coerceIn(dp(32), maxY)
        safeUpdateLayout(lp)
    }

    private fun getCurrentHubCenterY(): Int {
        val lp = layoutParams ?: return 300
        val hub = hubView ?: return lp.y
        return lp.y + hub.top + (hub.height / 2)
    }

    private fun recenterAroundHubY(targetHubCenterY: Int) {
        val lp = layoutParams ?: return
        val hub = hubView ?: return
        val hubOffset = hub.top + (hub.height / 2)
        lp.y = targetHubCenterY - hubOffset
        safeUpdateLayout(lp)
    }

    private fun clampWithinScreen() {
        val lp = layoutParams ?: return
        val view = rootView ?: return
        val (screenW, screenH) = getDisplayDimensions()
        val viewW = view.width.coerceAtLeast(lastHubSizePx)
        val viewH = view.height.coerceAtLeast(lastHubSizePx)
        val edgePadding = dp(6)
        lp.x = if (settings.dockSide == UserSettings.DOCK_LEFT) {
            edgePadding
        } else {
            (screenW - viewW - edgePadding).coerceAtLeast(edgePadding)
        }
        lp.y = lp.y.coerceIn(dp(24), (screenH - viewH - dp(24)).coerceAtLeast(dp(24)))
        safeUpdateLayout(lp)
    }

    private fun snapToNearestEdgeAndSave() {
        val lp = layoutParams ?: return
        val view = rootView ?: return
        val (screenW, screenH) = getDisplayDimensions()
        val viewW = view.width.coerceAtLeast(lastHubSizePx)
        val centerX = lp.x + viewW / 2
        val snapLeft = centerX < screenW / 2
        val edgePadding = dp(6)
        val targetX = if (snapLeft) edgePadding else (screenW - viewW - edgePadding).coerceAtLeast(edgePadding)
        val dockSide = if (snapLeft) UserSettings.DOCK_LEFT else UserSettings.DOCK_RIGHT
        val yFraction = (lp.y.toFloat() / screenH.coerceAtLeast(1)).coerceIn(0.08f, 0.88f)

        if (!settings.animationsEnabled) {
            lp.x = targetX
            safeUpdateLayout(lp)
            onPositionCommitted(dockSide, yFraction)
            return
        }

        snapAnimator?.cancel()
        snapAnimator = ValueAnimator.ofInt(lp.x, targetX).apply {
            duration = 170L
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                layoutParams?.let { params ->
                    params.x = anim.animatedValue as Int
                    safeUpdateLayout(params)
                }
            }
            start()
        }
        onPositionCommitted(dockSide, yFraction)
    }

    private fun safeUpdateLayout(lp: WindowManager.LayoutParams) {
        val view = rootView ?: return
        if (!isAttached) return
        try {
            windowManager.updateViewLayout(view, lp)
        } catch (_: Exception) {
        }
    }

    private fun refreshLayout() {
        applySettingsVisuals()
        renderShortcutColumn()
        clampWithinScreen()
    }

    private fun performSubtleHaptic(view: View, strong: Boolean) {
        if (!settings.hapticEnabled) return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val vm = appContext.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                    vm.defaultVibrator
                } else {
                    @Suppress("DEPRECATION")
                    appContext.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
                }
                if (vibrator.hasVibrator()) {
                    val duration = if (strong) 28L else 14L
                    val amp = if (strong) 120 else 60
                    vibrator.vibrate(VibrationEffect.createOneShot(duration, amp))
                    return
                }
            }
            view.performHapticFeedback(
                if (strong) HapticFeedbackConstants.LONG_PRESS
                else HapticFeedbackConstants.VIRTUAL_KEY
            )
        } catch (_: Exception) {
        }
    }

    private fun getDisplayDimensions(): Pair<Int, Int> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = windowManager.currentWindowMetrics.bounds
            bounds.width() to bounds.height()
        } else {
            val dm = DisplayMetrics()
            val displayManager = appContext.getSystemService(DisplayManager::class.java)
            val display = displayManager?.getDisplay(Display.DEFAULT_DISPLAY)
            @Suppress("DEPRECATION")
            display?.getRealMetrics(dm)
            val rotation = display?.rotation ?: Surface.ROTATION_0
            if (rotation == Surface.ROTATION_90 || rotation == Surface.ROTATION_270) {
                maxOf(dm.widthPixels, dm.heightPixels) to minOf(dm.widthPixels, dm.heightPixels)
            } else {
                dm.widthPixels to dm.heightPixels
            }
        }
    }

    private fun dp(value: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP,
        value.toFloat(),
        appContext.resources.displayMetrics
    ).roundToInt()

    private companion object {
        const val MAX_PER_SIDE = 3
        const val PAGE_CAPACITY = 6
    }
}
