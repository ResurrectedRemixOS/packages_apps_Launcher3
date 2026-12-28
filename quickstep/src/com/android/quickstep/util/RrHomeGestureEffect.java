// SPDX-License-Identifier: Apache-2.0
package com.android.quickstep.util;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.hardware.HardwareBuffer;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.RemoteAnimationTarget;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.Animation;
import android.view.animation.LinearInterpolator;
import android.view.animation.Transformation;
import android.window.ScreenCapture.ScreenCaptureParams;
import android.window.ScreenCaptureInternal;

import com.android.internal.policy.RrAnimationStyle;
import com.android.internal.policy.RrFracture;

/** Plays the selected window-exit effect from the app's actual gesture-release geometry.
 * Only used after a HOME gesture commits. Never attaches to the Overview/Recents view.
 */
public final class RrHomeGestureEffect {
    private static final String TAG = "RrHomeGestureEffect";
    private static final long CAPTURE_PREPARE_MS = 120;

    private final Handler mMain = new Handler(Looper.getMainLooper());
    private final ViewGroup mHost;
    private final RemoteAnimationTarget mTarget;
    private final TransformParams mParams;
    private final Matrix mStart;
    private final Rect mCrop;
    private final float mRadius;
    private final int mStyle;
    private final int mSpeed;
    private SnapshotView mSnapshot;
    private boolean mReady;
    private boolean mDecided;
    private boolean mUseSnapshot;
    private boolean mClosed;

    public RrHomeGestureEffect(ViewGroup host, RemoteAnimationTarget target,
            TransformParams params, Matrix matrix, Rect crop, float radius, int style, int speed) {
        mHost = host;
        mTarget = target;
        mParams = params;
        mStart = new Matrix(matrix);
        mCrop = new Rect(crop);
        mRadius = radius;
        mStyle = style;
        mSpeed = speed;
    }

