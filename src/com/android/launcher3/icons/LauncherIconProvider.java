/*
 * Copyright (C) 2022 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.android.launcher3.icons;

import android.content.Context;
import android.content.res.AssetManager;
import android.content.res.Resources;
import android.content.res.XmlResourceParser;
import android.text.TextUtils;
import android.util.ArrayMap;
import android.util.Log;

import com.android.launcher3.R;
import com.android.launcher3.config.FeatureFlags;
import com.android.launcher3.dagger.ApplicationContext;
import com.android.launcher3.dagger.LauncherAppSingleton;
import com.android.launcher3.graphics.ThemeManager;

import org.xmlpull.v1.XmlPullParser;

import java.util.Collections;
import java.util.Map;

import javax.inject.Inject;

/**
 * Extension of {@link IconProvider} with support for overriding theme icons
 */
@LauncherAppSingleton
public class LauncherIconProvider extends IconProvider {

    private static final String TAG_ICON = "icon";
    private static final String ATTR_PACKAGE = "package";
    private static final String ATTR_DRAWABLE = "drawable";

    private static final String TAG = "LIconProvider";
    private static final Map<String, ThemeData> DISABLED_MAP = Collections.emptyMap();

    private Map<String, ThemeData> mThemedIconMap;
    private AssetManager mThemedIconAssets;

    protected final ThemeManager mThemeManager;

    @Inject
    public LauncherIconProvider(
            @ApplicationContext Context context,
            ThemeManager themeManager) {
        super(context);
        mThemeManager = themeManager;
        mThemedIconMap = FeatureFlags.USE_LOCAL_ICON_OVERRIDES.get() ? null : DISABLED_MAP;
        loadNeonIcons(context);
    }

    /** RR: neon icon options, read by the icon drawables as they draw. */
    private static void loadNeonIcons(Context context) {
        com.android.launcher3.LauncherPrefs prefs = com.android.launcher3.LauncherPrefs.get(context);
        com.android.launcher3.icons.mono.NeonIcons.enabled =
                prefs.get(com.android.launcher3.LauncherPrefs.NEON_ICONS);
        com.android.launcher3.icons.mono.NeonIcons.ringColor =
                context.getColor(android.R.color.system_accent1_300);
        com.android.launcher3.icons.mono.NeonIcons.perAppColor =
                "app".equals(prefs.get(com.android.launcher3.LauncherPrefs.NEON_RING_COLOR));
        com.android.launcher3.icons.mono.NeonIcons.glow =
                prefs.get(com.android.launcher3.LauncherPrefs.NEON_GLOW);
        try {
            com.android.launcher3.icons.mono.NeonIcons.thickness = Integer.parseInt(
                    prefs.get(com.android.launcher3.LauncherPrefs.NEON_RING));
        } catch (NumberFormatException e) {
            com.android.launcher3.icons.mono.NeonIcons.thickness = 1;
        }
        com.android.launcher3.icons.mono.NeonIcons.folders =
                prefs.get(com.android.launcher3.LauncherPrefs.NEON_FOLDERS);
    }

    @Override
    protected ThemeData getThemeDataForPackage(String packageName) {
        return getThemedIconMap().get(packageName);
    }

    @Override
    public void updateSystemState() {
        super.updateSystemState();
        mSystemState = mSystemState.withTheme(
                mThemeManager.getIconState().getThemeCode(),
                mThemeManager.getIconState().isCircle())
            .withAdditionalValues(String.valueOf(
                    com.android.launcher3.LauncherPrefs.get(mContext)
                            .get(com.android.launcher3.LauncherPrefs.THEMED_ICONS_OVERLAY))
                    // RR: neon icons cache letters for apps without a monochrome icon.
                    + (com.android.launcher3.icons.mono.NeonIcons.enabled ? ",neon" : ""));
    }

    private Map<String, ThemeData> getThemedIconMap() {
        if (!com.android.launcher3.LauncherPrefs.get(mContext).get(com.android.launcher3.LauncherPrefs.THEMED_ICONS_OVERLAY)) {
            return DISABLED_MAP;
        }

        Resources res = mContext.getResources();
        // RR: an overlay change renumbers the icon overlay's drawables, so the map's IDs go stale
        if (mThemedIconMap == DISABLED_MAP
                || (mThemedIconMap != null && mThemedIconAssets == res.getAssets())) {
            return mThemedIconMap;
        }
        ArrayMap<String, ThemeData> map = new ArrayMap<>();
        try (XmlResourceParser parser = res.getXml(R.xml.grayscale_icon_map)) {
            final int depth = parser.getDepth();
            int type;
            while ((type = parser.next()) != XmlPullParser.START_TAG
                    && type != XmlPullParser.END_DOCUMENT);

            while (((type = parser.next()) != XmlPullParser.END_TAG
                    || parser.getDepth() > depth) && type != XmlPullParser.END_DOCUMENT) {
                if (type != XmlPullParser.START_TAG) {
                    continue;
                }
                if (TAG_ICON.equals(parser.getName())) {
                    String pkg = parser.getAttributeValue(null, ATTR_PACKAGE);
                    int iconId = parser.getAttributeResourceValue(null, ATTR_DRAWABLE, 0);
                    if (iconId != 0 && pkg != null && !pkg.isEmpty()) {
                        map.put(pkg, new ThemeData(res, iconId));
                    }
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "Unable to parse icon map", e);
        }
        mThemedIconMap = map;
        mThemedIconAssets = res.getAssets();
        return mThemedIconMap;
    }
}
