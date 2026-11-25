/*
 * Copyright (C) 2017 The Android Open Source Project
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

package com.android.launcher3.folder;

import static com.android.app.animation.Interpolators.ACCELERATE_DECELERATE;
import static com.android.app.animation.Interpolators.EMPHASIZED_DECELERATE;
import static com.android.launcher3.folder.ClippedFolderIconLayoutRule.ICON_OVERLAP_FACTOR;
import static com.android.launcher3.icons.GraphicsUtils.setColorAlphaBound;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ObjectAnimator;
import android.animation.RectEvaluator;
import android.animation.TimeInterpolator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Point;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Region;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.util.Property;
import android.view.View;
import android.view.animation.Interpolator;

import androidx.annotation.VisibleForTesting;
import androidx.core.graphics.ColorUtils;

import com.android.launcher3.CellLayout;
import com.android.launcher3.DeviceProfile;
import com.android.launcher3.Flags;
import com.android.launcher3.R;
import com.android.launcher3.celllayout.DelegatedCellDrawing;
import com.android.launcher3.graphics.PathWrapper;
import com.android.launcher3.graphics.ShapeDelegate;
import com.android.launcher3.graphics.ThemeManager;
import com.android.launcher3.util.BlurBackgroundHelper;
import com.android.launcher3.views.ActivityContext;

/**
 * This object represents a FolderIcon preview background. It stores drawing / measurement
 * information, handles drawing, and animation (accept state <--> rest state).
 */
public class PreviewBackground extends DelegatedCellDrawing {

    private static final boolean DRAW_SHADOW = false;

    @VisibleForTesting protected static final int CONSUMPTION_ANIMATION_DURATION = 100;

    @VisibleForTesting protected static final float HOVER_SCALE = 1.1f;
    @VisibleForTesting protected static final int HOVER_ANIMATION_DURATION = 300;

    // Super folders: a big folder's card. Its corners and the least room it leaves at the sides
    // of the folder, as shares of a small folder's size, and how much it grows under a drag.
    private static final float BIG_CARD_CORNER = 0.35f;
    private static final float BIG_CARD_MIN_MARGIN = 0.11f;
    private static final float BIG_CARD_ACCEPT_SCALE = 1.03f;

    private static final float BORDER_WIDTH = 1.5f;
    private static final int BORDER_ALPHA = 0x66;
    private static final int DARK_CONTENT = 0xDE000000;
    private static final float OUTLINE_RADIUS = 1.5f;
    private static final int OUTLINE_ALPHA = 0x66;

    private final Context mContext;
    private final PorterDuffXfermode mShadowPorterDuffXfermode
            = new PorterDuffXfermode(PorterDuff.Mode.DST_OUT);
    private RadialGradient mShadowShader = null;

    private final Matrix mShaderMatrix = new Matrix();
    private final PathWrapper mPath = new PathWrapper();
    private final Rect mBackgroundBounds = new Rect();
    private final Rect mTargetBackgroundBounds = new Rect();
    private final Rect mDropBounds = new Rect();
    private final RectF mScaledBackgroundBounds = new RectF();
    private final Path mSmoothPath = new Path();
    private final Path mSmoothDrawPath = new Path();
    private float mSmoothWidth = -1;
    private float mSmoothHeight;
    private float mSmoothRadius;
    private final RectF mMorphBounds = new RectF();
    private float mMorphRadius = -1;
    private float mMorphFraction;

    private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    float mScale = 1f;
    private int mBgColor;
    private int mPlainColor;
    private int mLastFill;
    private int mOptions;
    private boolean mBorder;
    private float mCornerFactor = 1f;
    private boolean mGlassAllowed = true;
    private boolean mGlassDrawn;
    private int mGlassSeen;
    private int mGlassContent = Color.WHITE;
    private boolean mContentOutline;
    private Drawable mOutlineSource;
    private Drawable mOutlineGlyph;
    private BlurBackgroundHelper mBlurHelper;
    private final BlurBackgroundHelper.FolderCardPaint mCardPaint =
            new BlurBackgroundHelper.FolderCardPaint();
    private float mStrokeWidth;
    private int mStrokeAlpha = MAX_BG_OPACITY;
    private int mShadowAlpha = 255;
    private View mInvalidateDelegate;

