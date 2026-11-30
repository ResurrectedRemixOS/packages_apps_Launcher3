/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.quickstep;

import static com.android.quickstep.GestureState.GestureEndTarget.HOME;
import static com.android.quickstep.GestureState.GestureEndTarget.LAST_TASK;
import static com.android.quickstep.GestureState.GestureEndTarget.NEW_TASK;
import static com.android.quickstep.GestureState.GestureEndTarget.RECENTS;

import android.content.Context;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.Interpolator;

import androidx.annotation.Nullable;

import com.android.launcher3.Utilities;
import com.android.quickstep.GestureState.GestureEndTarget;
import com.android.systemui.shared.system.QuickStepContract;

public final class OriginHomeGesture {

    public static final float FINAL_POINT_DISTANCE_RATIO_TO_BOTTOM = 0.8f;
    public static final float SWIPE_UP_DISTANCE_RATIO_TO_DECELERATE = 0.5f;
    public static final float RUBBER_BAND_EXTRA_RATIO = 0.1f;
    public static final float SWIPE_LR_DISTANCE_RATIO_TO_DECELERATE = 0.3f;
    public static final float RECT_SCALE_MINIMUM = 0.1f;
    public static final float APP_AREA_TOP_DP = 36f;
    public static final float RECENTS_AREA_TOP_RATIO = 0.5f;
    public static final float RECENTS_AREA_LR_RATIO = 0.25f;
    public static final float DISTANCE_CAN_SWITCH_APP_DP = 180f;
    public static final float QUICKSTEP_FLING_THRESHOLD_VELOCITY_DP = 600f;
    public static final float QUICKSTEP_FLING_THRESHOLD_VELOCITY_HORIZONTAL_DP = 500f;
    public static final float APP_CENTRE_PREV_RATIO = 0.25f;
    public static final float APP_CENTRE_NEXT_RATIO = 0.75f;
    public static final float MAX_X_VELOCITY_DP_PER_SEC = 4000f;
    public static final float MAX_Y_VELOCITY_DP_PER_SEC = 10000f;
    public static final float CENTERX_VELOCITY_RADIAN = 3f;
    public static final float CENTERX_VELOCITY_RADIAN_MIN = 0.1f;
    public static final float CENTERY_VELOCITY_RADIAN = 15f;
    public static final float CENTERY_VELOCITY_RADIAN_MIN = 0.5f;
    public static final float START_VELOCITY_WIDTH_RATIO = 1f;
    public static final float APP_TO_APP_VERTICAL_X_STIFFNESS = 200f;
    public static final float APP_TO_APP_VERTICAL_X_DAMPING = 1f;
    public static final float APP_TO_APP_VERTICAL_Y_STIFFNESS = 600f;
    public static final float APP_TO_APP_VERTICAL_Y_DAMPING = 1f;
    public static final float APP_TO_APP_WIDTH_STIFFNESS = 224f;
    public static final float APP_TO_APP_VERTICAL_WIDTH_DAMPING = 0.75f;
    public static final float APP_TO_APP_HORIZONTAL_X_STIFFNESS = 150f;
    public static final float APP_TO_APP_HORIZONTAL_X_DAMPING = 0.85f;
    public static final float APP_TO_APP_HORIZONTAL_Y_STIFFNESS = 300f;
    public static final float APP_TO_APP_HORIZONTAL_Y_DAMPING = 0.95f;
    public static final float APP_TO_APP_HORIZONTAL_WIDTH_DAMPING = 1f;
    public static final float APP_TO_APP_WIDTH_VELOCITY_SPLIT_PX_PER_S = 5000f;
    public static final float APP_TO_APP_VELOCITY_DIVISOR = 3f;
    public static final float APP_TO_APP_WIDTH_VELOCITY_DIVISOR_SLOW = 2f;
    public static final float STACK_RECENTS_DURATION_SEC = 0.62f;
    public static final float STACK_RECENTS_BOUNCE = 0f;
    public static final float STACK_RECENTS_X_VELOCITY = 3.5f;
    public static final float STACK_RECENTS_Y_VELOCITY = 0f;
    public static final float STACK_RECENTS_SCALE_VELOCITY = 3.5f;
    public static final float GRID_RECENTS_DURATION_1_SEC = 0.4f;
    public static final float GRID_RECENTS_BOUNCE_1 = 0.13f;
    public static final float GRID_RECENTS_DURATION_2_SEC = 0.7f;
    public static final float GRID_RECENTS_BOUNCE_2 = 0.01f;
    public static final float GRID_RECENTS_VELOCITY = 1f;
    public static final float GRID_RECENTS_Y_VELOCITY = 0f;
    public static final float SPRING_VALUE_THRESHOLD_PX = 1f;
    public static final float SPRING_VELOCITY_THRESHOLD_MULTIPLIER = 62.5f;

