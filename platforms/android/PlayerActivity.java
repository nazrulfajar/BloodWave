package com.nazrulfajar.bloodwave;

import android.app.Activity;
import android.content.*;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.media.*;
import android.net.Uri;
import android.os.*;
import android.provider.OpenableColumns;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;
import org.json.*;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;

public final class PlayerActivity extends Activity {
    private WaveControls waveControls;

    private void waveAction(int action) {
        if (section != S_PLAYER || isFinishing() || isDestroyed()) return;
        switch (action) {
            case WaveControls.ACTION_PREV: prevTrack(); break;
            case WaveControls.ACTION_BACK: seekBy(-10000); break;
            case WaveControls.ACTION_TOGGLE: togglePlay(); break;
            case WaveControls.ACTION_FORWARD: seekBy(10000); break;
            case WaveControls.ACTION_NEXT: next(); break;
        }
    }

    WaveControls openPlayer() {
        showSection(S_PLAYER);
        return waveControls;
    }

    private static final int CANVAS = UiKit.CANVAS;
    private static final int BAR = UiKit.BAR;
    private static final int SURFACE = UiKit.SURFACE;
    private static final int CONTROL = UiKit.CONTROL;
    private static final int RED = UiKit.RED;
    private static final int ACCENT = UiKit.ACCENT;
    private static final int TEXT = UiKit.TEXT;
    private static final int SECONDARY = UiKit.SECONDARY;
    private static final int MUTED = UiKit.MUTED;
    private static final int LINE = UiKit.LINE;
    private static final int NAV_ACTIVE = UiKit.NAV_ACTIVE;
    private static final int TAB_BG = UiKit.TAB_BG;
    private static final int TAB_ACTIVE = UiKit.TAB_ACTIVE;
    private static final int MINI_BG = UiKit.MINI_BG;
    private static final int S_HOME = 0, S_SEARCH = 1, S_LIBRARY = 2, S_DEVICE = 3, S_RECENT = 4;
    private static final int S_LIKED = 5, S_ARTIST = 6, S_ALBUM = 7, S_PLAYLIST = 8, S_SETTINGS = 9;
    private static final int S_RECAP = 10, S_PLAYER = 11, S_QUEUE = 12, S_LYRICS = 13;

    private final ExecutorService worker = Executors.newFixedThreadPool(2);
    private final ArrayList<Song> queue = new ArrayList<>();
    private final ArrayList<Song> searchResults = new ArrayList<>();
    private final ArrayList<Song> searchAllResults = new ArrayList<>();
    private final ArrayList<String> searchHistory = new ArrayList<>();
    private static final String[] SEARCH_FILTERS = {"Semua", "Lagu", "Video", "Album", "Artis", "Playlist", "Podcast", "Episode"};
    private static final long QUEUE_LIST_ID = 2, SEARCH_LIST_ID = 1;
    private int index = -1, generation, searchGeneration, searchRevision;
    private long queueRevision, nextEntryId = 1, shuffleSeed = 22222, nextSongEntry = -1;
    private long pendingPositionMs, lastPeriodicSave;
    private int repeatMode;
    private boolean ready, foreground, restoredPaused;
    private MediaPlayer player;
    private AudioManager audio;
    private AudioFocusRequest focus;
    private TextView searchStatus, title;
    private EditText query;
    private GlyphView toggleGlyph, miniToggleGlyph, playerStateWave;
    private Button toggle, miniToggle;
    private SeekBar position;
    private ArrayAdapter<Song> searchRows;
    private LinearLayout searchHistoryBox;
    private boolean showHistorySuggestions = true;
    private final Handler main = new Handler(Looper.getMainLooper());

    private Button shuffleButton, repeatButton, playlistShuffle;
    private TextView miniArtist, miniCover, curTime, durationLabel, playerTitle, playerArtist;
    private TextView playerState, playerCover, searchHeading, queueCount, queueTitle, queueArtist;
    private TextView queueState, queueCover, lyricsTitle, lyricsArtist, lyricsCover, recapCardSub;
    private TextView libLikedRight, libPlaylistRight, libDeviceRight, libRecentRight;
    private TextView nextTitle, nextArtist, nextCover, nextNumber, nextDuration;
    private View miniPlayer, tabBar, lyricsWave;
    private LinearLayout nextCard;
    private View miniProgressFill;
    private FrameLayout contentFrame;
    private final ArrayList<View> sections = new ArrayList<>();
    private final ArrayList<LinearLayout> moodChips = new ArrayList<>();
    private final ArrayList<GlyphView> moodIcons = new ArrayList<>();
    private final ArrayList<TextView> searchChips = new ArrayList<>();
    private final LinearLayout[] tabRoots = new LinearLayout[3];
    private final GlyphView[] tabIcons = new GlyphView[3];
    private final TextView[] tabLabels = new TextView[3];
    private LinearLayout queueSheetDyn;
    private TextView queueNowTitle, queueNowArtist, queueTimeCur, queueTimeDur;
    private GlyphView queueToggleGlyph;
    private SeekBar queueSeek;
    private LinearLayout homeDyn, deviceDyn, recentDyn, likedDyn, artistDyn, albumDyn, playlistDyn, recapDyn;
    private int section = S_HOME, lastTab = S_HOME, moodSelected, searchFilterSelected;
    private ArrayList<Long> shuffledOrder;
    private QueueSnapshot undoSnapshot;
    private String artistDetail, albumDetail;

    private static final class QueueSnapshot {
        final ArrayList<Song> entries;
        final ArrayList<Long> shuffledOrder;
        final int index;
        QueueSnapshot(ArrayList<Song> entries, ArrayList<Long> shuffledOrder, int index) {
            this.entries = entries;
            this.shuffledOrder = shuffledOrder;
            this.index = index;
        }
    }

    private static final class RowTarget {
        final long listId, revision, entryId, index;
        RowTarget(long listId, long revision, long entryId, long index) {
            this.listId = listId;
            this.revision = revision;
            this.entryId = entryId;
            this.index = index;
        }
    }

    private static final String PROFILE_GUEST = "guest";
    private static final int SNAPSHOT_VERSION = 1;
    private static final int MAX_SNAPSHOT_BYTES = 4 * 1024 * 1024;

    private static final class Song {
        final String name, artist, album, duration, id, origin;
        final long durationMs, entryId;
        final Uri file;
        Song(String name, String artist, String album, long durationMs, String id, Uri file, long entryId, String origin) {
            this.name = name == null ? "" : name;
            this.artist = artist == null ? "" : artist;
            this.album = album == null ? "" : album;
            this.durationMs = Math.max(0, durationMs);
            this.duration = Catalog.formatDuration(this.durationMs);
            this.id = id == null ? "" : id;
            this.file = file;
            this.entryId = entryId;
            this.origin = origin == null || origin.isEmpty() ? "queue" : origin;
        }
        @Override public String toString() { return name; }
    }