    int previewSize;
    private boolean mIsBigCard;
    private FolderPreviewLayout.CardShape mShape = FolderPreviewLayout.CardShape.ICON_SHAPE;

    private CellLayout mDrawingDelegate;

    // When the PreviewBackground is drawn under an icon (for creating a folder) the border
    // should not occlude the icon
    public boolean isClipping = true;

    // Drawing / animation configurations
    @VisibleForTesting protected static final float ACCEPT_SCALE_FACTOR = 1.20f;

    // Expressed on a scale from 0 to 255.
    private static final int BG_OPACITY = 255;
    private static final int MAX_BG_OPACITY = 255;
    private static final int SHADOW_OPACITY = 40;

    @VisibleForTesting protected ValueAnimator mScaleAnimator;
    private ObjectAnimator mStrokeAlphaAnimator;
    private ObjectAnimator mShadowAnimator;
    private ValueAnimator mBoundsAnimator;
    private Runnable mBoundsListener;

    @VisibleForTesting protected boolean mIsAccepting;
    @VisibleForTesting protected boolean mIsHovered;
    @VisibleForTesting protected boolean mIsHoveredOrAnimating;

    private static final Property<PreviewBackground, Integer> STROKE_ALPHA =
            new Property<PreviewBackground, Integer>(Integer.class, "strokeAlpha") {
                @Override
                public Integer get(PreviewBackground previewBackground) {
                    return previewBackground.mStrokeAlpha;
                }

                @Override
                public void set(PreviewBackground previewBackground, Integer alpha) {
                    previewBackground.mStrokeAlpha = alpha;
                    previewBackground.invalidate();
                }
            };

    private static final Property<PreviewBackground, Integer> SHADOW_ALPHA =
            new Property<PreviewBackground, Integer>(Integer.class, "shadowAlpha") {
                @Override
                public Integer get(PreviewBackground previewBackground) {
                    return previewBackground.mShadowAlpha;
                }

                @Override
                public void set(PreviewBackground previewBackground, Integer alpha) {
                    previewBackground.mShadowAlpha = alpha;
                    previewBackground.invalidate();
                }
            };

    static void calculateBackgroundBounds(
            DeviceProfile grid,
            int availableSpaceX,
            int availableSpaceY,
            int topPadding,
            int spanX,
            int spanY,
            FolderPreviewLayout.CardShape shape,
            Rect outBounds) {
        int previewSize = grid.getFolderProfile().getFolderIconSizePx();

        int backgroundWidth;
        int backgroundHeight;
        int backgroundLeft;
        int backgroundTop;

        if (spanX == 1 && spanY == 1) {
            backgroundWidth = previewSize;
            backgroundHeight = previewSize;
            backgroundLeft = (availableSpaceX - backgroundWidth) / 2;
            backgroundTop = topPadding + grid.getFolderProfile().getFolderIconOffsetYPx();
        } else {
            // Super folders: a big folder's card covers its cells the way OnePlus draws one, from
            // the top of the icons in its first row to the bottom of the icons in its last row.
            Point cellSize = grid.getWorkspaceProfile().getCellSize();
            Point border = grid.getWorkspaceProfile().getCellLayoutBorderSpacePx();
            if (availableSpaceX <= 0) {
                availableSpaceX = spanX * cellSize.x + (spanX - 1) * border.x;
            }
            if (availableSpaceY <= 0) {
                availableSpaceY = spanY * cellSize.y + (spanY - 1) * border.y;
            }
            float cellWidth = (availableSpaceX - (spanX - 1) * border.x) / (float) spanX;
            float cellHeight = (availableSpaceY - (spanY - 1) * border.y) / (float) spanY;

            backgroundTop = topPadding + grid.getFolderProfile().getFolderIconOffsetYPx();
            backgroundHeight = Math.round((spanY - 1) * (cellHeight + border.y)) + previewSize;

            // As wide as it is tall where the columns allow it, but no narrower than the icons
            // around it and no closer to the folder's sides than a small margin.
            float iconMargin = Math.max(0f, (cellWidth - previewSize) / 2f);
            float minMargin = Math.min(iconMargin, previewSize * BIG_CARD_MIN_MARGIN);
            float margin = spanX == 1
                    ? iconMargin
                    : Math.max(minMargin,
                            Math.min(iconMargin, (availableSpaceX - backgroundHeight) / 2f));
            backgroundLeft = Math.round(margin);
            backgroundWidth = availableSpaceX - 2 * backgroundLeft;
            if (shape == FolderPreviewLayout.CardShape.CIRCLE) {
                int side = Math.min(backgroundWidth, backgroundHeight);
                backgroundLeft += (backgroundWidth - side) / 2;
                backgroundTop += (backgroundHeight - side) / 2;
                backgroundWidth = side;
                backgroundHeight = side;
            }
        }

        outBounds.set(
            backgroundLeft,
            backgroundTop,
            backgroundLeft + backgroundWidth,
            backgroundTop + backgroundHeight);
    }