    private static final float CRITICALLY_DAMPED_OMEGA_FACTOR =
            (float) (2.0 * Math.PI / Math.log(2.0));
    private static final int SAMPLE_COUNT = 64;
    private static final DecelerateInterpolator DEACCEL = new DecelerateInterpolator();

    private enum Area { APP, RECENTS, HOME }
    private enum Target { HOME, RECENTS, PREV, NEXT, CURRENT }

    private final float mDensity;
    private final float mVisualCornerRadius;
    private final RectF mHomeBounds = new RectF();
    private final RectF mCurrentRect = new RectF();
    private final RectF mReleaseStart = new RectF();
    private final RectF mReleaseTarget = new RectF();

    private boolean mBoundsSet;
    private boolean mHasDrag;
    private boolean mSideBar;
    private boolean mRightBar;
    private boolean mHasWidthSample;
    private float mScale = 1f;
    private float mAppAreaTop;
    private float mRecentsAreaTop;
    private float mSwitchLine;
    private float mLastWidth;
    private float mWidthVelocityPxPerS;
    private long mLastWidthTime;
    private float mClampedVx;
    private float mClampedVy;
    private Area mArea = Area.APP;
    private Target mTarget = Target.CURRENT;
    private GestureEndTarget mReleaseEnd;
    private boolean mReleaseGrid;
    private float[] mRecentsX;
    private float[] mRecentsY;
    private float[] mRecentsScale;
    private float mReleaseSeconds;

    public OriginHomeGesture(Context context) {
        float density = 1f;
        if (context.getResources() != null
                && context.getResources().getDisplayMetrics() != null
                && context.getResources().getDisplayMetrics().density > 0f) {
            density = context.getResources().getDisplayMetrics().density;
        }
        mDensity = density;
        mVisualCornerRadius = QuickStepContract.getWindowCornerRadius(context);
    }

    public void setHomeBounds(@Nullable Rect rect) {
        if (rect == null || rect.width() <= 0 || rect.height() <= 0) {
            return;
        }
        mHomeBounds.set(rect);
        mBoundsSet = true;
        mAppAreaTop = mHomeBounds.bottom - mDensity * APP_AREA_TOP_DP;
        mRecentsAreaTop = mHomeBounds.bottom - mHomeBounds.height() * RECENTS_AREA_TOP_RATIO;
        mSwitchLine = mHomeBounds.bottom - mDensity * DISTANCE_CAN_SWITCH_APP_DP;
    }

    public boolean hasHomeBounds() {
        return mBoundsSet && mHomeBounds.width() > 0f && mHomeBounds.height() > 0f;
    }

    public void onMove(float dx, float dy, boolean sideBar, boolean rightBar) {
        if (!hasHomeBounds()) {
            return;
        }
        if (!mHasDrag) {
            mSideBar = sideBar;
            mRightBar = rightBar;
        }
        float w = mHomeBounds.width();
        float h = mHomeBounds.height();
        if (mSideBar) {
            layoutSide(dx, w, h);
        } else {
            layoutPortrait(dx, dy, w, h);
        }
        if (!(mCurrentRect.width() > 0f) || !(mCurrentRect.height() > 0f)) {
            return;
        }
        mScale = Utilities.boundToRange(mCurrentRect.width() / w, RECT_SCALE_MINIMUM, 1f);
        mHasDrag = true;
        sampleWidth(mCurrentRect.width());
        updateArea();
    }

    public boolean hasDrag() {
        return mHasDrag;
    }

    public RectF getRect() {
        return mCurrentRect;
    }