    public ValueAnimator createAnimator() {
        final boolean surface = RrAnimationStyle.isSurfaceStyle(mStyle);
        final Animation motion = RrAnimationStyle.windowAnimation(
                surface ? RrAnimationStyle.FADE : mStyle, false, mSpeed);
        motion.initialize(mCrop.width(), mCrop.height(), mHost.getWidth(), mHost.getHeight());
        motion.setStartTime(0);
        final Transformation frame = new Transformation();
        final Matrix matrix = new Matrix();
        ValueAnimator animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(RrAnimationStyle.duration(RrAnimationStyle.WINDOW_DURATION_MS, mSpeed));
        animator.setInterpolator(new LinearInterpolator());
        if (surface && mHost.isHardwareAccelerated() && !mCrop.isEmpty()
                && (long) mCrop.width() * mCrop.height() <= 5000000L) {
            animator.setStartDelay(CAPTURE_PREPARE_MS);
            capture();
        }
        animator.addUpdateListener(value -> {
            if (mClosed || !mTarget.leash.isValid()) return;
            float progress = value.getAnimatedFraction();
            // Decide once. Never switch from a partially played fade to a late capture.
            if (!mDecided && progress > 0f) {
                mDecided = true;
                mUseSnapshot = mReady;
                if (!mUseSnapshot) removeSnapshot();
            }
            frame.clear();
            motion.getTransformation(Math.round(progress * RrAnimationStyle.duration(
                    RrAnimationStyle.WINDOW_DURATION_MS, mSpeed)), frame);
            matrix.setTranslate(-mCrop.left, -mCrop.top);
            matrix.postConcat(frame.getMatrix());
            matrix.postTranslate(mCrop.left, mCrop.top);
            matrix.postConcat(mStart);
            if (mUseSnapshot && mSnapshot != null) {
                mSnapshot.setVisibilityProgress(1f - progress);
            }
            mParams.setTargetAlpha(mUseSnapshot ? 0f : frame.getAlpha());
            mParams.setCornerRadius(mRadius);
            mParams.applySurfaceParams(mParams.createSurfaceParams((builder, app, params) -> {
                if (app.taskId == mTarget.taskId) {
                    builder.setMatrix(matrix).setWindowCrop(mCrop).setCornerRadius(mRadius);
                }
            }));
        });
        animator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                close();
            }
            @Override
            public void onAnimationCancel(Animator animation) {
                // A new gesture may take back the task. Do not leave its live leash invisible.
                if (mTarget.leash.isValid()) {
                    try (android.view.SurfaceControl.Transaction t =
                                 new android.view.SurfaceControl.Transaction()) {
                        t.setAlpha(mTarget.leash, 1f).setMatrix(mTarget.leash, mStart,
                                new float[9]).apply();
                    }
                }
                close();
            }
        });
        return animator;
    }

    private void capture() {
        try {
            var args = new ScreenCaptureInternal.LayerCaptureArgs.Builder(mTarget.leash)
                    .setChildrenOnly(true)
                    .setSourceCrop(mCrop)
                    .setSecureContentPolicy(ScreenCaptureParams.SECURE_CONTENT_POLICY_THROW_EXCEPTION)
                    .setProtectedContentPolicy(
                            ScreenCaptureParams.PROTECTED_CONTENT_POLICY_THROW_EXCEPTION)
                    .build();
            ScreenCaptureInternal.captureLayers(args,
                    new ScreenCaptureInternal.ScreenCaptureListener((shot, status) ->
                            mMain.post(() -> receive(shot, status))));
        } catch (RuntimeException e) {
            Log.d(TAG, "Using live window fade", e);
        }
    }

    private void receive(ScreenCaptureInternal.ScreenshotHardwareBuffer shot, int status) {
        if (shot == null || shot.getHardwareBuffer() == null) return;
        try (HardwareBuffer buffer = shot.getHardwareBuffer()) {
            if (mClosed || mDecided || status != 0 || shot.containsSecureLayers()
                    || shot.containsHdrLayers() || buffer.getWidth() != mCrop.width()
                    || buffer.getHeight() != mCrop.height()
                    || !mHost.isAttachedToWindow()) return;
            Bitmap bitmap = Bitmap.wrapHardwareBuffer(buffer, shot.getColorSpace());
            if (bitmap == null) return;
            int[] location = new int[2];
            mHost.getLocationOnScreen(location);
            Matrix draw = new Matrix();
            draw.setTranslate(mCrop.left, mCrop.top);
            draw.postConcat(mStart);
            draw.postTranslate(-location[0], -location[1]);
            mSnapshot = new SnapshotView(mHost.getContext(), bitmap, draw, mStyle);
            mSnapshot.layout(0, 0, mHost.getWidth(), mHost.getHeight());
            mHost.getOverlay().add(mSnapshot);
            // Hide the live app only once a matching screenshot frame is committed.
            mHost.getViewTreeObserver().registerFrameCommitCallback(() ->
                    mMain.post(() -> { if (!mClosed && !mDecided) mReady = true; }));
            mSnapshot.invalidate();
            mHost.invalidate();
        } catch (RuntimeException e) {
            removeSnapshot();
            Log.d(TAG, "Using live window fade", e);
        }
    }

    private void removeSnapshot() {
        if (mSnapshot != null) {
            mHost.getOverlay().remove(mSnapshot);
            mSnapshot = null;
        }
    }

    private void close() {
        if (mClosed) return;
        mClosed = true;
        removeSnapshot();
    }

    private static final class SnapshotView extends View {
        private final Bitmap mBitmap;
        private final Matrix mDraw;
        private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final RuntimeShader mMask;
        private final RrFracture mFracture;
        private float mVisibility = 1f;

        SnapshotView(Context context, Bitmap bitmap, Matrix draw, int style) {
            super(context);
            mBitmap = bitmap;
            mDraw = draw;
            mFracture = style == RrAnimationStyle.FRACTURE ? new RrFracture(bitmap) : null;
            int accent = RrAnimationStyle.gravityAccent(context);
            mMask = switch (style) {
                case RrAnimationStyle.FRACTURE -> null;
                case RrAnimationStyle.PIXEL_DISSOLVE -> RrAnimationStyle.pixelMask();
                case RrAnimationStyle.LIQUID_PEEL -> RrAnimationStyle.liquidPeelMask();
                case RrAnimationStyle.GRAVITY_WELL -> RrAnimationStyle.gravityWellMask(accent);
                case RrAnimationStyle.PRISM_SHIFT -> RrAnimationStyle.prismShiftMask(accent);
                case RrAnimationStyle.DOMINO -> RrAnimationStyle.dominoMask(accent);
                case RrAnimationStyle.INK_BLEED -> RrAnimationStyle.inkBleedMask(accent);
                case RrAnimationStyle.TIME_ECHO -> RrAnimationStyle.timeEchoMask(accent);
                default -> null;
            };
            if (mMask != null) {
                mMask.setFloatUniform("size", bitmap.getWidth(), bitmap.getHeight());
                mMask.setInputShader("page", new BitmapShader(bitmap,
                        Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
                mPaint.setShader(mMask);
            }
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        void setVisibilityProgress(float visibility) {
            mVisibility = visibility;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (mVisibility <= 0f) return;
            canvas.save();
            canvas.concat(mDraw);
            if (mFracture != null) {
                mFracture.draw(canvas, mVisibility);
            } else if (mMask != null) {
                mMask.setFloatUniform("visibility", mVisibility);
                canvas.drawRect(0, 0, mBitmap.getWidth(), mBitmap.getHeight(), mPaint);
            } else {
                mPaint.setAlpha(Math.round(mVisibility * 255));
                canvas.drawBitmap(mBitmap, 0, 0, mPaint);
            }
            canvas.restore();
        }
    }
}
