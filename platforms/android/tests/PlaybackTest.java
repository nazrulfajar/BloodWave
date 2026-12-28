package com.nazrulfajar.bloodwave;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.SeekBar;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

public final class PlaybackTest extends Instrumentation {
    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        start();
    }

    private SeekBar findSlider(View view) {
        if (view instanceof SeekBar) return (SeekBar)view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup)view;
            for (int i = 0; i < group.getChildCount(); i++) {
                SeekBar slider = findSlider(group.getChildAt(i));
                if (slider != null) return slider;
            }
        }
        return null;
    }

    private void checkMode(View root, String tag) {
        View button = root.findViewWithTag(tag);
        if (button == null || !button.isShown() || button.isSelected()
                || !button.performClick() || !button.isSelected()
                || !button.performClick() || button.isSelected()) {
            throw new AssertionError("Player mode: " + tag);
        }
    }

    @Override public void onStart() {
        File wav = new File(getTargetContext().getCacheDir(), "test tone.wav");
        Bundle result = new Bundle();
        try {
            try (InputStream in = getContext().getAssets().open("ref.wav");
                 FileOutputStream out = new FileOutputStream(wav)) {
                byte[] buffer = new byte[16384];
                int n;
                while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
            }
            String stub = "{\"musicResponsiveListItemRenderer\":{\"navigationEndpoint\":{\"watchEndpoint\":{\"videoId\":\"abc\"}}}}";
            byte[] json = Catalog.transform(2, stub.getBytes(StandardCharsets.UTF_8));
            if (json == null || !new String(json, StandardCharsets.UTF_8).contains("abc")
                    || Catalog.next(0, 2, false) != 1) throw new AssertionError("Blood catalog or queue");
            PlayerActivity app = (PlayerActivity)startActivitySync(
                new Intent(getTargetContext(), PlayerActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            CountDownLatch rendered = new CountDownLatch(1);
            CountDownLatch played = new CountDownLatch(1);
            runOnMainSync(() -> {
                SeekBar slider = findSlider(app.getWindow().getDecorView());
                if (slider == null || !slider.isAttachedToWindow()) throw new AssertionError("Missing player UI");
                WaveControls controls = app.openPlayer();
                checkMode(app.getWindow().getDecorView(), "player.shuffle");
                checkMode(app.getWindow().getDecorView(), "player.repeat");
                controls.post(new Runnable() {
                    @Override public void run() {
                        if (controls.isReady()) rendered.countDown();
                        else if (!app.isDestroyed()) controls.postDelayed(this, 100);
                    }
                });
                app.prepare(Uri.fromFile(wav));
                slider.post(new Runnable() {
                    @Override public void run() {
                        if (slider.getProgress() > 200) played.countDown();
                        else if (!app.isDestroyed()) slider.postDelayed(this, 100);
                    }
                });
            });
            if (!played.await(15, TimeUnit.SECONDS)) throw new AssertionError("Playback did not advance");
            if (!rendered.await(12, TimeUnit.SECONDS)) throw new AssertionError("WaveUI did not render");
            result.putString("waveui", "passed");
            runOnMainSync(app::finish);
            result.putString("playback", "passed");
            finish(Activity.RESULT_OK, result);
        } catch (Throwable failure) {
            result.putString("failure", failure.toString());
            finish(Activity.RESULT_CANCELED, result);
        } finally {
            wav.delete();
        }
    }
}