    public void fillHomeBounds(RectF out) {
        if (out != null) {
            out.set(mHomeBounds);
        }
    }

    public float getScale() {
        return mScale;
    }

    public float getVisualCornerRadius() {
        return mVisualCornerRadius;
    }

    public void clearDrag() {
        mHasDrag = false;
    }

    @Nullable
    public GestureEndTarget endTarget(float vxPxPerMs, float vyPxPerMs, boolean cancel,
            boolean rtl) {
        if (!mHasDrag) {
            return null;
        }
        if (cancel) {
            mTarget = Target.CURRENT;
            mClampedVx = 0f;
            mClampedVy = 0f;
            mWidthVelocityPxPerS = 0f;
            return LAST_TASK;
        }
        float vx = vxPxPerMs * 1000f;
        float vy = vyPxPerMs * 1000f;
        float xThresh = QUICKSTEP_FLING_THRESHOLD_VELOCITY_HORIZONTAL_DP * mDensity;
        float yThresh = QUICKSTEP_FLING_THRESHOLD_VELOCITY_DP * mDensity;
        boolean xFling = Math.abs(vx) > xThresh;
        boolean yFling = Math.abs(vy) > yThresh;
        if (xFling && yFling) {
            if (mSideBar || Math.abs(vx) >= Math.abs(vy)) {
                yFling = false;
            } else {
                xFling = false;
            }
        }
        Target target;
        if (xFling) {
            if (!mSideBar) {
                if (mArea == Area.APP || mCurrentRect.bottom > mSwitchLine) {
                    target = vx < 0f ? Target.PREV : Target.NEXT;
                } else if (mArea == Area.RECENTS) {
                    target = Target.RECENTS;
                } else {
                    target = Target.HOME;
                }
            } else if (mRightBar) {
                target = vx < 0f ? Target.HOME : Target.CURRENT;
            } else {
                target = vx > 0f ? Target.HOME : Target.CURRENT;
            }
        } else if (!yFling) {
            if (mArea == Area.APP) {
                target = whichApp();
            } else if (mArea == Area.RECENTS) {
                target = Target.RECENTS;
            } else {
                target = Target.HOME;
            }
        } else if (!mSideBar) {
            target = vy < 0f ? Target.HOME : whichApp();
        } else if (mArea == Area.APP) {
            target = Target.CURRENT;
        } else if (mArea == Area.RECENTS) {
            target = Target.RECENTS;
        } else {
            target = Target.HOME;
        }
        if (rtl) {
            if (target == Target.PREV) {
                target = Target.NEXT;
            } else if (target == Target.NEXT) {
                target = Target.PREV;
            }
        }
        mTarget = target;
        mClampedVx = clamp(vx, MAX_X_VELOCITY_DP_PER_SEC * mDensity);
        mClampedVy = clamp(vy, MAX_Y_VELOCITY_DP_PER_SEC * mDensity);
        switch (target) {
            case HOME:
                return HOME;
            case RECENTS:
                return RECENTS;
            case PREV:
            case NEXT:
                return NEW_TASK;
            case CURRENT:
            default:
                return LAST_TASK;
        }
    }

    public boolean windowMovesLeft(boolean rtl) {
        return (mTarget == Target.PREV) != rtl;
    }

    public int quickSwitchPage(int running, int count, boolean rtl) {
        if (mTarget != Target.PREV && mTarget != Target.NEXT) {
            return -1;
        }
        if (running < 0 || count <= 0) {
            return -1;
        }
        int page = running + (windowMovesLeft(rtl) ? 1 : -1);
        if (page < 0 || page >= count) {
            return -1;
        }
        return page;
    }

    public float quickSwitchOffset(float pageSpacingPx, boolean rtl) {
        float gap = pageSpacingPx > 0f ? pageSpacingPx : 0f;
        float shift = mHomeBounds.width() + gap;
        return windowMovesLeft(rtl) ? -shift : shift;
    }

