package com.example.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.example.automation.UiNodeRef
import com.example.automation.UiTextNormalizer
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.withTimeoutOrNull
import java.util.ArrayDeque

/**
 * Single reusable AccessibilityService supporting:
 * 1. User-initiated sequential paste into focused editable fields.
 * 2. Event-driven UI automation for Island Setup & Work Play Store Installation workflows.
 *
 * Privacy & security guarantees:
 * - Never collects, stores, logs, or transmits typed text or passwords.
 * - Never runs continuous background polling.
 * - Only interacts with UI elements during an explicit user-triggered action.
 */
class SmartPasteAccessibilityService : AccessibilityService() {

    private val uiEvents = MutableSharedFlow<Unit>(
        replay = 0,
        extraBufferCapacity = 4,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED,
            AccessibilityEvent.TYPE_VIEW_CLICKED,
            AccessibilityEvent.TYPE_VIEW_FOCUSED,
            AccessibilityEvent.TYPE_VIEW_SCROLLED -> {
                uiEvents.tryEmit(Unit)
            }
        }
    }

    override fun onInterrupt() {
        // Nothing to interrupt.
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        if (instance === this) {
            instance = null
        }
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (instance === this) {
            instance = null
        }
        super.onDestroy()
    }

    // --- Event-driven wait (zero busy polling) ---

    suspend fun awaitUiEvent(timeoutMs: Long): Boolean {
        return withTimeoutOrNull(timeoutMs) {
            uiEvents.firstOrNull()
        } != null
    }

    // --- Sequential Paste Actions ---

    fun tryInsertTextDirectly(text: String): Boolean {
        val node = findFocusedEditableNode() ?: return false
        return try {
            val supportsSetText = node.actionList.any {
                it.id == AccessibilityNodeInfo.ACTION_SET_TEXT
            }
            if (!supportsSetText) {
                false
            } else {
                val args = Bundle().apply {
                    putCharSequence(
                        AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                        text
                    )
                }
                node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
            }
        } catch (_: Exception) {
            false
        } finally {
            safeRecycle(node)
        }
    }

    fun tryPasteFromClipboard(): Boolean {
        val node = findFocusedEditableNode() ?: return false
        return try {
            val supportsPaste = node.actionList.any {
                it.id == AccessibilityNodeInfo.ACTION_PASTE
            }
            if (!supportsPaste) false else node.performAction(AccessibilityNodeInfo.ACTION_PASTE)
        } catch (_: Exception) {
            false
        } finally {
            safeRecycle(node)
        }
    }

    // --- Automation UI Inspection & Actions ---

    fun currentActivePackage(): String? {
        val root = rootInActiveWindow ?: return null
        return try {
            root.packageName?.toString()
        } catch (_: Exception) {
            null
        } finally {
            safeRecycle(root)
        }
    }

    fun currentScreenSignature(): String {
        val root = rootInActiveWindow ?: return ""
        return try {
            val texts = mutableListOf<String>()
            var visibleNodeCount = 0
            var scrollableFingerprint = ""
            traverse(root) { node ->
                if (node.isVisibleToUser) {
                    visibleNodeCount++
                    if (node.isScrollable && scrollableFingerprint.isEmpty()) {
                        val r = Rect()
                        node.getBoundsInScreen(r)
                        scrollableFingerprint = "${r.width()}x${r.height()}"
                    }
                    if (texts.size < 20 && !node.isPassword) {
                        val t = node.text?.toString()?.trim()
                        if (!t.isNullOrEmpty()) {
                            texts.add(UiTextNormalizer.normalize(t))
                        } else {
                            val d = node.contentDescription?.toString()?.trim()
                            if (!d.isNullOrEmpty()) {
                                texts.add(UiTextNormalizer.normalize(d))
                            }
                        }
                    }
                }
            }
            val pkg = root.packageName?.toString().orEmpty()
            "$pkg|$visibleNodeCount|$scrollableFingerprint|${texts.joinToString("|")}"
        } catch (_: Exception) {
            ""
        } finally {
            safeRecycle(root)
        }
    }

    fun collectVisibleTexts(limit: Int = 100): List<String> {
        val root = rootInActiveWindow ?: return emptyList()
        return try {
            val out = mutableListOf<String>()
            collectTextsInternal(root, out, limit, depth = 0)
            out
        } catch (_: Exception) {
            emptyList()
        } finally {
            safeRecycle(root)
        }
    }

    /**
     * Collects a consistent snapshot of the active window's UI nodes in one bounded pass.
     * Captures unlabeled clickable ImageButton/ImageView nodes (such as Island's bottom-right
     * down-chevron control) plus numeric bounds and parentClickable metadata.
     * Never leaks live AccessibilityNodeInfo references outside this service.
     */
    fun snapshotNodes(maxNodes: Int = MAX_SNAPSHOT_NODES): List<UiNodeRef> {
        val root = rootInActiveWindow ?: return emptyList()
        return try {
            val out = ArrayList<UiNodeRef>(80)
            traverse(root, maxNodes = maxNodes) { node ->
                val isVisible = node.isVisibleToUser
                val hasText = !node.isPassword && (
                    !node.text.isNullOrBlank() ||
                        !node.contentDescription.isNullOrBlank()
                    )
                val cls = node.className?.toString().orEmpty()
                val isIconControl = cls.contains("ImageButton", ignoreCase = true) ||
                    cls.contains("ImageView", ignoreCase = true) ||
                    cls.endsWith("Button", ignoreCase = true)
                val hasId = !node.viewIdResourceName.isNullOrBlank()
                val isInteresting = hasText || node.isClickable || node.isScrollable ||
                    node.isEditable || (isIconControl && (node.isEnabled || hasId))
                if (isVisible && isInteresting) {
                    out.add(toRef(node, computeParentClickable = !node.isClickable && isIconControl || hasText))
                }
            }
            out
        } catch (_: Exception) {
            emptyList()
        } finally {
            safeRecycle(root)
        }
    }

    /**
     * Records a privacy-safe structural snapshot for troubleshooting Island/Play Store UI trees.
     * Never records passwords, OTPs, or editable field text.
     */
    fun buildDiagnosticSnapshot(maxLines: Int = 35): String {
        val root = rootInActiveWindow ?: return "pkg=<none> (no active root)"
        return try {
            val pkg = root.packageName?.toString().orEmpty()
            val lines = mutableListOf<String>()
            lines.add("pkg=$pkg")
            var count = 0
            traverse(root, maxNodes = MAX_TRAVERSAL_NODES) { node ->
                if (count >= maxLines) return@traverse
                if (!node.isVisibleToUser) return@traverse
                val cls = node.className?.toString()?.substringAfterLast('.').orEmpty()
                val id = node.viewIdResourceName?.substringAfterLast('/').orEmpty()
                val desc = if (node.isPassword || node.isEditable) "" else {
                    node.contentDescription?.toString()?.trim()?.take(28).orEmpty()
                }
                val isInteractive = node.isClickable || node.isScrollable ||
                    cls.contains("Button", ignoreCase = true) ||
                    cls.contains("Image", ignoreCase = true) ||
                    id.isNotEmpty() || desc.isNotEmpty()
                if (!isInteractive) return@traverse
                val r = Rect()
                node.getBoundsInScreen(r)
                val labelHint = when {
                    node.isPassword || node.isEditable -> "<redacted>"
                    desc.isNotEmpty() -> "desc='$desc'"
                    else -> ""
                }
                lines.add(
                    "$cls id='$id' click=${node.isClickable} en=${node.isEnabled} " +
                        "scr=${node.isScrollable} [${r.left},${r.top},${r.right},${r.bottom}] $labelHint".trim()
                )
                count++
            }
            val summary = lines.joinToString("\n")
            recordDiagnostic(summary)
            summary
        } catch (_: Exception) {
            "pkg=<error>"
        } finally {
            safeRecycle(root)
        }
    }

    /**
     * Performs a bounded vertical swipe upward (scrolling page content downward) using
     * AccessibilityService.dispatchGesture. Only invoked as a fallback when no accessible
     * down-arrow or scrollable ACTION_SCROLL_FORWARD node works.
     */
    fun performSafeSwipeUp(
        xFraction: Float = 0.5f,
        startYFraction: Float = 0.72f,
        endYFraction: Float = 0.30f,
        durationMs: Long = 320L
    ): Boolean {
        return try {
            val dm = resources.displayMetrics
            val w = dm.widthPixels.coerceAtLeast(320)
            val h = dm.heightPixels.coerceAtLeast(480)
            val x = (w * xFraction.coerceIn(0.25f, 0.75f))
            val startY = (h * startYFraction.coerceIn(0.45f, 0.85f))
            val endY = (h * endYFraction.coerceIn(0.15f, 0.55f))
            if (startY <= endY + 40f) return false

            val path = Path().apply {
                moveTo(x, startY)
                lineTo(x, endY)
            }
            val stroke = GestureDescription.StrokeDescription(
                path,
                0L,
                durationMs.coerceIn(180L, 600L)
            )
            val gesture = GestureDescription.Builder().addStroke(stroke).build()
            dispatchGesture(gesture, null, null)
        } catch (_: Exception) {
            false
        }
    }

    fun findNodesByText(
        candidates: List<String>,
        exact: Boolean,
        clickableOnly: Boolean
    ): List<UiNodeRef> {
        val root = rootInActiveWindow ?: return emptyList()
        val normalizedCandidates = candidates.map { UiTextNormalizer.normalize(it) }.filter { it.isNotEmpty() }
        if (normalizedCandidates.isEmpty()) return emptyList()
        return try {
            val matches = mutableListOf<UiNodeRef>()
            traverse(root) { node ->
                if (!node.isPassword && node.isVisibleToUser && (!clickableOnly || node.isClickable)) {
                    val raw = node.text?.toString()?.trim().orEmpty()
                    val norm = UiTextNormalizer.normalize(raw)
                    if (norm.isNotEmpty()) {
                        val matched = normalizedCandidates.any { candidate ->
                            if (exact) norm == candidate
                            else (" $norm ").contains(" $candidate ") || norm.contains(candidate)
                        }
                        if (matched) matches.add(toRef(node))
                    }
                }
            }
            matches
        } catch (_: Exception) {
            emptyList()
        } finally {
            safeRecycle(root)
        }
    }

    fun findNodesByContentDesc(
        candidates: List<String>,
        clickableOnly: Boolean
    ): List<UiNodeRef> {
        val root = rootInActiveWindow ?: return emptyList()
        val normalizedCandidates = candidates.map { UiTextNormalizer.normalize(it) }.filter { it.isNotEmpty() }
        if (normalizedCandidates.isEmpty()) return emptyList()
        return try {
            val matches = mutableListOf<UiNodeRef>()
            traverse(root) { node ->
                if (!node.isPassword && node.isVisibleToUser && (!clickableOnly || node.isClickable)) {
                    val raw = node.contentDescription?.toString()?.trim().orEmpty()
                    val norm = UiTextNormalizer.normalize(raw)
                    if (norm.isNotEmpty()) {
                        val matched = normalizedCandidates.any { candidate ->
                            (" $norm ").contains(" $candidate ") || norm.contains(candidate)
                        }
                        if (matched) matches.add(toRef(node))
                    }
                }
            }
            matches
        } catch (_: Exception) {
            emptyList()
        } finally {
            safeRecycle(root)
        }
    }

    fun findNodesByViewIdSuffix(suffixes: List<String>): List<UiNodeRef> {
        val root = rootInActiveWindow ?: return emptyList()
        return try {
            val matches = mutableListOf<UiNodeRef>()
            traverse(root) { node ->
                val id = node.viewIdResourceName.orEmpty()
                if (id.isNotEmpty() && suffixes.any { id.endsWith(it, ignoreCase = true) }) {
                    matches.add(toRef(node))
                }
            }
            matches
        } catch (_: Exception) {
            emptyList()
        } finally {
            safeRecycle(root)
        }
    }

    fun findEditableInputRef(): UiNodeRef? {
        val root = rootInActiveWindow ?: return null
        return try {
            var found: UiNodeRef? = null
            traverse(root) { node ->
                if (found == null && node.isEditable && node.isEnabled) {
                    found = toRef(node)
                }
            }
            found
        } catch (_: Exception) {
            null
        } finally {
            safeRecycle(root)
        }
    }

    fun clickByRef(ref: UiNodeRef): Boolean {
        val root = rootInActiveWindow ?: return false
        return try {
            val target = findMatchingNode(root, ref) ?: return false
            try {
                clickNodeOrAncestor(target)
            } finally {
                safeRecycle(target)
            }
        } catch (_: Exception) {
            false
        } finally {
            safeRecycle(root)
        }
    }

    fun setTextByRef(ref: UiNodeRef, text: String): Boolean {
        val root = rootInActiveWindow ?: return false
        return try {
            val target = findMatchingNode(root, ref) ?: return false
            try {
                val args = Bundle().apply {
                    putCharSequence(
                        AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                        text
                    )
                }
                target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
            } finally {
                safeRecycle(target)
            }
        } catch (_: Exception) {
            false
        } finally {
            safeRecycle(root)
        }
    }

    fun scrollActiveWindowForward(): Boolean {
        val root = rootInActiveWindow ?: return false
        return try {
            var bestNode: AccessibilityNodeInfo? = null
            var bestScore = Long.MIN_VALUE
            val rect = Rect()
            traverse(root) { node ->
                if (!node.isScrollable || !node.isEnabled || !node.isVisibleToUser) return@traverse
                val canScrollDown = node.actionList.any {
                    it.id == AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_DOWN.id
                }
                val canScrollForward = node.actionList.any {
                    it.id == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                }
                if (!canScrollDown && !canScrollForward) return@traverse

                node.getBoundsInScreen(rect)
                val w = rect.width().coerceAtLeast(0).toLong()
                val h = rect.height().coerceAtLeast(0).toLong()
                val area = w * h
                if (area <= 0L) return@traverse

                val cls = node.className?.toString().orEmpty()
                val looksVertical = cls.contains("ScrollView", ignoreCase = true) ||
                    cls.contains("ListView", ignoreCase = true) ||
                    cls.contains("RecyclerView", ignoreCase = true) ||
                    cls.contains("WebView", ignoreCase = true) ||
                    h >= w
                val score = area +
                    (if (canScrollDown) 1_000_000L else 0L) +
                    (if (looksVertical) 500_000L else -500_000L)

                if (score > bestScore) {
                    bestScore = score
                    safeRecycle(bestNode)
                    bestNode = AccessibilityNodeInfo.obtain(node)
                }
            }
            val target = bestNode ?: return false
            try {
                val supportsDown = target.actionList.any {
                    it.id == AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_DOWN.id
                }
                if (supportsDown) {
                    val okDown = target.performAction(
                        AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_DOWN.id
                    )
                    if (okDown) return true
                }
                target.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
            } finally {
                safeRecycle(target)
            }
        } catch (_: Exception) {
            false
        } finally {
            safeRecycle(root)
        }
    }

    fun performGlobalHome(): Boolean {
        return try {
            performGlobalAction(GLOBAL_ACTION_HOME)
        } catch (_: Exception) {
            false
        }
    }

    // --- Internal helpers ---

    private fun clickNodeOrAncestor(node: AccessibilityNodeInfo): Boolean {
        if (!node.isEnabled) return false
        if (node.isClickable) {
            return node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        }
        var current: AccessibilityNodeInfo? = node.parent
        var depth = 0
        while (current != null && depth < MAX_ANCESTOR_WALK) {
            if (current.isClickable && current.isEnabled) {
                val ok = current.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                safeRecycle(current)
                return ok
            }
            val next = current.parent
            safeRecycle(current)
            current = next
            depth++
        }
        safeRecycle(current)
        return false
    }

    private fun findMatchingNode(root: AccessibilityNodeInfo, ref: UiNodeRef): AccessibilityNodeInfo? {
        val targetNormText = UiTextNormalizer.normalize(ref.text)
        val targetNormDesc = UiTextNormalizer.normalize(ref.contentDescription)
        val targetIsUnlabeled = targetNormText.isEmpty() && targetNormDesc.isEmpty()
        var exactIdBoundsText: AccessibilityNodeInfo? = null
        var boundsAndText: AccessibilityNodeInfo? = null
        var idAndTextUnique: AccessibilityNodeInfo? = null
        var unlabeledBoundsClassUnique: AccessibilityNodeInfo? = null
        var idAndTextCount = 0
        var unlabeledBoundsCount = 0

        traverse(root) { node ->
            val candidate = toRef(node, computeParentClickable = false)
            val textMatch = UiTextNormalizer.normalize(candidate.text) == targetNormText &&
                UiTextNormalizer.normalize(candidate.contentDescription) == targetNormDesc
            val idMatch = ref.viewIdResourceName.isNotEmpty() &&
                candidate.viewIdResourceName == ref.viewIdResourceName
            val boundsMatch = candidate.boundsKey == ref.boundsKey
            val classMatch = ref.className.isEmpty() || candidate.className == ref.className

            if (idMatch && boundsMatch && textMatch && exactIdBoundsText == null) {
                exactIdBoundsText = AccessibilityNodeInfo.obtain(node)
            } else if (boundsMatch && textMatch && !targetIsUnlabeled && boundsAndText == null) {
                boundsAndText = AccessibilityNodeInfo.obtain(node)
            }
            if (idMatch && textMatch) {
                idAndTextCount++
                if (idAndTextUnique == null) {
                    idAndTextUnique = AccessibilityNodeInfo.obtain(node)
                }
            }
            if (targetIsUnlabeled && boundsMatch && classMatch && node.isVisibleToUser && node.isEnabled) {
                unlabeledBoundsCount++
                if (unlabeledBoundsClassUnique == null) {
                    unlabeledBoundsClassUnique = AccessibilityNodeInfo.obtain(node)
                }
            }
        }

        val chosen = exactIdBoundsText
            ?: boundsAndText
            ?: (if (idAndTextCount == 1) idAndTextUnique else null)
            ?: (if (unlabeledBoundsCount == 1) unlabeledBoundsClassUnique else null)

        if (exactIdBoundsText !== chosen) safeRecycle(exactIdBoundsText)
        if (boundsAndText !== chosen) safeRecycle(boundsAndText)
        if (idAndTextUnique !== chosen) safeRecycle(idAndTextUnique)
        if (unlabeledBoundsClassUnique !== chosen) safeRecycle(unlabeledBoundsClassUnique)
        return chosen
    }

    private fun hasClickableAncestor(node: AccessibilityNodeInfo, maxDepth: Int = 4): Boolean {
        var current: AccessibilityNodeInfo? = try {
            node.parent
        } catch (_: Exception) {
            null
        }
        var depth = 0
        while (current != null && depth < maxDepth) {
            val isClickable = try {
                current.isClickable && current.isEnabled
            } catch (_: Exception) {
                false
            }
            if (isClickable) {
                safeRecycle(current)
                return true
            }
            val next = try {
                current.parent
            } catch (_: Exception) {
                null
            }
            safeRecycle(current)
            current = next
            depth++
        }
        safeRecycle(current)
        return false
    }

    private fun collectTextsInternal(
        node: AccessibilityNodeInfo,
        out: MutableList<String>,
        limit: Int,
        depth: Int
    ) {
        if (out.size >= limit || depth > MAX_TRAVERSAL_DEPTH) return
        if (!node.isPassword && node.isVisibleToUser) {
            val text = node.text?.toString()?.trim()
            if (!text.isNullOrEmpty()) {
                out.add(text)
            } else {
                val desc = node.contentDescription?.toString()?.trim()
                if (!desc.isNullOrEmpty()) {
                    out.add(desc)
                }
            }
        }
        val childCount = node.childCount
        for (i in 0 until childCount) {
            if (out.size >= limit) return
            val child = node.getChild(i) ?: continue
            try {
                collectTextsInternal(child, out, limit, depth + 1)
            } finally {
                safeRecycle(child)
            }
        }
    }

    private fun traverse(
        node: AccessibilityNodeInfo,
        maxNodes: Int = MAX_TRAVERSAL_NODES,
        visitor: (AccessibilityNodeInfo) -> Unit
    ) {
        var visited = 0
        fun walk(current: AccessibilityNodeInfo, depth: Int) {
            if (visited >= maxNodes || depth > MAX_TRAVERSAL_DEPTH) return
            visited++
            visitor(current)
            val count = current.childCount
            for (i in 0 until count) {
                if (visited >= maxNodes) return
                val child = current.getChild(i) ?: continue
                try {
                    walk(child, depth + 1)
                } finally {
                    safeRecycle(child)
                }
            }
        }
        walk(node, 0)
    }

    private fun toRef(node: AccessibilityNodeInfo, computeParentClickable: Boolean = false): UiNodeRef {
        val rect = Rect()
        node.getBoundsInScreen(rect)
        val parentClick = if (computeParentClickable) hasClickableAncestor(node) else false
        return UiNodeRef(
            text = if (node.isPassword) "" else node.text?.toString()?.trim().orEmpty(),
            contentDescription = if (node.isPassword) "" else node.contentDescription?.toString()?.trim().orEmpty(),
            viewIdResourceName = node.viewIdResourceName.orEmpty(),
            className = node.className?.toString().orEmpty(),
            isClickable = node.isClickable,
            isEditable = node.isEditable,
            isEnabled = node.isEnabled,
            isScrollable = node.isScrollable,
            boundsKey = "${rect.left},${rect.top},${rect.right},${rect.bottom}",
            isVisibleToUser = node.isVisibleToUser,
            left = rect.left,
            top = rect.top,
            right = rect.right,
            bottom = rect.bottom,
            parentClickable = parentClick
        )
    }

    private fun findFocusedEditableNode(): AccessibilityNodeInfo? {
        return try {
            val inputFocus = findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            if (inputFocus != null && inputFocus.isEditable && inputFocus.isEnabled) {
                return inputFocus
            }
            safeRecycle(inputFocus)

            val activeRoot = rootInActiveWindow
            if (activeRoot != null) {
                val found = activeRoot.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
                safeRecycle(activeRoot)
                if (found != null && found.isEditable && found.isEnabled) {
                    return found
                }
                safeRecycle(found)
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun safeRecycle(node: AccessibilityNodeInfo?) {
        if (node == null) return
        @Suppress("DEPRECATION")
        try {
            node.recycle()
        } catch (_: Exception) {
        }
    }

    companion object {
        private const val MAX_TRAVERSAL_DEPTH = 32
        private const val MAX_TRAVERSAL_NODES = 400
        private const val MAX_SNAPSHOT_NODES = 250
        private const val MAX_ANCESTOR_WALK = 6
        private const val MAX_DIAGNOSTIC_ENTRIES = 12

        private val diagnosticRing = ArrayDeque<String>()

        fun recordDiagnostic(entry: String) {
            synchronized(diagnosticRing) {
                if (diagnosticRing.size >= MAX_DIAGNOSTIC_ENTRIES) {
                    diagnosticRing.removeFirst()
                }
                diagnosticRing.addLast(entry)
            }
        }

        fun latestDiagnostics(): String = synchronized(diagnosticRing) {
            diagnosticRing.lastOrNull().orEmpty()
        }

        @Volatile
        var instance: SmartPasteAccessibilityService? = null
            private set
    }
}
