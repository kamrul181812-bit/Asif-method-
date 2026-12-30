package com.example.accessibility

import android.accessibilityservice.AccessibilityService
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Lightweight AccessibilityService used exclusively for user-initiated sequential pasting
 * into the currently focused editable input field.
 *
 * Privacy & security guarantees:
 * - Never collects, stores, logs, or transmits typed text or passwords.
 * - Never injects text into non-editable fields.
 * - Never polls in the background.
 */
class SmartPasteAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Intentionally lightweight: we only resolve the focused editable node
        // on demand when the user long-presses a floating shortcut.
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

    /**
     * Attempts direct ACTION_SET_TEXT insertion into the currently focused editable field.
     * Returns true only when the node is genuinely editable, permits ACTION_SET_TEXT,
     * and the system confirms success. Never alters non-editable fields.
     */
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
            @Suppress("DEPRECATION")
            try {
                node.recycle()
            } catch (_: Exception) {
            }
        }
    }

    /**
     * Attempts ACTION_PASTE on the currently focused editable field using the system clipboard.
     * Returns true when the target field accepts paste.
     */
    fun tryPasteFromClipboard(): Boolean {
        val node = findFocusedEditableNode() ?: return false
        return try {
            val supportsPaste = node.actionList.any {
                it.id == AccessibilityNodeInfo.ACTION_PASTE
            }
            if (!supportsPaste) {
                false
            } else {
                node.performAction(AccessibilityNodeInfo.ACTION_PASTE)
            }
        } catch (_: Exception) {
            false
        } finally {
            @Suppress("DEPRECATION")
            try {
                node.recycle()
            } catch (_: Exception) {
            }
        }
    }

    private fun findFocusedEditableNode(): AccessibilityNodeInfo? {
        return try {
            val inputFocus = findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            if (inputFocus != null && inputFocus.isEditable && inputFocus.isEnabled) {
                return inputFocus
            }
            @Suppress("DEPRECATION")
            inputFocus?.recycle()

            val activeRoot = rootInActiveWindow
            if (activeRoot != null) {
                val found = activeRoot.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
                @Suppress("DEPRECATION")
                activeRoot.recycle()
                if (found != null && found.isEditable && found.isEnabled) {
                    return found
                }
                @Suppress("DEPRECATION")
                found?.recycle()
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        @Volatile
        var instance: SmartPasteAccessibilityService? = null
            private set
    }
}
