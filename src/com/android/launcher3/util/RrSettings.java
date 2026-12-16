/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.launcher3.util;

/** Setting keys the RR framework doesn't declare. */
public final class RrSettings {
    // Settings.System
    public static final String GESTURE_NAVBAR_LENGTH_MODE = "gesture_navbar_length_mode";
    public static final String GESTURE_NAVBAR_HEIGHT_MODE = "gesture_navbar_height_mode";
    public static final String GESTURE_NAVBAR_AUTO_HIDE = "gesture_navbar_auto_hide";
    public static final String NAVBAR_HEIGHT = "rr_navbar_height";
    public static final String NAVBAR_TINT = "rr_navbar_tint";
    public static final String RECENTS_LOCKED_TASKS = "recents_locked_tasks";
    public static final String WORKBENCH = "rr_workbench";
    public static final String WORKBENCH_RECENTS = "rr_workbench_recents";
    public static final String ISLAND = "rr_island";
    public static final String ISLAND_MOTION = "rr_island_motion";
    // Written by SystemUI: the app behind the pill's item, and the pill's portrait screen bounds
    public static final String ISLAND_OWNER = "rr_island_owner";
    public static final String ISLAND_BOUNDS = "rr_island_bounds";

    // Settings.Secure
    public static final String NAVBAR_LAYOUT_MODE = "navbar_layout_mode";

    private RrSettings() {}
}