    public PreviewBackground(Context context) {
        mContext = context;
    }

    /**
     * Draws folder background under cell layout
     */
    @Override
    public void drawUnderItem(Canvas canvas) {
        drawBackground(canvas);
        if (!isClipping) {
            drawBackgroundStroke(canvas);
        }
    }

    /**
     * Draws folder background on cell layout
     */
    @Override
    public void drawOverItem(Canvas canvas) {
        if (isClipping) {
            drawBackgroundStroke(canvas);
        }
    }

    public void setup(Context context, ActivityContext activity, View invalidateDelegate,
            int availableSpaceX, int availableSpaceY, int topPadding, int spanX, int spanY) {
        setup(context, activity, invalidateDelegate, availableSpaceX, availableSpaceY, topPadding,
                spanX, spanY, FolderPreviewLayout.CardShape.ICON_SHAPE);
    }

    public void setup(Context context, ActivityContext activity, View invalidateDelegate,
            int availableSpaceX, int availableSpaceY, int topPadding, int spanX, int spanY,
            FolderPreviewLayout.CardShape shape) {
        mInvalidateDelegate = invalidateDelegate;
        mShape = shape;

        TypedArray ta = context.getTheme().obtainStyledAttributes(R.styleable.FolderIconPreview);
        mBgColor = ta.getColor(R.styleable.FolderIconPreview_folderPreviewColor, 0);
        ta.recycle();
        mPlainColor = FolderStyle.plainColor(mContext, mOptions, mBgColor);
        mLastFill = mPlainColor;
        mBlurHelper = activity.getActivityComponent().getBlurBackgroundHelper();

        DeviceProfile grid = activity.getDeviceProfile();
        previewSize = grid.getFolderProfile().getFolderIconSizePx();
        mIsBigCard = spanX > 1 || spanY > 1;

        calculateBackgroundBounds(
            grid,
            availableSpaceX,
            availableSpaceY,
            topPadding,
            spanX,
            spanY,
            shape,
            mBackgroundBounds);
        mTargetBackgroundBounds.set(mBackgroundBounds);
        calculateBackgroundBounds(grid, availableSpaceX, availableSpaceY, topPadding, spanX, spanY,
                FolderPreviewLayout.CardShape.ROUND_RECT, mDropBounds);

        // Stroke width is 1dp
        mStrokeWidth = context.getResources().getDisplayMetrics().density;

        if (DRAW_SHADOW) {
            float radius = getScaledRadius();
            float shadowRadius = radius + mStrokeWidth;
            int shadowColor = Color.argb(SHADOW_OPACITY, 0, 0, 0);
            mShadowShader = new RadialGradient(0, 0, 1,
                    new int[]{shadowColor, Color.TRANSPARENT},
                    new float[]{radius / shadowRadius, 1},
                    Shader.TileMode.CLAMP);
        }

        invalidate();
    }

    void getBounds(Rect outBounds) {
        outBounds.set(mBackgroundBounds);
    }

    void getTargetBounds(Rect outBounds) {
        outBounds.set(mTargetBackgroundBounds);
    }

    void getDropBounds(Rect outBounds) {
        outBounds.set(mDropBounds);
    }

    int getTargetPreviewLeft() {
        return mTargetBackgroundBounds.centerX() - previewSize / 2;
    }

    int getTargetPreviewTop() {
        return mTargetBackgroundBounds.centerY() - previewSize / 2;
    }

