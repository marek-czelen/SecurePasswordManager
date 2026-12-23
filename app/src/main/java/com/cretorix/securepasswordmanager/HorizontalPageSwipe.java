package com.cretorix.securepasswordmanager;

import android.view.MotionEvent;

final class HorizontalPageSwipe {
    private final float minimumDistance;
    private final Runnable previous;
    private final Runnable next;
    private float downX;
    private float downY;
    private boolean tracking;

    HorizontalPageSwipe(float density, Runnable previous, Runnable next) {
        minimumDistance = 48f * density;
        this.previous = previous;
        this.next = next;
    }

    void onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = event.getX();
                downY = event.getY();
                tracking = true;
                break;
            case MotionEvent.ACTION_POINTER_DOWN:
            case MotionEvent.ACTION_CANCEL:
                tracking = false;
                break;
            case MotionEvent.ACTION_UP:
                if (tracking) {
                    int direction = direction(event.getX() - downX, event.getY() - downY,
                            minimumDistance);
                    if (direction < 0) {
                        next.run();
                    } else if (direction > 0) {
                        previous.run();
                    }
                }
                tracking = false;
                break;
            default:
                break;
        }
    }

    static int direction(float deltaX, float deltaY, float minimumDistance) {
        if (Math.abs(deltaX) < minimumDistance || Math.abs(deltaX) <= Math.abs(deltaY) * 1.5f) {
            return 0;
        }
        return deltaX > 0 ? 1 : -1;
    }
}
