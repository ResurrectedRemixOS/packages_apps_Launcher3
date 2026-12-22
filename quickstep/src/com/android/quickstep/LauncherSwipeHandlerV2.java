/*
 * Copyright (C) 2020 The Android Open Source Project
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
package com.android.quickstep;

import static com.android.app.animation.Interpolators.EXAGGERATED_EASE;
import static com.android.app.animation.Interpolators.LINEAR;
import static com.android.launcher3.LauncherState.NORMAL;
import static com.android.launcher3.Utilities.mapBoundToRange;
import static com.android.launcher3.views.FloatingIconView.SHAPE_PROGRESS_DURATION;
import static com.android.quickstep.util.FloatingIconViewHelper.getFloatingIconView;

import android.animation.AnimatorSet;
import android.app.TaskInfo;
import android.content.ContentResolver;
import android.content.Context;
import android.graphics.PointF;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.IBinder;
import android.os.UserHandle;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.Log;
import android.util.Size;
import android.view.DisplayCutout;
import android.view.RemoteAnimationTarget;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.dynamicanimation.animation.SpringForce;

import com.android.app.animation.Interpolators;
import com.android.launcher3.DeviceProfile;
import com.android.launcher3.Flags;
import com.android.launcher3.LauncherAnimUtils;
import com.android.launcher3.LauncherState;
import com.android.launcher3.Utilities;
import com.android.launcher3.anim.AnimatorPlaybackController;
import com.android.launcher3.model.data.ItemInfo;
import com.android.launcher3.statehandlers.DesktopVisibilityController;
import com.android.launcher3.states.StateAnimationConfig;
import com.android.launcher3.uioverrides.QuickstepLauncher;
import com.android.launcher3.util.MSDLPlayerWrapper;
import com.android.launcher3.util.RrSettings;
import com.android.launcher3.util.StableViewInfo;
import com.android.launcher3.views.ClipIconView;
import com.android.launcher3.views.FloatingIconView;
import com.android.launcher3.views.FloatingView;
import com.android.launcher3.widget.LauncherAppWidgetHostView;
import com.android.quickstep.orientation.RecentsPagedOrientationHandler;
import com.android.quickstep.util.ActiveGestureLog;
import com.android.quickstep.util.RectFSpringAnim;
import com.android.quickstep.util.RectFSpringAnim.DefaultSpringConfig;
import com.android.quickstep.util.ScalingWorkspaceRevealAnim;
import com.android.quickstep.util.TaskViewSimulator;
import com.android.quickstep.views.FloatingWidgetView;
import com.android.quickstep.views.RecentsView;
import com.android.quickstep.views.TaskView;
import com.android.systemui.shared.recents.model.Task;
import com.android.systemui.shared.system.InputConsumerController;
import com.android.wm.shell.shared.compat.AnimatedSurfaceUtils;

import java.util.Collections;
import java.util.List;
import java.util.function.Function;

/**
 * Temporary class to allow easier refactoring
 */