    public void fillCloseVelocity(float[] out) {
        if (out == null || out.length < 3) {
            return;
        }
        if (mSideBar) {
            out[0] = 0f;
            out[1] = 0f;
            out[2] = 0f;
            return;
        }
        out[0] = mClampedVx / Math.max(CENTERX_VELOCITY_RADIAN_MIN, CENTERX_VELOCITY_RADIAN);
        out[1] = mClampedVy / Math.max(CENTERY_VELOCITY_RADIAN_MIN, CENTERY_VELOCITY_RADIAN);
        out[2] = mWidthVelocityPxPerS * START_VELOCITY_WIDTH_RATIO;
    }

    public long releaseDurationMs(GestureEndTarget end, boolean grid) {
        if (end == RECENTS) {
            return grid ? (long) ((GRID_RECENTS_DURATION_1_SEC + GRID_RECENTS_DURATION_2_SEC)
                    * 1000f) : (long) (STACK_RECENTS_DURATION_SEC * 1000f);
        }
        if (end == NEW_TASK || end == LAST_TASK) {
            if (!(mReleaseSeconds > 0f)) {
                mReleaseSeconds = appToAppSettleSeconds(end == LAST_TASK);
            }
            return Math.max(1L, Math.round(mReleaseSeconds * 1000f));
        }
        return 0L;
    }

    public void prepareRelease(GestureEndTarget end, RectF target, boolean grid) {
        mReleaseEnd = end;
        mReleaseGrid = grid;
        mReleaseStart.set(mCurrentRect);
        if (target != null && target.width() > 0f && target.height() > 0f) {
            mReleaseTarget.set(target);
        } else {
            mReleaseTarget.set(mHomeBounds);
        }
        if (end == RECENTS) {
            if (grid) {
                mRecentsX = sampleTwoSegment(GRID_RECENTS_VELOCITY);
                mRecentsScale = sampleTwoSegment(GRID_RECENTS_VELOCITY);
                mRecentsY = sampleTwoSegment(GRID_RECENTS_Y_VELOCITY);
            } else {
                mRecentsX = null;
                mRecentsY = null;
                mRecentsScale = null;
            }
        } else if (end == NEW_TASK || end == LAST_TASK) {
            mReleaseSeconds = appToAppSettleSeconds(end == LAST_TASK);
        }
    }

    public void rectAt(float fraction, RectF out) {
        if (out == null) {
            return;
        }
        float t = Utilities.boundToRange(fraction, 0f, 1f);
        if (t >= 1f) {
            out.set(mReleaseTarget);
            return;
        }
        if (mReleaseEnd == RECENTS) {
            float px = recentsChannel(t, true, false);
            float py = recentsChannel(t, false, false);
            float ps = recentsChannel(t, false, true);
            place(out, px, py, ps);
            return;
        }
        if (mReleaseEnd == NEW_TASK || mReleaseEnd == LAST_TASK) {
            float seconds = mReleaseSeconds > 0f ? mReleaseSeconds : 1f;
            placeAppToApp(out, t * seconds, mReleaseEnd == LAST_TASK);
            return;
        }
        out.set(mReleaseStart);
    }

    public Interpolator chromeInterpolator() {
        return fraction -> {
            float t = Utilities.boundToRange(fraction, 0f, 1f);
            if (mReleaseEnd == RECENTS) {
                return Utilities.boundToRange(recentsChannel(t, false, false), 0f, 1f);
            }
            float y0 = mReleaseStart.centerY();
            float y1 = mReleaseTarget.centerY();
            if (Math.abs(y1 - y0) < 1f) {
                return t;
            }
            RectF at = new RectF();
            rectAt(t, at);
            return Utilities.boundToRange((at.centerY() - y0) / (y1 - y0), 0f, 1f);
        };
    }

    private void layoutPortrait(float dx, float dy, float w, float h) {
        float d = dy <= 0f ? Math.min(-dy, h) : 0f;
        float half = h * SWIPE_UP_DISTANCE_RATIO_TO_DECELERATE;
        if (d > half && h > half) {
            float progress = Utilities.getProgress(d, half, h);
            if (Float.isNaN(progress) || Float.isInfinite(progress)) {
                progress = 0f;
            }
            d = half + DEACCEL.getInterpolation(progress) * h * RUBBER_BAND_EXTRA_RATIO;
        }
        float denom = h * FINAL_POINT_DISTANCE_RATIO_TO_BOTTOM;
        float s = denom > 0f ? 1f - Math.min(d / denom, 1f) : 1f;
        s = Math.max(s, RECT_SCALE_MINIMUM);
        float bottom = mHomeBounds.bottom - d;
        float rectW = w * s;
        float rectH = h * s;
        float centerX = mHomeBounds.centerX() + dx * (float) Math.sqrt(s);
        mCurrentRect.set(centerX - rectW / 2f, bottom - rectH, centerX + rectW / 2f, bottom);
    }

