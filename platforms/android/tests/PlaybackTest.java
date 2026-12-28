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
import org.json.JSONArray;
import org.json.JSONObject;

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

    private void checkRepeatCycle(View root) {
        View button = root.findViewWithTag("player.repeat");
        if (button == null || !button.isShown() || button.isSelected()
                || !button.performClick() || !button.isSelected()
                || !button.performClick() || !button.isSelected()
                || !button.performClick() || button.isSelected()) {
            throw new AssertionError("Player mode: player.repeat cycle");
        }
    }

    private static JSONObject queueNext(long[] ids, long current, String repeat, int natural) throws Exception {
        JSONObject payload = new JSONObject();
        JSONArray list = new JSONArray();
        for (long id : ids) list.put(id);
        payload.put("ids", list);
        payload.put("current", current);
        payload.put("repeat", repeat);
        payload.put("natural", natural);
        Object result = Catalog.call("queue.next", payload);
        if (!(result instanceof JSONObject)) throw new AssertionError("queue.next result");
        return (JSONObject)result;
    }

    private static JSONObject queuePrevious(long[] ids, long current, long positionMs, String repeat) throws Exception {
        JSONObject payload = new JSONObject();
        JSONArray list = new JSONArray();
        for (long id : ids) list.put(id);
        payload.put("ids", list);
        payload.put("current", current);
        payload.put("position_ms", positionMs);
        payload.put("repeat", repeat);
        Object result = Catalog.call("queue.previous", payload);
        if (!(result instanceof JSONObject)) throw new AssertionError("queue.previous result");
        return (JSONObject)result;
    }

    private static JSONObject queueRemove(long[] ids, long current, long[] remove) throws Exception {
        JSONObject payload = new JSONObject();
        JSONArray list = new JSONArray();
        for (long id : ids) list.put(id);
        JSONArray removeList = new JSONArray();
        for (long id : remove) removeList.put(id);
        payload.put("ids", list);
        payload.put("current", current);
        payload.put("remove", removeList);
        Object result = Catalog.call("queue.remove", payload);
        if (!(result instanceof JSONObject)) throw new AssertionError("queue.remove result");
        return (JSONObject)result;
    }

    private static JSONObject queueMove(long[] ids, long current, long entry, long to) throws Exception {
        JSONObject payload = new JSONObject();
        JSONArray list = new JSONArray();
        for (long id : ids) list.put(id);
        payload.put("ids", list);
        payload.put("current", current);
        payload.put("entry", entry);
        payload.put("to", to);
        Object result = Catalog.call("queue.move", payload);
        if (!(result instanceof JSONObject)) throw new AssertionError("queue.move result");
        return (JSONObject)result;
    }

    private static void checkQueueEdit(JSONObject result, long[] ids, long current) {
        JSONArray list = result.optJSONArray("ids");
        if (list == null || list.length() != ids.length) throw new AssertionError("queue edit ids: " + result);
        for (int i = 0; i < ids.length; i++) {
            if (list.optLong(i) != ids[i]) throw new AssertionError("queue edit ids: " + result);
        }
        if (result.optLong("current", -1) != current) throw new AssertionError("queue edit current: " + result);
    }

    private static void checkDecision(JSONObject decision, String action, long entryId, boolean wrap) {
        if (!action.equals(decision.optString("action"))
                || decision.optLong("entry_id", -1) != entryId
                || decision.optBoolean("wrap", !wrap) != wrap) {
            throw new AssertionError("queue decision: " + decision);
        }
    }

    private static void checkBloodContract() throws Exception {
        String searchRequest = new String(Catalog.transform(1, "lagu".getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8);
        if (!searchRequest.contains("url") || !searchRequest.contains("body")) {
            throw new AssertionError("Legacy Blood request transform");
        }
        if (!"3:05".equals(Catalog.formatDuration(185000L)) || !Catalog.formatDuration(0L).isEmpty()) {
            throw new AssertionError("Blood duration format");
        }
        byte[] badBytes = Catalog.api("{\"v\":1,\"id\":7,\"op\":\"nope\",\"payload\":null}"
            .getBytes(StandardCharsets.UTF_8));
        JSONObject bad = new JSONObject(new String(badBytes, StandardCharsets.UTF_8));
        if (bad.optBoolean("ok", true) || !"unsupported".equals(bad.optString("error"))
                || bad.optLong("id", 0) != 7) {
            throw new AssertionError("Blood API error envelope");
        }
        JSONObject decision = queueNext(new long[]{10, 20}, 10, "off", 0);
        checkDecision(decision, "play", 20, false);
        decision = queueNext(new long[]{10, 20}, 10, "one", 1);
        checkDecision(decision, "replay", 10, false);
        decision = queueNext(new long[]{10, 20}, 10, "one", 0);
        checkDecision(decision, "play", 20, false);
        decision = queueNext(new long[]{10}, 10, "one", 0);
        checkDecision(decision, "stop", 0, false);
        decision = queueNext(new long[]{10, 20}, 20, "all", 0);
        checkDecision(decision, "play", 10, true);
        decision = queuePrevious(new long[]{10, 20}, 10, 5000, "off");
        checkDecision(decision, "replay", 10, false);
        decision = queuePrevious(new long[]{10, 20}, 20, 0, "all");
        checkDecision(decision, "play", 10, false);
        decision = queuePrevious(new long[]{10, 20}, 10, 0, "all");
        checkDecision(decision, "play", 20, true);
        decision = queuePrevious(new long[]{10, 20}, 20, 1000, "off");
        checkDecision(decision, "play", 10, false);
        Object repeat = Catalog.call("queue.repeat", new JSONObject().put("mode", "off"));
        if (!"all".equals(repeat)) throw new AssertionError("queue.repeat off");
        repeat = Catalog.call("queue.repeat", new JSONObject().put("mode", "all"));
        if (!"one".equals(repeat)) throw new AssertionError("queue.repeat all");
        repeat = Catalog.call("queue.repeat", new JSONObject().put("mode", "one"));
        if (!"off".equals(repeat)) throw new AssertionError("queue.repeat one");
        JSONObject shufflePayload = new JSONObject();
        JSONArray shuffleIds = new JSONArray();
        shuffleIds.put(1); shuffleIds.put(2); shuffleIds.put(3);
        shufflePayload.put("ids", shuffleIds);
        shufflePayload.put("current", 2);
        shufflePayload.put("seed", 42);
        Object shuffled = Catalog.call("queue.shuffle", shufflePayload);
        if (!(shuffled instanceof JSONObject)) throw new AssertionError("queue.shuffle result");
        JSONArray order = ((JSONObject)shuffled).optJSONArray("order");
        if (order == null || order.length() != 3 || order.optLong(0) != 2) {
            throw new AssertionError("queue.shuffle order");
        }
        JSONObject removed = queueRemove(new long[]{10, 20, 30}, 20, new long[]{20});
        checkQueueEdit(removed, new long[]{10, 30}, 30);
        removed = queueRemove(new long[]{10, 20, 30}, 30, new long[]{30});
        checkQueueEdit(removed, new long[]{10, 20}, 20);
        removed = queueRemove(new long[]{10, 20, 30}, 20, new long[]{10});
        checkQueueEdit(removed, new long[]{20, 30}, 20);
        removed = queueRemove(new long[]{10, 20}, 10, new long[]{10, 20});
        checkQueueEdit(removed, new long[]{}, 0);
        removed = queueRemove(new long[]{10, 20, 10}, 20, new long[]{10});
        checkQueueEdit(removed, new long[]{20}, 20);
        JSONObject moved = queueMove(new long[]{1, 2, 3}, 2, 1, 2);
        checkQueueEdit(moved, new long[]{2, 3, 1}, 2);
        moved = queueMove(new long[]{1, 2, 3}, 2, 3, 0);
        checkQueueEdit(moved, new long[]{3, 1, 2}, 2);
        moved = queueMove(new long[]{1, 2, 3}, 2, 1, 99);
        checkQueueEdit(moved, new long[]{2, 3, 1}, 2);
        moved = queueMove(new long[]{1, 2, 3}, 2, 9, 0);
        checkQueueEdit(moved, new long[]{1, 2, 3}, 2);
        String searchStub = "{\"contents\":[{\"musicResponsiveListItemRenderer\":{\"flexColumns\":["
            + "{\"musicResponsiveListItemFlexColumnRenderer\":{\"text\":{\"runs\":[{\"text\":\"Song One\"}]}}},"
            + "{\"musicResponsiveListItemFlexColumnRenderer\":{\"text\":{\"runs\":[{\"text\":\"Artist One\"}]}}},"
            + "{\"musicResponsiveListItemFlexColumnRenderer\":{\"text\":{\"runs\":[{\"text\":\"3:05\"}]}}}],"
            + "\"navigationEndpoint\":{\"watchEndpoint\":{\"videoId\":\"abc\"}}}}]}";
        JSONObject page = Catalog.parseSearch(new JSONObject(searchStub));
        JSONArray pageItems = page.optJSONArray("items");
        if (pageItems == null || pageItems.length() != 1) throw new AssertionError("search parse items");
        JSONObject item = pageItems.getJSONObject(0);
        JSONObject media = item.optJSONObject("media");
        JSONObject track = item.optJSONObject("track");
        if (media == null || !"youtube_music".equals(media.optString("source"))
                || !"abc".equals(media.optString("id"))) {
            throw new AssertionError("search parse media");
        }
        if (track == null || track.optLong("duration_ms", 0) != 185000L
                || !"3:05".equals(Catalog.formatDuration(track.optLong("duration_ms", 0)))) {
            throw new AssertionError("search parse duration");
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
            checkBloodContract();
            PlayerActivity app = (PlayerActivity)startActivitySync(
                new Intent(getTargetContext(), PlayerActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            CountDownLatch rendered = new CountDownLatch(1);
            CountDownLatch played = new CountDownLatch(1);
            runOnMainSync(() -> {
                SeekBar slider = findSlider(app.getWindow().getDecorView());
                if (slider == null || !slider.isAttachedToWindow()) throw new AssertionError("Missing player UI");
                WaveControls controls = app.openPlayer();
                checkMode(app.getWindow().getDecorView(), "player.shuffle");
                checkRepeatCycle(app.getWindow().getDecorView());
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
