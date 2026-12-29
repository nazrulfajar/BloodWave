package com.nazrulfajar.bloodwave;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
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
import java.util.ArrayList;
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

    private static JSONObject snapshotEntry(long entryId, String source, String kind, String mediaId,
            String origin, String videoId, String title, String artist, String album, long durationMs) throws Exception {
        JSONObject entry = new JSONObject();
        entry.put("entry_id", entryId);
        entry.put("media", new JSONObject().put("source", source).put("kind", kind).put("id", mediaId));
        entry.put("origin", origin);
        entry.put("track", new JSONObject()
            .put("video_id", videoId)
            .put("title", title)
            .put("artist", artist)
            .put("album", album)
            .put("duration_ms", durationMs));
        return entry;
    }

    private static String snapshotJson(String profile, JSONArray queue, int index, String repeat,
            boolean shuffle, long[] original, long seed, long positionMs) throws Exception {
        JSONObject root = new JSONObject();
        root.put("version", 1);
        root.put("profile", profile);
        root.put("queue", queue);
        root.put("index", index);
        root.put("repeat", repeat);
        root.put("shuffle", shuffle);
        JSONArray originalIds = new JSONArray();
        for (long id : original) originalIds.put(id);
        root.put("original", originalIds);
        root.put("seed", seed);
        root.put("position_ms", positionMs);
        return root.toString();
    }

    private static void checkSnapshotContract() throws Exception {
        JSONArray queue = new JSONArray();
        queue.put(snapshotEntry(5, "youtube_music", "track", "vid-a", "search", "vid-a",
            "Sore \u2603 \u65e5\u672c", "Artis", "Album", 185000));
        queue.put(snapshotEntry(9, "youtube_music", "track", "vid-a", "queue", "vid-a",
            "Sore \u2603 \u65e5\u672c", "Artis", "Album", 185000));
        String valid = snapshotJson("guest", queue, 1, "one", true, new long[]{5, 9}, 22222, 42000);
        JSONObject parsed = PlayerActivity.parseSnapshot(valid);
        if (parsed == null) throw new AssertionError("snapshot parse");
        JSONArray parsedQueue = parsed.optJSONArray("queue");
        if (parsed.optInt("version") != 1 || !"guest".equals(parsed.optString("profile"))
                || parsed.optInt("index") != 1 || !"one".equals(parsed.optString("repeat"))
                || !parsed.optBoolean("shuffle") || parsed.optLong("seed") != 22222L
                || parsed.optLong("position_ms") != 42000L
                || parsedQueue == null || parsedQueue.length() != 2
                || parsedQueue.getJSONObject(0).optLong("entry_id") != 5L
                || parsedQueue.getJSONObject(1).optLong("entry_id") != 9L
                || !"search".equals(parsedQueue.getJSONObject(0).optString("origin"))) {
            throw new AssertionError("snapshot fields: " + parsed);
        }
        JSONObject parsedEntry = parsedQueue.getJSONObject(0);
        JSONObject parsedMedia = parsedEntry.getJSONObject("media");
        JSONObject parsedTrack = parsedEntry.getJSONObject("track");
        if (!"youtube_music".equals(parsedMedia.getString("source"))
                || !"track".equals(parsedMedia.getString("kind"))
                || !"vid-a".equals(parsedMedia.getString("id"))
                || parsedTrack.getLong("duration_ms") != 185000L
                || !"Sore \u2603 \u65e5\u672c".equals(parsedTrack.getString("title"))
                || !"3:05".equals(Catalog.formatDuration(parsedTrack.getLong("duration_ms")))) {
            throw new AssertionError("snapshot entry: " + parsedEntry);
        }
        String encoded = PlayerActivity.encodeSnapshot(valid);
        JSONObject reparsed = PlayerActivity.parseSnapshot(encoded);
        if (reparsed == null) throw new AssertionError("snapshot encode");
        if (reparsed.optLong("position_ms") != 42000L
                || !"one".equals(reparsed.optString("repeat"))
                || !reparsed.getJSONArray("queue").getJSONObject(1).getJSONObject("track")
                    .getString("title").equals("Sore \u2603 \u65e5\u672c")) {
            throw new AssertionError("snapshot roundtrip: " + reparsed);
        }
        JSONArray localQueue = new JSONArray();
        localQueue.put(snapshotEntry(3, "local", "file", "content://bloodwave/tone", "local", "",
            "Tone", "", "", 0));
        JSONObject local = PlayerActivity.parseSnapshot(
            snapshotJson("guest", localQueue, 0, "off", false, new long[]{3}, 22222, 0));
        if (local == null || !"local".equals(local.getJSONArray("queue").getJSONObject(0)
                .getJSONObject("media").getString("source"))) {
            throw new AssertionError("snapshot local media");
        }
        JSONArray empty = new JSONArray();
        JSONObject emptySnapshot = PlayerActivity.parseSnapshot(
            snapshotJson("guest", empty, 0, "off", false, new long[]{}, 22222, 0));
        if (emptySnapshot == null || emptySnapshot.getJSONArray("queue").length() != 0) {
            throw new AssertionError("snapshot empty");
        }
        if (PlayerActivity.parseSnapshot("{bad") != null
                || PlayerActivity.parseSnapshot("") != null
                || PlayerActivity.parseSnapshot(null) != null
                || PlayerActivity.parseSnapshot(new JSONObject(valid).put("version", 2).toString()) != null
                || PlayerActivity.parseSnapshot(new JSONObject(valid).put("repeat", "bogus").toString()) != null
                || PlayerActivity.parseSnapshot(new JSONObject(valid).put("index", 2).toString()) != null
                || PlayerActivity.parseSnapshot(new JSONObject(valid).remove("position_ms").toString()) != null
                || PlayerActivity.parseSnapshot(new JSONObject(valid).put("original", new JSONArray().put(5).put(5)).toString()) != null
                || PlayerActivity.parseSnapshot(snapshotJson("guest", queue, 1, "off", false,
                    new long[]{5, 7}, 22222, 0)) != null) {
            throw new AssertionError("snapshot invalid accepted");
        }
        JSONArray duplicateIds = new JSONArray();
        duplicateIds.put(snapshotEntry(5, "youtube_music", "track", "a", "search", "a", "A", "", "", 0));
        duplicateIds.put(snapshotEntry(5, "youtube_music", "track", "b", "search", "b", "B", "", "", 0));
        if (PlayerActivity.parseSnapshot(
                snapshotJson("guest", duplicateIds, 0, "off", false, new long[]{5, 5}, 22222, 0)) != null) {
            throw new AssertionError("snapshot duplicate ids accepted");
        }
    }

    private static void checkSnapshotStorage(Context context) throws Exception {
        PlayerActivity.clearProfileData(context, "guest");
        File marker = new File(context.getCacheDir(), "snapshot-original.wav");
        byte[] markerBytes = "keep-original-file".getBytes(StandardCharsets.UTF_8);
        try (FileOutputStream out = new FileOutputStream(marker)) {
            out.write(markerBytes);
        }
        File profile = PlayerActivity.profileFile(context, "guest");
        if (!profile.getPath().startsWith(context.getFilesDir().getPath())) {
            throw new AssertionError("profile path");
        }
        JSONArray queue = new JSONArray();
        queue.put(snapshotEntry(5, "youtube_music", "track", "vid-a", "search", "vid-a",
            "Sore \u2603", "Artis", "Album", 185000));
        queue.put(snapshotEntry(7, "local", "file", Uri.fromFile(marker).toString(), "local", "",
            "Tone", "", "", 0));
        String valid = snapshotJson("guest", queue, 1, "all", true, new long[]{5, 7}, 4444, 61000);
        if (!PlayerActivity.saveSnapshot(context, "guest", valid)) {
            throw new AssertionError("snapshot save");
        }
        String loaded = PlayerActivity.loadSnapshot(context, "guest");
        JSONObject reloaded = PlayerActivity.parseSnapshot(loaded);
        if (reloaded == null || reloaded.getJSONArray("queue").length() != 2
                || reloaded.optLong("seed") != 4444L || !"all".equals(reloaded.optString("repeat"))
                || !reloaded.optBoolean("shuffle") || reloaded.optLong("position_ms") != 61000L) {
            throw new AssertionError("snapshot load: " + loaded);
        }
        if (PlayerActivity.saveSnapshot(context, "guest", "{bad")) {
            throw new AssertionError("snapshot accepted invalid save");
        }
        if (!PlayerActivity.clearProfileData(context, "guest") || profile.exists()) {
            throw new AssertionError("snapshot clear profile");
        }
        if (!marker.isFile() || marker.length() != markerBytes.length) {
            throw new AssertionError("snapshot clear deleted local file");
        }
        if (!PlayerActivity.saveSnapshot(context, "guest", valid)) {
            throw new AssertionError("snapshot resave");
        }
        try (FileOutputStream out = new FileOutputStream(profile)) {
            out.write("{corrupt".getBytes(StandardCharsets.UTF_8));
        }
        if (PlayerActivity.loadSnapshot(context, "guest") != null || profile.exists()) {
            throw new AssertionError("corrupt snapshot not reset");
        }
        if (!marker.isFile()) throw new AssertionError("corrupt reset deleted local file");
        JSONArray restoreQueue = new JSONArray();
        restoreQueue.put(snapshotEntry(5, "youtube_music", "track", "restore-a", "search", "restore-a",
            "Lagu A", "Artis A", "Album A", 185000));
        restoreQueue.put(snapshotEntry(9, "youtube_music", "track", "restore-a", "queue", "restore-a",
            "Lagu A", "Artis A", "Album A", 185000));
        String restore = snapshotJson("guest", restoreQueue, 1, "off", false,
            new long[]{5, 9}, 22222, 42000);
        if (!PlayerActivity.saveSnapshot(context, "guest", restore)) {
            throw new AssertionError("restore snapshot save");
        }
        marker.delete();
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


    private static JSONObject trackPayload(String videoId, String title, String artist, String album, long durationMs) throws Exception {
        return new JSONObject()
            .put("video_id", videoId)
            .put("title", title)
            .put("artist", artist)
            .put("album", album)
            .put("duration_ms", durationMs);
    }

    private static void expectApiError(String op, Object payload) throws Exception {
        try {
            Catalog.call(op, payload);
        } catch (Exception expected) {
            return;
        }
        throw new AssertionError("Expected API error for " + op + ": " + payload);
    }

    private static void checkSearchNavigation(Context context) throws Exception {
        Object parsed = Catalog.call("search.parse_url", new JSONObject().put("text", "  https://music.youtube.com/watch?v=abc_123  "));
        if (!(parsed instanceof JSONObject)) throw new AssertionError("parse_url track result");
        JSONObject media = (JSONObject)parsed;
        if (!"youtube_music".equals(media.optString("source"))
                || !"track".equals(media.optString("kind"))
                || !"abc_123".equals(media.optString("id"))) {
            throw new AssertionError("parse_url track: " + media);
        }
        parsed = Catalog.call("search.parse_url", new JSONObject().put("text", "https://youtu.be/xyz-9"));
        if (!(parsed instanceof JSONObject) || !"track".equals(((JSONObject)parsed).optString("kind"))
                || !"xyz-9".equals(((JSONObject)parsed).optString("id"))) {
            throw new AssertionError("parse_url short: " + parsed);
        }
        parsed = Catalog.call("search.parse_url", new JSONObject().put("text", "https://www.youtube.com/playlist?list=PL123"));
        if (!(parsed instanceof JSONObject) || !"playlist".equals(((JSONObject)parsed).optString("kind"))
                || !"PL123".equals(((JSONObject)parsed).optString("id"))) {
            throw new AssertionError("parse_url playlist: " + parsed);
        }
        parsed = Catalog.call("search.parse_url", new JSONObject().put("text", "https://music.youtube.com/channel/UC123"));
        if (!(parsed instanceof JSONObject) || !"artist".equals(((JSONObject)parsed).optString("kind"))
                || !"UC123".equals(((JSONObject)parsed).optString("id"))) {
            throw new AssertionError("parse_url artist: " + parsed);
        }
        String[] badUrls = {"http://youtu.be/abc", "https://evil.example/watch?v=abc",
            "https://user@youtu.be/abc", "https://youtu.be:443/abc", "https://youtu.be/",
            "https://youtu.be/bad$id", "https://music.youtube.com/album/MPREb_x", "bukan url"};
        for (String bad : badUrls) {
            expectApiError("search.parse_url", new JSONObject().put("text", bad));
        }
        JSONArray tracks = new JSONArray();
        tracks.put(trackPayload("a", "Lagu A", "Artis A", "Album A", 185000));
        tracks.put(trackPayload("b", "Lagu B", "Artis B", "", 0));
        tracks.put(trackPayload("c", "Lagu C", "", "", 0));
        Object filtered = Catalog.call("search.filter_tracks",
            new JSONObject().put("filter", "Semua").put("tracks", tracks));
        if (!(filtered instanceof JSONArray) || ((JSONArray)filtered).length() != 3) {
            throw new AssertionError("filter Semua: " + filtered);
        }
        JSONArray allTracks = (JSONArray)Catalog.call("search.filter_tracks",
            new JSONObject().put("filter", "lagu").put("tracks", tracks));
        if (allTracks.length() != 3) throw new AssertionError("filter lagu");
        JSONArray albumTracks = (JSONArray)Catalog.call("search.filter_tracks",
            new JSONObject().put("filter", "aLbUm").put("tracks", tracks));
        if (albumTracks.length() != 1 || !"a".equals(albumTracks.getJSONObject(0).optString("video_id"))) {
            throw new AssertionError("filter Album: " + albumTracks);
        }
        JSONArray artistTracks = (JSONArray)Catalog.call("search.filter_tracks",
            new JSONObject().put("filter", "Artis").put("tracks", tracks));
        if (artistTracks.length() != 2) throw new AssertionError("filter Artis: " + artistTracks);
        for (String filter : new String[]{"Video", "Playlist", "Podcast", "Episode"}) {
            JSONArray empty = (JSONArray)Catalog.call("search.filter_tracks",
                new JSONObject().put("filter", filter).put("tracks", tracks));
            if (empty.length() != 0) throw new AssertionError("filter " + filter + ": " + empty);
        }
        JSONArray unknownTracks = (JSONArray)Catalog.call("search.filter_tracks",
            new JSONObject().put("filter", "Aneh").put("tracks", tracks));
        if (unknownTracks.length() != 3) throw new AssertionError("filter unknown: " + unknownTracks);
        ArrayList<String> history = new ArrayList<>();
        history = PlayerActivity.addSearchHistory(history, "  satu  ");
        history = PlayerActivity.addSearchHistory(history, "dua");
        history = PlayerActivity.addSearchHistory(history, "satu");
        history = PlayerActivity.addSearchHistory(history, "   ");
        if (history.size() != 2 || !"satu".equals(history.get(0)) || !"dua".equals(history.get(1))) {
            throw new AssertionError("history dedupe: " + history);
        }
        history = PlayerActivity.addSearchHistory(history, "Sore \u2603 \u65e5\u672c");
        String encoded = PlayerActivity.encodeSearchHistory(history);
        ArrayList<String> decoded = PlayerActivity.parseSearchHistory(encoded);
        if (decoded.size() != 3 || !"Sore \u2603 \u65e5\u672c".equals(decoded.get(0))
                || !"satu".equals(decoded.get(1))) {
            throw new AssertionError("history roundtrip: " + decoded);
        }
        for (int i = 0; i < 25; i++) history = PlayerActivity.addSearchHistory(history, "q" + i);
        if (history.size() != 20 || !"q24".equals(history.get(0)) || !"q5".equals(history.get(19))) {
            throw new AssertionError("history limit: " + history);
        }
        if (!PlayerActivity.parseSearchHistory("{bad").isEmpty()
                || !PlayerActivity.parseSearchHistory("[\"a\",\"a\"]").isEmpty()
                || !PlayerActivity.parseSearchHistory("[\"a\",5]").isEmpty()
                || !PlayerActivity.parseSearchHistory(null).isEmpty()) {
            throw new AssertionError("history corrupt accepted");
        }
        String unavailable = PlayerActivity.searchErrorMessage(new java.io.IOException("Service unavailable"));
        String forbidden = PlayerActivity.searchErrorMessage(new java.io.IOException("forbidden private"));
        if (!unavailable.contains("koneksi") || !forbidden.contains("privat")) {
            throw new AssertionError("search error messages: " + unavailable + " / " + forbidden);
        }
        String profile = "history-test";
        PlayerActivity.deleteSearchHistoryFile(context, profile);
        File historyFile = PlayerActivity.searchHistoryFile(context, profile);
        if (!historyFile.getPath().startsWith(context.getFilesDir().getPath())) {
            throw new AssertionError("history path: " + historyFile);
        }
        ArrayList<String> stored = new ArrayList<>();
        stored.add("Sore \u2603");
        stored.add("lagu lama");
        if (!PlayerActivity.saveSearchHistory(context, profile, stored) || !historyFile.isFile()) {
            throw new AssertionError("history save");
        }
        ArrayList<String> loaded = PlayerActivity.loadSearchHistory(context, profile);
        if (loaded.size() != 2 || !"Sore \u2603".equals(loaded.get(0)) || !"lagu lama".equals(loaded.get(1))) {
            throw new AssertionError("history load: " + loaded);
        }
        try (FileOutputStream out = new FileOutputStream(historyFile)) {
            out.write("{corrupt".getBytes(StandardCharsets.UTF_8));
        }
        if (!PlayerActivity.loadSearchHistory(context, profile).isEmpty() || historyFile.exists()) {
            throw new AssertionError("history corrupt not reset");
        }
        File marker = new File(context.getCacheDir(), "history-original.wav");
        try (FileOutputStream out = new FileOutputStream(marker)) {
            out.write("keep".getBytes(StandardCharsets.UTF_8));
        }
        if (!PlayerActivity.saveSearchHistory(context, profile, stored)
                || !PlayerActivity.clearProfileData(context, profile)
                || historyFile.exists() || !marker.isFile()) {
            throw new AssertionError("history clear profile");
        }
        marker.delete();
    }

    private static PlayerActivity.HistoryItem historyItem(long entryId, String mediaId, String title) {
        return new PlayerActivity.HistoryItem(entryId, new PlayerActivity.MediaRef("youtube_music", "track", mediaId),
            "search", mediaId, title, "Artis", "Album", 185000, "", "", 0, 0, "");
    }

    private static void checkPlayHistory(Context context) throws Exception {
        PlayerActivity.PlayHistory history = new PlayerActivity.PlayHistory();
        history.profile = "f06-history";
        PlayerActivity.addPlayHistory(history, historyItem(5, "vid-a", "Lagu A"));
        PlayerActivity.addPlayHistory(history, historyItem(6, "vid-b", "Lagu B"));
        if (history.entries.size() != 2 || !"vid-b".equals(history.entries.get(0).media.id)) {
            throw new AssertionError("history newest first");
        }
        PlayerActivity.addPlayHistory(history, historyItem(9, "vid-a", "Lagu A"));
        if (history.entries.size() != 2 || history.entries.get(0).entryId != 9L
                || !"vid-a".equals(history.entries.get(0).media.id)) {
            throw new AssertionError("history media dedupe");
        }
        PlayerActivity.HistoryItem sameEntry = new PlayerActivity.HistoryItem(9,
            new PlayerActivity.MediaRef("youtube_music", "track", "vid-c"), "queue", "vid-c", "Lagu C", "Artis", "",
            1000, "", "", 0, 0, "");
        PlayerActivity.addPlayHistory(history, sameEntry);
        if (history.entries.size() != 2 || !"vid-c".equals(history.entries.get(0).media.id)
                || !"vid-b".equals(history.entries.get(1).media.id)) {
            throw new AssertionError("history entry dedupe");
        }
        if (!PlayerActivity.removePlayHistory(history, 9, "") || history.entries.size() != 1
                || !"vid-b".equals(history.entries.get(0).media.id)) {
            throw new AssertionError("history remove");
        }
        for (int i = 0; i < 105; i++) {
            PlayerActivity.addPlayHistory(history, new PlayerActivity.HistoryItem(100 + i,
                new PlayerActivity.MediaRef("youtube_music", "track", "bulk-" + i), "search", "bulk-" + i,
                "Sore \u2603 " + i, "Artis", "Album", 1000, "", "", 0, 0, ""));
        }
        if (history.entries.size() != 100 || history.entries.get(0).entryId != 204L
                || history.entries.get(99).entryId != 105L) {
            throw new AssertionError("history limit: " + history.entries.size());
        }
        history.paused = true;
        String encoded = PlayerActivity.encodePlayHistory(history, "f06-history");
        PlayerActivity.PlayHistory parsed = PlayerActivity.parsePlayHistory(encoded);
        if (parsed == null || !parsed.paused || parsed.entries.size() != 100
                || !"f06-history".equals(parsed.profile)
                || parsed.entries.get(0).entryId != 204L
                || !"Sore \u2603 104".equals(parsed.entries.get(0).title)) {
            throw new AssertionError("history encode roundtrip");
        }
        if (PlayerActivity.parsePlayHistory("{bad") != null
                || PlayerActivity.parsePlayHistory("") != null
                || PlayerActivity.parsePlayHistory(new JSONObject(encoded).put("version", 2).toString()) != null
                || PlayerActivity.parsePlayHistory(new JSONObject(encoded).put("paused", "yes").toString()) != null
                || PlayerActivity.parsePlayHistory(new JSONObject(encoded).put("profile", "").toString()) != null) {
            throw new AssertionError("history invalid accepted");
        }
        JSONObject duplicate = new JSONObject(encoded);
        JSONArray duplicateEntries = duplicate.getJSONArray("entries");
        duplicateEntries.put(duplicateEntries.getJSONObject(0));
        if (PlayerActivity.parsePlayHistory(duplicate.toString()) != null) {
            throw new AssertionError("history duplicate accepted");
        }
        JSONObject badMedia = new JSONObject(encoded);
        badMedia.getJSONArray("entries").getJSONObject(0).getJSONObject("media").put("source", "local").put("kind", "track");
        if (PlayerActivity.parsePlayHistory(badMedia.toString()) != null) {
            throw new AssertionError("history bad media accepted");
        }
        JSONObject badTrack = new JSONObject(encoded);
        badTrack.getJSONArray("entries").getJSONObject(0).getJSONObject("track").put("duration_ms", -1);
        if (PlayerActivity.parsePlayHistory(badTrack.toString()) != null) {
            throw new AssertionError("history bad track accepted");
        }
        String profile = "f06-history-file";
        PlayerActivity.deletePlayHistoryFile(context, profile);
        PlayerActivity.PlayHistory stored = new PlayerActivity.PlayHistory();
        stored.profile = profile;
        stored.paused = true;
        PlayerActivity.addPlayHistory(stored, new PlayerActivity.HistoryItem(3,
            new PlayerActivity.MediaRef("local", "file", "content://bloodwave/tone"), "local", "",
            "Tone", "", "", 0, "", "", 0, 0, ""));
        PlayerActivity.addPlayHistory(stored, historyItem(4, "vid-x", "Sore \u2603 \u65e5\u672c"));
        File file = PlayerActivity.playHistoryFile(context, profile);
        if (!file.getPath().startsWith(context.getFilesDir().getPath())) {
            throw new AssertionError("history path: " + file);
        }
        if (!PlayerActivity.savePlayHistory(context, profile, stored) || !file.isFile()) {
            throw new AssertionError("history save");
        }
        PlayerActivity.PlayHistory loaded = PlayerActivity.loadPlayHistory(context, profile);
        if (!loaded.paused || loaded.entries.size() != 2 || loaded.entries.get(0).entryId != 4L
                || !"Sore \u2603 \u65e5\u672c".equals(loaded.entries.get(0).title)
                || !"local".equals(loaded.entries.get(1).media.source)) {
            throw new AssertionError("history load");
        }
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write("{corrupt".getBytes(StandardCharsets.UTF_8));
        }
        PlayerActivity.PlayHistory reset = PlayerActivity.loadPlayHistory(context, profile);
        if (!reset.entries.isEmpty() || reset.paused || file.exists()) {
            throw new AssertionError("history corrupt not reset");
        }
        File marker = new File(context.getCacheDir(), "history-play-original.wav");
        try (FileOutputStream out = new FileOutputStream(marker)) {
            out.write("keep".getBytes(StandardCharsets.UTF_8));
        }
        if (!PlayerActivity.savePlayHistory(context, profile, stored)
                || !PlayerActivity.clearProfileData(context, profile)
                || file.exists() || !marker.isFile()) {
            throw new AssertionError("history clear profile");
        }
        marker.delete();
    }

    private static void checkHomeAndDetails(Context context) throws Exception {
        if (!"Jazz malam".equals(PlayerActivity.homeMoodLabel(3))
                || !"Indie lokal".equals(PlayerActivity.homeMoodLabel(99))) {
            throw new AssertionError("home mood labels");
        }
        ArrayList<PlayerActivity.Song> quick = new ArrayList<>();
        quick.add(new PlayerActivity.Song("Jazz Malam", "Artis", "Album", 1000, "a", null, 1, "search"));
        quick.add(new PlayerActivity.Song("Senja Akustik", "Artis", "Album", 1000, "b", null, 2, "search"));
        quick.add(new PlayerActivity.Song("Lagu Lain", "Artis", "Album", 1000, "c", null, 3, "search"));
        if (PlayerActivity.filterHomeQuickPicks(quick, 0).size() != 3
                || PlayerActivity.filterHomeQuickPicks(quick, 1).size() != 1
                || !"Senja Akustik".equals(PlayerActivity.filterHomeQuickPicks(quick, 1).get(0).name)
                || PlayerActivity.filterHomeQuickPicks(quick, 3).size() != 1
                || !"Jazz Malam".equals(PlayerActivity.filterHomeQuickPicks(quick, 3).get(0).name)
                || !PlayerActivity.filterHomeQuickPicks(new ArrayList<>(), 0).isEmpty()) {
            throw new AssertionError("home quick filter");
        }
        PlayerActivity.MediaRef artistOne = new PlayerActivity.MediaRef("youtube_music", "artist", "UC1");
        PlayerActivity.MediaRef artistTwo = new PlayerActivity.MediaRef("youtube_music", "artist", "UC2");
        PlayerActivity.MediaRef albumOne = new PlayerActivity.MediaRef("youtube_music", "album", "AL1");
        if (artistOne.equals(artistTwo) || artistOne.key().equals(artistTwo.key())) {
            throw new AssertionError("media identity");
        }
        ArrayList<PlayerActivity.Song> universe = new ArrayList<>();
        universe.add(new PlayerActivity.Song("Satu", "Sama", "Album Satu", 1000, "v1", null, 1, "search", "UC1", "AL1", 1, 2, "song"));
        universe.add(new PlayerActivity.Song("Dua", "Sama", "Album Dua", 1000, "v2", null, 2, "search", "UC2", "AL2", 1, 1, "song"));
        universe.add(new PlayerActivity.Song("Tiga", "Sama", "Album Dua", 1000, "v3", null, 3, "search", "UC2", "AL2", 2, 1, "song"));
        ArrayList<PlayerActivity.Song> firstArtist = PlayerActivity.tracksForDetail(universe, artistOne);
        ArrayList<PlayerActivity.Song> secondArtist = PlayerActivity.tracksForDetail(universe, artistTwo);
        if (firstArtist.size() != 1 || !"Satu".equals(firstArtist.get(0).name)
                || secondArtist.size() != 2 || !"Dua".equals(secondArtist.get(0).name)
                || !"Tiga".equals(secondArtist.get(1).name)) {
            throw new AssertionError("detail artist identity");
        }
        universe.add(new PlayerActivity.Song("Disc 2 Track 1", "Sama", "Album Satu", 1000, "v4", null, 4, "search", "UC1", "AL1", 2, 1, "song"));
        universe.add(new PlayerActivity.Song("Disc 1 Track 2", "Sama", "Album Satu", 1000, "v5", null, 5, "search", "UC1", "AL1", 1, 2, "song"));
        universe.add(new PlayerActivity.Song("Disc 1 Track 1", "Sama", "Album Satu", 1000, "v6", null, 6, "search", "UC1", "AL1", 1, 1, "song"));
        ArrayList<PlayerActivity.Song> album = PlayerActivity.tracksForDetail(universe, albumOne);
        if (album.size() != 4 || !"Disc 1 Track 1".equals(album.get(0).name)
                || !"Satu".equals(album.get(1).name)
                || !"Disc 1 Track 2".equals(album.get(2).name)
                || !"Disc 2 Track 1".equals(album.get(3).name)) {
            throw new AssertionError("album disc ordering");
        }
        PlayerActivity.Song legacy = new PlayerActivity.Song("Legacy", "A", "Album", 0, "v7", null, 7, "search");
        if (legacy.discNo != 0 || legacy.trackNo != 0 || !legacy.kind.isEmpty()
                || !PlayerActivity.mediaRefOf(legacy).equals(new PlayerActivity.MediaRef("youtube_music", "track", "v7"))) {
            throw new AssertionError("track default fields");
        }
        JSONArray queue = new JSONArray();
        JSONObject entry = snapshotEntry(5, "youtube_music", "track", "vid-meta", "search", "vid-meta",
            "Metadata", "Sama", "Album Satu", 185000);
        JSONObject track = entry.getJSONObject("track");
        track.put("artist_id", "UC1").put("album_id", "AL1").put("disc_no", 2).put("track_no", 4).put("kind", "song");
        queue.put(entry);
        JSONObject snap = PlayerActivity.parseSnapshot(
            snapshotJson("guest", queue, 0, "off", false, new long[]{5}, 22222, 0));
        if (snap == null || snap.getJSONArray("queue").getJSONObject(0).getJSONObject("track").optLong("disc_no") != 2L
                || snap.getJSONArray("queue").getJSONObject(0).getJSONObject("track").optLong("track_no") != 4L
                || !"song".equals(snap.getJSONArray("queue").getJSONObject(0).getJSONObject("track").optString("kind"))) {
            throw new AssertionError("snapshot optional metadata: " + snap);
        }
        if (PlayerActivity.parseSnapshot(PlayerActivity.encodeSnapshot(snap)) == null) {
            throw new AssertionError("snapshot optional metadata roundtrip");
        }
        if (!"https://music.youtube.com/watch?v=abc".equals(PlayerActivity.shareText(
                new PlayerActivity.MediaRef("youtube_music", "track", "abc"), "Lagu", null))
                || !"https://music.youtube.com/playlist?list=PL1".equals(PlayerActivity.shareText(
                new PlayerActivity.MediaRef("youtube_music", "playlist", "PL1"), "Playlist", null))
                || PlayerActivity.shareText(new PlayerActivity.MediaRef("local", "file", "content://secret"), "Tone", null) != null
                || PlayerActivity.shareText(new PlayerActivity.MediaRef("youtube_music", "album", "AL1"), "Album", null) != null
                || PlayerActivity.shareText(new PlayerActivity.MediaRef("youtube_music", "artist", "UC1"), "Artis", null) != null) {
            throw new AssertionError("share text contract");
        }
        ArrayList<PlayerActivity.Song> shareTracks = new ArrayList<>();
        shareTracks.add(new PlayerActivity.Song("Lagu A", "Artis A", "", 0, "a", null, 1, "search"));
        String localShare = PlayerActivity.shareText(new PlayerActivity.MediaRef("local", "playlist", "queue"), "Playlist", shareTracks);
        if (localShare == null || !localShare.contains("Lagu A") || localShare.contains("content://")) {
            throw new AssertionError("local playlist share");
        }
        String profile = "f06-detail-file";
        PlayerActivity.deleteSavedDetailsFile(context, profile);
        ArrayList<String> refs = new ArrayList<>();
        refs.add(new PlayerActivity.MediaRef("youtube_music", "track", "vid-a").key());
        refs.add(albumOne.key());
        refs.add(new PlayerActivity.MediaRef("local", "file", "content://bloodwave/tone").key());
        refs.add(refs.get(0));
        ArrayList<String> decoded = PlayerActivity.parseSavedDetails(PlayerActivity.encodeSavedDetails(refs));
        if (decoded.size() != 3 || !albumOne.key().equals(decoded.get(1))
                || !"local:file:content://bloodwave/tone".equals(decoded.get(2))
                || !PlayerActivity.parseSavedDetails("{bad").isEmpty()
                || !PlayerActivity.parseSavedDetails("[\"nocolon\"]").isEmpty()) {
            throw new AssertionError("saved details parse: " + decoded);
        }
        File savedFile = PlayerActivity.savedDetailsFile(context, profile);
        if (!savedFile.getPath().startsWith(context.getFilesDir().getPath())
                || !PlayerActivity.saveSavedDetails(context, profile, refs)
                || !PlayerActivity.loadSavedDetails(context, profile).equals(decoded)) {
            throw new AssertionError("saved details storage");
        }
        try (FileOutputStream out = new FileOutputStream(savedFile)) {
            out.write("{corrupt".getBytes(StandardCharsets.UTF_8));
        }
        if (!PlayerActivity.loadSavedDetails(context, profile).isEmpty() || savedFile.exists()) {
            throw new AssertionError("saved details corrupt reset");
        }
        File marker = new File(context.getCacheDir(), "saved-original.wav");
        try (FileOutputStream out = new FileOutputStream(marker)) {
            out.write("keep".getBytes(StandardCharsets.UTF_8));
        }
        if (!PlayerActivity.saveSavedDetails(context, profile, refs)
                || !PlayerActivity.clearProfileData(context, profile)
                || savedFile.exists() || !marker.isFile()) {
            throw new AssertionError("saved details clear profile");
        }
        marker.delete();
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
            checkSnapshotContract();
            checkSnapshotStorage(getTargetContext());
            checkSearchNavigation(getTargetContext());
            checkPlayHistory(getTargetContext());
            checkHomeAndDetails(getTargetContext());
            PlayerActivity app = (PlayerActivity)startActivitySync(
                new Intent(getTargetContext(), PlayerActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            CountDownLatch rendered = new CountDownLatch(1);
            CountDownLatch played = new CountDownLatch(1);
            runOnMainSync(() -> {
                if (app.sessionQueueSize() != 2 || app.sessionCurrentEntryId() != 9
                        || app.sessionRepeatMode() != 0 || app.sessionShuffleActive()
                        || app.sessionPositionMs() != 42000 || app.sessionReady()) {
                    throw new AssertionError("Session restore state");
                }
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
                final int restoredProgress = slider.getProgress();
                app.prepare(Uri.fromFile(wav));
                slider.post(new Runnable() {
                    @Override public void run() {
                        int current = slider.getProgress();
                        if (current > 200 && current != restoredProgress) played.countDown();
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