    private void layoutSide(float dx, float w, float h) {
        float d;
        if (mRightBar) {
            d = dx <= 0f ? Math.min(-dx, w) : 0f;
        } else {
            d = dx >= 0f ? Math.min(dx, w) : 0f;
        }
        float band = w * SWIPE_LR_DISTANCE_RATIO_TO_DECELERATE;
        if (d > band && w > band) {
            float progress = Utilities.getProgress(d, band, w);
            if (Float.isNaN(progress) || Float.isInfinite(progress)) {
                progress = 0f;
            }
            d = band + DEACCEL.getInterpolation(progress) * w * RUBBER_BAND_EXTRA_RATIO;
        }
        float s = (w - 2f * d) / w;
        if (Float.isNaN(s) || Float.isInfinite(s)) {
            s = 1f;
        }
        s = Utilities.boundToRange(s, RECT_SCALE_MINIMUM, 1f);
        float rectW = w * s;
        float rectH = h * s;
        float cx = mHomeBounds.centerX();
        float cy = mHomeBounds.centerY();
        mCurrentRect.set(cx - rectW / 2f, cy - rectH / 2f, cx + rectW / 2f, cy + rectH / 2f);
    }

    private void updateArea() {
        if (!mSideBar) {
            float bottom = mCurrentRect.bottom;
            if (bottom > mAppAreaTop) {
                mArea = Area.APP;
            } else if (bottom > mRecentsAreaTop) {
                mArea = Area.RECENTS;
            } else {
                mArea = Area.HOME;
            }
            return;
        }
        float inset = mRightBar
                ? mHomeBounds.right - mCurrentRect.right
                : mCurrentRect.left - mHomeBounds.left;
        if (inset < mDensity * APP_AREA_TOP_DP) {
            mArea = Area.APP;
        } else if (inset < mHomeBounds.width() * RECENTS_AREA_LR_RATIO) {
            mArea = Area.RECENTS;
        } else {
            mArea = Area.HOME;
        }
    }

    private Target whichApp() {
        float cx = mCurrentRect.centerX();
        float left = mHomeBounds.left;
        float w = mHomeBounds.width();
        if (cx < left + w * APP_CENTRE_PREV_RATIO) {
            return Target.PREV;
        }
        if (cx > left + w * APP_CENTRE_NEXT_RATIO) {
            return Target.NEXT;
        }
        return Target.CURRENT;
    }

    private void sampleWidth(float width) {
        long now = SystemClock.uptimeMillis();
        if (!mHasWidthSample) {
            mWidthVelocityPxPerS = 0f;
            mHasWidthSample = true;
        } else if (now > mLastWidthTime) {
            mWidthVelocityPxPerS = (width - mLastWidth) * 1000f / (now - mLastWidthTime);
        }
        mLastWidth = width;
        mLastWidthTime = now;
    }

    private void place(RectF out, float px, float py, float ps) {
        float w = mReleaseStart.width()
                + (mReleaseTarget.width() - mReleaseStart.width()) * ps;
        float h = mReleaseStart.height()
                + (mReleaseTarget.height() - mReleaseStart.height()) * ps;
        if (w < 1f) {
            w = 1f;
        }
        if (h < 1f) {
            h = 1f;
        }
        float cx = mReleaseStart.centerX()
                + (mReleaseTarget.centerX() - mReleaseStart.centerX()) * px;
        float cy = mReleaseStart.centerY()
                + (mReleaseTarget.centerY() - mReleaseStart.centerY()) * py;
        out.set(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f);
    }

