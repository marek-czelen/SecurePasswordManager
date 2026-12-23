package com.cretorix.securepasswordmanager;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Matrix;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;

import androidx.annotation.Nullable;
import androidx.appcompat.widget.AppCompatImageView;

/** Full-screen image view with pinch zoom, double-tap zoom, and panning. */
public final class ZoomableImageView extends AppCompatImageView {
    private static final float MAX_USER_SCALE = 6f;
    private static final float DOUBLE_TAP_SCALE = 2.5f;

    interface OnImageMatrixChangedListener {
        void onImageMatrixChanged(Matrix matrix);
    }

    private final Matrix displayMatrix = new Matrix();
    private final ScaleGestureDetector scaleDetector;
    private final GestureDetector gestureDetector;
    private Bitmap bitmap;
    private float userScale = 1f;
    private float lastTouchX;
    private float lastTouchY;
    private boolean doubleTapZoomEnabled = true;
    private HorizontalPageSwipe pageSwipe;
    private boolean pageSwipeAllowed;
    private OnImageMatrixChangedListener imageMatrixChangedListener;

    public ZoomableImageView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        setScaleType(ScaleType.MATRIX);
        scaleDetector = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScale(ScaleGestureDetector detector) {
                scaleBy(detector.getScaleFactor(), detector.getFocusX(), detector.getFocusY());
                return true;
            }
        });
        gestureDetector = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(MotionEvent event) {
                return true;
            }

            @Override
            public boolean onDoubleTap(MotionEvent event) {
                if (!doubleTapZoomEnabled) {
                    return true;
                }
                if (userScale > 1.05f) {
                    resetToFit();
                } else {
                    zoomTo(DOUBLE_TAP_SCALE, event.getX(), event.getY());
                }
                return true;
            }
        });
    }

    @Override
    public void setImageBitmap(Bitmap image) {
        bitmap = image;
        super.setImageBitmap(image);
        resetToFit();
    }

    void clearImage() {
        bitmap = null;
        super.setImageDrawable(null);
        displayMatrix.reset();
        userScale = 1f;
        setImageMatrix(displayMatrix);
        notifyImageMatrixChanged();
    }

    void setDoubleTapZoomEnabled(boolean enabled) {
        doubleTapZoomEnabled = enabled;
    }

    void setPageSwipeActions(Runnable previous, Runnable next) {
        pageSwipe = new HorizontalPageSwipe(getResources().getDisplayMetrics().density,
                previous, next);
    }

    void setOnImageMatrixChangedListener(OnImageMatrixChangedListener listener) {
        imageMatrixChangedListener = listener;
        notifyImageMatrixChanged();
    }

    @Override
    protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        resetToFit();
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (pageSwipe != null) {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                pageSwipeAllowed = userScale <= 1.05f;
            }
            if (pageSwipeAllowed) {
                pageSwipe.onTouchEvent(event);
            }
        }
        scaleDetector.onTouchEvent(event);
        gestureDetector.onTouchEvent(event);
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                lastTouchX = event.getX();
                lastTouchY = event.getY();
                return true;
            case MotionEvent.ACTION_MOVE:
                if (event.getPointerCount() == 1 && userScale > 1f) {
                    float deltaX = event.getX() - lastTouchX;
                    float deltaY = event.getY() - lastTouchY;
                    displayMatrix.postTranslate(deltaX, deltaY);
                    constrainTranslation();
                    setImageMatrix(displayMatrix);
                    notifyImageMatrixChanged();
                }
                lastTouchX = event.getX();
                lastTouchY = event.getY();
                return true;
            case MotionEvent.ACTION_POINTER_DOWN:
                lastTouchX = event.getX(0);
                lastTouchY = event.getY(0);
                return true;
            case MotionEvent.ACTION_POINTER_UP: {
                int liftedPointer = event.getActionIndex();
                int remainingPointer = liftedPointer == 0 ? 1 : 0;
                lastTouchX = event.getX(remainingPointer);
                lastTouchY = event.getY(remainingPointer);
                return true;
            }
            case MotionEvent.ACTION_UP:
                performClick();
                return true;
            case MotionEvent.ACTION_CANCEL:
                return true;
            default:
                return true;
        }
    }

    @Override
    public boolean performClick() {
        super.performClick();
        return true;
    }

    private void resetToFit() {
        if (bitmap == null || getWidth() == 0 || getHeight() == 0) {
            return;
        }
        RectF source = new RectF(0, 0, bitmap.getWidth(), bitmap.getHeight());
        RectF target = new RectF(0, 0, getWidth(), getHeight());
        displayMatrix.setRectToRect(source, target, Matrix.ScaleToFit.CENTER);
        userScale = 1f;
        setImageMatrix(displayMatrix);
        notifyImageMatrixChanged();
    }

    private void scaleBy(float factor, float focusX, float focusY) {
        float nextScale = Math.max(1f, Math.min(MAX_USER_SCALE, userScale * factor));
        float appliedScale = nextScale / userScale;
        displayMatrix.postScale(appliedScale, appliedScale, focusX, focusY);
        userScale = nextScale;
        constrainTranslation();
        setImageMatrix(displayMatrix);
        notifyImageMatrixChanged();
    }

    private void zoomTo(float scale, float focusX, float focusY) {
        displayMatrix.postScale(scale / userScale, scale / userScale, focusX, focusY);
        userScale = scale;
        constrainTranslation();
        setImageMatrix(displayMatrix);
        notifyImageMatrixChanged();
    }

    private void constrainTranslation() {
        if (bitmap == null) {
            return;
        }
        RectF image = new RectF(0, 0, bitmap.getWidth(), bitmap.getHeight());
        displayMatrix.mapRect(image);
        float deltaX = image.width() <= getWidth()
                ? (getWidth() - image.width()) / 2f - image.left
                : image.left > 0 ? -image.left
                : image.right < getWidth() ? getWidth() - image.right : 0;
        float deltaY = image.height() <= getHeight()
                ? (getHeight() - image.height()) / 2f - image.top
                : image.top > 0 ? -image.top
                : image.bottom < getHeight() ? getHeight() - image.bottom : 0;
        displayMatrix.postTranslate(deltaX, deltaY);
    }

    private void notifyImageMatrixChanged() {
        if (imageMatrixChangedListener != null) {
            imageMatrixChangedListener.onImageMatrixChanged(new Matrix(displayMatrix));
        }
    }
}
