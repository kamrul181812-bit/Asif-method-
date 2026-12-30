package com.example.engine

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import com.example.accessibility.SmartPasteAccessibilityService

/**
 * Executes silent, user-initiated text insertion into the currently focused editable field.
 * Order of attempts:
 * 1. AccessibilityService direct insertion (ACTION_SET_TEXT) when supported and permitted
 * 2. AccessibilityService ACTION_PASTE after copying to clipboard
 * 3. ClipboardManager fallback (with EXTRA_IS_SENSITIVE on Android 13+)
 *
 * Strictly respects non-editable fields and never logs or uploads pasted content.
 */
class ClipboardPasteEngine(context: Context) {

    private val appContext = context.applicationContext
    private val clipboardManager: ClipboardManager =
        appContext.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager

    enum class PasteOutcome {
        INSERTED_DIRECTLY,
        PASTED_VIA_CLIPBOARD,
        COPIED_TO_CLIPBOARD_ONLY,
        NO_VALUE
    }

    fun pasteValue(
        text: String,
        isSensitive: Boolean,
        forceClipboardOnly: Boolean = false
    ): PasteOutcome {
        if (forceClipboardOnly) {
            copyToClipboard(text, isSensitive)
            return PasteOutcome.COPIED_TO_CLIPBOARD_ONLY
        }

        val service = SmartPasteAccessibilityService.instance
        if (service != null) {
            // Try direct ACTION_SET_TEXT first without mutating the system clipboard.
            if (service.tryInsertTextDirectly(text)) {
                return PasteOutcome.INSERTED_DIRECTLY
            }

            // Copy once and try ACTION_PASTE for fields that reject ACTION_SET_TEXT.
            copyToClipboard(text, isSensitive)
            if (service.tryPasteFromClipboard()) {
                return PasteOutcome.PASTED_VIA_CLIPBOARD
            }
            return PasteOutcome.COPIED_TO_CLIPBOARD_ONLY
        }

        copyToClipboard(text, isSensitive)
        return PasteOutcome.COPIED_TO_CLIPBOARD_ONLY
    }

    private fun copyToClipboard(text: String, isSensitive: Boolean) {
        val clip = ClipData.newPlainText(CLIP_LABEL, text)
        if (isSensitive && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            clip.description.extras = PersistableBundle().apply {
                putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
            }
        } else if (isSensitive && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            clip.description.extras = PersistableBundle().apply {
                putBoolean("android.content.extra.IS_SENSITIVE", true)
            }
        }
        clipboardManager.setPrimaryClip(clip)
    }

    private companion object {
        const val CLIP_LABEL = "AsifsMethodValue"
    }
}