    private static String safeProfile(String profile) {
        if (profile == null || profile.isEmpty()) return PROFILE_GUEST;
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < profile.length(); i++) {
            char c = profile.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '_' || c == '-') out.append(c);
            else out.append('_');
        }
        return out.toString();
    }

    static File profileFile(Context context, String profile) {
        String safe = safeProfile(profile);
        return new File(new File(context.getFilesDir(), "profiles"), safe + ".json");
    }

    private static String stringValue(JSONObject object, String key, boolean allowEmpty) {
        Object value = object.opt(key);
        if (!(value instanceof String)) return null;
        String text = (String)value;
        if (!allowEmpty && text.isEmpty()) return null;
        return text;
    }

    private static Long nonNegativeLongValue(Object raw) {
        if (!(raw instanceof Number)) return null;
        Number number = (Number)raw;
        if (raw instanceof Double || raw instanceof Float) {
            double d = number.doubleValue();
            if (Double.isNaN(d) || Double.isInfinite(d) || d < 0 || d > Long.MAX_VALUE || d != Math.rint(d)) return null;
            return Long.valueOf((long)d);
        }
        if (raw instanceof java.math.BigInteger) {
            java.math.BigInteger big = (java.math.BigInteger)raw;
            if (big.signum() < 0 || big.bitLength() > 62) return null;
            return Long.valueOf(big.longValue());
        }
        long value = number.longValue();
        if (value < 0) return null;
        return Long.valueOf(value);
    }

    private static Long nonNegativeLong(JSONObject object, String key) {
        if (object == null || !object.has(key)) return null;
        return nonNegativeLongValue(object.opt(key));
    }

    static JSONObject parseSnapshot(String raw) {
        if (raw == null || raw.trim().isEmpty()) return null;
        try {
            JSONObject root = new JSONObject(raw);
            Long version = nonNegativeLong(root, "version");
            if (version == null || version.longValue() != SNAPSHOT_VERSION) return null;
            Object profileValue = root.opt("profile");
            if (!(profileValue instanceof String) || ((String)profileValue).isEmpty()) return null;
            JSONArray queueValue = root.optJSONArray("queue");
            if (queueValue == null) return null;
            Long index = nonNegativeLong(root, "index");
            if (index == null || index.longValue() > Integer.MAX_VALUE) return null;
            Object repeatValue = root.opt("repeat");
            if (!(repeatValue instanceof String)) return null;
            String repeat = (String)repeatValue;
            if (!"off".equals(repeat) && !"all".equals(repeat) && !"one".equals(repeat)) return null;
            Object shuffleValue = root.opt("shuffle");
            if (!(shuffleValue instanceof Boolean)) return null;
            JSONArray originalValue = root.optJSONArray("original");
            if (originalValue == null) return null;
            Long seed = nonNegativeLong(root, "seed");
            Long position = nonNegativeLong(root, "position_ms");
            if (seed == null || position == null) return null;
            JSONArray queue = new JSONArray();
            LinkedHashSet<Long> ids = new LinkedHashSet<>();
            for (int i = 0; i < queueValue.length(); i++) {
                JSONObject entryValue = queueValue.optJSONObject(i);
                if (entryValue == null) return null;
                Long entryId = nonNegativeLong(entryValue, "entry_id");
                if (entryId == null || entryId.longValue() <= 0 || !ids.add(entryId)) return null;
                JSONObject mediaValue = entryValue.optJSONObject("media");
                JSONObject trackValue = entryValue.optJSONObject("track");
                if (mediaValue == null || trackValue == null) return null;
                String source = stringValue(mediaValue, "source", false);
                String kind = stringValue(mediaValue, "kind", false);
                String mediaId = stringValue(mediaValue, "id", false);
                if (source == null || kind == null || mediaId == null) return null;
                boolean youtube = "youtube_music".equals(source) && "track".equals(kind);
                boolean local = "local".equals(source) && "file".equals(kind);
                if (!youtube && !local) return null;
                String origin = stringValue(entryValue, "origin", true);
                if (origin == null) return null;
                if (origin.isEmpty()) origin = "queue";
                String videoId = stringValue(trackValue, "video_id", true);
                String title = stringValue(trackValue, "title", true);
                String artist = stringValue(trackValue, "artist", true);
                String album = stringValue(trackValue, "album", true);
                Long durationMs = nonNegativeLong(trackValue, "duration_ms");
                if (videoId == null || title == null || artist == null || album == null || durationMs == null) return null;
                JSONObject media = new JSONObject();
                media.put("source", source);
                media.put("kind", kind);
                media.put("id", mediaId);
                JSONObject track = new JSONObject();
                track.put("video_id", videoId);
                track.put("title", title);
                track.put("artist", artist);
                track.put("album", album);
                track.put("duration_ms", durationMs.longValue());
                JSONObject entry = new JSONObject();
                entry.put("entry_id", entryId.longValue());
                entry.put("media", media);
                entry.put("origin", origin);
                entry.put("track", track);
                queue.put(entry);
            }
            if (queue.length() == 0) {
                if (index.longValue() != 0) return null;
            } else if (index.longValue() >= queue.length()) {
                return null;
            }
            JSONArray original = new JSONArray();
            LinkedHashSet<Long> originalIds = new LinkedHashSet<>();
            for (int i = 0; i < originalValue.length(); i++) {
                Long id = nonNegativeLongValue(originalValue.opt(i));
                if (id == null || id.longValue() <= 0 || !originalIds.add(id)) return null;
                original.put(id.longValue());
            }
            if (originalIds.size() != ids.size() || !originalIds.containsAll(ids)) return null;
            JSONObject normalized = new JSONObject();
            normalized.put("version", SNAPSHOT_VERSION);
            normalized.put("profile", (String)profileValue);
            normalized.put("queue", queue);
            normalized.put("index", index.longValue());
            normalized.put("repeat", repeat);
            normalized.put("shuffle", ((Boolean)shuffleValue).booleanValue());
            normalized.put("original", original);
            normalized.put("seed", seed.longValue());
            normalized.put("position_ms", position.longValue());
            return normalized;
        } catch (Exception failure) {
            return null;
        }
    }

    static String encodeSnapshot(JSONObject snapshot) {
        if (snapshot == null) return null;
        JSONObject normalized = parseSnapshot(snapshot.toString());
        return normalized == null ? null : normalized.toString();
    }

    static String encodeSnapshot(String raw) {
        JSONObject normalized = parseSnapshot(raw);
        return normalized == null ? null : normalized.toString();
    }

    private static String readSnapshotFile(File file) throws IOException {
        if (!file.isFile() || file.length() > MAX_SNAPSHOT_BYTES) throw new IOException("Invalid snapshot file");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (FileInputStream in = new FileInputStream(file)) {
            byte[] buffer = new byte[8192];
            int n;
            while ((n = in.read(buffer)) != -1) {
                if (out.size() + n > MAX_SNAPSHOT_BYTES) throw new IOException("Snapshot too large");
                out.write(buffer, 0, n);
            }
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    static String loadSnapshot(Context context, String profile) {
        if (context == null) return null;
        String name = safeProfile(profile);
        File file = profileFile(context, name);
        if (!file.exists()) return null;
        try {
            JSONObject normalized = parseSnapshot(readSnapshotFile(file));
            if (normalized == null || !name.equals(normalized.optString("profile", ""))) {
                clearProfileData(context, name);
                return null;
            }
            return normalized.toString();
        } catch (Exception failure) {
            clearProfileData(context, name);
            return null;
        }
    }

    static boolean saveSnapshot(Context context, String profile, String raw) {
        if (context == null) return false;
        String name = safeProfile(profile);
        JSONObject normalized = parseSnapshot(raw);
        if (normalized == null || !name.equals(normalized.optString("profile", ""))) return false;
        File file = profileFile(context, name);
        File dir = file.getParentFile();
        if (dir != null && !dir.isDirectory() && !dir.mkdirs()) return false;
        File temp = new File(dir, file.getName() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(temp)) {
            out.write(normalized.toString().getBytes(StandardCharsets.UTF_8));
            out.flush();
            try { out.getFD().sync(); } catch (IOException ignored) { }
        } catch (Exception failure) {
            temp.delete();
            return false;
        }
        if (!temp.renameTo(file)) {
            if (file.exists() && !file.delete()) {
                temp.delete();
                return false;
            }
            if (!temp.renameTo(file)) {
                temp.delete();
                return false;
            }
        }
        return true;
    }

    static boolean clearProfileData(Context context, String profile) {
        if (context == null) return false;
        String name = safeProfile(profile);
        File file = profileFile(context, name);
        File temp = new File(file.getParentFile(), file.getName() + ".tmp");
        boolean removed = deleteSearchHistoryFile(context, name);
        if (file.exists()) removed = file.delete() || removed;
        if (temp.exists()) removed = temp.delete() || removed;
        return removed;
    }

    static File searchHistoryFile(Context context, String profile) {
        String safe = safeProfile(profile);
        return new File(new File(context.getFilesDir(), "profiles"), safe + ".history.json");
    }

    private static String cleanHistoryQuery(String raw) {
        if (raw == null) return "";
        String text = raw.trim();
        return text.length() > 256 ? text.substring(0, 256) : text;
    }

    static ArrayList<String> addSearchHistory(List<String> entries, String query) {
        ArrayList<String> out = new ArrayList<>();
        String text = cleanHistoryQuery(query);
        if (text.isEmpty()) {
            if (entries != null) {
                for (String raw : entries) {
                    String item = cleanHistoryQuery(raw);
                    if (!item.isEmpty() && !out.contains(item)) out.add(item);
                }
            }
            return out;
        }
        out.add(text);
        if (entries != null) {
            for (String raw : entries) {
                String item = cleanHistoryQuery(raw);
                if (item.isEmpty() || out.contains(item)) continue;
                out.add(item);
                if (out.size() >= 20) break;
            }
        }
        return out;
    }

    private static ArrayList<String> decodeSearchHistory(String raw) {
        if (raw == null || raw.trim().isEmpty()) return null;
        try {
            JSONArray array = new JSONArray(raw);
            ArrayList<String> out = new ArrayList<>();
            for (int i = 0; i < array.length(); i++) {
                Object value = array.opt(i);
                if (!(value instanceof String)) return null;
                String item = cleanHistoryQuery((String)value);
                if (item.isEmpty() || out.contains(item)) return null;
                out.add(item);
            }
            if (out.size() > 20) return null;
            return out;
        } catch (Exception failure) {
            return null;
        }
    }

    static ArrayList<String> parseSearchHistory(String raw) {
        ArrayList<String> parsed = decodeSearchHistory(raw);
        return parsed == null ? new ArrayList<>() : parsed;
    }

    static String encodeSearchHistory(List<String> entries) {
        JSONArray array = new JSONArray();
        if (entries != null) {
            LinkedHashSet<String> seen = new LinkedHashSet<>();
            for (String raw : entries) {
                String item = cleanHistoryQuery(raw);
                if (!item.isEmpty() && seen.size() < 20) seen.add(item);
            }
            for (String item : seen) array.put(item);
        }
        return array.toString();
    }

    static ArrayList<String> loadSearchHistory(Context context, String profile) {
        if (context == null) return new ArrayList<>();
        String name = safeProfile(profile);
        File file = searchHistoryFile(context, name);
        if (!file.exists()) return new ArrayList<>();
        try {
            ArrayList<String> parsed = decodeSearchHistory(readSnapshotFile(file));
            if (parsed == null) {
                deleteSearchHistoryFile(context, name);
                return new ArrayList<>();
            }
            return parsed;
        } catch (Exception failure) {
            deleteSearchHistoryFile(context, name);
            return new ArrayList<>();
        }
    }

    static boolean saveSearchHistory(Context context, String profile, List<String> entries) {
        if (context == null) return false;
        String name = safeProfile(profile);
        File file = searchHistoryFile(context, name);
        File dir = file.getParentFile();
        if (dir != null && !dir.isDirectory() && !dir.mkdirs()) return false;
        File temp = new File(dir, file.getName() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(temp)) {
            out.write(encodeSearchHistory(entries).getBytes(StandardCharsets.UTF_8));
            out.flush();
            try { out.getFD().sync(); } catch (IOException ignored) { }
        } catch (Exception failure) {
            temp.delete();
            return false;
        }
        if (!temp.renameTo(file)) {
            if (file.exists() && !file.delete()) {
                temp.delete();
                return false;
            }
            if (!temp.renameTo(file)) {
                temp.delete();
                return false;
            }
        }
        return true;
    }

    static boolean deleteSearchHistoryFile(Context context, String profile) {
        if (context == null) return false;
        File file = searchHistoryFile(context, profile);
        File temp = new File(file.getParentFile(), file.getName() + ".tmp");
        boolean removed = false;
        if (file.exists()) removed = file.delete() || removed;
        if (temp.exists()) removed = temp.delete() || removed;
        return removed;
    }

    private void bindCover(TextView v, Song song) {
        bindCover(v, song, 12);
    }

    private void bindCover(TextView v, Song song, int radiusDp) {
        if (v == null) return;
        v.setTypeface(UiKit.font(700));
        if (song == null) {
            v.setText("B");
            v.setTextColor(ACCENT);
            v.setBackground(UiKit.rounded(this, CONTROL, radiusDp));
            return;
        }
        v.setText(UiKit.initials(song.name));
        v.setTextColor(0xffffffff);
        v.setBackground(UiKit.coverBg(this, song.name, radiusDp));
    }

    private FrameLayout iconButton(int kind, int ink, int bgColor, boolean border, int sizeDp, int iconDp, String cd, View.OnClickListener action) {
        FrameLayout f = new FrameLayout(this);
        if (bgColor != 0) {
            GradientDrawable gd = sizeDp >= 40 && border && bgColor == CONTROL
                ? UiKit.circleStroke(this, bgColor, LINE, 1)
                : (sizeDp >= 40 ? UiKit.circleBg(this, bgColor) : UiKit.rounded(this, bgColor, sizeDp / 2));
            if (bgColor == RED) gd = UiKit.circleBg(this, bgColor);
            if (bgColor == TAB_BG) gd = UiKit.roundedStroke(this, bgColor, 33, LINE, 1);
            f.setBackground(gd);
        }
        GlyphView g = new GlyphView(this, kind, ink);
        f.addView(g, new FrameLayout.LayoutParams(UiKit.dp(this, iconDp), UiKit.dp(this, iconDp), Gravity.CENTER));
        f.setClickable(true);
        f.setFocusable(true);
        f.setContentDescription(cd);
        f.setOnClickListener(action);
        return f;
    }

    private TextView pillLabel(String text, int sp, int color, int weight, int bgColor, boolean border, int heightDp, int padHDp) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setTypeface(UiKit.font(weight));
        t.setGravity(Gravity.CENTER);
        t.setIncludeFontPadding(false);
        t.setSingleLine(true);
        GradientDrawable bg = UiKit.pill(this, bgColor);
        if (border) bg = UiKit.pillStroke(this, bgColor, LINE, 1);
        t.setBackground(bg);
        t.setPadding(UiKit.dp(this, padHDp), 0, UiKit.dp(this, padHDp), 0);
        t.setMinWidth(UiKit.dp(this, heightDp));
        t.setMinimumWidth(UiKit.dp(this, heightDp));
        t.setClickable(true);
        t.setFocusable(true);
        t.setLayoutParams(new LinearLayout.LayoutParams(-2, UiKit.dp(this, heightDp)));
        return t;
    }

    private String fmt(int ms) {
        long s = ms / 1000;
        if (s < 0) s = 0;
        return String.format(Locale.US, "%d:%02d", s / 60, s % 60);
    }

    private String artistLine(Song song) {
        if (song == null) return "";
        if (!song.artist.isEmpty()) return song.artist;
        return song.file != null ? "File audio" : "YouTube Music";
    }

    private String sourceLine(Song song) {
        if (song == null) return "";
        if (!song.artist.isEmpty()) return song.file == null ? song.artist + " \u00b7 YouTube Music" : song.artist;
        return artistLine(song);
    }

    private boolean playingNow() {
        return ready && player != null && player.isPlaying();
    }

    private int localCount() {
        int n = 0;
        for (Song s : queue) if (s.file != null) n++;
        return n;
    }

    private ArrayList<String> distinct(boolean artist) {
        LinkedHashSet<String> seen = new LinkedHashSet<>();
        for (Song s : queue) {
            String v = artist ? s.artist : s.album;
            if (v != null && !v.isEmpty()) seen.add(v);
        }
        return new ArrayList<>(seen);
    }

    private int countOf(boolean artist, String value) {
        int n = 0;
        for (Song s : queue) if (value.equals(artist ? s.artist : s.album)) n++;
        return n;
    }

    private void openFile() {
        startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE).setType("audio/*")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
            .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true), 1);
    }

    private void takeReadPermission(Uri uri) {
        if (uri == null) return;
        try {
            getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (RuntimeException ignored) { }
    }

    private void togglePlay() {
        if (queue.isEmpty()) return;
        if (!ready) {
            if (index >= 0 && index < queue.size()) selectIndexAt(index, pendingPositionMs);
            else {
                Song first = songAt(0);
                if (first != null) selectEntry(first.entryId);
            }
        } else if (player.isPlaying()) pause();
        else start();
    }

    private Song queueCopy(Song source) {
        return new Song(source.name, source.artist, source.album, source.durationMs,
            source.id, source.file, nextEntryId++, source.origin);
    }

    private Song currentSong() {
        return index >= 0 && index < queue.size() ? queue.get(index) : null;
    }

    private long currentEntryId() {
        Song song = currentSong();
        return song == null ? 0 : song.entryId;
    }

    private int findEntry(long entryId) {
        for (int i = 0; i < queue.size(); i++) {
            if (queue.get(i).entryId == entryId) return i;
        }
        return -1;
    }

    private Song entryById(long entryId) {
        int i = findEntry(entryId);
        return i >= 0 ? queue.get(i) : null;
    }

    private ArrayList<Long> playbackOrder() {
        ArrayList<Long> ids = new ArrayList<>();
        if (shuffledOrder != null) {
            for (Long id : shuffledOrder) {
                if (entryById(id) != null && !ids.contains(id)) ids.add(id);
            }
        }
        for (Song song : queue) {
            Long id = song.entryId;
            if (!ids.contains(id)) ids.add(id);
        }
        return ids;
    }

    private int queuePosition() {
        long current = currentEntryId();
        if (current == 0) return -1;
        return playbackOrder().indexOf(Long.valueOf(current));
    }

    private Song songAt(int pos) {
        ArrayList<Long> order = playbackOrder();
        if (pos < 0 || pos >= order.size()) return null;
        return entryById(order.get(pos));
    }

    private String repeatModeName() {
        return repeatMode == 1 ? "all" : (repeatMode == 2 ? "one" : "off");
    }

    private int repeatModeFromName(String value) {
        if ("all".equals(value)) return 1;
        if ("one".equals(value)) return 2;
        return 0;
    }

    private long currentPositionMs() {
        if (ready && player != null) {
            try {
                return Math.max(0, player.getCurrentPosition());
            } catch (RuntimeException ignored) { }
        }
        return Math.max(0, pendingPositionMs);
    }

    private JSONObject songSnapshot(Song song) throws JSONException {
        boolean local = song.file != null;
        String mediaId = song.id;
        if (local && mediaId.isEmpty()) mediaId = song.file.toString();
        JSONObject media = new JSONObject();
        media.put("source", local ? "local" : "youtube_music");
        media.put("kind", local ? "file" : "track");
        media.put("id", mediaId);
        JSONObject track = new JSONObject();
        track.put("video_id", local ? "" : song.id);
        track.put("title", song.name);
        track.put("artist", song.artist);
        track.put("album", song.album);
        track.put("duration_ms", Math.max(0, song.durationMs));
        JSONObject entry = new JSONObject();
        entry.put("entry_id", song.entryId);
        entry.put("media", media);
        entry.put("origin", song.origin);
        entry.put("track", track);
        return entry;
    }

    private JSONObject buildSnapshot() throws JSONException {
        JSONObject root = new JSONObject();
        root.put("version", SNAPSHOT_VERSION);
        root.put("profile", PROFILE_GUEST);
        ArrayList<Long> order = playbackOrder();
        JSONArray entries = new JSONArray();
        for (Long id : order) {
            Song song = entryById(id);
            if (song != null) entries.put(songSnapshot(song));
        }
        long current = currentEntryId();
        int orderIndex = current == 0 ? 0 : order.indexOf(Long.valueOf(current));
        if (orderIndex < 0) orderIndex = 0;
        JSONArray original = new JSONArray();
        for (Song song : queue) original.put(song.entryId);
        root.put("queue", entries);
        root.put("index", queue.isEmpty() ? 0 : orderIndex);
        root.put("repeat", repeatModeName());
        root.put("shuffle", shuffledOrder != null);
        root.put("original", original);
        root.put("seed", Math.max(0, shuffleSeed));
        root.put("position_ms", queue.isEmpty() ? 0 : currentPositionMs());
        return root;
    }

    private void saveSession() {
        try {
            String encoded = encodeSnapshot(buildSnapshot());
            if (encoded != null) saveSnapshot(this, PROFILE_GUEST, encoded);
        } catch (Exception failure) {
            android.util.Log.w("BloodWave", "session save failed", failure);
        }
    }

    private void restoreSession() {
        String raw = loadSnapshot(this, PROFILE_GUEST);
        if (raw == null) return;
        try {
            JSONObject snapshot = parseSnapshot(raw);
            if (snapshot == null) return;
            JSONArray entries = snapshot.getJSONArray("queue");
            ArrayList<Song> parsed = new ArrayList<>();
            LinkedHashMap<Long, Song> byId = new LinkedHashMap<>();
            for (int i = 0; i < entries.length(); i++) {
                JSONObject entry = entries.getJSONObject(i);
                long entryId = entry.getLong("entry_id");
                JSONObject media = entry.getJSONObject("media");
                String source = media.getString("source");
                String mediaId = media.getString("id");
                JSONObject track = entry.getJSONObject("track");
                String videoId = track.optString("video_id", "");
                String title = track.optString("title", "");
                String artist = track.optString("artist", "");
                String album = track.optString("album", "");
                long durationMs = track.optLong("duration_ms", 0);
                String origin = entry.optString("origin", "queue");
                boolean local = "local".equals(source);
                Uri file = local ? Uri.parse(mediaId) : null;
                String songId = local ? mediaId : (videoId.isEmpty() ? mediaId : videoId);
                if (title.isEmpty()) title = songId;
                Song song = new Song(title, artist, album, durationMs, songId, file, entryId, origin);
                parsed.add(song);
                byId.put(Long.valueOf(entryId), song);
            }
            int savedIndex = (int)snapshot.getLong("index");
            long savedCurrent = parsed.isEmpty() ? 0 : parsed.get(Math.min(savedIndex, parsed.size() - 1)).entryId;
            boolean shuffle = snapshot.getBoolean("shuffle");
            queue.clear();
            if (shuffle) {
                LinkedHashSet<Long> placed = new LinkedHashSet<>();
                JSONArray original = snapshot.getJSONArray("original");
                for (int i = 0; i < original.length(); i++) {
                    long id = original.getLong(i);
                    Song song = byId.get(Long.valueOf(id));
                    if (song != null && placed.add(Long.valueOf(id))) queue.add(song);
                }
                for (Song song : parsed) {
                    if (placed.add(Long.valueOf(song.entryId))) queue.add(song);
                }
                ArrayList<Long> order = new ArrayList<>();
                for (Song song : parsed) order.add(Long.valueOf(song.entryId));
                shuffledOrder = order;
                index = savedCurrent == 0 ? -1 : findEntry(savedCurrent);
                if (index < 0 && !queue.isEmpty()) index = 0;
            } else {
                queue.addAll(parsed);
                shuffledOrder = null;
                index = queue.isEmpty() ? -1 : Math.min(savedIndex, queue.size() - 1);
            }
            repeatMode = repeatModeFromName(snapshot.getString("repeat"));
            shuffleSeed = Math.max(0, snapshot.getLong("seed"));
            long maxId = 0;
            for (Song song : queue) if (song.entryId > maxId) maxId = song.entryId;
            nextEntryId = maxId + 1;
            pendingPositionMs = queue.isEmpty() ? 0 : Math.max(0, snapshot.getLong("position_ms"));
            restoredPaused = !queue.isEmpty();
            queueRevision++;
            undoSnapshot = null;
        } catch (Exception failure) {
            queue.clear();
            shuffledOrder = null;
            index = -1;
            repeatMode = 0;
            shuffleSeed = 22222;
            pendingPositionMs = 0;
            restoredPaused = false;
            nextEntryId = 1;
            undoSnapshot = null;
            clearProfileData(this, PROFILE_GUEST);
        }
    }

    private JSONObject queueDecision(String op, boolean natural, long positionMs) throws Exception {
        JSONObject payload = new JSONObject();
        JSONArray ids = new JSONArray();
        for (Long id : playbackOrder()) ids.put(id.longValue());
        payload.put("ids", ids);
        payload.put("current", currentEntryId());
        payload.put("repeat", repeatModeName());
        if ("queue.next".equals(op)) payload.put("natural", natural ? 1 : 0);
        else payload.put("position_ms", Math.max(0, positionMs));
        Object result = Catalog.call(op, payload);
        if (!(result instanceof JSONObject)) throw new IOException("Invalid queue decision");
        return (JSONObject)result;
    }

    private long previewNextEntryId() {
        try {
            JSONObject decision = queueDecision("queue.next", false, 0);
            if ("play".equals(decision.optString("action", "stop"))) {
                return decision.optLong("entry_id", 0);
            }
        } catch (Exception failure) {
            android.util.Log.w("BloodWave", "queue.next preview failed", failure);
        }
        return 0;
    }

    private void shuffleQueueOrder() {
        ArrayList<Long> ids = new ArrayList<>();
        for (Song song : queue) ids.add(song.entryId);
        ArrayList<Long> order = new ArrayList<>();
        try {
            JSONObject payload = new JSONObject();
            JSONArray array = new JSONArray();
            for (Long id : ids) array.put(id.longValue());
            payload.put("ids", array);
            payload.put("current", currentEntryId());
            payload.put("seed", shuffleSeed);
            Object result = Catalog.call("queue.shuffle", payload);
            if (result instanceof JSONObject) {
                JSONObject page = (JSONObject)result;
                JSONArray output = page.optJSONArray("order");
                if (output != null) {
                    for (int i = 0; i < output.length(); i++) order.add(output.optLong(i));
                }
                shuffleSeed = page.optLong("seed", shuffleSeed);
            }
        } catch (Exception failure) {
            android.util.Log.w("BloodWave", "queue.shuffle failed", failure);
        }
        if (order.isEmpty()) order.addAll(ids);
        shuffledOrder = order;
    }

    private void toggleShuffle() {
        if (shuffledOrder == null) shuffleQueueOrder();
        else shuffledOrder = null;
        syncNow();
        saveSession();
    }

    private void cycleRepeat() {
        String next = null;
        try {
            Object result = Catalog.call("queue.repeat", new JSONObject().put("mode", repeatModeName()));
            if (result instanceof String) next = (String)result;
        } catch (Exception failure) {
            android.util.Log.w("BloodWave", "queue.repeat failed", failure);
        }
        if (next == null) next = repeatMode == 0 ? "all" : (repeatMode == 1 ? "one" : "off");
        repeatMode = repeatModeFromName(next);
        syncNow();
        saveSession();
    }

    private void restartCurrent(boolean resume) {
        if (index < 0 || index >= queue.size()) return;
        if (ready && player != null) {
            player.seekTo(0);
            if (position != null) position.setProgress(0);
            if (curTime != null) curTime.setText("0:00");
            if (resume && !player.isPlaying()) start();
            else syncNow();
        } else {
            selectIndexAt(index, 0);
        }
        saveSession();
    }

    private void applyQueueDecision(JSONObject decision) {
        String action = decision.optString("action", "stop");
        long entryId = decision.optLong("entry_id", 0);
        if ("play".equals(action)) {
            selectEntry(entryId);
        } else if ("replay".equals(action)) {
            restartCurrent(true);
        } else if (index >= 0) {
            clear();
            syncNow();
            if (playerState != null) playerState.setText("Antrean selesai");
        }
        saveSession();
    }

    private void prevTrack() {
        if (queue.isEmpty()) return;
        long positionMs = ready && player != null ? Math.max(0, player.getCurrentPosition()) : 0;
        try {
            JSONObject decision = queueDecision("queue.previous", false, positionMs);
            String action = decision.optString("action", "stop");
            long entryId = decision.optLong("entry_id", 0);
            if ("play".equals(action)) {
                selectEntry(entryId);
            } else if ("replay".equals(action)) {
                if (positionMs > 3000 && ready && player != null) {
                    player.seekTo(0);
                    if (position != null && !position.isPressed()) position.setProgress(0);
                    if (curTime != null) curTime.setText("0:00");
                    syncNow();
                } else {
                    restartCurrent(true);
                }
            } else if (ready || player != null) {
                clear();
                syncNow();
            }
            saveSession();
        } catch (Exception failure) {
            android.util.Log.w("BloodWave", "queue.previous failed", failure);
        }
    }

    private QueueSnapshot captureQueue() {
        ArrayList<Long> order = shuffledOrder == null ? null : new ArrayList<>(shuffledOrder);
        return new QueueSnapshot(new ArrayList<>(queue), order, index);
    }

    private JSONArray longArray(ArrayList<Long> values) {
        JSONArray array = new JSONArray();
        for (Long value : values) array.put(value.longValue());
        return array;
    }

    private ArrayList<Long> parseQueueIds(JSONArray array) {
        ArrayList<Long> ids = new ArrayList<>();
        if (array != null) {
            for (int i = 0; i < array.length(); i++) {
                long id = array.optLong(i);
                if (id > 0) ids.add(id);
            }
        }
        return ids;
    }

    private boolean applyQueueEdit(ArrayList<Long> resultIds, long resultCurrent, QueueSnapshot snapshot, long oldCurrent) {
        LinkedHashMap<Long, Song> byId = new LinkedHashMap<>();
        for (Song song : queue) byId.put(Long.valueOf(song.entryId), song);
        ArrayList<Long> order = new ArrayList<>();
        for (Long id : resultIds) {
            if (id != null && byId.containsKey(id) && !order.contains(id)) order.add(id);
        }
        if (playbackOrder().equals(order) && oldCurrent == resultCurrent) return false;
        if (shuffledOrder != null) {
            ArrayList<Song> remaining = new ArrayList<>();
            for (Song song : queue) {
                if (order.contains(Long.valueOf(song.entryId))) remaining.add(song);
            }
            queue.clear();
            queue.addAll(remaining);
            shuffledOrder = order.isEmpty() ? null : new ArrayList<>(order);
        } else {
            queue.clear();
            for (Long id : order) queue.add(byId.get(id));
        }
        index = resultCurrent > 0 ? findEntry(resultCurrent) : -1;
        undoSnapshot = snapshot;
        queueRevision++;
        return true;
    }

    private void removeQueueEntry(RowTarget target) {
        Song song = queueTargetSong(target);
        if (song == null) return;
        long entryId = song.entryId;
        if (entryId <= 0 || findEntry(entryId) < 0) return;
        ArrayList<Long> ids = playbackOrder();
        long current = currentEntryId();
        QueueSnapshot snapshot = captureQueue();
        try {
            JSONObject payload = new JSONObject();
            payload.put("ids", longArray(ids));
            payload.put("current", current);
            ArrayList<Long> remove = new ArrayList<>();
            remove.add(Long.valueOf(entryId));
            payload.put("remove", longArray(remove));
            Object result = Catalog.call("queue.remove", payload);
            if (!(result instanceof JSONObject)) throw new IOException("Invalid queue.remove result");
            JSONObject page = (JSONObject)result;
            ArrayList<Long> updated = parseQueueIds(page.optJSONArray("ids"));
            long updatedCurrent = page.optLong("current", 0);
            if (!applyQueueEdit(updated, updatedCurrent, snapshot, current)) return;
            if (updatedCurrent > 0 && updatedCurrent != current) selectEntry(updatedCurrent);
            else {
                if (updatedCurrent == 0) clear();
                rebuildLists();
                syncNow();
                saveSession();
            }
        } catch (Exception failure) {
            android.util.Log.w("BloodWave", "queue.remove failed", failure);
        }
    }

    private void moveQueueEntry(RowTarget target, int offset) {
        Song song = queueTargetSong(target);
        if (song == null) return;
        ArrayList<Long> ids = playbackOrder();
        int pos = ids.indexOf(Long.valueOf(song.entryId));
        if (pos < 0 || ids.size() < 2) return;
        int to = Math.max(0, Math.min(ids.size() - 1, pos + offset));
        if (to == pos) return;
        long current = currentEntryId();
        QueueSnapshot snapshot = captureQueue();
        try {
            JSONObject payload = new JSONObject();
            payload.put("ids", longArray(ids));
            payload.put("current", current);
            payload.put("entry", song.entryId);
            payload.put("to", to);
            Object result = Catalog.call("queue.move", payload);
            if (!(result instanceof JSONObject)) throw new IOException("Invalid queue.move result");
            JSONObject page = (JSONObject)result;
            ArrayList<Long> updated = parseQueueIds(page.optJSONArray("ids"));
            long updatedCurrent = page.optLong("current", current);
            if (!applyQueueEdit(updated, updatedCurrent, snapshot, current)) return;
            if (updatedCurrent > 0 && updatedCurrent != current) selectEntry(updatedCurrent);
            else {
                if (updatedCurrent == 0 && current != 0) clear();
                rebuildLists();
                syncNow();
                saveSession();
            }
        } catch (Exception failure) {
            android.util.Log.w("BloodWave", "queue.move failed", failure);
        }
    }

    private void clearQueue() {
        if (queue.isEmpty()) return;
        QueueSnapshot snapshot = captureQueue();
        undoSnapshot = snapshot;
        queue.clear();
        shuffledOrder = null;
        index = -1;
        queueRevision++;
        clear();
        rebuildLists();
        syncNow();
        saveSession();
    }

    private void undoQueueEdit() {
        QueueSnapshot snapshot = undoSnapshot;
        if (snapshot == null) return;
        undoSnapshot = null;
        long oldCurrent = currentEntryId();
        queue.clear();
        queue.addAll(snapshot.entries);
        shuffledOrder = snapshot.shuffledOrder == null ? null : new ArrayList<>(snapshot.shuffledOrder);
        index = snapshot.index;
        if (index >= queue.size()) index = queue.isEmpty() ? -1 : queue.size() - 1;
        long restored = currentEntryId();
        queueRevision++;
        if (restored > 0 && (restored != oldCurrent || player == null)) {
            selectEntry(restored);
        } else if (restored == 0 && oldCurrent > 0) {
            clear();
            rebuildLists();
            syncNow();
        } else {
            rebuildLists();
            syncNow();
        }
        saveSession();
    }

    private void restoreQueueOrder() {
        if (shuffledOrder == null) return;
        shuffledOrder = null;
        queueRevision++;
        rebuildLists();
        syncNow();
        saveSession();
    }

    private void showQueueRowMenu(View anchor, RowTarget target) {
        if (queueTargetSong(target) == null) return;
        PopupMenu menu = new PopupMenu(this, anchor);
        menu.getMenu().add("Hapus").setOnMenuItemClickListener(item -> {
            removeQueueEntry(target);
            return true;
        });
        menu.getMenu().add("Pindah ke atas").setOnMenuItemClickListener(item -> {
            moveQueueEntry(target, -1);
            return true;
        });
        menu.getMenu().add("Pindah ke bawah").setOnMenuItemClickListener(item -> {
            moveQueueEntry(target, 1);
            return true;
        });
        menu.show();
    }

    private long insertAfterCurrent(Song source) {
        Song entry = queueCopy(source);
        long current = currentEntryId();
        int at;
        if (queue.isEmpty()) at = 0;
        else if (index >= 0 && index < queue.size()) at = index + 1;
        else at = queue.size();
        queue.add(at, entry);
        if (queue.size() == 1) index = 0;
        if (shuffledOrder != null) {
            int pos = current == 0 ? -1 : shuffledOrder.indexOf(Long.valueOf(current));
            if (pos >= 0) shuffledOrder.add(pos + 1, entry.entryId);
            else shuffledOrder.add(entry.entryId);
        }
        queueRevision++;
        rebuildLists();
        syncNow();
        saveSession();
        return entry.entryId;
    }

    private long addToQueue(Song source) {
        Song entry = queueCopy(source);
        queue.add(entry);
        if (queue.size() == 1) index = 0;
        if (shuffledOrder != null) shuffledOrder.add(entry.entryId);
        queueRevision++;
        rebuildLists();
        syncNow();
        saveSession();
        return entry.entryId;
    }

    private void playContext(List<Song> tracks, int start) {
        if (start < 0 || start >= tracks.size()) return;
        ArrayList<Song> entries = new ArrayList<>();
        for (Song track : tracks) entries.add(queueCopy(track));
        clear();
        queue.clear();
        queue.addAll(entries);
        shuffledOrder = null;
        undoSnapshot = null;
        queueRevision++;
        artistDetail = null;
        albumDetail = null;
        index = start;
        Song song = queue.get(index);
        if (title != null) title.setText(song.name);
        rebuildLists();
        syncNow();
        loadCurrent(song);
        saveSession();
    }

    private void seekBy(int delta) {
        if (!ready || player == null) return;
        int p = player.getCurrentPosition() + delta;
        if (p < 0) p = 0;
        int d = player.getDuration();
        if (d > 0 && p > d) p = d;
        player.seekTo(p);
        if (!position.isPressed()) position.setProgress(p);
        if (curTime != null) curTime.setText(fmt(p));
        saveSession();
    }

    private void showCollectionMenu(View anchor) {
        PopupMenu menu = new PopupMenu(this, anchor);
        menu.getMenu().add("Putar");
        menu.getMenu().add("Acak").setOnMenuItemClickListener(item -> {
            toggleShuffle();
            return true;
        });
        menu.getMenu().add("Lihat artis");
        menu.getMenu().add("Tutup");
        menu.show();
    }

    private View waveView() {
        GlyphView g = new GlyphView(this, GlyphView.WAVE, RED);
        g.setLayoutParams(new LinearLayout.LayoutParams(UiKit.dp(this, 18), UiKit.dp(this, 22)));
        return g;
    }

    private void addSection(View v) {
        contentFrame.addView(v, new FrameLayout.LayoutParams(-1, -1));
        sections.add(v);
        v.setVisibility(View.GONE);
    }

    private LinearLayout sectionBody(ScrollView sc) {
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(UiKit.dp(this, 20), UiKit.dp(this, 10), UiKit.dp(this, 20), UiKit.dp(this, 24));
        sc.addView(body, new ScrollView.LayoutParams(-1, -2));
        return body;
    }

    private ScrollView scrollSection() {
        ScrollView sc = new ScrollView(this);
        sc.setFillViewport(true);
        sc.setBackgroundColor(CANVAS);
        sc.setHorizontalScrollBarEnabled(false);
        return sc;
    }

    private LinearLayout plainSection() {
        LinearLayout s = new LinearLayout(this);
        s.setOrientation(LinearLayout.VERTICAL);
        s.setBackgroundColor(CANVAS);
        s.setPadding(UiKit.dp(this, 20), UiKit.dp(this, 10), UiKit.dp(this, 20), UiKit.dp(this, 16));
        return s;
    }

    private void detailHeader(LinearLayout parent, String heading, View.OnClickListener back) {
        FrameLayout bar = new FrameLayout(this);
        parent.addView(bar, new LinearLayout.LayoutParams(-1, UiKit.dp(this, 52)));
        FrameLayout backBtn = iconButton(GlyphView.CHEV_LEFT, TEXT, CONTROL, true, 48, 20, "Kembali", back);
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(UiKit.dp(this, 48), UiKit.dp(this, 48), Gravity.START | Gravity.CENTER_VERTICAL);
        blp.leftMargin = -UiKit.dp(this, 4);
        bar.addView(backBtn, blp);
        TextView t = UiKit.label(this, heading, 18, TEXT, 600);
        bar.addView(t, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
    }

    private LinearLayout detailHeaderWithRight(LinearLayout parent, String heading, View.OnClickListener back, View right) {
        FrameLayout bar = new FrameLayout(this);
        parent.addView(bar, new LinearLayout.LayoutParams(-1, UiKit.dp(this, 52)));
        FrameLayout backBtn = iconButton(GlyphView.CHEV_LEFT, TEXT, CONTROL, true, 48, 20, "Kembali", back);
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(UiKit.dp(this, 48), UiKit.dp(this, 48), Gravity.START | Gravity.CENTER_VERTICAL);
        blp.leftMargin = -UiKit.dp(this, 4);
        bar.addView(backBtn, blp);
        TextView t = UiKit.label(this, heading, 18, TEXT, 600);
        bar.addView(t, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        if (right != null) {
            FrameLayout.LayoutParams rlp = new FrameLayout.LayoutParams(UiKit.dp(this, 48), UiKit.dp(this, 48), Gravity.END | Gravity.CENTER_VERTICAL);
            rlp.rightMargin = -UiKit.dp(this, 2);
            bar.addView(right, rlp);
        }
        return null;
    }

    private void restyleChips(ArrayList<TextView> chips, int selected) {
        for (int i = 0; i < chips.size(); i++) {
            TextView c = chips.get(i);
            boolean on = i == selected;
            c.setBackground(on ? UiKit.rounded(this, RED, 11) : UiKit.roundedStroke(this, SURFACE, 11, LINE, 1));
            c.setTextColor(on ? 0xffffffff : TEXT);
        }
    }

    private void buildChips(LinearLayout parent, String[] labels, ArrayList<TextView> store, boolean mood) {
        for (int i = 0; i < labels.length; i++) {
            final int pos = i;
            TextView c = new TextView(this);
            c.setText(labels[i]);
            c.setTextSize(15);
            c.setTypeface(UiKit.font(600));
            c.setTextColor(TEXT);
            c.setIncludeFontPadding(false);
            c.setGravity(Gravity.CENTER);
            c.setSingleLine(true);
            c.setPadding(UiKit.dp(this, 16), 0, UiKit.dp(this, 16), 0);
            c.setOnClickListener(v -> {
                if (mood) moodSelected = pos;
                else searchFilterSelected = pos;
                restyleChips(store, pos);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, UiKit.dp(this, 40));
            lp.rightMargin = UiKit.dp(this, 10);
            parent.addView(c, lp);
            store.add(c);
        }
    }

    private void emptyState(LinearLayout parent, String heading, String msg) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.START);
        box.setPadding(0, UiKit.dp(this, 9), 0, 0);
        parent.addView(box, new LinearLayout.LayoutParams(-1, -2));
        TextView h = UiKit.label(this, heading, 23, TEXT, 700);
        box.addView(h, new LinearLayout.LayoutParams(-1, -2));
        TextView m = UiKit.label(this, msg, 14, SECONDARY, 400);
        m.setLineSpacing(0, 1.15f);
        m.setMaxLines(2);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(-1, -2);
        mlp.topMargin = UiKit.dp(this, 6);
        box.addView(m, mlp);
        LinearLayout actions = new LinearLayout(this);
        actions.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(-2, -2);
        alp.topMargin = UiKit.dp(this, 18);
        box.addView(actions, alp);
        TextView cari = pillLabel("Cari lagu", 15, 0xffffffff, 600, RED, false, 48, 22);
        cari.setOnClickListener(v -> showSection(S_SEARCH));
        actions.addView(cari);
        TextView buka = pillLabel("Buka file", 15, TEXT, 600, CONTROL, false, 48, 22);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-2, UiKit.dp(this, 48));
        blp.leftMargin = UiKit.dp(this, 12);
        buka.setLayoutParams(blp);
        buka.setOnClickListener(v -> openFile());
        actions.addView(buka);
    }

    private void headingRow(LinearLayout parent, String heading, String link, View.OnClickListener action) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        parent.addView(r, new LinearLayout.LayoutParams(-1, UiKit.dp(this, 48)));
        TextView h = UiKit.label(this, heading, 23, TEXT, 700);
        r.addView(h, new LinearLayout.LayoutParams(0, -2, 1));
        if (link != null && !link.isEmpty() && action != null) {
            LinearLayout linkBox = new LinearLayout(this);
            linkBox.setGravity(Gravity.CENTER_VERTICAL);
            linkBox.setPadding(UiKit.dp(this, 8), 0, 0, 0);
            linkBox.setContentDescription(link);
            TextView l = UiKit.label(this, link, 15, ACCENT, 500);
            linkBox.addView(l, new LinearLayout.LayoutParams(-2, -2));
            GlyphView chev = new GlyphView(this, GlyphView.CHEV_RIGHT, ACCENT);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(UiKit.dp(this, 14), UiKit.dp(this, 14));
            clp.leftMargin = UiKit.dp(this, 4);
            linkBox.addView(chev, clp);
            linkBox.setOnClickListener(action);
            linkBox.setClickable(true);
            linkBox.setFocusable(true);
            linkBox.setMinimumHeight(UiKit.dp(this, 48));
            r.addView(linkBox, new LinearLayout.LayoutParams(-2, UiKit.dp(this, 48)));
        }
    }

    private void countHeading(LinearLayout parent, String heading, String right) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, UiKit.dp(this, 16), 0, UiKit.dp(this, 8));
        parent.addView(r, new LinearLayout.LayoutParams(-1, -2));
        TextView h = UiKit.label(this, heading, 20, TEXT, 700);
        r.addView(h, new LinearLayout.LayoutParams(0, -2, 1));
        TextView c = UiKit.label(this, right, 13, SECONDARY, 500);
        r.addView(c, new LinearLayout.LayoutParams(-2, -2));
    }

    private void songRow(LinearLayout parent, int queueIndex, int number, boolean menu, boolean durationInArtist) {
        final int pos = queueIndex;
        Song song = queue.get(pos);
        final RowTarget target = new RowTarget(QUEUE_LIST_ID, queueRevision, song.entryId, pos);
        boolean active = pos == index;
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setMinimumHeight(UiKit.dp(this, 64));
        r.setPadding(0, UiKit.dp(this, 8), 0, UiKit.dp(this, 8));
        addSongNumber(r, number, active);
        TextView cover = UiKit.makeCover(this, 15);
        bindCover(cover, song, 10);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(UiKit.dp(this, 48), UiKit.dp(this, 48));
        clp.setMargins(number > 0 ? UiKit.dp(this, 8) : 0, 0, UiKit.dp(this, 12), 0);
        r.addView(cover, clp);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        r.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
        addSongTexts(col, song, active, durationInArtist);
        if (active) {
            LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(-2, -2);
            wlp.setMargins(0, 0, UiKit.dp(this, 10), 0);
            r.addView(waveView(), wlp);
        }
        if (!durationInArtist && !song.duration.isEmpty()) {
            TextView d = UiKit.label(this, song.duration, 13, active ? ACCENT : SECONDARY, 500);
            r.addView(d, new LinearLayout.LayoutParams(-2, -2));
        }
        if (menu) addSongMenuButton(r, song);
        r.setOnClickListener(v -> selectTarget(target));
        parent.addView(r, new LinearLayout.LayoutParams(-1, -2));
    }

    private void addSongNumber(LinearLayout r, int number, boolean active) {
        if (number <= 0) return;
        TextView n = UiKit.label(this, String.format(Locale.US, "%02d", number), 13, active ? ACCENT : MUTED, 500);
        n.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(UiKit.dp(this, 24), UiKit.dp(this, 48));
        r.addView(n, lp);
    }

    private void addSongTexts(LinearLayout col, Song song, boolean active, boolean durationInArtist) {
        TextView name = UiKit.label(this, song.name, 16, active ? ACCENT : TEXT, 600);
        name.setMaxLines(1);
        name.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(name, new LinearLayout.LayoutParams(-1, -2));
        String sub = artistLine(song);
        if (durationInArtist && !song.duration.isEmpty()) sub = sub + "  \u00b7  " + song.duration;
        TextView artist = UiKit.label(this, sub, 14, SECONDARY, 400);
        artist.setMaxLines(1);
        artist.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(-1, -2);
        alp.topMargin = UiKit.dp(this, 4);
        col.addView(artist, alp);
    }

    private void addSongMenuButton(LinearLayout r, Song song) {
        FrameLayout m = iconButton(GlyphView.DOTS, SECONDARY, 0, false, 40, 18, "Menu koleksi untuk " + song.name, v -> showCollectionMenu(v));
        r.addView(m, new LinearLayout.LayoutParams(UiKit.dp(this, 40), UiKit.dp(this, 48)));
    }

    private final class Holder {
        TextView number, cover, name, artist, duration;
        View wave, menu;
    }

    private final class SongRows extends ArrayAdapter<Song> {
        SongRows() {
            super(PlayerActivity.this, 0, searchResults);
        }
        @Override public View getView(int pos, View convertView, ViewGroup parent) {
            View r = convertView;
            Holder h;
            if (r == null || !(r.getTag() instanceof Holder)) {
                r = buildRow();
                h = (Holder) r.getTag();
            } else {
                h = (Holder) r.getTag();
            }
            Song song = searchResults.get(pos);
            Song cur = currentSong();
            boolean active = cur != null && cur.file == null && !song.id.isEmpty() && song.id.equals(cur.id);
            RowTarget target = new RowTarget(SEARCH_LIST_ID, searchRevision, 0, pos);
            h.name.setText(song.name);
            h.name.setTextColor(active ? ACCENT : TEXT);
            h.artist.setText(artistLine(song));
            if (h.cover != null) {
                h.cover.setText(UiKit.initials(song.name));
                h.cover.setBackground(UiKit.coverBg(PlayerActivity.this, song.name));
            }
            if (h.number != null) {
                h.number.setText(String.format(Locale.US, "%02d", pos + 1));
                h.number.setTextColor(active ? ACCENT : SECONDARY);
            }
            if (h.wave != null) h.wave.setVisibility(active ? View.VISIBLE : View.GONE);
            if (h.duration != null) {
                h.duration.setText(song.duration);
                h.duration.setVisibility(song.duration.isEmpty() ? View.GONE : View.VISIBLE);
                h.duration.setTextColor(active ? ACCENT : SECONDARY);
            }
            if (h.menu != null) {
                h.menu.setContentDescription("Menu hasil untuk " + song.name);
                h.menu.setOnClickListener(v -> showSearchMenu(v, target));
            }
            final View row = r;
            row.setOnClickListener(v -> playSearchResult(target));
            row.setBackground(active ? UiKit.rounded(PlayerActivity.this, 0xff2b2126, 14) : null);
            return row;
        }
        private View buildRow() {
            LinearLayout r = new LinearLayout(PlayerActivity.this);
            r.setOrientation(LinearLayout.HORIZONTAL);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setMinimumHeight(UiKit.dp(PlayerActivity.this, 64));
            r.setPadding(UiKit.dp(PlayerActivity.this, 10), UiKit.dp(PlayerActivity.this, 8), UiKit.dp(PlayerActivity.this, 10), UiKit.dp(PlayerActivity.this, 8));
            Holder h = new Holder();
            TextView cover = UiKit.makeCover(PlayerActivity.this, 15);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(UiKit.dp(PlayerActivity.this, 48), UiKit.dp(PlayerActivity.this, 48));
            clp.setMargins(0, 0, UiKit.dp(PlayerActivity.this, 12), 0);
            r.addView(cover, clp);
            h.cover = cover;
            LinearLayout col = new LinearLayout(PlayerActivity.this);
            col.setOrientation(LinearLayout.VERTICAL);
            r.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
            TextView name = new TextView(PlayerActivity.this);
            name.setTextSize(16);
            name.setTypeface(Typeface.DEFAULT_BOLD);
            name.setMaxLines(1);
            name.setEllipsize(TextUtils.TruncateAt.END);
            col.addView(name, new LinearLayout.LayoutParams(-1, -2));
            h.name = name;
            TextView artist = new TextView(PlayerActivity.this);
            artist.setTextSize(14);
            artist.setMaxLines(1);
            artist.setEllipsize(TextUtils.TruncateAt.END);
            col.addView(artist, new LinearLayout.LayoutParams(-1, -2));
            h.artist = artist;
            View wave = waveView();
            LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(-2, -2);
            wlp.setMargins(0, 0, UiKit.dp(PlayerActivity.this, 10), 0);
            r.addView(wave, wlp);
            h.wave = wave;
            TextView duration = new TextView(PlayerActivity.this);
            duration.setTextSize(13);
            r.addView(duration, new LinearLayout.LayoutParams(-2, -2));
            h.duration = duration;
            FrameLayout menu = iconButton(GlyphView.DOTS, SECONDARY, 0, false, 40, 18, "Menu hasil", null);
            r.addView(menu, new LinearLayout.LayoutParams(UiKit.dp(PlayerActivity.this, 40), UiKit.dp(PlayerActivity.this, 48)));
            h.menu = menu;
            r.setTag(h);
            return r;
        }
    }

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        if (Catalog.next(0, 1, false) != -1) throw new IllegalStateException("Blood ABI mismatch");
        audio = getSystemService(AudioManager.class);
        focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setOnAudioFocusChangeListener(change -> { if (change < 0) pause(); }).build();
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable glow = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            new int[]{0x7a671323, 0x5c41111d, 0x000e0e0e});
        glow.setShape(GradientDrawable.RECTANGLE);
        LayerDrawable layers = new LayerDrawable(new Drawable[]{ new ColorDrawable(CANVAS), glow });
        layers.setLayerHeight(1, UiKit.dp(this, 360));
        layers.setLayerGravity(1, Gravity.TOP);
        root.setBackground(layers);
        root.setPadding(0, UiKit.dp(this, 56), 0, UiKit.dp(this, 24));
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            root.setOnApplyWindowInsetsListener((v, insets) -> {
                android.graphics.Insets safe = insets.getInsets(WindowInsets.Type.systemBars()
                    | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                v.setPadding(safe.left, Math.max(UiKit.dp(this, 56), safe.top), safe.right,
                    Math.max(safe.bottom, UiKit.dp(this, 0)));
                return insets;
            });
        }
        contentFrame = new FrameLayout(this);
        root.addView(contentFrame, new LinearLayout.LayoutParams(-1, 0, 1));
        buildHome();
        buildSearch();
        buildLibrary();
        buildDevice();
        buildRecent();
        buildLiked();
        buildArtist();
        buildAlbum();
        buildPlaylist();
        buildSettings();
        buildRecap();
        buildPlayer();
        buildQueue();
        buildLyrics();
        miniPlayer = buildMiniPlayer();
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(-1, UiKit.dp(this, 64));
        mlp.setMargins(UiKit.dp(this, 16), UiKit.dp(this, 4), UiKit.dp(this, 16), UiKit.dp(this, 10));
        root.addView(miniPlayer, mlp);
        tabBar = buildTabBar();
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-1, UiKit.dp(this, 66));
        tlp.setMargins(UiKit.dp(this, 16), 0, UiKit.dp(this, 16), UiKit.dp(this, 2));
        root.addView(tabBar, tlp);
        setContentView(root);
        searchHistory.clear();
        searchHistory.addAll(loadSearchHistory(this, PROFILE_GUEST));
        updateSearchSuggestions();
        restoreSession();
        rebuildLists();
        syncNow();
        showSection(lastTab);
    }

    private void buildHome() {
        ScrollView sc = scrollSection();
        sc.setBackgroundColor(android.graphics.Color.TRANSPARENT);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(UiKit.dp(this, 20), UiKit.dp(this, 8), UiKit.dp(this, 20), UiKit.dp(this, 18));
        sc.addView(body, new ScrollView.LayoutParams(-1, -2));
        LinearLayout brand = new LinearLayout(this);
        brand.setGravity(Gravity.CENTER_VERTICAL);
        body.addView(brand, new LinearLayout.LayoutParams(-1, UiKit.dp(this, 48)));
        GlyphView logo = new GlyphView(this, GlyphView.LOGO, RED);
        brand.addView(logo, new LinearLayout.LayoutParams(UiKit.dp(this, 34), UiKit.dp(this, 36)));
        TextView name = UiKit.label(this, "BloodWave", 24, TEXT, 600);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(0, -2, 1);
        nlp.leftMargin = UiKit.dp(this, 12);
        brand.addView(name, nlp);
        FrameLayout search = iconButton(GlyphView.SEARCH, TEXT, CONTROL, true, 48, 20, "Cari", v -> showSection(S_SEARCH));
        brand.addView(search, new LinearLayout.LayoutParams(UiKit.dp(this, 48), UiKit.dp(this, 48)));
        View gap1 = new View(this);
        body.addView(gap1, new LinearLayout.LayoutParams(-1, UiKit.dp(this, 6)));
        HorizontalScrollView moodScroll = new HorizontalScrollView(this);
        moodScroll.setHorizontalScrollBarEnabled(false);
        body.addView(moodScroll, new LinearLayout.LayoutParams(-1, UiKit.dp(this, 48)));
        LinearLayout moodRow = new LinearLayout(this);
        moodRow.setOrientation(LinearLayout.HORIZONTAL);
        moodRow.setGravity(Gravity.CENTER_VERTICAL);
        moodScroll.addView(moodRow, new HorizontalScrollView.LayoutParams(-2, UiKit.dp(this, 48)));
        buildMoodChips(moodRow);
        View gap2 = new View(this);
        body.addView(gap2, new LinearLayout.LayoutParams(-1, UiKit.dp(this, 9)));
        homeDyn = new LinearLayout(this);
        homeDyn.setOrientation(LinearLayout.VERTICAL);
        body.addView(homeDyn, new LinearLayout.LayoutParams(-1, -2));
        addSection(sc);
    }

    private void buildMoodChips(LinearLayout row) {
        String[] labels = {"Semua", "Senja akustik", "Fokus", "Jazz malam", "Indie lokal"};
        int[] widths = {86, 152, 102, 136, 132};
        int[] kinds = {0, GlyphView.SUNSET, GlyphView.HEADPHONES, GlyphView.MOON, GlyphView.MIC};
        for (int i = 0; i < labels.length; i++) {
            final int pos = i;
            LinearLayout chip = new LinearLayout(this);
            chip.setOrientation(LinearLayout.HORIZONTAL);
            if (i == 0) {
                chip.setGravity(Gravity.CENTER);
                TextView t = UiKit.label(this, labels[i], 15, TEXT, 600);
                t.setSingleLine(true);
                chip.addView(t, new LinearLayout.LayoutParams(-2, -2));
            } else {
                chip.setGravity(Gravity.CENTER_VERTICAL);
                chip.setPadding(UiKit.dp(this, 14), 0, 0, 0);
                GlyphView ic = new GlyphView(this, kinds[i], ACCENT);
                LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(UiKit.dp(this, 20), UiKit.dp(this, 20));
                chip.addView(ic, ilp);
                TextView t = UiKit.label(this, labels[i], 15, TEXT, 600);
                t.setSingleLine(true);
                LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-2, -2);
                tlp.leftMargin = UiKit.dp(this, 4);
                chip.addView(t, tlp);
                moodIcons.add(ic);
            }
            chip.setOnClickListener(v -> {
                moodSelected = pos;
                restyleMoods();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(UiKit.dp(this, widths[i]), UiKit.dp(this, 40));
            lp.rightMargin = UiKit.dp(this, 10);
            row.addView(chip, lp);
            moodChips.add(chip);
        }
        restyleMoods();
    }

    private void restyleMoods() {
        for (int i = 0; i < moodChips.size(); i++) {
            LinearLayout chip = moodChips.get(i);
            boolean on = i == moodSelected;
            chip.setBackground(on ? UiKit.rounded(this, RED, 11)
                : UiKit.roundedStroke(this, SURFACE, 11, LINE, 1));
            for (int k = 0; k < chip.getChildCount(); k++) {
                View child = chip.getChildAt(k);
                if (child instanceof GlyphView) ((GlyphView) child).setGlyphColor(on ? TEXT : ACCENT);
                else if (child instanceof TextView) ((TextView) child).setTextColor(TEXT);
            }
        }
    }

    private void buildSearch() {
        LinearLayout s = new LinearLayout(this);
        s.setOrientation(LinearLayout.VERTICAL);
        s.setBackgroundColor(CANVAS);
        s.setPadding(UiKit.dp(this, 20), UiKit.dp(this, 13), UiKit.dp(this, 20), UiKit.dp(this, 16));
        TextView heading = UiKit.label(this, "Cari", 34, TEXT, 700);
        heading.setLayoutParams(new LinearLayout.LayoutParams(-1, UiKit.dp(this, 38)));
        heading.setGravity(Gravity.CENTER_VERTICAL);
        s.addView(heading);
        buildSearchBar(s);
        buildSearchHistoryBox(s);
        buildSearchFilters(s);
        searchStatus = UiKit.label(this, "", 14, SECONDARY, 400);
        LinearLayout.LayoutParams stlp = new LinearLayout.LayoutParams(-1, -2);
        stlp.topMargin = UiKit.dp(this, 8);
        s.addView(searchStatus, stlp);
        searchStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        searchHeading = UiKit.label(this, "Hasil pencarian", 20, TEXT, 700);
        LinearLayout.LayoutParams shlp = new LinearLayout.LayoutParams(-1, -2);
        shlp.topMargin = UiKit.dp(this, 12);
        shlp.bottomMargin = UiKit.dp(this, 6);
        s.addView(searchHeading, shlp);
        buildSearchResults(s);
        addSection(s);
    }

    private void buildSearchBar(LinearLayout s) {
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, UiKit.dp(this, 48));
        blp.topMargin = UiKit.dp(this, 27);
        s.addView(bar, blp);
        LinearLayout fieldBox = new LinearLayout(this);
        fieldBox.setOrientation(LinearLayout.HORIZONTAL);
        fieldBox.setGravity(Gravity.CENTER_VERTICAL);
        fieldBox.setBackground(STROKE_CONTROL());
        bar.addView(fieldBox, new LinearLayout.LayoutParams(0, UiKit.dp(this, 48), 1));
        GlyphView searchIcon = new GlyphView(this, GlyphView.SEARCH, SECONDARY);
        LinearLayout.LayoutParams silp = new LinearLayout.LayoutParams(UiKit.dp(this, 20), UiKit.dp(this, 20));
        silp.leftMargin = UiKit.dp(this, 18);
        fieldBox.addView(searchIcon, silp);
        query = new EditText(this);
        query.setSingleLine();
        query.setHint("Cari lagu, artis, atau album");
        query.setHintTextColor(SECONDARY);
        query.setTextColor(TEXT);
        query.setTextSize(16);
        query.setBackground(null);
        query.setPadding(UiKit.dp(this, 12), 0, UiKit.dp(this, 8), 0);
        query.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        query.setOnEditorActionListener((v, id, event) -> { search(); return true; });
        query.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                showHistorySuggestions = true;
                updateSearchSuggestions();
            }
            @Override public void afterTextChanged(Editable s) { }
        });
        query.setOnFocusChangeListener((v, hasFocus) -> {
            if (hasFocus) {
                showHistorySuggestions = true;
                updateSearchSuggestions();
            }
        });
        fieldBox.addView(query, new LinearLayout.LayoutParams(0, UiKit.dp(this, 48), 1));
        TextView cari = pillLabel("Cari", 15, 0xffffffff, 600, RED, false, 48, 0);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(UiKit.dp(this, 72), UiKit.dp(this, 48));
        clp.leftMargin = UiKit.dp(this, 8);
        cari.setLayoutParams(clp);
        cari.setOnClickListener(v -> search());
        bar.addView(cari);
    }

    private GradientDrawable STROKE_CONTROL() {
        return UiKit.pillStroke(this, CONTROL, LINE, 1);
    }

    private void buildSearchHistoryBox(LinearLayout s) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        searchHistoryBox = box;
        s.addView(box, new LinearLayout.LayoutParams(-1, -2));
    }

    private void updateSearchSuggestions() {
        if (searchHistoryBox == null) return;
        searchHistoryBox.removeAllViews();
        if (!showHistorySuggestions) return;
        String prefix = query == null ? "" : query.getText().toString().trim().toLowerCase(Locale.ROOT);
        ArrayList<String> shown = new ArrayList<>();
        for (String item : searchHistory) {
            if (prefix.isEmpty() || item.toLowerCase(Locale.ROOT).startsWith(prefix)) shown.add(item);
            if (shown.size() >= 6) break;
        }
        if (shown.isEmpty()) return;
        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(-1, UiKit.dp(this, 48));
        hlp.topMargin = UiKit.dp(this, 8);
        searchHistoryBox.addView(header, hlp);
        TextView title = UiKit.label(this, prefix.isEmpty() ? "Pencarian terakhir" : "Saran pencarian", 13, SECONDARY, 600);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        TextView clear = pillLabel("Hapus riwayat", 12, ACCENT, 600, CONTROL, true, 40, 10);
        clear.setTag("search.history.clear");
        clear.setContentDescription("Hapus riwayat pencarian");
        clear.setOnClickListener(v -> {
            searchHistory.clear();
            deleteSearchHistoryFile(this, PROFILE_GUEST);
            updateSearchSuggestions();
        });
        header.addView(clear);
        for (String item : shown) {
            TextView row = UiKit.label(this, item, 15, TEXT, 500);
            row.setSingleLine(true);
            row.setEllipsize(TextUtils.TruncateAt.END);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(UiKit.dp(this, 44));
            row.setPadding(UiKit.dp(this, 12), 0, UiKit.dp(this, 12), 0);
            row.setBackground(UiKit.rounded(this, CONTROL, 12));
            row.setClickable(true);
            row.setFocusable(true);
            row.setContentDescription("Cari " + item);
            row.setOnClickListener(v -> {
                query.setText(item);
                query.setSelection(item.length());
                search();
            });
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, UiKit.dp(this, 44));
            rlp.topMargin = UiKit.dp(this, 6);
            searchHistoryBox.addView(row, rlp);
        }
    }

    private void buildSearchFilters(LinearLayout s) {
        HorizontalScrollView filterScroll = new HorizontalScrollView(this);
        filterScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(-1, UiKit.dp(this, 48));
        flp.topMargin = UiKit.dp(this, 14);
        s.addView(filterScroll, flp);
        LinearLayout filterRow = new LinearLayout(this);
        filterRow.setOrientation(LinearLayout.HORIZONTAL);
        filterScroll.addView(filterRow, new HorizontalScrollView.LayoutParams(-2, UiKit.dp(this, 48)));
        String[] labels = SEARCH_FILTERS;
        int[] widths = {64, 54, 58, 64, 56, 72, 78, 72};
        for (int i = 0; i < labels.length; i++) {
            final int pos = i;
            LinearLayout tab = new LinearLayout(this);
            tab.setOrientation(LinearLayout.VERTICAL);
            tab.setGravity(Gravity.CENTER_HORIZONTAL);
            tab.setClickable(true);
            TextView t = UiKit.label(this, labels[i], 14, i == 0 ? ACCENT : SECONDARY, i == 0 ? 700 : 500);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-2, UiKit.dp(this, 17));
            tlp.topMargin = UiKit.dp(this, 14);
            tab.addView(t, tlp);
            View line = new View(this);
            line.setBackground(UiKit.rounded(this, ACCENT, 2));
            LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(UiKit.dp(this, Math.max(24, widths[i] - 16)), UiKit.dp(this, 3));
            llp.topMargin = UiKit.dp(this, 14);
            tab.addView(line, llp);
            line.setVisibility(i == 0 ? View.VISIBLE : View.INVISIBLE);
            final TextView labelView = t;
            final View lineView = line;
            tab.setOnClickListener(v -> {
                searchFilterSelected = pos;
                for (int k = 0; k < filterRow.getChildCount(); k++) {
                    LinearLayout child = (LinearLayout) filterRow.getChildAt(k);
                    TextView ct = (TextView) child.getChildAt(0);
                    View cl = child.getChildAt(1);
                    boolean on = k == pos;
                    ct.setTextColor(on ? ACCENT : SECONDARY);
                    ct.setTypeface(UiKit.font(on ? 700 : 500));
                    cl.setVisibility(on ? View.VISIBLE : View.INVISIBLE);
                }
                applySearchFilter(true);
            });
            LinearLayout.LayoutParams tabLp = new LinearLayout.LayoutParams(UiKit.dp(this, widths[i]), UiKit.dp(this, 48));
            filterRow.addView(tab, tabLp);
        }
        View divider = new View(this);
        divider.setBackgroundColor(LINE);
        s.addView(divider, new LinearLayout.LayoutParams(-1, 1));
    }

    private void buildSearchResults(LinearLayout s) {
        ListView list = new ListView(this);
        searchRows = new SongRows();
        list.setAdapter(searchRows);
        list.setDivider(null);
        list.setBackgroundColor(CANVAS);
        s.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout emptyBox = buildSearchEmptyBox();
        s.addView(emptyBox, new LinearLayout.LayoutParams(-1, -2));
        list.setEmptyView(emptyBox);
    }

    private LinearLayout buildSearchEmptyBox() {
        LinearLayout emptyBox = new LinearLayout(this);
        emptyBox.setOrientation(LinearLayout.VERTICAL);
        emptyBox.setGravity(Gravity.START);
        emptyBox.setPadding(0, UiKit.dp(this, 32), 0, 0);
        TextView eh = UiKit.tv(this, emptyBox, "Tidak ada hasil", 23, TEXT);
        eh.setTypeface(Typeface.DEFAULT_BOLD);
        eh.setGravity(Gravity.START);
        TextView em = UiKit.tv(this, emptyBox, "Periksa ejaan atau coba kata kunci lain.", 14, SECONDARY);
        em.setGravity(Gravity.START);
        em.setPadding(0, UiKit.dp(this, 4), 0, 0);
        LinearLayout actions = new LinearLayout(this);
        actions.setGravity(Gravity.CENTER_VERTICAL);
        actions.setPadding(0, UiKit.dp(this, 16), 0, 0);
        emptyBox.addView(actions, new LinearLayout.LayoutParams(-2, -2));
        Button focusBtn = new Button(this);
        focusBtn.setText("Cari lagu");
        focusBtn.setTextColor(0xffffffff);
        focusBtn.setAllCaps(false);
        focusBtn.setBackground(UiKit.rounded(this, RED, 26));
        focusBtn.setOnClickListener(v -> {
            query.requestFocus();
            InputMethodManager imm = getSystemService(InputMethodManager.class);
            if (imm != null) imm.showSoftInput(query, 0);
        });
        actions.addView(focusBtn, new LinearLayout.LayoutParams(-2, UiKit.dp(this, 52)));
        Button bukaBtn = new Button(this);
        bukaBtn.setText("Buka file");
        bukaBtn.setTextColor(TEXT);
        bukaBtn.setAllCaps(false);
        bukaBtn.setBackground(UiKit.rounded(this, CONTROL, 26));
        bukaBtn.setOnClickListener(v -> openFile());
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(-2, UiKit.dp(this, 52));
        alp.setMargins(UiKit.dp(this, 12), 0, 0, 0);
        actions.addView(bukaBtn, alp);
        return emptyBox;
    }

    private TextView libEntry(LinearLayout card, int iconKind, String label, View.OnClickListener action) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(UiKit.dp(this, 20), 0, UiKit.dp(this, 16), 0);
        r.setOnClickListener(action);
        card.addView(r, new LinearLayout.LayoutParams(-1, UiKit.dp(this, 72)));
        GlyphView ic = new GlyphView(this, iconKind, ACCENT);
        r.addView(ic, new LinearLayout.LayoutParams(UiKit.dp(this, 22), UiKit.dp(this, 22)));
        TextView lb = UiKit.label(this, label, 16, TEXT, 500);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(0, -2, 1);
        llp.leftMargin = UiKit.dp(this, 16);
        r.addView(lb, llp);
        TextView right = UiKit.label(this, "", 13, SECONDARY, 400);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-2, -2);
        rlp.rightMargin = UiKit.dp(this, 8);
        r.addView(right, rlp);
        GlyphView chev = new GlyphView(this, GlyphView.CHEV_RIGHT, SECONDARY);
        r.addView(chev, new LinearLayout.LayoutParams(UiKit.dp(this, 16), UiKit.dp(this, 16)));
        return right;
    }

    private void divider(LinearLayout parent) {
        View d = new View(this);
        d.setBackgroundColor(LINE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, 1);
        lp.leftMargin = UiKit.dp(this, 20);
        lp.rightMargin = UiKit.dp(this, 20);
        parent.addView(d, lp);
    }

    private void buildLibrary() {
        ScrollView sc = scrollSection();
        sc.setBackgroundColor(android.graphics.Color.TRANSPARENT);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(UiKit.dp(this, 20), UiKit.dp(this, 13), UiKit.dp(this, 20), UiKit.dp(this, 18));
        sc.addView(body, new ScrollView.LayoutParams(-1, -2));
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        body.addView(head, new LinearLayout.LayoutParams(-1, UiKit.dp(this, 48)));
        TextView h = UiKit.label(this, "Pustaka", 34, TEXT, 700);
        head.addView(h, new LinearLayout.LayoutParams(0, -2, 1));
        FrameLayout searchBtn = iconButton(GlyphView.SEARCH, TEXT, CONTROL, true, 48, 20, "Cari", v -> showSection(S_SEARCH));
        head.addView(searchBtn, new LinearLayout.LayoutParams(UiKit.dp(this, 48), UiKit.dp(this, 48)));
        LinearLayout recap = new LinearLayout(this);
        recap.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable rg = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{0xff7a1b2e, 0xff4a1626});
        rg.setCornerRadius(UiKit.dp(this, 22));
        recap.setBackground(rg);
        recap.setPadding(UiKit.dp(this, 20), UiKit.dp(this, 20), UiKit.dp(this, 20), UiKit.dp(this, 18));
        recap.setOnClickListener(v -> showSection(S_RECAP));
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, UiKit.dp(this, 155));
        rlp.topMargin = UiKit.dp(this, 18);
        body.addView(recap, rlp);
        TextView rt = UiKit.label(this, "Rekap 2026", 24, 0xffffffff, 700);
        recap.addView(rt, new LinearLayout.LayoutParams(-1, -2));
        TextView rs = UiKit.label(this, "Musikmu tahun ini", 14, TEXT, 400);
        LinearLayout.LayoutParams rslp = new LinearLayout.LayoutParams(-1, -2);
        rslp.topMargin = UiKit.dp(this, 6);
        recap.addView(rs, rslp);
        Space fill = new Space(this);
        recap.addView(fill, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout recapRow = new LinearLayout(this);
        recapRow.setGravity(Gravity.CENTER_VERTICAL);
        recap.addView(recapRow, new LinearLayout.LayoutParams(-1, UiKit.dp(this, 24)));
        recapCardSub = UiKit.label(this, "", 13, 0xffeeccd2, 400);
        recapRow.addView(recapCardSub, new LinearLayout.LayoutParams(0, -2, 1));
        GlyphView rchev = new GlyphView(this, GlyphView.CHEV_RIGHT, TEXT);
        recapRow.addView(rchev, new LinearLayout.LayoutParams(UiKit.dp(this, 18), UiKit.dp(this, 18)));
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(UiKit.rounded(this, SURFACE, 20));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, UiKit.dp(this, 288));
        clp.topMargin = UiKit.dp(this, 19);
        body.addView(card, clp);
        libLikedRight = libEntry(card, GlyphView.HEART, "Lagu Disukai", v -> showSection(S_LIKED));
        divider(card);
        libPlaylistRight = libEntry(card, GlyphView.PLAYLIST, "Playlist", v -> showSection(S_PLAYLIST));
        divider(card);
        libDeviceRight = libEntry(card, GlyphView.DEVICE, "Lagu di Perangkat", v -> showSection(S_DEVICE));
        divider(card);
        libRecentRight = libEntry(card, GlyphView.RECENT, "Baru Diputar", v -> showSection(S_RECENT));
        LinearLayout settingsCard = new LinearLayout(this);
        settingsCard.setOrientation(LinearLayout.VERTICAL);
        settingsCard.setBackground(UiKit.rounded(this, SURFACE, 20));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, UiKit.dp(this, 72));
        slp.topMargin = UiKit.dp(this, 20);
        body.addView(settingsCard, slp);
        libEntry(settingsCard, GlyphView.SETTINGS, "Pengaturan", v -> showSection(S_SETTINGS));
        addSection(sc);
    }

    private void buildDevice() {
        ScrollView sc = scrollSection();
        LinearLayout body = sectionBody(sc);
        detailHeader(body, "Lagu di Perangkat", v -> showSection(S_LIBRARY));
        TextView h = UiKit.tv(this, body, "File audio", 22, TEXT);
        h.setTypeface(Typeface.DEFAULT_BOLD);
        h.setPadding(0, UiKit.dp(this, 16), 0, 0);
        UiKit.tv(this, body, "Pilih file MP3, M4A, atau WAV.", 15, SECONDARY).setPadding(0, UiKit.dp(this, 6), 0, 0);
        Button buka = new Button(this);
        buka.setText("Buka file");
        buka.setTextSize(15);
        buka.setTextColor(TEXT);
        buka.setAllCaps(false);
        buka.setBackground(UiKit.rounded(this, CONTROL, 24));
        buka.setPadding(UiKit.dp(this, 20), 0, UiKit.dp(this, 20), 0);
        buka.setOnClickListener(v -> openFile());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, UiKit.dp(this, 48));
        lp.setMargins(0, UiKit.dp(this, 14), 0, 0);
        body.addView(buka, lp);
        deviceDyn = new LinearLayout(this);
        deviceDyn.setOrientation(LinearLayout.VERTICAL);
        body.addView(deviceDyn, new LinearLayout.LayoutParams(-1, -2));
        addSection(sc);
    }

    private void buildRecent() {
        ScrollView sc = scrollSection();
        LinearLayout body = sectionBody(sc);
        detailHeader(body, "Baru Diputar", v -> showSection(S_LIBRARY));
        recentDyn = new LinearLayout(this);
        recentDyn.setOrientation(LinearLayout.VERTICAL);
        body.addView(recentDyn, new LinearLayout.LayoutParams(-1, -2));
        addSection(sc);
    }

    private void buildLiked() {
        ScrollView sc = scrollSection();
        LinearLayout body = sectionBody(sc);
        detailHeader(body, "Lagu Disukai", v -> showSection(S_LIBRARY));
        likedDyn = new LinearLayout(this);
        likedDyn.setOrientation(LinearLayout.VERTICAL);
        body.addView(likedDyn, new LinearLayout.LayoutParams(-1, -2));
        addSection(sc);
    }

    private void buildArtist() {
        ScrollView sc = scrollSection();
        LinearLayout body = sectionBody(sc);
        detailHeader(body, "Artis", v -> {
            if (artistDetail != null) { artistDetail = null; rebuildArtists(); }
            else showSection(S_LIBRARY);
        });
        artistDyn = new LinearLayout(this);
        artistDyn.setOrientation(LinearLayout.VERTICAL);
        body.addView(artistDyn, new LinearLayout.LayoutParams(-1, -2));
        addSection(sc);
    }

    private void buildAlbum() {
        ScrollView sc = scrollSection();
        LinearLayout body = sectionBody(sc);
        detailHeader(body, "Album", v -> {
            if (albumDetail != null) { albumDetail = null; rebuildAlbums(); }
            else showSection(S_LIBRARY);
        });
        albumDyn = new LinearLayout(this);
        albumDyn.setOrientation(LinearLayout.VERTICAL);
        body.addView(albumDyn, new LinearLayout.LayoutParams(-1, -2));
        addSection(sc);
    }

    private void buildPlaylist() {
        ScrollView sc = scrollSection();
        LinearLayout body = sectionBody(sc);
        detailHeader(body, "Playlist", v -> showSection(S_LIBRARY));
        playlistDyn = new LinearLayout(this);
        playlistDyn.setOrientation(LinearLayout.VERTICAL);
        body.addView(playlistDyn, new LinearLayout.LayoutParams(-1, -2));
        addSection(sc);
    }

    private LinearLayout settingsCard(LinearLayout body, String heading) {
        TextView h = UiKit.tv(this, body, heading, 18, TEXT);
        h.setTypeface(Typeface.DEFAULT_BOLD);
        h.setPadding(0, UiKit.dp(this, 20), 0, UiKit.dp(this, 10));
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(UiKit.rounded(this, SURFACE, 16));
        card.setPadding(UiKit.dp(this, 16), UiKit.dp(this, 8), UiKit.dp(this, 16), UiKit.dp(this, 8));
        body.addView(card, new LinearLayout.LayoutParams(-1, -2));
        return card;
    }

    private void switchRow(LinearLayout card, String labelText, boolean checked) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        card.addView(r, new LinearLayout.LayoutParams(-1, UiKit.dp(this, 56)));
        TextView lb = new TextView(this);
        lb.setText(labelText);
        lb.setTextSize(16);
        lb.setTextColor(TEXT);
        r.addView(lb, new LinearLayout.LayoutParams(0, -2, 1));
        Switch sw = new Switch(this);
        sw.setChecked(checked);
        sw.setTextColor(TEXT);
        r.addView(sw, new LinearLayout.LayoutParams(-2, -2));
    }

    private void buildSettings() {
        ScrollView sc = scrollSection();
        LinearLayout body = sectionBody(sc);
        detailHeader(body, "Pengaturan", v -> showSection(S_LIBRARY));
        LinearLayout playback = settingsCard(body, "Pemutaran");
        switchRow(playback, "Putar otomatis", true);
        switchRow(playback, "Samakan volume", true);
        switchRow(playback, "Transisi lagu", false);
        LinearLayout display = settingsCard(body, "Tampilan");
        LinearLayout theme = new LinearLayout(this);
        theme.setGravity(Gravity.CENTER_VERTICAL);
        display.addView(theme, new LinearLayout.LayoutParams(-1, UiKit.dp(this, 56)));
        TextView tl = new TextView(this);
        tl.setText("Tema");
        tl.setTextSize(16);
        tl.setTextColor(TEXT);
        theme.addView(tl, new LinearLayout.LayoutParams(0, -2, 1));
        TextView tr = new TextView(this);
        tr.setText("Gelap");
        tr.setTextSize(14);
        tr.setTextColor(SECONDARY);
        theme.addView(tr, new LinearLayout.LayoutParams(-2, -2));
        switchRow(display, "Lirik besar", false);
        LinearLayout privacy = settingsCard(body, "Privasi");
        switchRow(privacy, "Simpan riwayat", true);
        switchRow(privacy, "Rekap tahunan", true);
        addSection(sc);
    }

    private void buildRecap() {
        ScrollView sc = scrollSection();
        LinearLayout body = sectionBody(sc);
        detailHeader(body, "Rekap 2026", v -> showSection(S_LIBRARY));
        recapDyn = new LinearLayout(this);
        recapDyn.setOrientation(LinearLayout.VERTICAL);
        body.addView(recapDyn, new LinearLayout.LayoutParams(-1, -2));
        addSection(sc);
    }

    private void buildPlayer() {
        ScrollView sc = new ScrollView(this);
        sc.setFillViewport(true);
        sc.setVerticalScrollBarEnabled(false);
        sc.setBackgroundColor(CANVAS);
        sc.setBackground(playerGradient());
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        sc.addView(body, new ScrollView.LayoutParams(-1, -2));
        View handle = new View(this);
        handle.setBackground(UiKit.rounded(this, 0xffffffff, 3));
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(UiKit.dp(this, 48), Math.max(1, UiKit.dp(this, 5)));
        hlp.topMargin = UiKit.dp(this, 7);
        hlp.gravity = Gravity.CENTER_HORIZONTAL;
        body.addView(handle, hlp);

        FrameLayout header = new FrameLayout(this);
        LinearLayout.LayoutParams hrlp = new LinearLayout.LayoutParams(-1, UiKit.dp(this, 48));
        hrlp.topMargin = UiKit.dp(this, 6);
        hrlp.leftMargin = UiKit.dp(this, 17);
        hrlp.rightMargin = UiKit.dp(this, 17);
        body.addView(header, hrlp);
        FrameLayout down = iconButton(GlyphView.CHEV_DOWN, TEXT, CONTROL, true, 48, 18, "Tutup pemutar", v -> showSection(lastTab));
        FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(UiKit.dp(this, 48), UiKit.dp(this, 48), Gravity.START | Gravity.CENTER_VERTICAL);
        header.addView(down, dlp);
        TextView heading = UiKit.label(this, "Pemutar", 17, TEXT, 600);
        FrameLayout.LayoutParams hdlp = new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER);
        header.addView(heading, hdlp);
        FrameLayout lyricsBtn = iconButton(GlyphView.LYRICS, TEXT, CONTROL, true, 48, 21, "Lirik", v -> showSection(S_LYRICS));
        FrameLayout.LayoutParams llp = new FrameLayout.LayoutParams(UiKit.dp(this, 48), UiKit.dp(this, 48), Gravity.END | Gravity.CENTER_VERTICAL);
        llp.rightMargin = UiKit.dp(this, 56);
        header.addView(lyricsBtn, llp);
        FrameLayout queueBtn = iconButton(GlyphView.QUEUE, TEXT, CONTROL, true, 48, 21, "Antrean", v -> showSection(S_QUEUE));
        FrameLayout.LayoutParams qlp = new FrameLayout.LayoutParams(UiKit.dp(this, 48), UiKit.dp(this, 48), Gravity.END | Gravity.CENTER_VERTICAL);
        header.addView(queueBtn, qlp);

        int screenW = getResources().getDisplayMetrics().widthPixels;
        int coverSize = screenW - UiKit.dp(this, 64);
        playerCover = UiKit.makeCover(this, 64);
        bindCover(playerCover, null, 22);
        LinearLayout.LayoutParams cvlp = new LinearLayout.LayoutParams(coverSize, coverSize);
        cvlp.topMargin = UiKit.dp(this, 18);
        cvlp.leftMargin = UiKit.dp(this, 32);
        cvlp.rightMargin = UiKit.dp(this, 32);
        body.addView(playerCover, cvlp);

        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams trlp = new LinearLayout.LayoutParams(-1, -2);
        trlp.topMargin = UiKit.dp(this, 25);
        trlp.leftMargin = UiKit.dp(this, 28);
        trlp.rightMargin = UiKit.dp(this, 28);
        body.addView(titleRow, trlp);
        playerTitle = UiKit.label(this, "Belum ada lagu", 24, TEXT, 700);
        playerTitle.setMaxLines(1);
        playerTitle.setEllipsize(TextUtils.TruncateAt.END);
        titleRow.addView(playerTitle, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout statusBox = new LinearLayout(this);
        statusBox.setGravity(Gravity.CENTER_VERTICAL);
        playerStateWave = new GlyphView(this, GlyphView.WAVE, RED);
        LinearLayout.LayoutParams swlp = new LinearLayout.LayoutParams(UiKit.dp(this, 18), UiKit.dp(this, 24));
        statusBox.addView(playerStateWave, swlp);
        playerState = UiKit.label(this, "", 14, ACCENT, 500);
        LinearLayout.LayoutParams pslp = new LinearLayout.LayoutParams(-2, -2);
        pslp.leftMargin = UiKit.dp(this, 6);
        statusBox.addView(playerState, pslp);
        titleRow.addView(statusBox, new LinearLayout.LayoutParams(-2, UiKit.dp(this, 24)));
        playerArtist = UiKit.label(this, "", 16, 0xffe7d6da, 400);
        playerArtist.setMaxLines(1);
        playerArtist.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams palp = new LinearLayout.LayoutParams(-1, -2);
        palp.topMargin = UiKit.dp(this, 7);
        palp.leftMargin = UiKit.dp(this, 28);
        palp.rightMargin = UiKit.dp(this, 28);
        body.addView(playerArtist, palp);

        position = new SeekBar(this);
        position.setContentDescription("Posisi lagu");
        position.setEnabled(false);
        position.setPadding(0, 0, 0, 0);
        position.setSplitTrack(false);
        if (Build.VERSION.SDK_INT >= 21) {
            position.setProgressTintList(ColorStateList.valueOf(RED));
            position.setProgressBackgroundTintList(ColorStateList.valueOf(0xff524b4f));
            position.setThumbTintList(ColorStateList.valueOf(RED));
        }
        try {
            int pid = getResources().getIdentifier("seek_progress", "drawable", getPackageName());
            int tid = getResources().getIdentifier("seek_thumb", "drawable", getPackageName());
            if (pid != 0) position.setProgressDrawable(getResources().getDrawable(pid, getTheme()));
            if (tid != 0) position.setThumb(getResources().getDrawable(tid, getTheme()));
        } catch (RuntimeException ignored) { }
        position.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {
                if (ready) player.seekTo(bar.getProgress());
                if (curTime != null) curTime.setText(fmt(bar.getProgress()));
                saveSession();
            }
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean user) {}
        });
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, UiKit.dp(this, 24));
        slp.topMargin = UiKit.dp(this, 24);
        slp.leftMargin = UiKit.dp(this, 28);
        slp.rightMargin = UiKit.dp(this, 28);
        body.addView(position, slp);
        LinearLayout times = new LinearLayout(this);
        times.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams tmlp = new LinearLayout.LayoutParams(-1, UiKit.dp(this, 16));
        tmlp.leftMargin = UiKit.dp(this, 28);
        tmlp.rightMargin = UiKit.dp(this, 28);
        body.addView(times, tmlp);
        curTime = UiKit.label(this, "0:00", 13, 0xffe3d6da, 500);
        times.addView(curTime, new LinearLayout.LayoutParams(0, -2, 1));
        durationLabel = UiKit.label(this, "0:00", 13, 0xffe3d6da, 500);
        times.addView(durationLabel, new LinearLayout.LayoutParams(-2, -2));

        LinearLayout controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.HORIZONTAL);
        controls.setGravity(Gravity.CENTER_VERTICAL);
        controls.setPadding(UiKit.dp(this, 36), 0, UiKit.dp(this, 36), 0);
        LinearLayout.LayoutParams crlp = new LinearLayout.LayoutParams(-1, UiKit.dp(this, 70));
        crlp.topMargin = UiKit.dp(this, 25);
        waveControls = new WaveControls(this, controls, this::waveAction);
        body.addView(waveControls, crlp);
        FrameLayout prev = iconButton(GlyphView.PREV, TEXT, 0, false, 48, 26, "Sebelumnya", v -> prevTrack());
        controls.addView(prev, new LinearLayout.LayoutParams(UiKit.dp(this, 48), UiKit.dp(this, 48)));
        controls.addView(new Space(this), new LinearLayout.LayoutParams(0, 1, 25f));
        FrameLayout back10 = new FrameLayout(this);
        GlyphView backGlyph = new GlyphView(this, GlyphView.REWIND, TEXT);
        backGlyph.setLabel("10");
        back10.addView(backGlyph, new FrameLayout.LayoutParams(UiKit.dp(this, 22), UiKit.dp(this, 22), Gravity.CENTER));
        back10.setContentDescription("Mundur 10 detik");
        back10.setOnClickListener(v -> seekBy(-10000));
        controls.addView(back10, new LinearLayout.LayoutParams(UiKit.dp(this, 48), UiKit.dp(this, 48)));
        controls.addView(new Space(this), new LinearLayout.LayoutParams(0, 1, 14f));
        FrameLayout play = new FrameLayout(this);
        play.setBackground(UiKit.circleBg(this, RED));
        toggleGlyph = new GlyphView(this, GlyphView.PLAY, TEXT);
        play.addView(toggleGlyph, new FrameLayout.LayoutParams(UiKit.dp(this, 28), UiKit.dp(this, 28), Gravity.CENTER));
        play.setContentDescription("Putar");
        play.setOnClickListener(v -> togglePlay());
        controls.addView(play, new LinearLayout.LayoutParams(UiKit.dp(this, 70), UiKit.dp(this, 70)));
        controls.addView(new Space(this), new LinearLayout.LayoutParams(0, 1, 14f));
        FrameLayout fwd10 = new FrameLayout(this);
        GlyphView fwdGlyph = new GlyphView(this, GlyphView.FORWARD, TEXT);
        fwdGlyph.setLabel("10");
        fwd10.addView(fwdGlyph, new FrameLayout.LayoutParams(UiKit.dp(this, 22), UiKit.dp(this, 22), Gravity.CENTER));
        fwd10.setContentDescription("Maju 10 detik");
        fwd10.setOnClickListener(v -> seekBy(10000));
        controls.addView(fwd10, new LinearLayout.LayoutParams(UiKit.dp(this, 48), UiKit.dp(this, 48)));
        controls.addView(new Space(this), new LinearLayout.LayoutParams(0, 1, 25f));
        FrameLayout next = iconButton(GlyphView.NEXT, TEXT, 0, false, 48, 26, "Berikutnya", v -> next());
        controls.addView(next, new LinearLayout.LayoutParams(UiKit.dp(this, 48), UiKit.dp(this, 48)));

        LinearLayout modes = new LinearLayout(this);
        modes.setGravity(Gravity.CENTER);
        modes.setPadding(0, UiKit.dp(this, 8), 0, 0);
        shuffleButton = new Button(this);
        shuffleButton.setTag("player.shuffle");
        shuffleButton.setOnClickListener(v -> toggleShuffle());
        repeatButton = new Button(this);
        repeatButton.setTag("player.repeat");
        repeatButton.setOnClickListener(v -> cycleRepeat());
        for (Button button : new Button[]{shuffleButton, repeatButton}) {
            button.setAllCaps(false);
            button.setTextSize(14);
            button.setBackground(UiKit.rounded(this, CONTROL, 24));
            button.setMinHeight(UiKit.dp(this, 48));
        }
        modes.addView(shuffleButton, new LinearLayout.LayoutParams(UiKit.dp(this, 126), -2));
        LinearLayout.LayoutParams repeatParams = new LinearLayout.LayoutParams(UiKit.dp(this, 142), -2);
        repeatParams.leftMargin = UiKit.dp(this, 12);
        modes.addView(repeatButton, repeatParams);
        body.addView(modes, new LinearLayout.LayoutParams(-1, -2));

        nextCard = new LinearLayout(this);
        nextCard.setOrientation(LinearLayout.VERTICAL);
        nextCard.setBackground(UiKit.rounded(this, SURFACE, 20));
        LinearLayout.LayoutParams nclp = new LinearLayout.LayoutParams(-1, UiKit.dp(this, 112));
        nclp.topMargin = UiKit.dp(this, 23);
        nclp.leftMargin = UiKit.dp(this, 16);
        nclp.rightMargin = UiKit.dp(this, 16);
        body.addView(nextCard, nclp);
        FrameLayout cardTop = new FrameLayout(this);
        nextCard.addView(cardTop, new LinearLayout.LayoutParams(-1, UiKit.dp(this, 42)));
        TextView nh = UiKit.label(this, "Berikutnya", 18, TEXT, 600);
        FrameLayout.LayoutParams nhlp = new FrameLayout.LayoutParams(-2, -2, Gravity.START | Gravity.TOP);
        nhlp.leftMargin = UiKit.dp(this, 16);
        nhlp.topMargin = UiKit.dp(this, 12);
        cardTop.addView(nh, nhlp);
        FrameLayout expand = iconButton(GlyphView.CHEV_UP, TEXT, 0, false, 48, 20, "Buka antrean", v -> showSection(S_QUEUE));
        FrameLayout.LayoutParams elp = new FrameLayout.LayoutParams(UiKit.dp(this, 48), UiKit.dp(this, 48), Gravity.END | Gravity.TOP);
        elp.topMargin = UiKit.dp(this, 1);
        elp.rightMargin = UiKit.dp(this, 17);
        cardTop.addView(expand, elp);
        LinearLayout nextRow = new LinearLayout(this);
        nextRow.setGravity(Gravity.CENTER_VERTICAL);
        nextRow.setPadding(0, 0, 0, 0);
        nextRow.setBackground(UiKit.rounded(this, SURFACE, 20));
        LinearLayout.LayoutParams nrlp = new LinearLayout.LayoutParams(-1, UiKit.dp(this, 64));
        nrlp.leftMargin = UiKit.dp(this, 16);
        nrlp.rightMargin = UiKit.dp(this, 16);
        nextCard.addView(nextRow, nrlp);
        nextNumber = UiKit.label(this, "", 13, MUTED, 500);
        nextNumber.setGravity(Gravity.CENTER_VERTICAL);
        nextRow.addView(nextNumber, new LinearLayout.LayoutParams(UiKit.dp(this, 28), UiKit.dp(this, 48)));
        nextCover = UiKit.makeCover(this, 15);
        bindCover(nextCover, null, 12);
        nextRow.addView(nextCover, new LinearLayout.LayoutParams(UiKit.dp(this, 48), UiKit.dp(this, 48)));
        LinearLayout nextCol = new LinearLayout(this);
        nextCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams ntclp = new LinearLayout.LayoutParams(0, -2, 1);
        ntclp.leftMargin = UiKit.dp(this, 12);
        nextRow.addView(nextCol, ntclp);
        nextTitle = UiKit.label(this, "Tidak ada lagu berikutnya", 17, TEXT, 500);
        nextTitle.setMaxLines(1);
        nextTitle.setEllipsize(TextUtils.TruncateAt.END);
        nextCol.addView(nextTitle, new LinearLayout.LayoutParams(-1, -2));
        nextArtist = UiKit.label(this, "", 14, SECONDARY, 400);
        nextArtist.setMaxLines(1);
        nextArtist.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams nartlp = new LinearLayout.LayoutParams(-1, -2);
        nartlp.topMargin = UiKit.dp(this, 3);
        nextCol.addView(nextArtist, nartlp);
        nextDuration = UiKit.label(this, "", 13, SECONDARY, 500);
        nextDuration.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        nextRow.addView(nextDuration, new LinearLayout.LayoutParams(UiKit.dp(this, 48), UiKit.dp(this, 48)));
        nextRow.setOnClickListener(v -> { if (nextSongEntry > 0) selectEntry(nextSongEntry); });
        addSection(sc);
    }

    private GradientDrawable playerGradient() {
        return new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            new int[]{0xff721f42, 0xff401221, 0xff210f16, 0xff0e0e0e});
    }

    private SeekBar makeSeek(boolean queueCopy) {
        SeekBar bar = new SeekBar(this);
        bar.setContentDescription("Posisi lagu");
        bar.setEnabled(false);
        bar.setPadding(0, 0, 0, 0);
        bar.setSplitTrack(false);
        if (Build.VERSION.SDK_INT >= 21) {
            bar.setProgressTintList(ColorStateList.valueOf(RED));
            bar.setProgressBackgroundTintList(ColorStateList.valueOf(0xff524b4f));
            bar.setThumbTintList(ColorStateList.valueOf(RED));
        }
        try {
            int pid = getResources().getIdentifier("seek_progress", "drawable", getPackageName());
            int tid = getResources().getIdentifier("seek_thumb", "drawable", getPackageName());
            if (pid != 0) bar.setProgressDrawable(getResources().getDrawable(pid, getTheme()));
            if (tid != 0) bar.setThumb(getResources().getDrawable(tid, getTheme()));
        } catch (RuntimeException ignored) { }
        if (queueCopy) {
            bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override public void onStartTrackingTouch(SeekBar b) {}
                @Override public void onStopTrackingTouch(SeekBar b) {
                    if (ready) player.seekTo(b.getProgress());
                    if (queueTimeCur != null) queueTimeCur.setText(fmt(b.getProgress()));
                    saveSession();
                }
                @Override public void onProgressChanged(SeekBar b, int progress, boolean user) {}
            });
        }
        return bar;
    }

    private LinearLayout queueSheetRow(int position) {
        Song song = songAt(position);
        if (song == null) return new LinearLayout(this);
        final RowTarget target = new RowTarget(QUEUE_LIST_ID, queueRevision, song.entryId, position);
        int number = position + 1;
        boolean active = song.entryId == currentEntryId();
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setLayoutParams(new LinearLayout.LayoutParams(-1, UiKit.dp(this, 69)));
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        wrap.addView(row, new LinearLayout.LayoutParams(-1, UiKit.dp(this, 68)));
        TextView num = UiKit.label(this, String.format(Locale.US, "%02d", number), 13, MUTED, 500);
        num.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(num, new LinearLayout.LayoutParams(UiKit.dp(this, 28), UiKit.dp(this, 48)));
        TextView cover = UiKit.makeCover(this, 15);
        bindCover(cover, song, 12);
        row.addView(cover, new LinearLayout.LayoutParams(UiKit.dp(this, 48), UiKit.dp(this, 48)));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, -2, 1);
        clp.leftMargin = UiKit.dp(this, 12);
        row.addView(col, clp);
        TextView title = UiKit.label(this, song.name, 17, active ? ACCENT : TEXT, 500);
        title.setMaxLines(1);
        title.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(title, new LinearLayout.LayoutParams(-1, -2));
        TextView artist = UiKit.label(this, artistLine(song), 14, SECONDARY, 400);
        artist.setMaxLines(1);
        artist.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(-1, -2);
        alp.topMargin = UiKit.dp(this, 3);
        col.addView(artist, alp);
        if (!song.duration.isEmpty()) {
            TextView dur = UiKit.label(this, song.duration, 13, SECONDARY, 500);
            dur.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
            row.addView(dur, new LinearLayout.LayoutParams(UiKit.dp(this, 48), UiKit.dp(this, 48)));
        }
        FrameLayout rowMenu = iconButton(GlyphView.DOTS, SECONDARY, 0, false, 40, 18,
            "Menu antrean untuk " + song.name, v -> showQueueRowMenu(v, target));
        row.addView(rowMenu, new LinearLayout.LayoutParams(UiKit.dp(this, 40), UiKit.dp(this, 48)));
        View line = new View(this);
        line.setBackgroundColor(0x1affffff);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(-1, 1);
        llp.leftMargin = UiKit.dp(this, 88);
        wrap.addView(line, llp);
        wrap.setOnClickListener(v -> selectTarget(target));
        return wrap;
    }

    private void buildQueue() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(playerGradient());
        FrameLayout top = new FrameLayout(this);
        root.addView(top, new LinearLayout.LayoutParams(-1, UiKit.dp(this, 350)));

        View handle = new View(this);
        handle.setBackground(UiKit.rounded(this, 0xffffffff, 3));
        FrameLayout.LayoutParams hlp = new FrameLayout.LayoutParams(UiKit.dp(this, 48), Math.max(1, UiKit.dp(this, 5)),
            Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        hlp.topMargin = UiKit.dp(this, 7);
        top.addView(handle, hlp);

        FrameLayout down = iconButton(GlyphView.CHEV_DOWN, TEXT, CONTROL, true, 48, 18, "Tutup antrean", v -> showSection(lastTab));
        FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(UiKit.dp(this, 48), UiKit.dp(this, 48), Gravity.START | Gravity.TOP);
        dlp.leftMargin = UiKit.dp(this, 17);
        dlp.topMargin = UiKit.dp(this, 18);
        top.addView(down, dlp);
        FrameLayout activeQ = iconButton(GlyphView.QUEUE, TEXT, RED, false, 48, 21, "Antrean aktif", v -> showSection(lastTab));
        FrameLayout.LayoutParams aqlp = new FrameLayout.LayoutParams(UiKit.dp(this, 48), UiKit.dp(this, 48), Gravity.END | Gravity.TOP);
        aqlp.rightMargin = UiKit.dp(this, 17);
        aqlp.topMargin = UiKit.dp(this, 18);
        top.addView(activeQ, aqlp);
        TextView title = UiKit.label(this, "Antrean", 17, TEXT, 600);
        FrameLayout.LayoutParams thlp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        thlp.topMargin = UiKit.dp(this, 31);
        top.addView(title, thlp);

        queueCover = UiKit.makeCover(this, 32);
        bindCover(queueCover, null, 16);
        FrameLayout.LayoutParams qclp = new FrameLayout.LayoutParams(UiKit.dp(this, 84), UiKit.dp(this, 84), Gravity.TOP | Gravity.START);
        qclp.leftMargin = UiKit.dp(this, 22);
        qclp.topMargin = UiKit.dp(this, 87);
        top.addView(queueCover, qclp);
        queueTitle = UiKit.label(this, "Belum ada lagu", 21, TEXT, 700);
        queueTitle.setMaxLines(1);
        queueTitle.setEllipsize(TextUtils.TruncateAt.END);
        FrameLayout.LayoutParams qtlp = new FrameLayout.LayoutParams(-1, -2, Gravity.TOP | Gravity.START);
        qtlp.leftMargin = UiKit.dp(this, 121);
        qtlp.rightMargin = UiKit.dp(this, 20);
        qtlp.topMargin = UiKit.dp(this, 104);
        top.addView(queueTitle, qtlp);
        queueArtist = UiKit.label(this, "", 16, 0xffe7d6da, 400);
        queueArtist.setMaxLines(1);
        queueArtist.setEllipsize(TextUtils.TruncateAt.END);
        FrameLayout.LayoutParams qalp = new FrameLayout.LayoutParams(-1, -2, Gravity.TOP | Gravity.START);
        qalp.leftMargin = UiKit.dp(this, 121);
        qalp.rightMargin = UiKit.dp(this, 20);
        qalp.topMargin = UiKit.dp(this, 135);
        top.addView(queueArtist, qalp);

        queueSeek = makeSeek(true);
        FrameLayout.LayoutParams qslp = new FrameLayout.LayoutParams(-1, UiKit.dp(this, 24));
        qslp.leftMargin = UiKit.dp(this, 28);
        qslp.rightMargin = UiKit.dp(this, 28);
        qslp.topMargin = UiKit.dp(this, 190);
        top.addView(queueSeek, qslp);
        LinearLayout times = new LinearLayout(this);
        times.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout.LayoutParams qtlp2 = new FrameLayout.LayoutParams(-1, UiKit.dp(this, 16));
        qtlp2.leftMargin = UiKit.dp(this, 28);
        qtlp2.rightMargin = UiKit.dp(this, 28);
        qtlp2.topMargin = UiKit.dp(this, 214);
        top.addView(times, qtlp2);
        queueTimeCur = UiKit.label(this, "0:00", 13, 0xffe3d6da, 500);
        times.addView(queueTimeCur, new LinearLayout.LayoutParams(0, -2, 1));
        queueTimeDur = UiKit.label(this, "0:00", 13, 0xffe3d6da, 500);
        times.addView(queueTimeDur, new LinearLayout.LayoutParams(-2, -2));

        LinearLayout controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.HORIZONTAL);
        controls.setGravity(Gravity.CENTER_VERTICAL);
        controls.setPadding(UiKit.dp(this, 36), 0, UiKit.dp(this, 36), 0);
        FrameLayout.LayoutParams qcrlp = new FrameLayout.LayoutParams(-1, UiKit.dp(this, 70));
        qcrlp.topMargin = UiKit.dp(this, 255);
        top.addView(controls, qcrlp);
        FrameLayout prev = iconButton(GlyphView.PREV, TEXT, 0, false, 48, 26, "Sebelumnya", v -> prevTrack());
        controls.addView(prev, new LinearLayout.LayoutParams(UiKit.dp(this, 48), UiKit.dp(this, 48)));
        controls.addView(new Space(this), new LinearLayout.LayoutParams(0, 1, 25f));
        FrameLayout back10 = new FrameLayout(this);
        GlyphView bg1 = new GlyphView(this, GlyphView.REWIND, TEXT);
        bg1.setLabel("10");
        back10.addView(bg1, new FrameLayout.LayoutParams(UiKit.dp(this, 22), UiKit.dp(this, 22), Gravity.CENTER));
        back10.setContentDescription("Mundur 10 detik");
        back10.setOnClickListener(v -> seekBy(-10000));
        controls.addView(back10, new LinearLayout.LayoutParams(UiKit.dp(this, 48), UiKit.dp(this, 48)));
        controls.addView(new Space(this), new LinearLayout.LayoutParams(0, 1, 14f));
        FrameLayout play = new FrameLayout(this);
        play.setBackground(UiKit.circleBg(this, RED));
        queueToggleGlyph = new GlyphView(this, GlyphView.PLAY, TEXT);
        play.addView(queueToggleGlyph, new FrameLayout.LayoutParams(UiKit.dp(this, 28), UiKit.dp(this, 28), Gravity.CENTER));
        play.setContentDescription("Putar");
        play.setOnClickListener(v -> togglePlay());
        controls.addView(play, new LinearLayout.LayoutParams(UiKit.dp(this, 70), UiKit.dp(this, 70)));
        controls.addView(new Space(this), new LinearLayout.LayoutParams(0, 1, 14f));
        FrameLayout fwd10 = new FrameLayout(this);
        GlyphView fg1 = new GlyphView(this, GlyphView.FORWARD, TEXT);
        fg1.setLabel("10");
        fwd10.addView(fg1, new FrameLayout.LayoutParams(UiKit.dp(this, 22), UiKit.dp(this, 22), Gravity.CENTER));
        fwd10.setContentDescription("Maju 10 detik");
        fwd10.setOnClickListener(v -> seekBy(10000));
        controls.addView(fwd10, new LinearLayout.LayoutParams(UiKit.dp(this, 48), UiKit.dp(this, 48)));
        controls.addView(new Space(this), new LinearLayout.LayoutParams(0, 1, 25f));
        FrameLayout next = iconButton(GlyphView.NEXT, TEXT, 0, false, 48, 26, "Berikutnya", v -> next());
        controls.addView(next, new LinearLayout.LayoutParams(UiKit.dp(this, 48), UiKit.dp(this, 48)));

        FrameLayout sheet = new FrameLayout(this);
        GradientDrawable sheetBg = new GradientDrawable();
        sheetBg.setColor(BAR);
        sheetBg.setCornerRadii(new float[]{UiKit.dpF(this, 30), UiKit.dpF(this, 30), UiKit.dpF(this, 30), UiKit.dpF(this, 30), 0, 0, 0, 0});
        sheet.setBackground(sheetBg);
        root.addView(sheet, new LinearLayout.LayoutParams(-1, 0, 1));
        ScrollView sheetScroll = new ScrollView(this);
        sheetScroll.setVerticalScrollBarEnabled(false);
        sheet.addView(sheetScroll, new FrameLayout.LayoutParams(-1, -1));
        queueSheetDyn = new LinearLayout(this);
        queueSheetDyn.setOrientation(LinearLayout.VERTICAL);
        queueSheetDyn.setPadding(UiKit.dp(this, 20), UiKit.dp(this, 20), UiKit.dp(this, 20), UiKit.dp(this, 24));
        sheetScroll.addView(queueSheetDyn, new ScrollView.LayoutParams(-1, -2));
        addSection(root);
    }

    private void buildLyrics() {
        LinearLayout s = plainSection();
        GradientDrawable lg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0xff5c1626, CANVAS});
        s.setBackground(lg);
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        s.addView(head, new LinearLayout.LayoutParams(-1, UiKit.dp(this, 52)));
        UiKit.circleButton(this, head, "\u2039", "Kembali", v -> openPlayer());
        TextView heading = new TextView(this);
        heading.setText("Lirik");
        heading.setTextSize(16);
        heading.setTypeface(Typeface.DEFAULT_BOLD);
        heading.setTextColor(TEXT);
        heading.setGravity(Gravity.CENTER);
        head.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
        UiKit.circleButton(this, head, "\u2630", "Antrean", v -> showSection(S_QUEUE));
        LinearLayout now = new LinearLayout(this);
        now.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(-1, -2);
        nlp.setMargins(0, UiKit.dp(this, 16), 0, 0);
        s.addView(now, nlp);
        lyricsCover = UiKit.makeCover(this, 15);
        LinearLayout.LayoutParams lclp = new LinearLayout.LayoutParams(UiKit.dp(this, 48), UiKit.dp(this, 48));
        lclp.setMargins(0, 0, UiKit.dp(this, 12), 0);
        now.addView(lyricsCover, lclp);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        now.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
        lyricsTitle = new TextView(this);
        lyricsTitle.setTextSize(16);
        lyricsTitle.setTypeface(Typeface.DEFAULT_BOLD);
        lyricsTitle.setTextColor(TEXT);
        lyricsTitle.setMaxLines(1);
        lyricsTitle.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(lyricsTitle, new LinearLayout.LayoutParams(-1, -2));
        lyricsArtist = new TextView(this);
        lyricsArtist.setTextSize(13);
        lyricsArtist.setTextColor(SECONDARY);
        lyricsArtist.setMaxLines(1);
        lyricsArtist.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(lyricsArtist, new LinearLayout.LayoutParams(-1, -2));
        lyricsWave = waveView();
        now.addView(lyricsWave, new LinearLayout.LayoutParams(-2, -2));
        LinearLayout center = new LinearLayout(this);
        center.setOrientation(LinearLayout.VERTICAL);
        center.setGravity(Gravity.CENTER);
        s.addView(center, new LinearLayout.LayoutParams(-1, 0, 1));
        TextView emptyTitle = new TextView(this);
        emptyTitle.setText("Lirik belum tersedia");
        emptyTitle.setTextSize(22);
        emptyTitle.setTypeface(Typeface.DEFAULT_BOLD);
        emptyTitle.setTextColor(TEXT);
        emptyTitle.setGravity(Gravity.CENTER);
        center.addView(emptyTitle, new LinearLayout.LayoutParams(-1, -2));
        TextView emptyMsg = new TextView(this);
        emptyMsg.setText("Lirik tidak tersedia untuk lagu ini di aplikasi mobile.");
        emptyMsg.setTextSize(15);
        emptyMsg.setTextColor(SECONDARY);
        emptyMsg.setGravity(Gravity.CENTER);
        emptyMsg.setPadding(0, UiKit.dp(this, 10), 0, 0);
        center.addView(emptyMsg, new LinearLayout.LayoutParams(-1, -2));
        addSection(s);
    }

    private View buildMiniPlayer() {
        FrameLayout mini = new FrameLayout(this);
        mini.setBackground(UiKit.roundedStroke(this, MINI_BG, 20, LINE, 1));
        miniCover = UiKit.makeCover(this, 15);
        bindCover(miniCover, null, 12);
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(UiKit.dp(this, 48), UiKit.dp(this, 48), Gravity.TOP | Gravity.START);
        clp.leftMargin = UiKit.dp(this, 8);
        clp.topMargin = UiKit.dp(this, 8);
        mini.addView(miniCover, clp);
        title = UiKit.label(this, "Belum ada lagu", 16, TEXT, 600);
        title.setMaxLines(1);
        title.setEllipsize(TextUtils.TruncateAt.END);
        FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(-1, -2, Gravity.TOP | Gravity.START);
        tlp.leftMargin = UiKit.dp(this, 66);
        tlp.rightMargin = UiKit.dp(this, 150);
        tlp.topMargin = UiKit.dp(this, 10);
        mini.addView(title, tlp);
        miniArtist = UiKit.label(this, "Ketuk untuk memutar", 14, SECONDARY, 400);
        miniArtist.setMaxLines(1);
        miniArtist.setEllipsize(TextUtils.TruncateAt.END);
        FrameLayout.LayoutParams alp = new FrameLayout.LayoutParams(-1, -2, Gravity.TOP | Gravity.START);
        alp.leftMargin = UiKit.dp(this, 66);
        alp.rightMargin = UiKit.dp(this, 150);
        alp.topMargin = UiKit.dp(this, 33);
        mini.addView(miniArtist, alp);
        FrameLayout track = new FrameLayout(this);
        track.setBackground(UiKit.rounded(this, 0x26ffffff, 2));
        miniProgressFill = new View(this);
        miniProgressFill.setBackground(UiKit.pill(this, RED));
        track.addView(miniProgressFill, new FrameLayout.LayoutParams(0, -1));
        FrameLayout.LayoutParams trlp = new FrameLayout.LayoutParams(-1, Math.max(1, UiKit.dp(this, 3)));
        trlp.leftMargin = UiKit.dp(this, 20);
        trlp.rightMargin = UiKit.dp(this, 20);
        trlp.topMargin = UiKit.dp(this, 59);
        mini.addView(track, trlp);
        FrameLayout prev = iconButton(GlyphView.PREV, TEXT, 0, false, 48, 26, "Sebelumnya", v -> prevTrack());
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(UiKit.dp(this, 48), UiKit.dp(this, 48), Gravity.TOP | Gravity.END);
        plp.rightMargin = UiKit.dp(this, 102);
        plp.topMargin = UiKit.dp(this, 8);
        mini.addView(prev, plp);
        FrameLayout pause = new FrameLayout(this);
        miniToggleGlyph = new GlyphView(this, GlyphView.PLAY, TEXT);
        pause.addView(miniToggleGlyph, new FrameLayout.LayoutParams(UiKit.dp(this, 26), UiKit.dp(this, 26), Gravity.CENTER));
        pause.setContentDescription("Putar");
        pause.setOnClickListener(v -> togglePlay());
        FrameLayout.LayoutParams pl2 = new FrameLayout.LayoutParams(UiKit.dp(this, 48), UiKit.dp(this, 48), Gravity.TOP | Gravity.END);
        pl2.rightMargin = UiKit.dp(this, 54);
        pl2.topMargin = UiKit.dp(this, 8);
        mini.addView(pause, pl2);
        FrameLayout next = iconButton(GlyphView.NEXT, TEXT, 0, false, 48, 26, "Berikutnya", v -> next());
        FrameLayout.LayoutParams nlp = new FrameLayout.LayoutParams(UiKit.dp(this, 48), UiKit.dp(this, 48), Gravity.TOP | Gravity.END);
        nlp.rightMargin = UiKit.dp(this, 6);
        nlp.topMargin = UiKit.dp(this, 8);
        mini.addView(next, nlp);
        mini.setOnClickListener(v -> openPlayer());
        return mini;
    }

    private View buildTabBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setBackground(UiKit.roundedStroke(this, TAB_BG, 33, LINE, 1));
        bar.setPadding(UiKit.dp(this, 5), UiKit.dp(this, 5), UiKit.dp(this, 5), UiKit.dp(this, 5));
        addTab(bar, 0, GlyphView.HOME, "Beranda", S_HOME);
        addTab(bar, 1, GlyphView.SEARCH, "Cari", S_SEARCH);
        addTab(bar, 2, GlyphView.LIBRARY, "Pustaka", S_LIBRARY);
        return bar;
    }

    private void addTab(LinearLayout bar, int slot, int icon, String labelText, final int target) {
        LinearLayout tab = new LinearLayout(this);
        tab.setOrientation(LinearLayout.VERTICAL);
        tab.setGravity(Gravity.CENTER);
        tab.setClickable(true);
        tab.setFocusable(true);
        tab.setContentDescription(labelText);
        tab.setOnClickListener(v -> showSection(target));
        bar.addView(tab, new LinearLayout.LayoutParams(0, -1, 1));
        GlyphView ic = new GlyphView(this, icon, TEXT);
        tab.addView(ic, new LinearLayout.LayoutParams(UiKit.dp(this, 20), UiKit.dp(this, 20)));
        TextView lb = UiKit.label(this, labelText, 12, TEXT, 500);
        lb.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(-1, -2);
        llp.topMargin = UiKit.dp(this, 4);
        tab.addView(lb, llp);
        tabRoots[slot] = tab;
        tabIcons[slot] = ic;
        tabLabels[slot] = lb;
    }

    private int tabFor(int s) {
        if (s == S_HOME) return 0;
        if (s == S_SEARCH) return 1;
        if (s == S_PLAYER || s == S_QUEUE || s == S_LYRICS) return -1;
        return 2;
    }

    private void refreshTabs() {
        int active = tabFor(section);
        for (int i = 0; i < 3; i++) {
            if (tabRoots[i] == null) continue;
            boolean on = i == active;
            tabRoots[i].setBackground(on ? UiKit.rounded(this, TAB_ACTIVE, 28) : null);
            tabIcons[i].setKind(i == 0 ? (on ? GlyphView.HOME : GlyphView.HOME_OUTLINE) : (i == 1 ? GlyphView.SEARCH : GlyphView.LIBRARY));
            tabIcons[i].setGlyphColor(on ? ACCENT : TEXT);
            tabLabels[i].setTextColor(on ? ACCENT : TEXT);
            tabLabels[i].setTypeface(UiKit.font(on ? 600 : 500));
            tabRoots[i].setSelected(on);
        }
    }

    private void showSection(int s) {
        section = s;
        if (s == S_HOME || s == S_SEARCH || s == S_LIBRARY) lastTab = s;
        for (int i = 0; i < sections.size(); i++) {
            sections.get(i).setVisibility(i == s ? View.VISIBLE : View.GONE);
        }
        boolean chrome = s != S_PLAYER && s != S_QUEUE && s != S_LYRICS;
        if (miniPlayer != null) miniPlayer.setVisibility(chrome ? View.VISIBLE : View.GONE);
        if (tabBar != null) tabBar.setVisibility(chrome ? View.VISIBLE : View.GONE);
        if (s == S_QUEUE) rebuildQueueSheet();
        refreshTabs();
    }

    private TextView queueToolButton(String label, String tag, boolean enabled, View.OnClickListener action) {
        TextView button = pillLabel(label, 13, enabled ? TEXT : MUTED, 600, CONTROL, true, 40, 12);
        button.setTag(tag);
        button.setEnabled(enabled);
        button.setAlpha(enabled ? 1f : 0.5f);
        if (enabled) button.setOnClickListener(action);
        return button;
    }

    private void addQueueToolbar() {
        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        scroll.addView(row, new HorizontalScrollView.LayoutParams(-2, UiKit.dp(this, 48)));
        row.addView(queueToolButton("Urungkan", "queue.undo", undoSnapshot != null, v -> undoQueueEdit()));
        TextView clearButton = queueToolButton("Kosongkan", "queue.clear", !queue.isEmpty(), v -> clearQueue());
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, UiKit.dp(this, 40));
        clp.leftMargin = UiKit.dp(this, 8);
        clearButton.setLayoutParams(clp);
        row.addView(clearButton);
        TextView restoreButton = queueToolButton("Pulihkan urutan", "queue.restore", shuffledOrder != null, v -> restoreQueueOrder());
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-2, UiKit.dp(this, 40));
        rlp.leftMargin = UiKit.dp(this, 8);
        restoreButton.setLayoutParams(rlp);
        row.addView(restoreButton);
        queueSheetDyn.addView(scroll, new LinearLayout.LayoutParams(-1, UiKit.dp(this, 48)));
    }

    private void rebuildQueueSheet() {
        if (queueSheetDyn == null) return;
        queueSheetDyn.removeAllViews();
        addQueueToolbar();
        if (queue.isEmpty()) {
            TextView empty = UiKit.label(this, "Antrean kosong", 17, SECONDARY, 500);
            queueSheetDyn.addView(empty);
            return;
        }
        int total = playbackOrder().size();
        int cur = queuePosition();
        if (cur < 0) {
            for (int i = 0; i < total; i++) queueSheetDyn.addView(queueSheetRow(i));
            return;
        }
        if (cur > 0) {
            TextView h = UiKit.label(this, "Sebelumnya", 22, TEXT, 700);
            LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(-1, -2);
            hlp.bottomMargin = UiKit.dp(this, 12);
            queueSheetDyn.addView(h, hlp);
            for (int i = 0; i < cur; i++) queueSheetDyn.addView(queueSheetRow(i));
        }
        if (cur < total) {
            if (cur > 0) {
                View gap = new View(this);
                LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(-1, UiKit.dp(this, 28));
                queueSheetDyn.addView(gap, glp);
            }
            TextView h = UiKit.label(this, "Sedang diputar", 22, TEXT, 700);
            LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(-1, -2);
            hlp.bottomMargin = UiKit.dp(this, 12);
            queueSheetDyn.addView(h, hlp);
            queueSheetDyn.addView(queueSheetRow(cur));
        }
        if (cur + 1 < total) {
            View gap = new View(this);
            LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(-1, UiKit.dp(this, 28));
            queueSheetDyn.addView(gap, glp);
            TextView h = UiKit.label(this, "Berikutnya", 22, TEXT, 700);
            LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(-1, -2);
            hlp.bottomMargin = UiKit.dp(this, 12);
            queueSheetDyn.addView(h, hlp);
            for (int i = cur + 1; i < total; i++) queueSheetDyn.addView(queueSheetRow(i));
        }
    }

    private void syncPlayButtons() {
        boolean playing = playingNow();
        if (waveControls != null) waveControls.setPlaying(playing);
        int glyph = playing ? GlyphView.PAUSE : GlyphView.PLAY;
        String cd = playing ? "Jeda" : "Putar";
        if (toggleGlyph != null) {
            toggleGlyph.setKind(glyph);
            ((View) toggleGlyph.getParent()).setContentDescription(cd);
        }
        if (queueToggleGlyph != null) {
            queueToggleGlyph.setKind(glyph);
            ((View) queueToggleGlyph.getParent()).setContentDescription(cd);
        }
        if (miniToggleGlyph != null) {
            miniToggleGlyph.setKind(glyph);
            ((View) miniToggleGlyph.getParent()).setContentDescription(cd);
        }
    }

    private void updateShuffleButton() {
        if (shuffleButton == null) return;
        boolean active = shuffledOrder != null;
        shuffleButton.setSelected(active);
        shuffleButton.setText(active ? "Acak aktif" : "Acak mati");
        shuffleButton.setTextColor(active ? ACCENT : TEXT);
        if (playlistShuffle != null) {
            playlistShuffle.setSelected(active);
            playlistShuffle.setTextColor(active ? ACCENT : TEXT);
        }
    }

    private void updateRepeatButton() {
        if (repeatButton == null) return;
        repeatButton.setSelected(repeatMode != 0);
        repeatButton.setText(repeatMode == 1 ? "Ulangi semua" : (repeatMode == 2 ? "Ulangi satu" : "Ulangi mati"));
        repeatButton.setTextColor(repeatMode != 0 ? ACCENT : TEXT);
        repeatButton.setContentDescription(repeatMode == 1 ? "Ulangi semua aktif" : (repeatMode == 2 ? "Ulangi satu aktif" : "Ulangi mati"));
    }

    private void syncNow() {
        Song cur = index >= 0 && index < queue.size() ? queue.get(index) : null;
        String heading = cur == null ? (queue.isEmpty() ? "Belum ada lagu" : "Pilih lagu") : cur.name;
        boolean playing = playingNow();
        if (title != null) title.setText(heading);
        if (miniArtist != null) miniArtist.setText(cur == null ? "Ketuk untuk memutar" : artistLine(cur));
        bindCover(miniCover, cur, 12);
        if (playerTitle != null) playerTitle.setText(heading);
        if (playerArtist != null) playerArtist.setText(cur == null ? "Pilih lagu dari Beranda atau Cari" : sourceLine(cur));
        bindCover(playerCover, cur, 22);
        if (playerState != null) {
            playerState.setText(playing ? "Diputar" : (ready ? "Jeda" : (cur != null ? (restoredPaused ? "Jeda" : "Memuat\u2026") : "")));
        }
        if (playerStateWave != null) playerStateWave.setVisibility(playing ? View.VISIBLE : View.GONE);
        bindCover(queueCover, cur, 16);
        if (queueTitle != null) queueTitle.setText(heading);
        if (queueArtist != null) queueArtist.setText(cur == null ? "Belum ada lagu" : sourceLine(cur));
        if (queueState != null) queueState.setText(playing ? "Diputar" : (ready || restoredPaused ? "Jeda" : ""));
        bindCover(lyricsCover, cur);
        if (lyricsTitle != null) lyricsTitle.setText(heading);
        if (lyricsArtist != null) lyricsArtist.setText(cur == null ? "Belum ada lagu" : artistLine(cur));
        if (lyricsWave != null) lyricsWave.setVisibility(playing ? View.VISIBLE : View.GONE);
        long nextId = previewNextEntryId();
        Song nxt = nextId > 0 ? entryById(nextId) : null;
        if (nxt != null) {
            nextSongEntry = nextId;
            if (nextTitle != null) nextTitle.setText(nxt.name);
            if (nextArtist != null) nextArtist.setText(artistLine(nxt));
            if (nextNumber != null) {
                int orderPos = playbackOrder().indexOf(Long.valueOf(nextId));
                nextNumber.setText(String.format(Locale.US, "%02d", orderPos + 1));
            }
            if (nextDuration != null) nextDuration.setText(nxt.duration);
            bindCover(nextCover, nxt, 12);
        } else {
            nextSongEntry = -1;
            if (nextTitle != null) nextTitle.setText("Tidak ada lagu berikutnya");
            if (nextArtist != null) nextArtist.setText(index >= 0 ? "Antrean selesai" : "Pilih lagu untuk melihat berikutnya");
            if (nextNumber != null) nextNumber.setText("");
            if (nextDuration != null) nextDuration.setText("");
            bindCover(nextCover, null, 12);
        }
        if (ready && player != null) {
            int pos = player.getCurrentPosition();
            int dur = player.getDuration();
            if (curTime != null) curTime.setText(fmt(pos));
            if (durationLabel != null && dur > 0) durationLabel.setText(fmt(dur));
            if (queueSeek != null) {
                queueSeek.setMax(Math.max(1, dur));
                queueSeek.setProgress(pos);
            }
            if (queueTimeCur != null) queueTimeCur.setText(fmt(pos));
            if (queueTimeDur != null) queueTimeDur.setText(fmt(Math.max(0, dur)));
        } else if (cur != null && (restoredPaused || pendingPositionMs > 0)) {
            long pos = Math.max(0, pendingPositionMs);
            long dur = Math.max(0, cur.durationMs);
            int boundedDur = (int)Math.min(dur, Integer.MAX_VALUE);
            int boundedPos = (int)Math.min(pos, Math.max(0, boundedDur));
            if (curTime != null) curTime.setText(fmt(boundedPos));
            if (durationLabel != null) durationLabel.setText(dur > 0 ? fmt(boundedDur) : "0:00");
            if (position != null) {
                position.setEnabled(dur > 0);
                position.setMax(Math.max(1, boundedDur));
                position.setProgress(boundedPos);
            }
            if (queueSeek != null) {
                queueSeek.setEnabled(dur > 0);
                queueSeek.setMax(Math.max(1, boundedDur));
                queueSeek.setProgress(boundedPos);
            }
            if (queueTimeCur != null) queueTimeCur.setText(fmt(boundedPos));
            if (queueTimeDur != null) queueTimeDur.setText(fmt(boundedDur));
        }
        syncPlayButtons();
        updateShuffleButton();
        updateRepeatButton();
        rebuildQueueSheet();
    }

    private LinearLayout buildHomeCard(int pos, Song song, boolean active) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        final RowTarget target = new RowTarget(QUEUE_LIST_ID, queueRevision, song.entryId, pos);
        card.setOnClickListener(v -> selectTarget(target));
        int cw = UiKit.dp(this, 166);
        FrameLayout coverBox = new FrameLayout(this);
        card.addView(coverBox, new LinearLayout.LayoutParams(cw, cw));
        TextView cover = UiKit.makeCover(this, 32);
        bindCover(cover, song, 12);
        coverBox.addView(cover, new FrameLayout.LayoutParams(-1, -1));
        if (active) {
            FrameLayout badge = new FrameLayout(this);
            badge.setBackground(UiKit.circleBg(this, 0xd60e0e0e));
            GlyphView wave = new GlyphView(this, GlyphView.WAVE, TEXT);
            badge.addView(wave, new FrameLayout.LayoutParams(UiKit.dp(this, 20), UiKit.dp(this, 22), Gravity.CENTER));
            FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(UiKit.dp(this, 38), UiKit.dp(this, 38),
                Gravity.TOP | Gravity.END);
            blp.topMargin = UiKit.dp(this, 10);
            blp.rightMargin = UiKit.dp(this, 12);
            coverBox.addView(badge, blp);
        }
        TextView title = UiKit.label(this, song.name, 14, active ? ACCENT : TEXT, 600);
        title.setMaxLines(1);
        title.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(cw, -2);
        tlp.topMargin = UiKit.dp(this, 9);
        card.addView(title, tlp);
        TextView artist = UiKit.label(this, artistLine(song), 14, SECONDARY, 400);
        artist.setMaxLines(1);
        artist.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(cw, -2);
        alp.topMargin = UiKit.dp(this, 7);
        card.addView(artist, alp);
        return card;
    }

    private LinearLayout buildQuickRow(int pos, Song song, boolean active) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setLayoutParams(new LinearLayout.LayoutParams(-1, UiKit.dp(this, 60)));
        final RowTarget target = new RowTarget(QUEUE_LIST_ID, queueRevision, song.entryId, pos);
        row.setOnClickListener(v -> selectTarget(target));
        TextView cover = UiKit.makeCover(this, 15);
        bindCover(cover, song, 7);
        row.addView(cover, new LinearLayout.LayoutParams(UiKit.dp(this, 48), UiKit.dp(this, 48)));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, -2, 1);
        clp.leftMargin = UiKit.dp(this, 14);
        row.addView(col, clp);
        TextView title = UiKit.label(this, song.name, 16, active ? ACCENT : TEXT, 600);
        title.setMaxLines(1);
        title.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(title, new LinearLayout.LayoutParams(-1, -2));
        String detail = artistLine(song) + (song.duration.isEmpty() ? "" : "  \u00b7  " + song.duration);
        TextView sub = UiKit.label(this, detail, 14, SECONDARY, 400);
        sub.setMaxLines(1);
        sub.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, -2);
        slp.topMargin = UiKit.dp(this, 4);
        col.addView(sub, slp);
        FrameLayout menu = iconButton(GlyphView.DOTS, SECONDARY, 0, false, 40, 18,
            "Opsi lainnya untuk " + song.name, v -> showCollectionMenu(v));
        row.addView(menu, new LinearLayout.LayoutParams(UiKit.dp(this, 40), UiKit.dp(this, 48)));
        return row;
    }

    private void rebuildHome() {
        if (homeDyn == null) return;
        homeDyn.removeAllViews();
        if (queue.isEmpty()) {
            emptyState(homeDyn, "Belum ada lagu", "Cari lagu atau buka file audio untuk mulai mendengarkan.");
            return;
        }
        headingRow(homeDyn, "Dengarkan lagi", "Antrean", v -> showSection(S_QUEUE));
        View gap = new View(this);
        homeDyn.addView(gap, new LinearLayout.LayoutParams(-1, UiKit.dp(this, 3)));
        HorizontalScrollView cardScroll = new HorizontalScrollView(this);
        cardScroll.setHorizontalScrollBarEnabled(false);
        homeDyn.addView(cardScroll, new LinearLayout.LayoutParams(-1, UiKit.dp(this, 216)));
        LinearLayout cards = new LinearLayout(this);
        cards.setOrientation(LinearLayout.HORIZONTAL);
        cardScroll.addView(cards, new HorizontalScrollView.LayoutParams(-2, -2));
        for (int i = 0; i < queue.size(); i++) {
            LinearLayout card = buildHomeCard(i, queue.get(i), i == index);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(UiKit.dp(this, 166), -2);
            if (i < queue.size() - 1) clp.rightMargin = UiKit.dp(this, 13);
            cards.addView(card, clp);
        }
        View gap2 = new View(this);
        homeDyn.addView(gap2, new LinearLayout.LayoutParams(-1, UiKit.dp(this, 19)));
        headingRow(homeDyn, "Pilihan cepat", "Cari lagu", v -> showSection(S_SEARCH));
        View gap3 = new View(this);
        homeDyn.addView(gap3, new LinearLayout.LayoutParams(-1, UiKit.dp(this, 3)));
        HorizontalScrollView quickScroll = new HorizontalScrollView(this);
        quickScroll.setHorizontalScrollBarEnabled(false);
        homeDyn.addView(quickScroll, new LinearLayout.LayoutParams(-1, UiKit.dp(this, 192)));
        LinearLayout cols = new LinearLayout(this);
        cols.setOrientation(LinearLayout.HORIZONTAL);
        quickScroll.addView(cols, new HorizontalScrollView.LayoutParams(-2, UiKit.dp(this, 192)));
        int colWidth = getResources().getDisplayMetrics().widthPixels - UiKit.dp(this, 40);
        int columns = (queue.size() + 2) / 3;
        for (int c = 0; c < columns; c++) {
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams colLp = new LinearLayout.LayoutParams(colWidth, UiKit.dp(this, 192));
            if (c < columns - 1) colLp.rightMargin = UiKit.dp(this, 20);
            cols.addView(col, colLp);
            for (int k = 0; k < 3; k++) {
                int ix = c * 3 + k;
                if (ix >= queue.size()) break;
                LinearLayout row = buildQuickRow(ix, queue.get(ix), ix == index);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, UiKit.dp(this, 60));
                if (k > 0) rlp.topMargin = UiKit.dp(this, 6);
                col.addView(row, rlp);
            }
        }
    }

    private void rebuildDevice() {
        if (deviceDyn == null) return;
        deviceDyn.removeAllViews();
        int local = localCount();
        countHeading(deviceDyn, "Di perangkat ini", local + " lagu");
        if (local == 0) {
            TextView m = UiKit.tv(this, deviceDyn, "Belum ada file di perangkat ini.", 15, SECONDARY);
            m.setPadding(0, UiKit.dp(this, 10), 0, 0);
            return;
        }
        int num = 0;
        for (int i = 0; i < queue.size(); i++) {
            if (queue.get(i).file != null) {
                num++;
                songRow(deviceDyn, i, num, false, false);
            }
        }
    }

    private void rebuildRecent() {
        if (recentDyn == null) return;
        recentDyn.removeAllViews();
        if (queue.isEmpty()) {
            emptyState(recentDyn, "Belum ada riwayat", "Lagu dari antrean saat ini akan muncul di sini.");
            return;
        }
        countHeading(recentDyn, "Antrean saat ini", queue.size() + " lagu");
        for (int i = 0; i < queue.size(); i++) songRow(recentDyn, i, i + 1, false, false);
    }

    private void rebuildLiked() {
        if (likedDyn == null) return;
        likedDyn.removeAllViews();
        emptyState(likedDyn, "Belum ada lagu disukai", "Lagu yang ditandai disukai akan muncul di sini.");
    }

    private void rebuildArtists() {
        if (artistDyn == null) return;
        artistDyn.removeAllViews();
        if (artistDetail != null) {
            TextView h = UiKit.tv(this, artistDyn, artistDetail, 26, TEXT);
            h.setTypeface(Typeface.DEFAULT_BOLD);
            h.setPadding(0, UiKit.dp(this, 16), 0, 0);
            UiKit.tv(this, artistDyn, countOf(true, artistDetail) + " lagu", 14, SECONDARY).setPadding(0, UiKit.dp(this, 6), 0, 0);
            int num = 0;
            for (int i = 0; i < queue.size(); i++) {
                if (artistDetail.equals(queue.get(i).artist)) {
                    num++;
                    songRow(artistDyn, i, num, false, false);
                }
            }
            return;
        }
        ArrayList<String> artists = distinct(true);
        if (artists.isEmpty()) {
            emptyState(artistDyn, "Belum ada artis", "Artis dari lagu di antrean akan muncul di sini.");
            return;
        }
        countHeading(artistDyn, "Artis", artists.size() + " artis");
        for (String artist : artists) {
            final String value = artist;
            LinearLayout r = new LinearLayout(this);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setMinimumHeight(UiKit.dp(this, 64));
            r.setOnClickListener(v -> { artistDetail = value; rebuildArtists(); });
            artistDyn.addView(r, new LinearLayout.LayoutParams(-1, -2));
            TextView cover = UiKit.makeCover(this, 16);
            cover.setText(UiKit.initials(value));
            cover.setBackground(UiKit.coverBg(this, value));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(UiKit.dp(this, 48), UiKit.dp(this, 48));
            clp.setMargins(0, 0, UiKit.dp(this, 12), 0);
            r.addView(cover, clp);
            TextView name = new TextView(this);
            name.setText(value);
            name.setTextSize(16);
            name.setTypeface(Typeface.DEFAULT_BOLD);
            name.setTextColor(TEXT);
            name.setMaxLines(1);
            name.setEllipsize(TextUtils.TruncateAt.END);
            r.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
            TextView count = new TextView(this);
            count.setText(countOf(true, value) + " lagu");
            count.setTextSize(13);
            count.setTextColor(SECONDARY);
            r.addView(count, new LinearLayout.LayoutParams(-2, -2));
        }
    }

    private void rebuildAlbums() {
        if (albumDyn == null) return;
        albumDyn.removeAllViews();
        if (albumDetail != null) {
            TextView h = UiKit.tv(this, albumDyn, albumDetail, 26, TEXT);
            h.setTypeface(Typeface.DEFAULT_BOLD);
            h.setPadding(0, UiKit.dp(this, 16), 0, 0);
            UiKit.tv(this, albumDyn, countOf(false, albumDetail) + " lagu", 14, SECONDARY).setPadding(0, UiKit.dp(this, 6), 0, 0);
            int num = 0;
            for (int i = 0; i < queue.size(); i++) {
                if (albumDetail.equals(queue.get(i).album)) {
                    num++;
                    songRow(albumDyn, i, num, false, false);
                }
            }
            return;
        }
        ArrayList<String> albums = distinct(false);
        if (albums.isEmpty()) {
            emptyState(albumDyn, "Belum ada album", "Album dari antrean akan muncul di sini.");
            return;
        }
        countHeading(albumDyn, "Album", albums.size() + " album");
        for (String album : albums) {
            final String value = album;
            LinearLayout r = new LinearLayout(this);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setMinimumHeight(UiKit.dp(this, 64));
            r.setOnClickListener(v -> { albumDetail = value; rebuildAlbums(); });
            albumDyn.addView(r, new LinearLayout.LayoutParams(-1, -2));
            TextView cover = UiKit.makeCover(this, 16);
            cover.setText(UiKit.initials(value));
            cover.setBackground(UiKit.coverBg(this, value));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(UiKit.dp(this, 48), UiKit.dp(this, 48));
            clp.setMargins(0, 0, UiKit.dp(this, 12), 0);
            r.addView(cover, clp);
            TextView name = new TextView(this);
            name.setText(value);
            name.setTextSize(16);
            name.setTypeface(Typeface.DEFAULT_BOLD);
            name.setTextColor(TEXT);
            name.setMaxLines(1);
            name.setEllipsize(TextUtils.TruncateAt.END);
            r.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
            TextView count = new TextView(this);
            count.setText(countOf(false, value) + " lagu");
            count.setTextSize(13);
            count.setTextColor(SECONDARY);
            r.addView(count, new LinearLayout.LayoutParams(-2, -2));
        }
    }

    private void rebuildPlaylist() {
        if (playlistDyn == null) return;
        playlistDyn.removeAllViews();
        playlistShuffle = null;
        if (queue.isEmpty()) {
            emptyState(playlistDyn, "Playlist kosong", "Antreanmu kosong. Cari lagu atau buka file untuk membuat playlist.");
            return;
        }
        TextView h = UiKit.tv(this, playlistDyn, "Playlist kamu", 26, TEXT);
        h.setTypeface(Typeface.DEFAULT_BOLD);
        h.setPadding(0, UiKit.dp(this, 16), 0, 0);
        UiKit.tv(this, playlistDyn, "Oleh kamu \u00b7 " + queue.size() + " lagu", 14, SECONDARY).setPadding(0, UiKit.dp(this, 6), 0, 0);
        LinearLayout actions = new LinearLayout(this);
        actions.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(-1, UiKit.dp(this, 52));
        alp.setMargins(0, UiKit.dp(this, 14), 0, 0);
        playlistDyn.addView(actions, alp);
        Button play = new Button(this);
        play.setText("\u25b6 Putar");
        play.setTextSize(15);
        play.setTextColor(0xffffffff);
        play.setAllCaps(false);
        play.setBackground(UiKit.rounded(this, RED, 26));
        play.setOnClickListener(v -> { Song first = songAt(0); if (first != null) selectEntry(first.entryId); });
        actions.addView(play, new LinearLayout.LayoutParams(0, UiKit.dp(this, 52), 1));
        playlistShuffle = new Button(this);
        playlistShuffle.setText("Acak");
        playlistShuffle.setTextSize(15);
        playlistShuffle.setAllCaps(false);
        playlistShuffle.setBackground(UiKit.rounded(this, CONTROL, 26));
        playlistShuffle.setOnClickListener(v -> toggleShuffle());
        LinearLayout.LayoutParams acalp = new LinearLayout.LayoutParams(0, UiKit.dp(this, 52), 1);
        acalp.setMargins(UiKit.dp(this, 12), 0, 0, 0);
        actions.addView(playlistShuffle, acalp);
        TextView listHeading = UiKit.tv(this, playlistDyn, "Daftar putar", 20, TEXT);
        listHeading.setTypeface(Typeface.DEFAULT_BOLD);
        listHeading.setPadding(0, UiKit.dp(this, 20), 0, UiKit.dp(this, 8));
        for (int i = 0; i < queue.size(); i++) songRow(playlistDyn, i, i + 1, false, false);
    }

    private void rebuildRecap() {
        if (recapDyn == null) return;
        recapDyn.removeAllViews();
        if (queue.isEmpty()) {
            emptyState(recapDyn, "Belum ada rekap", "Rekap dibuat dari lagu di antrean saat ini.");
            return;
        }
        TextView big = UiKit.tv(this, recapDyn, String.valueOf(queue.size()), 44, TEXT);
        big.setTypeface(Typeface.DEFAULT_BOLD);
        big.setPadding(0, UiKit.dp(this, 24), 0, 0);
        UiKit.tv(this, recapDyn, "lagu di antrean saat ini", 16, TEXT);
        UiKit.tv(this, recapDyn, queue.size() + " lagu \u00b7 " + distinct(true).size() + " artis berbeda", 14, SECONDARY).setPadding(0, UiKit.dp(this, 6), 0, 0);
        String best = null;
        int bestCount = 0;
        for (String artist : distinct(true)) {
            int c = countOf(true, artist);
            if (c > bestCount) { bestCount = c; best = artist; }
        }
        if (best != null) {
            UiKit.tv(this, recapDyn, "Artis terbanyak: " + best + " (" + bestCount + " lagu)", 14, SECONDARY).setPadding(0, UiKit.dp(this, 14), 0, 0);
        }
        TextView h = UiKit.tv(this, recapDyn, "Di antrean saat ini", 20, TEXT);
        h.setTypeface(Typeface.DEFAULT_BOLD);
        h.setPadding(0, UiKit.dp(this, 22), 0, UiKit.dp(this, 8));
        for (int i = 0; i < queue.size(); i++) songRow(recapDyn, i, i + 1, false, false);
    }

    private void rebuildLibraryCounts() {
        if (libLikedRight != null) libLikedRight.setText("0 lagu");
        if (libPlaylistRight != null) libPlaylistRight.setText(queue.size() + " lagu");
        if (libDeviceRight != null) libDeviceRight.setText(localCount() + " lagu");
        if (libRecentRight != null) libRecentRight.setText(queue.isEmpty() ? "Kosong" : queue.size() + " lagu");
        if (recapCardSub != null) recapCardSub.setText(queue.isEmpty() ? "Belum ada lagu di antrean" : queue.size() + " lagu di antrean saat ini");
        if (searchHeading != null) searchHeading.setText(searchResults.isEmpty() ? "Hasil pencarian" : "Hasil pencarian \u00b7 " + searchResults.size());
        if (queueCount != null) queueCount.setText(queue.size() + " lagu");
    }

    private void rebuildLists() {
        rebuildHome();
        rebuildDevice();
        rebuildRecent();
        rebuildLiked();
        rebuildArtists();
        rebuildAlbums();
        rebuildPlaylist();
        rebuildRecap();
        rebuildLibraryCounts();
    }

    @Override public void onBackPressed() {
        if (section == S_LYRICS) { showSection(S_PLAYER); return; }
        if (section == S_PLAYER || section == S_QUEUE) { showSection(lastTab); return; }
        if (section == S_ARTIST && artistDetail != null) { artistDetail = null; rebuildArtists(); return; }
        if (section == S_ALBUM && albumDetail != null) { albumDetail = null; rebuildAlbums(); return; }
        if (section == S_HOME || section == S_SEARCH) { super.onBackPressed(); return; }
        showSection(S_LIBRARY);
    }

    private Song queueTargetSong(RowTarget target) {
        if (target == null || target.listId != QUEUE_LIST_ID || target.revision != queueRevision) return null;
        if (target.entryId > 0) return entryById(target.entryId);
        int pos = (int)target.index;
        return pos >= 0 && pos < queue.size() ? queue.get(pos) : null;
    }

    private Song searchTargetSong(RowTarget target) {
        if (target == null || target.listId != SEARCH_LIST_ID || target.revision != searchRevision) return null;
        if (target.entryId != 0) return null;
        int pos = (int)target.index;
        return pos >= 0 && pos < searchResults.size() ? searchResults.get(pos) : null;
    }

    private void selectTarget(RowTarget target) {
        Song song = queueTargetSong(target);
        if (song != null) selectEntry(song.entryId);
    }

    private void playSearchResult(RowTarget target) {
        if (searchTargetSong(target) == null) return;
        playContext(new ArrayList<>(searchResults), (int)target.index);
    }

    private void showSearchMenu(View anchor, RowTarget target) {
        if (searchTargetSong(target) == null) return;
        PopupMenu menu = new PopupMenu(this, anchor);
        menu.getMenu().add("Putar sekarang").setOnMenuItemClickListener(item -> {
            playSearchResult(target);
            return true;
        });
        menu.getMenu().add("Putar berikutnya").setOnMenuItemClickListener(item -> {
            Song song = searchTargetSong(target);
            if (song != null) insertAfterCurrent(song);
            return true;
        });
        menu.getMenu().add("Tambah ke antrean").setOnMenuItemClickListener(item -> {
            Song song = searchTargetSong(target);
            if (song != null) addToQueue(song);
            return true;
        });
        menu.getMenu().add("Tutup");
        menu.show();
    }

    private void setQueue(List<Song> songs) {
        boolean shuffleActive = shuffledOrder != null;
        clear();
        queue.clear();
        for (Song song : songs) queue.add(queueCopy(song));
        index = -1;
        shuffledOrder = null;
        undoSnapshot = null;
        if (shuffleActive && !queue.isEmpty()) shuffleQueueOrder();
        artistDetail = null;
        albumDetail = null;
        queueRevision++;
        if (title != null) title.setText("Pilih lagu");
        rebuildLists();
        syncNow();
        saveSession();
    }

    private void setSearchStatus(String message) {
        if (searchStatus != null) searchStatus.setText(message);
    }

    static String searchErrorMessage(Throwable failure) {
        String message = failure == null || failure.getMessage() == null ? "" : failure.getMessage().toLowerCase(Locale.ROOT);
        if (message.contains("forbidden") || message.contains("private") || message.contains("401") || message.contains("403")
                || message.contains("region") || message.contains("country") || message.contains("not available")) {
            return "Konten mungkin privat atau tidak tersedia di wilayah Anda.";
        }
        if (message.contains("unavailable") || message.contains("timeout") || message.contains("timed out")
                || message.contains("connect") || message.contains("network") || message.contains("host")) {
            return "Layanan tidak tersedia atau koneksi bermasalah. Coba lagi.";
        }
        if (message.contains("invalid")) return "Permintaan pencarian tidak valid.";
        if (message.contains("playable")) return "Tidak ada sumber yang dapat diputar untuk item ini.";
        return "Pencarian gagal. Coba lagi atau buka file audio.";
    }

    private static String looksLikeUrl(String text) {
        if (text == null) return "";
        String lower = text.trim().toLowerCase(Locale.ROOT);
        if (lower.contains("://") || lower.startsWith("youtu.be") || lower.startsWith("youtube.com")
                || lower.startsWith("music.youtube.com") || lower.startsWith("www.youtube.com")
                || lower.startsWith("m.youtube.com")) return lower;
        return "";
    }

    private static Song songFromTrack(JSONObject track, String mediaId) {
        if (track == null) return null;
        String id = mediaId == null ? "" : mediaId;
        if (id.isEmpty()) id = track.optString("video_id", "");
        if (id.isEmpty()) return null;
        String name = track.optString("title", "");
        if (name.isEmpty()) name = id;
        String artist = track.optString("artist", "");
        String album = track.optString("album", "");
        long durationMs = 0;
        Object rawDuration = track.opt("duration_ms");
        if (rawDuration instanceof Number) durationMs = ((Number)rawDuration).longValue();
        if (durationMs < 0) durationMs = 0;
        return new Song(name, artist, album, durationMs, id, null, 0, "search");
    }

    private ArrayList<Song> filterSearchTracks(ArrayList<Song> source, String filter) {
        ArrayList<Song> out = new ArrayList<>();
        if (source == null || source.isEmpty()) return out;
        try {
            JSONObject payload = new JSONObject();
            payload.put("filter", filter);
            JSONArray tracks = new JSONArray();
            for (Song song : source) {
                JSONObject track = new JSONObject();
                track.put("video_id", song.id);
                track.put("title", song.name);
                track.put("artist", song.artist);
                track.put("album", song.album);
                track.put("duration_ms", song.durationMs);
                tracks.put(track);
            }
            payload.put("tracks", tracks);
            Object result = Catalog.call("search.filter_tracks", payload);
            if (result instanceof JSONArray) {
                JSONArray filtered = (JSONArray)result;
                for (int i = 0; i < filtered.length(); i++) {
                    Song song = songFromTrack(filtered.optJSONObject(i), "");
                    if (song != null) out.add(song);
                }
                return out;
            }
        } catch (Exception ignored) { }
        String label = filter == null ? "" : filter.trim().toLowerCase(Locale.ROOT);
        boolean known = "album".equals(label) || "artis".equals(label) || "video".equals(label)
                || "playlist".equals(label) || "podcast".equals(label) || "episode".equals(label);
        for (Song song : source) {
            boolean keep;
            if (!known) keep = true;
            else if ("album".equals(label)) keep = !song.album.isEmpty();
            else if ("artis".equals(label)) keep = !song.artist.isEmpty();
            else keep = false;
            if (keep) out.add(song);
        }
        return out;
    }

    private void updateSearchHeading() {
        if (searchHeading != null) {
            searchHeading.setText(searchResults.isEmpty() ? "Hasil pencarian" : "Hasil pencarian \u00b7 " + searchResults.size());
        }
    }

    private void applySearchFilter(boolean announce) {
        int selected = Math.max(0, Math.min(searchFilterSelected, SEARCH_FILTERS.length - 1));
        searchResults.clear();
        searchResults.addAll(filterSearchTracks(searchAllResults, SEARCH_FILTERS[selected]));
        searchRevision++;
        if (searchRows != null) searchRows.notifyDataSetChanged();
        updateSearchHeading();
        if (announce && searchStatus != null && !searchAllResults.isEmpty()) {
            if (searchResults.isEmpty()) searchStatus.setText("Filter " + SEARCH_FILTERS[selected] + " belum memiliki hasil.");
            else searchStatus.setText(searchResults.size() + " dari " + searchAllResults.size() + " hasil ditampilkan.");
        }
    }

    private void recordSearch(String text) {
        searchHistory.clear();
        searchHistory.addAll(addSearchHistory(searchHistory, text));
        saveSearchHistory(this, PROFILE_GUEST, searchHistory);
        updateSearchSuggestions();
    }

    private void setSearchResults(ArrayList<Song> found, String message) {
        searchAllResults.clear();
        searchAllResults.addAll(found);
        applySearchFilter(false);
        setSearchStatus(message);
    }

    private void openUrlTrack(String videoId) {
        Song song = new Song(videoId, "YouTube Music", "", 0, videoId, null, 0, "url");
        ArrayList<Song> tracks = new ArrayList<>();
        tracks.add(song);
        playContext(tracks, 0);
        setSearchStatus("Memutar lagu dari tautan YouTube Music.");
    }

    private void search() {
        String text = query.getText().toString().trim();
        if (text.isEmpty()) return;
        showHistorySuggestions = false;
        updateSearchSuggestions();
        InputMethodManager imm = getSystemService(InputMethodManager.class);
        if (imm != null) imm.hideSoftInputFromWindow(query.getWindowToken(), 0);
        final int token = ++searchGeneration;
        setSearchStatus("Mencari\u2026");
        final String urlLike = looksLikeUrl(text);
        worker.execute(() -> {
            JSONObject parsedMedia = null;
            try {
                Object parsed = Catalog.call("search.parse_url", new JSONObject().put("text", text));
                if (parsed instanceof JSONObject) parsedMedia = (JSONObject)parsed;
            } catch (Exception ignored) { }
            if (parsedMedia != null) {
                String kind = parsedMedia.optString("kind", "");
                final String mediaId = parsedMedia.optString("id", "");
                if ("track".equals(kind) && !mediaId.isEmpty()) {
                    main.post(() -> {
                        if (token != searchGeneration) return;
                        recordSearch(text);
                        openUrlTrack(mediaId);
                    });
                    return;
                }
                if ("playlist".equals(kind) || "artist".equals(kind)) {
                    final String label = "playlist".equals(kind) ? "playlist" : "artis";
                    main.post(() -> {
                        if (token != searchGeneration) return;
                        recordSearch(text);
                        setSearchStatus("Tautan " + label + " dikenali (" + mediaId + "). Buka di YouTube Music untuk melihat isinya.");
                    });
                    return;
                }
            }
            if (!urlLike.isEmpty()) {
                main.post(() -> {
                    if (token != searchGeneration) return;
                    setSearchStatus("Tautan YouTube tidak valid atau tidak didukung. Periksa kembali tautan.");
                });
                return;
            }
            try {
                JSONObject page = Catalog.searchPage(text);
                JSONArray items = page.optJSONArray("items");
                ArrayList<Song> songs = new ArrayList<>();
                if (items != null) {
                    for (int i = 0; i < items.length(); i++) {
                        JSONObject item = items.optJSONObject(i);
                        if (item == null) continue;
                        JSONObject media = item.optJSONObject("media");
                        JSONObject track = item.optJSONObject("track");
                        Song song = songFromTrack(track, media != null ? media.optString("id", "") : "");
                        if (song != null) songs.add(song);
                    }
                }
                final ArrayList<Song> found = songs;
                main.post(() -> {
                    if (token != searchGeneration) return;
                    recordSearch(text);
                    if (found.isEmpty()) setSearchResults(new ArrayList<>(), "Tidak ada lagu ditemukan.");
                    else setSearchResults(found, found.size() + " lagu ditemukan.");
                });
            } catch (Exception failure) {
                main.post(() -> {
                    if (token == searchGeneration) setSearchStatus(searchErrorMessage(failure));
                });
            }
        });
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != 1 || result != RESULT_OK || data == null) return;
        ClipData clips = data.getClipData();
        ArrayList<Song> songs = new ArrayList<>();
        for (int i = 0; i < (clips == null ? 1 : clips.getItemCount()); i++) {
            Uri uri = clips == null ? data.getData() : clips.getItemAt(i).getUri();
            if (uri == null || !"content".equals(uri.getScheme())) continue;
            takeReadPermission(uri);
            String name = "Audio " + (i + 1);
            try (Cursor c = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                if (c != null && c.moveToFirst() && !c.isNull(0)) name = c.getString(0);
            } catch (RuntimeException ignored) { }
            songs.add(new Song(name, "", "", 0, uri.toString(), uri, 0, "local"));
        }
        if (!songs.isEmpty()) setQueue(songs);
    }

    private void selectIndexAt(int i, long resumeMs) {
        if (i < 0 || i >= queue.size()) return;
        clear();
        index = i;
        pendingPositionMs = Math.max(0, resumeMs);
        Song song = queue.get(i);
        if (title != null) title.setText(song.name);
        rebuildLists();
        syncNow();
        loadCurrent(song);
        saveSession();
    }

    private void selectIndex(int i) {
        selectIndexAt(i, 0);
    }

    private void selectEntry(long entryId) {
        int pos = findEntry(entryId);
        if (pos >= 0) selectIndex(pos);
    }

    private boolean localUriAvailable(Uri uri) {
        if (uri == null) return false;
        if (!"content".equals(uri.getScheme())) return true;
        try (ParcelFileDescriptor descriptor = getContentResolver().openFileDescriptor(uri, "r")) {
            return descriptor != null;
        } catch (Exception failure) {
            return false;
        }
    }

    private void loadCurrent(Song song) {
        final long startAt = Math.max(0, pendingPositionMs);
        if (song.file != null) {
            if (!localUriAvailable(song.file)) {
                failed();
                return;
            }
            prepare(song.file, startAt);
            return;
        }
        final int token = generation;
        final String id = song.id;
        worker.execute(() -> {
            try {
                Uri uri = Uri.parse(Catalog.fetch(true, id));
                main.post(() -> { if (token == generation) prepare(uri, startAt); });
            } catch (Exception failure) {
                main.post(() -> { if (token == generation) failed(failure); });
            }
        });
    }

    void prepare(Uri uri) {
        prepare(uri, 0);
    }

    private void prepare(Uri uri, final long startAtMs) {
        MediaPlayer p = new MediaPlayer();
        player = p;
        try {
            p.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build());
            p.setOnPreparedListener(mp -> {
                if (player != mp) return;
                int duration = mp.getDuration();
                if (startAtMs > 0) {
                    int target = duration > 0 ? (int)Math.min(startAtMs, duration) : (int)Math.min(startAtMs, Integer.MAX_VALUE);
                    try {
                        mp.seekTo(target);
                    } catch (RuntimeException ignored) { }
                }
                pendingPositionMs = 0;
                ready = true;
                position.setEnabled(duration > 0);
                position.setMax(Math.max(1, duration));
                if (durationLabel != null) durationLabel.setText(duration > 0 ? fmt(duration) : "0:00");
                if (foreground) start();
                else syncNow();
            });
            p.setOnErrorListener((mp, what, extra) -> { if (mp == player) failed(); return true; });
            p.setOnCompletionListener(mp -> { if (mp == player) nextNatural(); });
            p.setDataSource(this, uri);
            p.prepareAsync();
        } catch (Exception e) { failed(); }
    }

    private void next() {
        if (queue.isEmpty()) return;
        try {
            applyQueueDecision(queueDecision("queue.next", false, 0));
        } catch (Exception failure) {
            android.util.Log.w("BloodWave", "queue.next failed", failure);
        }
    }

    private void nextNatural() {
        if (queue.isEmpty()) return;
        try {
            applyQueueDecision(queueDecision("queue.next", true, 0));
        } catch (Exception failure) {
            android.util.Log.w("BloodWave", "queue.next natural failed", failure);
            next();
        }
    }

    private void updateMiniProgress(int pos, int dur) {
        if (miniProgressFill == null) return;
        View parent = (View) miniProgressFill.getParent();
        int w = parent != null ? parent.getWidth() : 0;
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) miniProgressFill.getLayoutParams();
        lp.width = dur > 0 ? Math.max(0, Math.min(w, (int) (w * (long) pos / dur))) : 0;
        miniProgressFill.setLayoutParams(lp);
    }

    private final Runnable update = new Runnable() {
        public void run() {
            if (!ready || !player.isPlaying()) return;
            if (!position.isPressed()) {
                int pos = player.getCurrentPosition();
                position.setProgress(pos);
                if (curTime != null) curTime.setText(fmt(pos));
                if (durationLabel != null && player.getDuration() > 0) durationLabel.setText(fmt(player.getDuration()));
                updateMiniProgress(pos, Math.max(1, player.getDuration()));
                if (queueSeek != null) {
                    queueSeek.setMax(Math.max(1, player.getDuration()));
                    queueSeek.setProgress(pos);
                }
                if (queueTimeCur != null) queueTimeCur.setText(fmt(pos));
                if (queueTimeDur != null) queueTimeDur.setText(fmt(Math.max(0, player.getDuration())));
            }
            long now = SystemClock.elapsedRealtime();
            if (now - lastPeriodicSave >= 5000) {
                lastPeriodicSave = now;
                saveSession();
            }
            main.postDelayed(this, 400);
        }
    };

    private void start() {
        if (audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            if (playerState != null) playerState.setText("Audio sibuk. Tekan Putar untuk mencoba lagi.");
            syncPlayButtons();
            return;
        }
        player.start();
        syncPlayButtons();
        syncNow();
        main.removeCallbacks(update);
        main.post(update);
    }

    private void pause() {
        if (ready && player.isPlaying()) {
            player.pause();
            syncPlayButtons();
            syncNow();
            audio.abandonAudioFocusRequest(focus);
            saveSession();
        }
    }

    private void clear() {
        generation++;
        main.removeCallbacks(update);
        ready = false;
        pendingPositionMs = 0;
        restoredPaused = false;
        if (player != null) player.release();
        player = null;
        if (audio != null && focus != null) audio.abandonAudioFocusRequest(focus);
        if (position != null) {
            position.setEnabled(false);
            position.setProgress(0);
        }
        if (curTime != null) curTime.setText("0:00");
        if (durationLabel != null) durationLabel.setText("0:00");
        updateMiniProgress(0, 1);
        if (queueSeek != null) queueSeek.setProgress(0);
        if (queueTimeCur != null) queueTimeCur.setText("0:00");
        if (queueTimeDur != null) queueTimeDur.setText("0:00");
        syncPlayButtons();
    }

    private void failed() {
        failed(null);
    }

    private void failed(Throwable failure) {
        clear();
        syncNow();
        if (playerState != null) playerState.setText(failure == null ? "Lagu tidak tersedia. Pilih lagu lain." : searchErrorMessage(failure));
    }

    int sessionQueueSize() { return queue.size(); }
    long sessionCurrentEntryId() { return currentEntryId(); }
    int sessionRepeatMode() { return repeatMode; }
    boolean sessionShuffleActive() { return shuffledOrder != null; }
    long sessionPositionMs() { return currentPositionMs(); }
    boolean sessionReady() { return ready; }

    @Override protected void onStart() { super.onStart(); foreground = true; }
    @Override protected void onPause() { saveSession(); super.onPause(); }
    @Override protected void onStop() { foreground = false; pause(); saveSession(); super.onStop(); }
    @Override protected void onDestroy() {
        saveSession();
        clear();
        worker.shutdownNow();
        main.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}
