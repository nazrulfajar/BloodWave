package com.nazrulfajar.bloodwave;

import android.content.Context;
import android.view.View;
import android.view.accessibility.AccessibilityManager;
import android.widget.FrameLayout;
import java.util.function.IntConsumer;
import org.bloodlang.ui.BloodView;

/** Keep the existing controls usable until the first frame is presented. */
public final class WaveControls extends FrameLayout {
    static final int ACTION_PREV = 1, ACTION_SHUFFLE = 2, ACTION_TOGGLE = 3,
            ACTION_REPEAT = 4, ACTION_NEXT = 5;
    private static native boolean registerView();
    private static boolean registered;
    private final BloodView blood;
    private final View fallback;
    private boolean ready;
    private int state;

    public WaveControls(Context context, View nativeFallback, IntConsumer actions) {
        super(context);
        fallback = nativeFallback;
        blood = createSurface(context);
        if (blood != null) {
            blood.setId(0x42574c56);
            blood.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            blood.setListener(new BloodView.Listener() {
                @Override public void onAction(int action) {
                    if (ready && isShown()) actions.accept(action);
                }
                @Override public void onReady() {
                    if (ready || !isAttachedToWindow()) return;
                    ready = true;
                    fallback.setVisibility(INVISIBLE);
                    blood.postEvent(state, null);
                }
            });
            addView(blood, new LayoutParams(-1, -1));
        }
        addView(fallback, new LayoutParams(-1, -1));
    }

    private BloodView createSurface(Context context) {
        // Keep native TalkBack semantics until this host implements the reader export.
        AccessibilityManager access = context.getSystemService(AccessibilityManager.class);
        if (access != null && access.isTouchExplorationEnabled()) return null;
        try {
            System.loadLibrary("bw_jni");
            if (!registered) registered = registerView();
            return registered ? new BloodView(context) : null;
        } catch (LinkageError | RuntimeException failure) {
            android.util.Log.w("WaveUI", "Using native playback controls", failure);
            return null;
        }
    }

    public boolean isReady() { return ready; }

    // Event 265; keep the bit layout in sync with wave_sync.
    public void setState(boolean playing, boolean shuffle, int repeat, boolean single) {
        int value = (playing ? 1 : 0) | (shuffle ? 2 : 0) | (repeat << 2) | (single ? 16 : 0);
        if (state == value) return;
        state = value;
        if (ready) blood.postEvent(state, null);
    }

    @Override protected void onDetachedFromWindow() {
        ready = false;
        fallback.setVisibility(VISIBLE);
        super.onDetachedFromWindow();
    }
}
