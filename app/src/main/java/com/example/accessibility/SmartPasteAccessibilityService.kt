package com.example.accessibility

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.example.automation.UiNodeRef
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.withTimeoutOrNull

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
            AccessibilityEvent.TYPE_VIEW_FOCUSED -> {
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
            collectTextsInternal(root, texts, limit = 16)
            val pkg = root.packageName?.toString().orEmpty()
            "$pkg|${texts.joinToString("|")}"
        } catch (_: Exception) {
            ""
        } finally {
            safeRecycle(root)
        }
    }

    fun collectVisibleTexts(limit: Int = 60): List<String> {
        val root = rootInActiveWindow ?: return emptyList()
        return try {
            val out = mutableListOf<String>()
            collectTextsInternal(root, out, limit)
            out
        } catch (_: Exception) {
            emptyList()
        } finally {
            safeRecycle(root)
        }
    }

    fun findNodesByText(
        candidates: List<String>,
        exact: Boolean,
        clickableOnly: Boolean
    ): List<UiNodeRef> {
        val root = rootInActiveWindow ?: return emptyList()
        return try {
            val matches = mutableListOf<UiNodeRef>()
            traverse(root) { node ->
                val text = node.text?.toString()?.trim().orEmpty()
                if (text.isNotEmpty() && (!clickableOnly || node.isClickable)) {
                    val matched = candidates.any { candidate ->
                        if (exact) text.equals(candidate, ignoreCase = true)
                        else text.contains(candidate, ignoreCase = true)
                    }
                    if (matched) matches.add(toRef(node))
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
        return try {
            val matches = mutableListOf<UiNodeRef>()
            traverse(root) { node ->
                val desc = node.contentDescription?.toString()?.trim().orEmpty()
                if (desc.isNotEmpty() && (!clickableOnly || node.isClickable)) {
                    val matched = candidates.any { desc.contains(it, ignoreCase = true) }
                    if (matched) matches.add(toRef(node))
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
            var scrollableNode: AccessibilityNodeInfo? = null
            traverse(root) { node ->
                if (scrollableNode == null && node.isScrollable && node.isEnabled) {
                    scrollableNode = AccessibilityNodeInfo.obtain(node)
                }
            }
            val target = scrollableNode ?: return false
            try {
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
        if (node.isClickable && node.isEnabled) {
            return node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        }
        var current: AccessibilityNodeInfo? = node.parent
        var depth = 0
        while (current != null && depth < 5) {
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
        return node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }

    private fun findMatchingNode(root: AccessibilityNodeInfo, ref: UiNodeRef): AccessibilityNodeInfo? {
        var found: AccessibilityNodeInfo? = null
        traverse(root) { node ->
            if (found != null) return@traverse
            val candidate = toRef(node)
            val boundsMatch = candidate.boundsKey == ref.boundsKey
            val textMatch = candidate.text == ref.text && candidate.contentDescription == ref.contentDescription
            if (boundsMatch && textMatch) {
                found = AccessibilityNodeInfo.obtain(node)
            }
        }
        return found
    }

    private fun collectTextsInternal(
        node: AccessibilityNodeInfo,
        out: MutableList<String>,
        limit: Int
    ) {
        if (out.size >= limit) return
        val text = node.text?.toString()?.trim()
        if (!text.isNullOrEmpty() && !node.isPassword) {
            out.add(text)
        } else {
            val desc = node.contentDescription?.toString()?.trim()
            if (!desc.isNullOrEmpty() && !node.isPassword) {
                out.add(desc)
            }
        }
        for (i in 0 until node.childCount) {
            if (out.size >= limit) return
            val child = node.getChild(i) ?: continue
            try {
                collectTextsInternal(child, out, limit)
            } finally {
                safeRecycle(child)
            }
        }
    }

    private fun traverse(node: AccessibilityNodeInfo, visitor: (AccessibilityNodeInfo) -> Unit) {
        visitor(node)
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            try {
                traverse(child, visitor)
            } finally {
                safeRecycle(child)
            }
        }
    }

    private fun toRef(node: AccessibilityNodeInfo): UiNodeRef {
        val rect = Rect()
        node.getBoundsInScreen(rect)
        return UiNodeRef(
            text = if (node.isPassword) "" else node.text?.toString()?.trim().orEmpty(),
            contentDescription = if (node.isPassword) "" else node.contentDescription?.toString()?.trim().orEmpty(),
            viewIdResourceName = node.viewIdResourceName.orEmpty(),
            className = node.className?.toString().orEmpty(),
            isClickable = node.isClickable,
            isEditable = node.isEditable,
            isEnabled = node.isEnabled,
            isScrollable = node.isScrollable,
            boundsKey = "${rect.left},${rect.top},${rect.right},${rect.bottom}"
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
        @Volatile
        var instance: SmartPasteAccessibilityService? = null
            private set
    }
}