    void animateBoundsFrom(Rect startBounds, long duration) {
        animateBoundsFrom(startBounds, -1, duration, null);
    }

    void animateBoundsFrom(Rect startBounds, float startRadius, long duration,
            TimeInterpolator interpolator) {
        if (mBoundsAnimator != null) {
            mBoundsAnimator.cancel();
        }

        Rect endBounds = new Rect(mBackgroundBounds);
        ShapeDelegate shape = getShape();
        mMorphBounds.set(startBounds);
        mMorphRadius = startRadius >= 0
                && (mIsBigCard || shape instanceof ShapeDelegate.RoundedSquare)
                && startRadius != getShapeRadius(shape, mMorphBounds, 1f) ? startRadius : -1;
        if (startBounds.equals(endBounds) && mMorphRadius < 0) return;

        ValueAnimator animator = ValueAnimator.ofObject(
                new RectEvaluator(new Rect()),
                new Rect(startBounds),
                endBounds);
        mBoundsAnimator = animator;
        mBackgroundBounds.set(startBounds);
        mMorphFraction = 0;

        animator.addUpdateListener(animation -> {
            mBackgroundBounds.set(
                    (Rect) animation.getAnimatedValue());
            mMorphFraction = animation.getAnimatedFraction();
            notifyBoundsChanged();
            invalidate();
        });
        animator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                if (mBoundsAnimator == animation) {
                    mBoundsAnimator = null;
                    mMorphRadius = -1;
                }
                notifyBoundsChanged();
            }
        });
        animator.setDuration(duration);
        if (interpolator != null) {
            animator.setInterpolator(interpolator);
        }
        animator.start();
    }

    void setBoundsListener(Runnable listener) {
        mBoundsListener = listener;
    }

    private void notifyBoundsChanged() {
        if (mBoundsListener != null) {
            mBoundsListener.run();
        }
    }

    void getScaledBounds(RectF outBounds) {
        outBounds.set(getBoundsAtScale(mScale));
    }

    private RectF getBoundsAtScale(float scale) {
        float centerX = mBackgroundBounds.exactCenterX();
        float centerY = mBackgroundBounds.exactCenterY();
        float halfWidth = mBackgroundBounds.width() * scale / 2f;
        float halfHeight = mBackgroundBounds.height() * scale / 2f;

        mScaledBackgroundBounds.set(
            centerX - halfWidth,
            centerY - halfHeight,
            centerX + halfWidth,
            centerY + halfHeight);

        return mScaledBackgroundBounds;
    }

    public int getRadius() {
        return Math.min(mBackgroundBounds.width(), mBackgroundBounds.height()) / 2;
    }

    int getScaledRadius() {
        return (int) (mScale * getRadius());
    }

    int getOffsetX() {
        return mBackgroundBounds.left - (getScaledRadius() - getRadius());
    }

    int getOffsetY() {
        return mBackgroundBounds.top - (getScaledRadius() - getRadius());
    }

    int getPreviewLeft() {
        return mBackgroundBounds.centerX() - previewSize / 2;
    }

    int getPreviewTop() {
        return mBackgroundBounds.centerY() - previewSize / 2;
    }

    /**
     * Returns the progress of the scale animation to accept state, where 0 means the scale is at
     * 1f and 1 means the scale is at ACCEPT_SCALE_FACTOR. Returns 0 when scaled due to hover.
     */
    float getAcceptScaleProgress() {
        float acceptScale = mIsBigCard ? BIG_CARD_ACCEPT_SCALE : ACCEPT_SCALE_FACTOR;
        return mIsHoveredOrAnimating ? 0 : (mScale - 1f) / (acceptScale - 1f);
    }

    void invalidate() {
        if (mInvalidateDelegate != null) {
            mInvalidateDelegate.invalidate();
        }

        if (mDrawingDelegate != null) {
            mDrawingDelegate.invalidate();
        }
    }

    void setInvalidateDelegate(View invalidateDelegate) {
        mInvalidateDelegate = invalidateDelegate;
        invalidate();
    }

    public int getBgColor() {
        return mLastFill;
    }

    public int getContentColor() {
        if (mGlassDrawn && mGlassAllowed) {
            return mGlassContent;
        }
        return ColorUtils.calculateLuminance(ColorUtils.compositeColors(mLastFill, mPlainColor))
                > 0.5 ? DARK_CONTENT : Color.WHITE;
    }

    int getContentOutline(int color) {
        return mContentOutline && mGlassAllowed ? ColorUtils.setAlphaComponent(
                mGlassContent == Color.WHITE ? Color.BLACK : Color.WHITE,
                Math.min(OUTLINE_ALPHA, Color.alpha(color))) : 0;
    }

    void setContentOutline(Paint paint) {
        int outline = getContentOutline(paint.getColor());
        if (outline != 0) {
            paint.setShadowLayer(OUTLINE_RADIUS * mStrokeWidth, 0, 0, outline);
        } else {
            paint.clearShadowLayer();
        }
    }

    void drawContent(Canvas canvas, Drawable d, int color) {
        int outline = getContentOutline(color);
        if (outline != 0) {
            if (mOutlineSource != d) {
                mOutlineSource = d;
                mOutlineGlyph = d.getConstantState().newDrawable().mutate();
            }
            mOutlineGlyph.setBounds(d.getBounds());
            mOutlineGlyph.setTint(ColorUtils.setAlphaComponent(outline, Color.alpha(outline) / 2));
            for (int i = 0; i < 4; i++) {
                canvas.save();
                canvas.translate((i - 1) % 2 * mStrokeWidth, (i - 2) % 2 * mStrokeWidth);
                mOutlineGlyph.draw(canvas);
                canvas.restore();
            }
        }
        d.setTint(color);
        d.draw(canvas);
    }

    void setCardInputs(int options, boolean allowGlass) {
        mGlassAllowed = allowGlass;
        if (options == mOptions) return;
        mOptions = options;
        mPlainColor = FolderStyle.plainColor(mContext, options, mBgColor);
        mBorder = FolderStyle.border(options);
        mCornerFactor = FolderStyle.cornerFactor(options);
    }

    public void setGlassAllowed(boolean allowed) {
        mGlassAllowed = allowed;
    }

    boolean isBoundsAnimating() {
        return mBoundsAnimator != null;
    }

    public void drawBackground(Canvas canvas) {
        if (com.android.launcher3.icons.mono.NeonIcons.enabled
                && com.android.launcher3.icons.mono.NeonIcons.folders && !mIsBigCard) {
            // RR: a neon ring around the folder, like the apps around it.
            float radius = getScaledRadius();
            com.android.launcher3.icons.mono.NeonIcons.drawFolderRing(canvas,
                    getOffsetX() + radius, getOffsetY() + radius, radius, 255);
            return;
        }
        RectF bounds = getBoundsAtScale(mScale);
        ShapeDelegate shape = getShape();
        View host = mInvalidateDelegate instanceof FolderIcon ? mInvalidateDelegate : null;
        if (mBlurHelper != null && host != null && mGlassAllowed && canvas.isHardwareAccelerated()
                && (mIsBigCard || shape instanceof ShapeDelegate.RoundedSquare)) {
            mBlurHelper.drawFolderCard(canvas, host, bounds, getCornerRadius(shape, bounds, mScale),
                    mOptions, mPlainColor, mCardPaint);
        } else {
            mCardPaint.fill = mBlurHelper != null
                    ? mBlurHelper.folderCardFill(host, mOptions, mPlainColor) : mPlainColor;
            mCardPaint.glass = false;
        }
        if (canvas.isHardwareAccelerated()) {
            mLastFill = mCardPaint.fill;
            mGlassDrawn = mCardPaint.glass;
            mContentOutline = mGlassDrawn && mCardPaint.outline;
            if (mGlassDrawn && mGlassSeen != mCardPaint.seen) {
                mGlassSeen = mCardPaint.seen;
                mGlassContent = ColorUtils.calculateContrast(Color.WHITE, mGlassSeen)
                        >= ColorUtils.calculateContrast(DARK_CONTENT, mGlassSeen)
                        ? Color.WHITE : DARK_CONTENT;
            }
        }
        if (Color.alpha(mCardPaint.fill) > 0) {
            mPaint.setStyle(Paint.Style.FILL);
            mPaint.setColor(mCardPaint.fill);
            drawShapeInBounds(canvas, bounds, mScale, mPaint);
        }
        drawShadow(canvas);
    }

    private ShapeDelegate getShape() {
        return ThemeManager.INSTANCE.get(mContext).getFolderShape();
    }

    private float getCornerRadius(ShapeDelegate shape, RectF bounds, float scale) {
        if (mMorphRadius < 0) {
            return getShapeRadius(shape, bounds, scale);
        }
        mMorphBounds.set(0, 0, mTargetBackgroundBounds.width() * scale,
                mTargetBackgroundBounds.height() * scale);
        float from = mMorphRadius * scale;
        float to = getShapeRadius(shape, mMorphBounds, scale);
        return Math.min(from + (to - from) * mMorphFraction,
                Math.min(bounds.width(), bounds.height()) / 2f);
    }

    private float getShapeRadius(
            ShapeDelegate shape,
            RectF bounds,
            float scale) {
        if (mShape == FolderPreviewLayout.CardShape.CAPSULE) {
            return Math.min(previewSize * scale, Math.min(bounds.width(), bounds.height())) / 2f;
        }
        if (mShape == FolderPreviewLayout.CardShape.CIRCLE) {
            return Math.min(bounds.width(), bounds.height()) / 2f;
        }
        if (mIsBigCard) {
            float half = Math.min(bounds.width(), bounds.height()) / 2f;
            if (mCornerFactor == FolderStyle.CORNER_MAX) {
                return half;
            }
            // A big card keeps round corners of one size, never a stretched shape.
            float radius = previewSize * BIG_CARD_CORNER * scale;
            if (shape instanceof ShapeDelegate.RoundedSquare roundedSquare
                    && !(shape instanceof ShapeDelegate.Circle)) {
                radius = Math.min(radius,
                        previewSize / 2f * roundedSquare.getRadiusRatio() * scale);
            }
            return Math.min(radius * mCornerFactor, half);
        }
        if (!(shape instanceof ShapeDelegate.RoundedSquare roundedSquare)) {
            return 0f;
        }

        if (shape instanceof ShapeDelegate.Circle) {
            return Math.min(bounds.width(), bounds.height()) / 2f;
        }

        float fixedRadius =
                previewSize / 2f * roundedSquare.getRadiusRatio() * scale;
        return Math.min(
                fixedRadius,
                Math.min(bounds.width(), bounds.height()) / 2f);
    }

    private void drawShapeInBounds(
            Canvas canvas,
            RectF bounds,
            float scale,
            Paint paint) {
        ShapeDelegate shape = getShape();

        if (mIsBigCard || shape instanceof ShapeDelegate.RoundedSquare) {
            float radius = getCornerRadius(shape, bounds, scale);
            if (usesSmoothCorners(bounds)) {
                getSmoothPath(bounds, radius).offset(bounds.left, bounds.top, mSmoothDrawPath);
                canvas.drawPath(mSmoothDrawPath, paint);
            } else {
                canvas.drawRoundRect(bounds, radius, radius, paint);
            }
        } else {
            shape.drawShapeInBounds(canvas, bounds, paint);
        }
    }

    private boolean usesSmoothCorners(RectF bounds) {
        return mIsBigCard && mShape == FolderPreviewLayout.CardShape.ROUND_RECT && !mGlassDrawn
                && mMorphRadius < 0 && bounds.width() > 0 && bounds.height() > 0;
    }

    private Path getSmoothPath(RectF bounds, float radius) {
        float width = bounds.width();
        float height = bounds.height();
        if (width != mSmoothWidth || height != mSmoothHeight || radius != mSmoothRadius) {
            FolderPreviewLayout.smoothRoundRect(width, height, radius, mSmoothPath);
            mSmoothWidth = width;
            mSmoothHeight = height;
            mSmoothRadius = radius;
        }
        return mSmoothPath;
    }

    private void addShapeToPathInBounds(
            Path path,
            RectF bounds,
            float scale) {
        ShapeDelegate shape = getShape();

        if (mIsBigCard || shape instanceof ShapeDelegate.RoundedSquare) {
            float radius = getCornerRadius(shape, bounds, scale);
            if (usesSmoothCorners(bounds)) {
                path.addPath(getSmoothPath(bounds, radius), bounds.left, bounds.top);
            } else {
                path.addRoundRect(bounds, radius, radius, Path.Direction.CW);
            }
        } else {
            shape.addToPathInBounds(path, bounds);
        }
    }

    float getDrawnCornerRadius() {
        return getCornerRadius(
                getShape(),
                getBoundsAtScale(mScale),
                mScale);
    }

    float getUnscaledCornerRadius() {
        ShapeDelegate shape = getShape();
        return mIsBigCard || shape instanceof ShapeDelegate.RoundedSquare
                ? getCornerRadius(shape, getBoundsAtScale(1f), 1f) : -1;
    }

    public void drawShadow(Canvas canvas) {
        if (!DRAW_SHADOW) {
            return;
        }
        if (mShadowShader == null) {
            return;
        }

        float radius = getScaledRadius();
        float shadowRadius = radius + mStrokeWidth;
        mPaint.setStyle(Paint.Style.FILL);
        mPaint.setColor(Color.BLACK);
        int offsetX = getOffsetX();
        int offsetY = getOffsetY();
        final int saveCount;
        if (canvas.isHardwareAccelerated()) {
            saveCount = canvas.saveLayer(offsetX - mStrokeWidth, offsetY,
                    offsetX + radius + shadowRadius, offsetY + shadowRadius + shadowRadius, null);

        } else {
            saveCount = canvas.save();
            canvas.clipPath(getClipPath().getPath(), Region.Op.DIFFERENCE);
        }

        mShaderMatrix.setScale(shadowRadius, shadowRadius);
        mShaderMatrix.postTranslate(radius + offsetX, shadowRadius + offsetY);
        mShadowShader.setLocalMatrix(mShaderMatrix);
        mPaint.setAlpha(mShadowAlpha);
        mPaint.setShader(mShadowShader);
        canvas.drawPaint(mPaint);
        mPaint.setAlpha(255);
        mPaint.setShader(null);
        if (canvas.isHardwareAccelerated()) {
            mPaint.setXfermode(mShadowPorterDuffXfermode);
            getShape().drawShape(canvas, offsetX, offsetY, radius, mPaint);
            mPaint.setXfermode(null);
        }

        canvas.restoreToCount(saveCount);
    }

    public void fadeInBackgroundShadow() {
        if (!DRAW_SHADOW) {
            return;
        }
        if (mShadowAnimator != null) {
            mShadowAnimator.cancel();
        }
        mShadowAnimator = ObjectAnimator
                .ofInt(this, SHADOW_ALPHA, 0, 255)
                .setDuration(100);
        mShadowAnimator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                mShadowAnimator = null;
            }
        });
        mShadowAnimator.start();
    }

    public void animateBackgroundStroke() {
        if (!mBorder) {
            return;
        }

        if (mStrokeAlphaAnimator != null) {
            mStrokeAlphaAnimator.cancel();
        }
        mStrokeAlphaAnimator = ObjectAnimator
                .ofInt(this, STROKE_ALPHA, MAX_BG_OPACITY / 2, MAX_BG_OPACITY)
                .setDuration(100);
        mStrokeAlphaAnimator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                mStrokeAlphaAnimator = null;
            }
        });
        mStrokeAlphaAnimator.start();
    }

    public void drawBackgroundStroke(Canvas canvas) {
        if (!mBorder) {
            return;
        }
        mPaint.setColor(setColorAlphaBound(getContentColor(),
                Math.round(BORDER_ALPHA * mStrokeAlpha / 255f)));
        setContentOutline(mPaint);
        mPaint.setStyle(Paint.Style.STROKE);
        float width = BORDER_WIDTH * mStrokeWidth;
        mPaint.setStrokeWidth(width);

        RectF bounds = getBoundsAtScale(mScale);
        bounds.inset(width / 2f, width / 2f);
        drawShapeInBounds(canvas, bounds, mScale, mPaint);
        mPaint.clearShadowLayer();
    }

    /**
     * Draws the leave-behind shape on the given canvas and in the given color.
     */
    public void drawLeaveBehind(Canvas canvas, int color) {
        mPaint.setStyle(Paint.Style.FILL);
        mPaint.setColor(color);

        RectF bounds = getBoundsAtScale(0.5f);
        drawShapeInBounds(canvas, bounds, 0.5f, mPaint);
    }

    public PathWrapper getClipPath() {
        mPath.reset();
        float scale = mScale;

        if (!Flags.enableLauncherIconShapes() && !mIsBigCard) {
            scale *= ICON_OVERLAP_FACTOR;
        }

        RectF bounds = getBoundsAtScale(scale);
        addShapeToPathInBounds(mPath.getPath(), bounds, scale);
        updatePathWrapperGeometry(bounds, getCornerRadius(getShape(), bounds, scale));
        return mPath;
    }

    /**
     * Keeps the metadata carried by {@link PathWrapper} (read by the folder blur) in sync with the
     * path built from the (possibly non-square) background bounds.
     */
    private void updatePathWrapperGeometry(RectF bounds, float cornerRadius) {
        mPath.getBounds().set(bounds);
        mPath.setCornerRadius(cornerRadius);
    }

    public void getDrawnShapePath(Path out) {
        out.reset();
        addShapeToPathInBounds(out, getBoundsAtScale(mScale), mScale);
    }

    private void delegateDrawing(CellLayout delegate, int cellX, int cellY) {
        if (mDrawingDelegate != delegate) {
            delegate.addDelegatedCellDrawing(this);
        }

        mDrawingDelegate = delegate;
        mDelegateCellX = cellX;
        mDelegateCellY = cellY;

        invalidate();
    }

    private void clearDrawingDelegate() {
        if (mDrawingDelegate != null) {
            mDrawingDelegate.removeDelegatedCellDrawing(this);
        }

        mDrawingDelegate = null;
        isClipping = false;
        invalidate();
    }

    boolean drawingDelegated() {
        return mDrawingDelegate != null;
    }

    protected void animateScale(boolean isAccepting, boolean isHovered) {
        if (mScaleAnimator != null) {
            mScaleAnimator.cancel();
        }

        final float startScale = mScale;
        final float endScale = isAccepting || isHovered
                ? (mIsBigCard ? BIG_CARD_ACCEPT_SCALE
                        : isAccepting ? ACCEPT_SCALE_FACTOR : HOVER_SCALE)
                : 1f;
        Interpolator interpolator =
                isAccepting != mIsAccepting ? ACCELERATE_DECELERATE : EMPHASIZED_DECELERATE;
        int duration = isAccepting != mIsAccepting ? CONSUMPTION_ANIMATION_DURATION
                : HOVER_ANIMATION_DURATION;
        mIsAccepting = isAccepting;
        mIsHovered = isHovered;
        if (startScale == endScale) {
            if (!mIsAccepting) {
                clearDrawingDelegate();
            }
            mIsHoveredOrAnimating = mIsHovered;
            return;
        }


        mScaleAnimator = ValueAnimator.ofFloat(0f, 1.0f);
        mScaleAnimator.addUpdateListener(animation -> {
            float prog = animation.getAnimatedFraction();
            mScale = prog * endScale + (1 - prog) * startScale;
            invalidate();
        });
        mScaleAnimator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationStart(Animator animation) {
                if (mIsHovered) {
                    mIsHoveredOrAnimating = true;
                }
            }

            @Override
            public void onAnimationEnd(Animator animation) {
                if (!mIsAccepting) {
                    clearDrawingDelegate();
                }
                mIsHoveredOrAnimating = mIsHovered;
                mScaleAnimator = null;
            }
        });
        mScaleAnimator.setInterpolator(interpolator);
        mScaleAnimator.setDuration(duration);
        mScaleAnimator.start();
    }

    public void animateToAccept(CellLayout cl, int cellX, int cellY) {
        delegateDrawing(cl, cellX, cellY);
        animateScale(/* isAccepting= */ true, mIsHovered);
    }

    public void animateToRest() {
        animateScale(/* isAccepting= */ false, mIsHovered);
    }

    public float getStrokeWidth() {
        return mStrokeWidth;
    }

    protected void setHovered(boolean hovered) {
        animateScale(mIsAccepting, /* isHovered= */ hovered);
    }
}
