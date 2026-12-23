package com.cretorix.securepasswordmanager;

import android.graphics.Bitmap;
import android.os.SystemClock;
import android.view.MotionEvent;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import static org.junit.Assert.assertEquals;

@RunWith(AndroidJUnit4.class)
public class DocumentPageGestureTest {
    @Test
    public void fullscreenSwipesChangePageButZoomedPansDoNot() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            ZoomableImageView image = new ZoomableImageView(
                    InstrumentationRegistry.getInstrumentation().getTargetContext(), null);
            image.layout(0, 0, 800, 800);
            Bitmap bitmap = Bitmap.createBitmap(400, 400, Bitmap.Config.ARGB_8888);
            image.setImageBitmap(bitmap);
            int[] page = {1};
            image.setPageSwipeActions(() -> page[0]--, () -> page[0]++);
            long time = SystemClock.uptimeMillis();
            touch(image, time, time, MotionEvent.ACTION_DOWN, 600, 400);
            touch(image, time, time + 300, MotionEvent.ACTION_UP, 100, 400);
            assertEquals(2, page[0]);
            time += 1000;
            touch(image, time, time, MotionEvent.ACTION_DOWN, 100, 400);
            touch(image, time, time + 300, MotionEvent.ACTION_UP, 600, 400);
            assertEquals(1, page[0]);

            time += 1000;
            touch(image, time, time, MotionEvent.ACTION_DOWN, 400, 400);
            touch(image, time, time + 30, MotionEvent.ACTION_UP, 400, 400);
            touch(image, time + 100, time + 100, MotionEvent.ACTION_DOWN, 400, 400);
            touch(image, time + 100, time + 130, MotionEvent.ACTION_UP, 400, 400);
            time += 1000;
            touch(image, time, time, MotionEvent.ACTION_DOWN, 600, 400);
            touch(image, time, time + 100, MotionEvent.ACTION_MOVE, 350, 400);
            touch(image, time, time + 300, MotionEvent.ACTION_UP, 100, 400);
            assertEquals(1, page[0]);
            bitmap.recycle();
        });
    }

    @Test
    public void cancelledGestureDoesNotChangePage() {
        int[] page = {0};
        HorizontalPageSwipe swipe = new HorizontalPageSwipe(1f, () -> page[0]--, () -> page[0]++);
        long time = SystemClock.uptimeMillis();
        swipe(swipe, time, MotionEvent.ACTION_DOWN, 200, 20);
        swipe(swipe, time, MotionEvent.ACTION_CANCEL, 100, 20);
        swipe(swipe, time, MotionEvent.ACTION_UP, 0, 20);
        assertEquals(0, page[0]);
    }

    private static void touch(ZoomableImageView view, long down, long eventTime, int action,
                              float x, float y) {
        MotionEvent event = MotionEvent.obtain(down, eventTime, action, x, y, 0);
        try {
            view.onTouchEvent(event);
        } finally {
            event.recycle();
        }
    }

    private static void swipe(HorizontalPageSwipe swipe, long time, int action, float x, float y) {
        MotionEvent event = MotionEvent.obtain(time, time, action, x, y, 0);
        try {
            swipe.onTouchEvent(event);
        } finally {
            event.recycle();
        }
    }
}