public class LauncherSwipeHandlerV2 extends AbsSwipeUpHandler<
        QuickstepLauncher, RecentsView<QuickstepLauncher, LauncherState>, LauncherState> {

    private static final String TAG = "LauncherSwipeHandlerV2";

    // rr_island_motion; 3 is off
    private static final int ISLAND_FLY_IN = 0;
    private static final int ISLAND_LIFT = 1;
    private static final int ISLAND_ABSORB = 2;
    private static final float ISLAND_DOT_DP = 12f;
    // Scale progress at which the window starts dissolving into the pill
    private static final float ISLAND_FADE_START = 0.8f;

    public LauncherSwipeHandlerV2(Context context,
            TaskAnimationManager taskAnimationManager,
            RecentsAnimationDeviceState deviceState,
            RotationTouchHelper rotationTouchHelper,
            GestureState gestureState,
            boolean continuingLastGesture,
            InputConsumerController inputConsumer,
            MSDLPlayerWrapper msdlPlayerWrapper,
            int displayId) {
        super(context,
                taskAnimationManager,
                deviceState,
                rotationTouchHelper,
                gestureState,
                continuingLastGesture,
                inputConsumer,
                msdlPlayerWrapper,
                displayId);
    }


    @Override
    protected HomeAnimationFactory createRrHomeAnimationFactory() {
        if (mContainer == null) return null;
        mContainer.getRootView().setForceHideBackArrow(true);
        // No competing icon/widget/Island landing morph: the Studio effect owns the closing app.
        // The native factory below remains unchanged when Studio is off or Default is selected.
        return new LauncherHomeAnimationFactory();
    }

    @Override
    protected ViewGroup getRrHomeEffectHost() {
        return mContainer == null ? null : mContainer.getDragLayer();
    }

    @Override
    protected HomeAnimationFactory createHomeAnimationFactory(
            List<IBinder> launchCookies,
            long duration,
            boolean isTargetTranslucent,
            boolean appCanEnterPip,
            RemoteAnimationTarget runningTaskTarget,
            @Nullable TaskView targetTaskView) {
        if (mContainer == null) {
            mStateCallback.addChangeListener(
                    STATE_LAUNCHER_PRESENT | STATE_HANDLER_INVALIDATED,
                    isPresent -> {
                        if (mRecentsView != null) {
                            mRecentsView.startHome();
                        }
                    });
            return new HomeAnimationFactory() {
                @Override
                public AnimatorPlaybackController createActivityAnimationToHome() {
                    return AnimatorPlaybackController.wrap(new AnimatorSet(), duration);
                }
            };
        }

        TaskView sourceTaskView = mRecentsView == null && targetTaskView == null
                ? null
                : targetTaskView == null
                        ? mRecentsView.getRunningTaskView()
                        : targetTaskView;
        final View workspaceView = findWorkspaceView(
                targetTaskView == null ? launchCookies : Collections.emptyList(),
                sourceTaskView);
        boolean canUseWorkspaceView = workspaceView != null
                && workspaceView.isAttachedToWindow()
                && workspaceView.getHeight() > 0
                && !DesktopVisibilityController.INSTANCE.get(mContainer)
                        .isInDesktopModeAndNotInOverview(mContainer.getDisplayId());

        mContainer.getRootView().setForceHideBackArrow(true);

        if (!mHandOffAnimationToHome && !appCanEnterPip && !mIsSwipeForSplit
                && targetTaskView == null) {
            HomeAnimationFactory islandFactory =
                    createIslandHomeAnimationFactory(runningTaskTarget);
            if (islandFactory != null) {
                return islandFactory;
            }
        }

        if (mHandOffAnimationToHome || !canUseWorkspaceView || appCanEnterPip || mIsSwipeForSplit) {
            return new LauncherHomeAnimationFactory() {

                @Nullable
                @Override
                public TaskView getTargetTaskView() {
                    return targetTaskView;
                }
            };
        }
        if (workspaceView instanceof LauncherAppWidgetHostView) {
            return createWidgetHomeAnimationFactory((LauncherAppWidgetHostView) workspaceView,
                    isTargetTranslucent, runningTaskTarget);
        }
        return createIconHomeAnimationFactory(workspaceView, targetTaskView);
    }

    private HomeAnimationFactory createIconHomeAnimationFactory(
            View workspaceView, @Nullable TaskView targetTaskView) {
        RectF iconLocation = new RectF();
        FloatingIconView floatingIconView = getFloatingIconView(mContainer, workspaceView, null,
                mContainer.getTaskbarInteractor() == null
                        ? null
                        : mContainer.getTaskbarInteractor().findMatchingAsyncView(workspaceView),
                true /* hideOriginal */, iconLocation, false /* isOpening */);

        // We want the window alpha to be 0 once this threshold is met, so that the
        // FloatingIconView can be seen morphing into the icon shape.
        float windowAlphaThreshold = 1f - SHAPE_PROGRESS_DURATION;

        return new FloatingViewHomeAnimationFactory(floatingIconView) {
            @Nullable
            private RectF mTargetRect;

            @Nullable
            @Override
            protected View getViewIgnoredInWorkspaceRevealAnimation() {
                return workspaceView;
            }

            @Override
            public boolean isInHotseat() {
                return workspaceView.getTag() instanceof ItemInfo
                        && ((ItemInfo) workspaceView.getTag()).isInHotseat();
            }

            @NonNull
            @Override
            public RectF getWindowTargetRect() {
                if (mTargetRect == null) {
                    mTargetRect = new RectF(iconLocation);
                }
                return mTargetRect;
            }

            @Override
            public void setAnimation(RectFSpringAnim anim) {
                super.setAnimation(anim);
                mSiblingAnimation = anim;
                mSiblingAnimation.addAnimatorListener(floatingIconView);
                floatingIconView.setOnTargetChangeListener(
                        mSiblingAnimation::onTargetPositionChanged);
                floatingIconView.setFastFinishRunnable(mSiblingAnimation::end);
            }

            @Override
            public void update(
                    RectF currentRect,
                    float progress,
                    float radius,
                    int overlayAlpha) {
                // We want the icon alpha to be 1 once this threshold is met, so that it can be
                // seen morphing into the icon shape. But before the threshold, we want to limit
                // the alpha to reduce the blur effect behind the window.
                float iconAlpha = Interpolators.clampToProgress(progress, 0f, windowAlphaThreshold);
                floatingIconView.update(iconAlpha, currentRect, progress, windowAlphaThreshold,
                        radius, false, overlayAlpha);
            }

            @Override
            public boolean isAnimationReady() {
                return floatingIconView.isLaidOut();
            }

            @Override
            public void setTaskViewArtist(ClipIconView.TaskViewArtist taskViewArtist) {
                super.setTaskViewArtist(taskViewArtist);
                floatingIconView.setOverlayArtist(taskViewArtist);
            }

            @Override
            public boolean isAnimatingIntoIcon() {
                return true;
            }

            @Nullable
            @Override
            public TaskView getTargetTaskView() {
                return targetTaskView;
            }
        };
    }

    private HomeAnimationFactory createWidgetHomeAnimationFactory(
            LauncherAppWidgetHostView hostView, boolean isTargetTranslucent,
            RemoteAnimationTarget runningTaskTarget) {
        final float floatingWidgetAlpha = isTargetTranslucent ? 0 : 1;
        RectF backgroundLocation = new RectF();
        Rect crop = new Rect();
        // We can assume there is only one remote target here because staged split never animates
        // into the app icon, only into the homescreen
        RemoteTargetGluer.RemoteTargetHandle remoteTargetHandle = mRemoteTargetHandles[0];
        TaskViewSimulator tvs = remoteTargetHandle.getTaskViewSimulator();
        // This is to set up the inverse matrix in the simulator
        tvs.apply(remoteTargetHandle.getTransformParams());
        tvs.getCurrentCropRect().roundOut(crop);
        Size windowSize = new Size(crop.width(), crop.height());
        int fallbackBackgroundColor =
                FloatingWidgetView.getDefaultBackgroundColor(mContext,
                        AnimatedSurfaceUtils.from(runningTaskTarget));
        FloatingWidgetView floatingWidgetView = FloatingWidgetView.getFloatingWidgetView(mContainer,
                hostView, backgroundLocation, windowSize, tvs.getScaledCornerRadius(),
                isTargetTranslucent, fallbackBackgroundColor);

        final Function<RectF, Float> posProvider;
        final float totalDiff;
        final float startPos;

        if (Flags.widgetReturnAnimationMinorFixes()) {
            RectF startRect = new RectF(crop);
            RectF targetRect = new RectF(backgroundLocation);

            posProvider = LauncherAnimUtils.getPosProviderForRect(startRect, targetRect);
            totalDiff = Math.abs(posProvider.apply(targetRect) - posProvider.apply(startRect));
            startPos = posProvider.apply(startRect);
        } else {
            posProvider = null;
            totalDiff = 0;
            startPos = 0;
        }

        return new FloatingViewHomeAnimationFactory(floatingWidgetView) {
            private float mWidgetAlphaLowerBound = 1f;
            private boolean mThresholdCaptured = false;

            @Nullable
            private RectF mTargetRect;

            @Override
            @Nullable
            protected View getViewIgnoredInWorkspaceRevealAnimation() {
                return hostView;
            }

            @Override
            public RectF getWindowTargetRect() {
                if (mTargetRect == null) {
                    mTargetRect = new RectF(backgroundLocation);
                }
                return mTargetRect;
            }

            @Override
            public float getEndRadius(RectF cropRectF) {
                return floatingWidgetView.getInitialCornerRadius();
            }

            @Override
            public void setAnimation(RectFSpringAnim anim) {
                super.setAnimation(anim);
                mSiblingAnimation = anim;
                mSiblingAnimation.addAnimatorListener(floatingWidgetView);
                floatingWidgetView.setOnTargetChangeListener(
                        mSiblingAnimation::onTargetPositionChanged);
                floatingWidgetView.setFastFinishRunnable(mSiblingAnimation::end);
            }

            @Override
            public void update(RectF currentRect, float progress, float radius, int overlayAlpha) {
                super.update(currentRect, progress, radius, overlayAlpha);

                if (Flags.widgetReturnAnimationMinorFixes()) {

                    // The progress parameter represents the scaling progress (closing
                    // window down to the size of FloatingWidget). currentPosProgress is
                    // used to capture the progress for the primary axis(the axis with
                    // longer distance between initial to final position).
                    float currentPosProgress = totalDiff > 0
                            ? Math.abs(posProvider.apply(currentRect) - startPos) / totalDiff
                            : 1f;

                    // Capture the lower threshold for revealing the widget only once when
                    // the scaling is nearly finished.
                    if (!mThresholdCaptured && progress >= 0.99f) {
                        mWidgetAlphaLowerBound = currentPosProgress;
                        mThresholdCaptured = true;
                    }

                    floatingWidgetView.update(currentPosProgress, mWidgetAlphaLowerBound,
                            currentRect, floatingWidgetAlpha, 1 - progress);
                } else {
                    final float fallbackBackgroundAlpha =
                            1 - mapBoundToRange(progress, 0.8f, 1, 0, 1, EXAGGERATED_EASE);
                    final float foregroundAlpha =
                            mapBoundToRange(progress, 0.5f, 1, 0, 1, EXAGGERATED_EASE);
                    floatingWidgetView.update(currentRect, floatingWidgetAlpha, foregroundAlpha,
                            fallbackBackgroundAlpha, 1 - progress);
                }
            }

            @Override
            public boolean isWidget() {
                return Flags.widgetReturnAnimationMinorFixes();
            }

            @Override
            protected float getWindowAlpha(float progress) {
                return 1 - mapBoundToRange(progress, 0, 0.5f, 0, 1, LINEAR);
            }

            @Override
            protected float getWindowCornerRadius(float progress) {
                if (Flags.widgetReturnAnimationMinorFixes()) {
                    return floatingWidgetView.getOutlineRadius();
                }

                return -1f;
            }
        };
    }

    /**
     * Flies the closing app into RR Island when its item has the pill. Returns null, so the stock
     * animation runs, when it doesn't or anything goes wrong.
     */
    @Nullable
    private HomeAnimationFactory createIslandHomeAnimationFactory(
            @Nullable RemoteAnimationTarget runningTaskTarget) {
        try {
            // The bounds are portrait screen pixels
            if (runningTaskTarget == null || runningTaskTarget.taskInfo == null
                    || mDp.getDeviceProperties().isLandscape()
                    || getOrientationHandler() != RecentsPagedOrientationHandler.PORTRAIT
                    || DesktopVisibilityController.INSTANCE.get(mContainer)
                            .isInDesktopModeAndNotInOverview(mContainer.getDisplayId())) {
                return null;
            }
            ContentResolver cr = mContext.getContentResolver();
            if (Settings.System.getIntForUser(cr, RrSettings.ISLAND, 1,
                    UserHandle.USER_CURRENT) == 0) {
                return null;
            }
            int motion = Settings.System.getIntForUser(cr, RrSettings.ISLAND_MOTION,
                    ISLAND_FLY_IN, UserHandle.USER_CURRENT);
            if (motion != ISLAND_FLY_IN && motion != ISLAND_LIFT && motion != ISLAND_ABSORB) {
                return null;
            }
            String owner = Settings.System.getStringForUser(cr, RrSettings.ISLAND_OWNER,
                    UserHandle.USER_CURRENT);
            if (TextUtils.isEmpty(owner) || !isTaskOf(runningTaskTarget.taskInfo, owner)) {
                return null;
            }
            RectF target = parseIslandBounds(Settings.System.getStringForUser(cr,
                    RrSettings.ISLAND_BOUNDS, UserHandle.USER_CURRENT));
            if (target == null) {
                return null;
            }
            if (motion == ISLAND_ABSORB) {
                // Into the lens as a dot, where the pill then grows out
                float r = ISLAND_DOT_DP / 2f * mContext.getResources().getDisplayMetrics().density;
                PointF lens = islandLens(target);
                target.set(lens.x - r, lens.y - r, lens.x + r, lens.y + r);
            }
            return new IslandHomeAnimationFactory(target, motion == ISLAND_LIFT);
        } catch (RuntimeException e) {
            Log.w(TAG, "RR Island fly-in skipped", e);
            return null;
        }
    }

    /** The camera hole the pill sits around, else the pill's centre. In a corner they differ. */
    private PointF islandLens(RectF pill) {
        WindowInsets insets = mContainer.getRootView().getRootWindowInsets();
        DisplayCutout cutout = insets != null ? insets.getDisplayCutout() : null;
        Rect hole = cutout != null ? cutout.getBoundingRectTop() : null;
        if (hole != null && !hole.isEmpty() && RectF.intersects(pill, new RectF(hole))) {
            return new PointF(hole.exactCenterX(), hole.exactCenterY());
        }
        return new PointF(pill.centerX(), pill.centerY());
    }

    private static boolean isTaskOf(TaskInfo task, String pkg) {
        return (task.baseActivity != null && pkg.equals(task.baseActivity.getPackageName()))
                || (task.topActivity != null && pkg.equals(task.topActivity.getPackageName()));
    }

    /** Parses "left,top,right,bottom", or returns null if it can't be this screen's pill. */
    @Nullable
    private RectF parseIslandBounds(@Nullable String bounds) {
        String[] parts = bounds == null ? new String[0] : bounds.split(",");
        if (parts.length != 4) {
            return null;
        }
        RectF rect = new RectF(Float.parseFloat(parts[0]), Float.parseFloat(parts[1]),
                Float.parseFloat(parts[2]), Float.parseFloat(parts[3]));
        int width = mDp.getDeviceProperties().getWidthPx();
        int height = mDp.getDeviceProperties().getHeightPx();
        return rect.width() > 0 && rect.height() > 0 && rect.left >= 0 && rect.right <= width
                && rect.centerY() >= 0 && rect.bottom <= height / 2f ? rect : null;
    }

    /**
     * Returns the associated view on the workspace matching one of the launch cookies, or the app
     * associated with the running task.
     */
    @Nullable
    private View findWorkspaceView(List<IBinder> launchCookies, TaskView sourceTaskView) {
        if (mIsSwipingPipToHome) {
            // Disable if swiping to PIP
            return null;
        }
        Task firstTask;
        if (sourceTaskView == null || ((firstTask = sourceTaskView.getFirstTask()) == null)
                || firstTask.key.getComponent() == null) {
            // Disable if it's an invalid task
            return null;
        }

        return mContainer.getFirstHomeElementForAppClose(
                StableViewInfo.fromLaunchCookies(launchCookies),
                sourceTaskView.getFirstTask().key.getComponent().getPackageName(),
                UserHandle.of(sourceTaskView.getFirstTask().key.userId));
    }

    @Override
    protected void finishRecentsControllerToHome(Runnable callback) {
        if (mRecentsView != null) {
            mRecentsView.cleanupRemoteTargets();
        }
        mRecentsAnimationController.finish(
                /* toHome= */true,
                callback,
                /* sendUserLeaveHint= */ true,
                /* reason= */ new ActiveGestureLog.CompoundString(
                        "LauncherSwipeHandlerV2.finishRecentsControllerToHome"));
    }

    private class FloatingViewHomeAnimationFactory extends LauncherHomeAnimationFactory {
        // The progress at which a window closing into a widget becomes fully transparent.
        private static final float ALPHA_END_PROGRESS_WIDGET = 0.4f;

        private final FloatingView mFloatingView;
        @Nullable
        protected RectFSpringAnim mSiblingAnimation;

        FloatingViewHomeAnimationFactory(FloatingView floatingView) {
            mFloatingView = floatingView;
            if (isWidget()) {
                mAlphaEndProgress = ALPHA_END_PROGRESS_WIDGET;
            }
        }

        @Override
        protected void playScalingRevealAnimation() {
            if (mContainer != null) {
                new ScalingWorkspaceRevealAnim(mContainer, mSiblingAnimation,
                        getWindowTargetRect(), true /* playAlphaReveal */,
                        Utilities.blurBackgroundAtAppLaunch(mContainer.getApplicationContext())).start();
            }
        }

        @Override
        public void onCancel() {
            mFloatingView.fastFinish();
        }
    }

    private class LauncherHomeAnimationFactory extends HomeAnimationFactory {

        /**
         * Returns a view which should be excluded from the Workspace animation, or null if there
         * is no view to exclude.
         */
        @Nullable
        protected View getViewIgnoredInWorkspaceRevealAnimation() {
            return null;
        }

        @NonNull
        @Override
        public AnimatorPlaybackController createActivityAnimationToHome() {
            // Return an empty APC here since we have an non-user controlled animation
            // to home.
            long accuracy = 2 * Math.max(mDp.getDeviceProperties().getWidthPx(), mDp.getDeviceProperties().getHeightPx());
            return mContainer.getStateManager().createAnimationToNewWorkspace(
                    NORMAL, accuracy, StateAnimationConfig.SKIP_ALL_ANIMATIONS);
        }

        @Override
        public void playAtomicAnimation(float velocity) {
            playScalingRevealAnimation();
        }

        /**
         * Extracted in a different method so subclasses that have a custom window animation with a
         * target (icons, widgets) can pass the optional parameters.
         */
        protected void playScalingRevealAnimation() {
            if (mContainer != null) {
                new ScalingWorkspaceRevealAnim(
                        mContainer, null /* siblingAnimation */, null /* windowTargetRect */,
                        true /* playAlphaReveal */,
                        Utilities.blurBackgroundAtAppLaunch(mContainer.getApplicationContext())).start();
            }
        }
    }

    /** Flies the window into RR Island's pill, or a dot at its centre, and fades it as it lands. */
    private class IslandHomeAnimationFactory extends LauncherHomeAnimationFactory {
        private final RectF mTarget;
        private final boolean mLift;

        IslandHomeAnimationFactory(RectF target, boolean lift) {
            mTarget = target;
            mLift = lift;
        }

        @NonNull
        @Override
        public RectF getWindowTargetRect() {
            return mTarget;
        }

        // The widget path crops the window to the pill and scales it evenly, where the stock
        // path would squash it
        @Override
        public boolean isWidget() {
            return true;
        }

        @Nullable
        @Override
        public DefaultSpringConfig getSpringConfig(RectF startRect, RectF targetRect) {
            return mLift
                    ? new LiftSpringConfig(mContext, mDp, startRect, targetRect)
                    : new DefaultSpringConfig(mContext, mDp, startRect, targetRect);
        }

        @Override
        public float getEndRadius(RectF cropRectF) {
            // In window space, where the widget path ends with the short side at the pill's width
            float shortSide = Math.min(cropRectF.width(), cropRectF.height());
            float scale = shortSide > 0 ? Math.min(mTarget.width() / shortSide, 1f) : 1f;
            return mTarget.height() / 2f / scale;
        }

        @Override
        protected float getWindowAlpha(float progress) {
            return 1f - mapBoundToRange(progress, ISLAND_FADE_START, 1f, 0f, 1f, LINEAR);
        }
    }

    /** Lift: lock onto the pill's x right away, then rise without overshooting. */
    private static class LiftSpringConfig extends DefaultSpringConfig {
        LiftSpringConfig(Context context, DeviceProfile dp, RectF start, RectF target) {
            super(context, dp, start, target);
            stiffnessX = SpringForce.STIFFNESS_MEDIUM;
            dampingX = SpringForce.DAMPING_RATIO_NO_BOUNCY;
            dampingY = SpringForce.DAMPING_RATIO_NO_BOUNCY;
        }
    }
}
