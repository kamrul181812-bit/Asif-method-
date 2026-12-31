package com.example.overlay

import com.example.data.db.ConfiguredApplication
import kotlin.math.ceil

/**
 * Pure, testable planner for the vertical floating shortcut arrangement around the central hub.
 *
 * Layout rules (Asif's Method V2):
 * - Strictly vertical: up to 3 shortcuts above and up to 3 below the hub (3+3 max).
 * - First upper position is always the Island Setup shortcut.
 * - First lower position is always the Work Play Store Install shortcut.
 * - Remaining slots (up to 4 user apps per page) alternate between upper and lower sides
 *   so 0 user apps = 1+1, 2 user apps = 2+2, 4 user apps = 3+3.
 */
object OverlayLayoutPlanner {

    const val ISLAND_PACKAGE = "com.oasisfeng.island"
    const val PLAY_STORE_PACKAGE = "com.android.vending"
    const val MAX_USER_APPS_PER_PAGE = 4
    const val MAX_SHORTCUTS_PER_SIDE = 3

    enum class ShortcutKind {
        ISLAND_SETUP,
        WORK_PLAY_STORE,
        USER_APP
    }

    data class OverlayShortcutSlot(
        val kind: ShortcutKind,
        val packageName: String,
        val label: String
    )

    data class PlannedLayout(
        val upperSlots: List<OverlayShortcutSlot>,
        val lowerSlots: List<OverlayShortcutSlot>,
        val pageIndex: Int,
        val totalPages: Int
    )

    fun totalPages(userAppsCount: Int): Int {
        if (userAppsCount <= 0) return 1
        return ceil(userAppsCount / MAX_USER_APPS_PER_PAGE.toDouble()).toInt()
    }

    fun planPage(
        userApps: List<ConfiguredApplication>,
        requestedPage: Int
    ): PlannedLayout {
        val pages = totalPages(userApps.size)
        val safePage = requestedPage.coerceIn(0, pages - 1)
        val start = safePage * MAX_USER_APPS_PER_PAGE
        val pageApps = if (userApps.isEmpty()) {
            emptyList()
        } else {
            userApps.subList(
                start.coerceAtMost(userApps.size),
                (start + MAX_USER_APPS_PER_PAGE).coerceAtMost(userApps.size)
            )
        }

        val upper = mutableListOf<OverlayShortcutSlot>()
        val lower = mutableListOf<OverlayShortcutSlot>()

        // Always keep Island in the first upper position & Work Play Store below the hub.
        upper.add(
            OverlayShortcutSlot(
                kind = ShortcutKind.ISLAND_SETUP,
                packageName = ISLAND_PACKAGE,
                label = "Island Setup"
            )
        )
        lower.add(
            OverlayShortcutSlot(
                kind = ShortcutKind.WORK_PLAY_STORE,
                packageName = PLAY_STORE_PACKAGE,
                label = "Work Play Store"
            )
        )

        // Alternate user apps above and below the central hub -> 1+1, 2+2, 3+3!
        pageApps.forEachIndexed { index, app ->
            val slot = OverlayShortcutSlot(
                kind = ShortcutKind.USER_APP,
                packageName = app.packageName,
                label = app.appLabel
            )
            if (index % 2 == 0 && upper.size < MAX_SHORTCUTS_PER_SIDE) {
                upper.add(slot)
            } else if (lower.size < MAX_SHORTCUTS_PER_SIDE) {
                lower.add(slot)
            } else if (upper.size < MAX_SHORTCUTS_PER_SIDE) {
                upper.add(slot)
            }
        }

        return PlannedLayout(
            upperSlots = upper,
            lowerSlots = lower,
            pageIndex = safePage,
            totalPages = pages
        )
    }
}
