/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.launcher3.util;

import android.content.Context;
import android.content.res.Resources;
import android.provider.Settings;

import com.android.launcher3.R;

public final class RrNavbar {
    public static final int TINT_OFF = 0;
    public static final int TINT_HOME = 1;
    public static final int TINT_ALL = 2;

    private static final int HEIGHT_NORMAL = 1;
    private static final int HEIGHT_STEP_DP = 8;

    private static volatile int sHeight = HEIGHT_NORMAL;

    private RrNavbar() {}

    public static void readHeight(Context context) {
        int mode = Settings.System.getInt(context.getContentResolver(),
                RrSettings.NAVBAR_HEIGHT, HEIGHT_NORMAL);
        sHeight = Math.max(0, Math.min(2, mode));
    }

    public static int tint(Context context) {
        return Settings.System.getInt(context.getContentResolver(),
                RrSettings.NAVBAR_TINT, TINT_OFF);
    }

    public static int buttonBarSize(Resources res) {
        return res.getDimensionPixelSize(R.dimen.taskbar_phone_size) + Math.round(
                (sHeight - HEIGHT_NORMAL) * HEIGHT_STEP_DP * res.getDisplayMetrics().density);
    }
}