    private float recentsChannel(float fraction, boolean x, boolean scale) {
        float duration = mReleaseGrid
                ? GRID_RECENTS_DURATION_1_SEC + GRID_RECENTS_DURATION_2_SEC
                : STACK_RECENTS_DURATION_SEC;
        float vel = scale ? (mReleaseGrid ? GRID_RECENTS_VELOCITY : STACK_RECENTS_SCALE_VELOCITY)
                : x ? (mReleaseGrid ? GRID_RECENTS_VELOCITY : STACK_RECENTS_X_VELOCITY)
                : (mReleaseGrid ? GRID_RECENTS_Y_VELOCITY : STACK_RECENTS_Y_VELOCITY);
        if (!mReleaseGrid && STACK_RECENTS_BOUNCE == 0f) {
            return criticalProgress(fraction * duration, duration, vel);
        }
        float[] samples = scale ? mRecentsScale : x ? mRecentsX : mRecentsY;
        return sampleAt(samples, fraction);
    }

    private void placeAppToApp(RectF out, float timeSec, boolean verticalMajor) {
        float xVel;
        float yVel;
        float widthVel;
        float xStiffness;
        float xDamping;
        float yStiffness;
        float yDamping;
        float widthDamping;
        if (verticalMajor) {
            xVel = 0f;
            yVel = 0f;
            widthVel = Math.abs(mClampedVy) < APP_TO_APP_WIDTH_VELOCITY_SPLIT_PX_PER_S
                    ? mClampedVy / APP_TO_APP_WIDTH_VELOCITY_DIVISOR_SLOW
                    : mClampedVy / APP_TO_APP_VELOCITY_DIVISOR;
            xStiffness = APP_TO_APP_VERTICAL_X_STIFFNESS;
            xDamping = APP_TO_APP_VERTICAL_X_DAMPING;
            yStiffness = APP_TO_APP_VERTICAL_Y_STIFFNESS;
            yDamping = APP_TO_APP_VERTICAL_Y_DAMPING;
            widthDamping = APP_TO_APP_VERTICAL_WIDTH_DAMPING;
        } else {
            xVel = mClampedVx;
            yVel = mClampedVy / APP_TO_APP_VELOCITY_DIVISOR;
            widthVel = 0f;
            xStiffness = APP_TO_APP_HORIZONTAL_X_STIFFNESS;
            xDamping = APP_TO_APP_HORIZONTAL_X_DAMPING;
            yStiffness = APP_TO_APP_HORIZONTAL_Y_STIFFNESS;
            yDamping = APP_TO_APP_HORIZONTAL_Y_DAMPING;
            widthDamping = APP_TO_APP_HORIZONTAL_WIDTH_DAMPING;
        }
        float cx = underdamped(mReleaseStart.centerX(), mReleaseTarget.centerX(), xVel,
                xStiffness, xDamping, timeSec);
        float cy = underdamped(mReleaseStart.centerY(), mReleaseTarget.centerY(), yVel,
                yStiffness, yDamping, timeSec);
        float startW = Math.max(mReleaseStart.width(), 1f);
        float w = underdamped(startW, Math.max(mReleaseTarget.width(), 1f), widthVel,
                APP_TO_APP_WIDTH_STIFFNESS, widthDamping, timeSec);
        float aspect = mReleaseStart.height() / startW;
        w = Math.max(w, 1f);
        float h = Math.max(w * aspect, 1f);
        out.set(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f);
    }

    private float appToAppSettleSeconds(boolean verticalMajor) {
        float step = 0.016f;
        float velLimit = SPRING_VALUE_THRESHOLD_PX * SPRING_VELOCITY_THRESHOLD_MULTIPLIER;
        RectF prev = new RectF();
        RectF now = new RectF();
        placeAppToApp(prev, 0f, verticalMajor);
        float seconds = step;
        while (seconds < 2f) {
            placeAppToApp(now, seconds, verticalMajor);
            float dx = now.centerX() - mReleaseTarget.centerX();
            float dy = now.centerY() - mReleaseTarget.centerY();
            float dw = now.width() - mReleaseTarget.width();
            float vx = (now.centerX() - prev.centerX()) / step;
            float vy = (now.centerY() - prev.centerY()) / step;
            float vw = (now.width() - prev.width()) / step;
            if (Math.abs(dx) < SPRING_VALUE_THRESHOLD_PX
                    && Math.abs(dy) < SPRING_VALUE_THRESHOLD_PX
                    && Math.abs(dw) < SPRING_VALUE_THRESHOLD_PX
                    && Math.abs(vx) < velLimit
                    && Math.abs(vy) < velLimit
                    && Math.abs(vw) < velLimit) {
                return seconds;
            }
            prev.set(now);
            seconds += step;
        }
        return 2f;
    }

