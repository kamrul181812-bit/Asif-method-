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
import com.example.overlay.OverlayLayoutPlanner.OverlayShortcutSlot
import com.example.overlay.OverlayLayoutPlanner.ShortcutKind
import com.example.util.AppIconBitmapCache
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Manages the WindowManager TYPE_APPLICATION_OVERLAY floating launcher (V2).
 *
 * Key V2 behaviour:
 * - Balanced vertical layout supporting 1+1, 2+2, and 3+3 shortcuts around the central hub.
 * - First upper shortcut = Island Setup Automation (long-press).
 * - First lower shortcut = Work Play Store Install Automation (long-press).
 * - Remaining user app shortcuts alternate above & below the hub with pagination when >4 user apps.
 * - Single tap on central logo ONLY resets all app value sequences to their first value.
 * - Expand/collapse is a SEPARATE dedicated chevron toggle button beside the central hub.
 * - Draggable with smooth edge snapping; zero sequence numbers or value labels on the overlay.
 */
class FloatingOverlayManager(
    context: Context,
    private val iconCache: AppIconBitmapCache,
    private val onAppLongPressed: (packageName: String) -> Unit,
    private val onIslandLongPressed: () -> Unit,
    private val onWorkPlayLongPressed: () -> Unit,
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
    private var centerRow: LinearLayout? = null
    private var hubView: FrameLayout? = null
    private var expandToggleView: ImageView? = null
    private var bottomContainer: LinearLayout? = null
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
                arrangeCenterRowForDockSide()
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
            centerRow = null
            hubView = null
            expandToggleView = null
            bottomContainer = null
            layoutParams = null
        }
    }

    fun updateApps(newApps: List<ConfiguredApplication>) {
        mainHandler.post {
            apps = newApps
            val totalPages = OverlayLayoutPlanner.totalPages(apps.size)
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
            if (dockChanged) {
                arrangeCenterRowForDockSide()
            }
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

        val center = LinearLayout(appContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            clipChildren = false
            clipToPadding = false
        }

        val hub = createHubButton()
        val toggle = createExpandToggleButton()

        val bottom = LinearLayout(appContext).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            clipChildren = false
            clipToPadding = false
        }

        topContainer = top
        centerRow = center
        hubView = hub
        expandToggleView = toggle
        bottomContainer = bottom

        root.addView(top)
        root.addView(center)
        root.addView(bottom)

        arrangeCenterRowForDockSide()
        return root
    }

    private fun arrangeCenterRowForDockSide() {
        val center = centerRow ?: return
        val hub = hubView ?: return
        val toggle = expandToggleView ?: return
        center.removeAllViews()
        if (settings.dockSide == UserSettings.DOCK_LEFT) {
            center.addView(hub)
            center.addView(toggle)
            rootView?.gravity = Gravity.START
            topContainer?.gravity = Gravity.START
            bottomContainer?.gravity = Gravity.START
        } else {
            center.addView(toggle)
            center.addView(hub)
            rootView?.gravity = Gravity.END
            topContainer?.gravity = Gravity.END
            bottomContainer?.gravity = Gravity.END
        }
        updateShortcutColumnAlignment()
    }

    private fun updateShortcutColumnAlignment() {
        val hubSize = dp(settings.buttonSizeDp.coerceIn(38, 64))
        val iconSize = dp(settings.iconSizeDp.coerceIn(30, 52))
        val alignMargin = ((hubSize - iconSize) / 2).coerceAtLeast(0)
        val isLeft = settings.dockSide == UserSettings.DOCK_LEFT
        topContainer?.setPadding(
            if (isLeft) alignMargin else 0,
            0,
            if (isLeft) 0 else alignMargin,
            0
        )
        bottomContainer?.setPadding(
            if (isLeft) alignMargin else 0,
            0,
            if (isLeft) 0 else alignMargin,
            0
        )
    }

    private fun createExpandToggleButton(): ImageView {
        val sizePx = dp(30)
        return ImageView(appContext).apply {
            layoutParams = LinearLayout.LayoutParams(sizePx, sizePx).apply {
                setMargins(dp(4), 0, dp(4), 0)
            }
            setPadding(dp(5), dp(5), dp(5), dp(5))
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#E60F1629"))
                setStroke(dp(1), Color.parseColor("#AA38BDF8"))
            }
            elevation = dp(6).toFloat()
            contentDescription = appContext.getString(R.string.cd_toggle_expand)
            updateExpandToggleIcon(this)
            setOnClickListener { view ->
                performSubtleHaptic(view, strong = false)
                if (settings.animationsEnabled) {
                    view.animate().scaleX(0.84f).scaleY(0.84f).setDuration(70)
                        .withEndAction {
                            view.animate().scaleX(1f).scaleY(1f).setDuration(120)
                                .setInterpolator(OvershootInterpolator(1.3f)).start()
                        }.start()
                }
                toggleExpanded()
            }
        }
    }

    private fun updateExpandToggleIcon(target: ImageView? = expandToggleView) {
        target?.setImageResource(
            if (isExpanded) R.drawable.ic_overlay_collapse
            else R.drawable.ic_overlay_expand
        )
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
                    val isShortTap = (event.eventTime - event.downTime) < ViewConfiguration.getLongPressTimeout()
                    if (isDragging) {
                        if (settings.animationsEnabled) {
                            view.animate().scaleX(1f).scaleY(1f).setDuration(140)
                                .setInterpolator(OvershootInterpolator(1.4f)).start()
                        }
                        snapToNearestEdgeAndSave()
                    } else if (isShortTap) {
                        // V2 rule: Single tap on central hub ONLY resets all sequence counters.
                        // It MUST NOT expand or collapse the launcher.
                        performSubtleHaptic(view, strong = false)
                        playHubResetPulse(view)
                        onHubResetTapped()
                    } else if (settings.animationsEnabled) {
                        view.animate().scaleX(1f).scaleY(1f).setDuration(120).start()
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

    private fun playHubResetPulse(hub: View) {
        if (!settings.animationsEnabled) return
        hub.animate().scaleX(1.10f).scaleY(1.10f).setDuration(110)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction {
                hub.animate().scaleX(1f).scaleY(1f).setDuration(160)
                    .setInterpolator(OvershootInterpolator(1.5f)).start()
            }.start()
    }

    private fun toggleExpanded() {
        val oldHubCenterY = getCurrentHubCenterY()
        isExpanded = !isExpanded
        updateExpandToggleIcon()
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

        if (!isExpanded) {
            top.visibility = View.GONE
            bottom.visibility = View.GONE
            return
        }

        top.visibility = View.VISIBLE
        bottom.visibility = View.VISIBLE

        val planned = OverlayLayoutPlanner.planPage(apps, currentPage)
        currentPage = planned.pageIndex

        if (planned.totalPages > 1) {
            top.addView(createPageButton(isNext = false))
        }
        planned.upperSlots.forEachIndexed { idx, slot ->
            top.addView(createShortcutIconView(slot, revealOrder = planned.upperSlots.size - idx))
        }

        planned.lowerSlots.forEachIndexed { idx, slot ->
            bottom.addView(createShortcutIconView(slot, revealOrder = idx + 1))
        }
        if (planned.totalPages > 1) {
            bottom.addView(createPageButton(isNext = true))
        }
    }

    private fun createShortcutIconView(slot: OverlayShortcutSlot, revealOrder: Int): View {
        val sizePx = dp(settings.iconSizeDp.coerceIn(30, 52))
        val strokeHex = when (slot.kind) {
            ShortcutKind.ISLAND_SETUP -> "#AA22D3EE"
            ShortcutKind.WORK_PLAY_STORE -> "#AAA855F7"
            ShortcutKind.USER_APP -> "#8838BDF8"
        }

        val frame = FrameLayout(appContext).apply {
            layoutParams = LinearLayout.LayoutParams(sizePx, sizePx).apply {
                setMargins(0, dp(3), 0, dp(3))
            }
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#DD0F1629"))
                setStroke(dp(1), Color.parseColor(strokeHex))
            }
            elevation = dp(5).toFloat()
            contentDescription = when (slot.kind) {
                ShortcutKind.ISLAND_SETUP -> appContext.getString(R.string.cd_island_shortcut)
                ShortcutKind.WORK_PLAY_STORE -> appContext.getString(R.string.cd_work_play_shortcut)
                ShortcutKind.USER_APP -> slot.label
            }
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
            val bmp = iconCache.getCached(slot.packageName) ?: iconCache.loadIconBlocking(slot.packageName)
            if (bmp != null) {
                setImageBitmap(bmp)
            } else {
                when (slot.kind) {
                    ShortcutKind.ISLAND_SETUP -> {
                        setImageResource(R.drawable.ic_island_shortcut)
                        clearColorFilter()
                    }

                    ShortcutKind.WORK_PLAY_STORE -> {
                        setImageResource(R.drawable.ic_work_play_shortcut)
                        clearColorFilter()
                    }

                    ShortcutKind.USER_APP -> {
                        setImageResource(R.drawable.ic_notification_logo)
                        setColorFilter(Color.parseColor("#38BDF8"))
                    }
                }
            }
        }
        frame.addView(iconView)

        if (settings.animationsEnabled) {
            frame.alpha = 0f
            frame.scaleX = 0.6f
            frame.scaleY = 0.6f
            frame.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .setStartDelay((revealOrder * 20L).coerceAtMost(80L))
                .setDuration(140L)
                .setInterpolator(DecelerateInterpolator())
                .start()
        }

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
            when (slot.kind) {
                ShortcutKind.ISLAND_SETUP -> onIslandLongPressed()
                ShortcutKind.WORK_PLAY_STORE -> onWorkPlayLongPressed()
                ShortcutKind.USER_APP -> onAppLongPressed(slot.packageName)
            }
            true
        }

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
        val btnSize = dp(24)
        return ImageView(appContext).apply {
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
                if (isNext) R.drawable.ic_overlay_collapse
                else R.drawable.ic_overlay_expand
            )
            contentDescription = appContext.getString(
                if (isNext) R.string.cd_page_next else R.string.cd_page_prev
            )
            setOnClickListener {
                val pages = OverlayLayoutPlanner.totalPages(apps.size)
                if (pages > 1) {
                    currentPage = if (isNext) (currentPage + 1) % pages else (currentPage - 1 + pages) % pages
                    renderShortcutColumn()
                    rootView?.post { clampWithinScreen() }
                }
            }
        }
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
        updateShortcutColumnAlignment()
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
        val viewW = rootView?.measuredWidth?.takeIf { it > 0 } ?: (hubSize + dp(40))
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
        val center = centerRow ?: return lp.y
        return lp.y + center.top + (center.height / 2)
    }

    private fun recenterAroundHubY(targetHubCenterY: Int) {
        val lp = layoutParams ?: return
        val center = centerRow ?: return
        val hubOffset = center.top + (center.height / 2)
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
            arrangeCenterRowForDockSide()
            onPositionCommitted(dockSide, yFraction)
            return
        }

        settings = settings.copy(dockSide = dockSide, buttonYFraction = yFraction)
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
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    arrangeCenterRowForDockSide()
                }
            })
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
        arrangeCenterRowForDockSide()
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
}