    private static float criticalProgress(float timeSec, float durationSec, float velocity) {
        if (!(durationSec > 0f)) {
            return 1f;
        }
        float omega = CRITICALLY_DAMPED_OMEGA_FACTOR / durationSec;
        float decay = (float) Math.exp(-omega * timeSec);
        return 1f - decay * (1f + (omega - velocity) * timeSec);
    }

    private static float criticalValue(float start, float end, float velocity, float omega,
            float timeSec) {
        float a = start - end;
        float decay = (float) Math.exp(-omega * timeSec);
        return end + (a + (velocity + omega * a) * timeSec) * decay;
    }

    private static float underdamped(float start, float end, float velocity, float stiffness,
            float damping, float timeSec) {
        if (!(stiffness > 0f)) {
            return end;
        }
        float omega = (float) Math.sqrt(stiffness);
        if (damping >= 1f) {
            return criticalValue(start, end, velocity, omega, timeSec);
        }
        float zeta = Math.max(damping, 0f);
        float wd = omega * (float) Math.sqrt(1f - zeta * zeta);
        if (!(wd > 0f)) {
            return criticalValue(start, end, velocity, omega, timeSec);
        }
        float a = start - end;
        float b = (velocity + zeta * omega * a) / wd;
        float decay = (float) Math.exp(-zeta * omega * timeSec);
        return end + decay * (a * (float) Math.cos(wd * timeSec)
                + b * (float) Math.sin(wd * timeSec));
    }

    private static float[] sampleTwoSegment(float velocity) {
        float zeta1 = 1f / (GRID_RECENTS_BOUNCE_1 + 1f);
        float zeta2 = 1f / (GRID_RECENTS_BOUNCE_2 + 1f);
        float omega1 = (float) (Math.PI / (GRID_RECENTS_DURATION_1_SEC
                * Math.sqrt(1f - zeta1 * zeta1)));
        float omega2 = (float) (Math.log(1000.0 / Math.sqrt(1f - zeta2 * zeta2))
                / (zeta2 * GRID_RECENTS_DURATION_2_SEC));
        float total = GRID_RECENTS_DURATION_1_SEC + GRID_RECENTS_DURATION_2_SEC;
        float[] out = new float[SAMPLE_COUNT];
        float p = 0f;
        float v = velocity;
        float dt = 0.0002f;
        int steps = Math.max(1, (int) (total / dt));
        int stride = Math.max(1, steps / (SAMPLE_COUNT - 1));
        int written = 0;
        out[written++] = 0f;
        for (int i = 0; i < steps && written < SAMPLE_COUNT; i++) {
            float time = i * dt;
            float omega = time < GRID_RECENTS_DURATION_1_SEC ? omega1 : omega2;
            float zeta = time < GRID_RECENTS_DURATION_1_SEC ? zeta1 : zeta2;
            float accel = -omega * omega * (p - 1f) - 2f * zeta * omega * v;
            v += accel * dt;
            p += v * dt;
            if ((i + 1) % stride == 0) {
                out[written++] = p;
            }
        }
        while (written < SAMPLE_COUNT) {
            out[written] = out[written - 1];
            written++;
        }
        return out;
    }

    private static float sampleAt(@Nullable float[] samples, float fraction) {
        if (samples == null || samples.length == 0) {
            return fraction;
        }
        float pos = fraction * (samples.length - 1);
        int i = (int) pos;
        if (i >= samples.length - 1) {
            return samples[samples.length - 1];
        }
        float local = pos - i;
        return samples[i] + (samples[i + 1] - samples[i]) * local;
    }

    private static float clamp(float value, float maxAbs) {
        if (maxAbs <= 0f) {
            return 0f;
        }
        return Utilities.boundToRange(value, -maxAbs, maxAbs);
    }
}
