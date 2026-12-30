package com.nazrulfajar.bloodwave;

import android.app.Activity;
import android.app.AlertDialog;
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
import android.text.InputType;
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
    private static final int S_RECAP = 10, S_PLAYER = 11, S_QUEUE = 12, S_LYRICS = 13, S_TRACK = 14;
    private static final int S_SAVED = 15, S_PODCASTS = 16, S_DOWNLOADS = 17;
    private static final String[] HOME_MOODS = {"Semua", "Senja akustik", "Fokus", "Jazz malam", "Indie lokal"};
    private static final int PLAY_HISTORY_LIMIT = 100;
    private static final int PLAY_HISTORY_MAX_BYTES = 1024 * 1024;
    private static final int SAVED_DETAILS_LIMIT = 500;
    private static final int LIBRARY_MAX_ITEMS = 5000;
    private static final int LIBRARY_MAX_DEVICE_FILES = 5000;
    private static final int LIBRARY_MAX_BYTES = 4 * 1024 * 1024;
    private static final int PLAYLIST_MAX_ITEMS = 5000;
    private static final int PLAYLIST_MAX_COUNT = 500;
    private static final int PLAYLIST_MAX_BYTES = 4 * 1024 * 1024;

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
    private ListView searchList;
    private int searchScrollTop;
    private boolean showHistorySuggestions = true;
    private final Handler main = new Handler(Looper.getMainLooper());

    private Button shuffleButton, repeatButton, playlistShuffle;
    private TextView miniArtist, miniCover, curTime, durationLabel, playerTitle, playerArtist;
    private TextView playerState, playerCover, searchHeading, queueCount, queueTitle, queueArtist;
    private TextView queueState, queueCover, lyricsTitle, lyricsArtist, lyricsCover, recapCardSub;
    private TextView libLikedRight, libPlaylistRight, libDeviceRight, libRecentRight;
    private TextView libSavedRight, libFollowingRight, libPodcastRight, libDownloadRight;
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
    private LinearLayout homeDyn, deviceDyn, recentDyn, likedDyn, artistDyn, albumDyn, playlistDyn, recapDyn, trackDetailDyn;
    private LinearLayout savedDyn, podcastDyn, downloadDyn;
    private int section = S_HOME, lastTab = S_HOME, moodSelected, searchFilterSelected, overlayReturn = -1;
    private ArrayList<Long> shuffledOrder;
    private QueueSnapshot undoSnapshot;
    private MediaRef artistDetailRef, albumDetailRef, playlistDetailRef, trackDetailRef;
    private final PlayHistory playHistory = new PlayHistory();
    private final Library library = new Library();
    private final PlaylistStore playlists = new PlaylistStore();
    private boolean artistsFollowedOnly;
    private final HashMap<String, String> detailNames = new HashMap<>();
    private final ArrayList<BackState> backStack = new ArrayList<>();
    private int[] sectionScroll = new int[20];
    private int homeHistoryLimit = 8, homeQuickLimit = 9, recentLimit = 20;
    private String lastHistoryKey = "";
    private long lastHistoryEntryId = -1;

    private static final class BackState {
        int section, moodSelected, searchFilterSelected, scrollY, homeHistoryLimit, homeQuickLimit, recentLimit;
        MediaRef artistRef, albumRef, playlistRef, trackRef;
        String queryText;
        boolean artistsFollowedOnly;
    }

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

    static final class MediaRef {
        final String source, kind, id;
        MediaRef(String source, String kind, String id) {
            this.source = source == null ? "" : source;
            this.kind = kind == null ? "" : kind;
            this.id = id == null ? "" : id;
        }
        boolean valid() { return !source.isEmpty() && !kind.isEmpty() && !id.isEmpty(); }
        String key() { return source + ":" + kind + ":" + id; }
        @Override public boolean equals(Object other) {
            if (!(other instanceof MediaRef)) return false;
            MediaRef ref = (MediaRef)other;
            return source.equals(ref.source) && kind.equals(ref.kind) && id.equals(ref.id);
        }
        @Override public int hashCode() { return key().hashCode(); }
        @Override public String toString() { return key(); }
    }

    static final class Song {
        final String name, artist, album, duration, id, origin;
        final String artistId, albumId, kind;
        final long durationMs, entryId, discNo, trackNo;
        final Uri file;
        Song(String name, String artist, String album, long durationMs, String id, Uri file, long entryId, String origin) {
            this(name, artist, album, durationMs, id, file, entryId, origin, "", "", 0, 0, "");
        }
        Song(String name, String artist, String album, long durationMs, String id, Uri file, long entryId, String origin,
                String artistId, String albumId, long discNo, long trackNo, String kind) {
            this.name = name == null ? "" : name;
            this.artist = artist == null ? "" : artist;
            this.album = album == null ? "" : album;
            this.durationMs = Math.max(0, durationMs);
            this.duration = Catalog.formatDuration(this.durationMs);
            this.id = id == null ? "" : id;
            this.file = file;
            this.entryId = entryId;
            this.origin = origin == null || origin.isEmpty() ? "queue" : origin;
            this.artistId = artistId == null ? "" : artistId;
            this.albumId = albumId == null ? "" : albumId;
            this.discNo = Math.max(0, discNo);
            this.trackNo = Math.max(0, trackNo);
            this.kind = kind == null ? "" : kind;
        }
        @Override public String toString() { return name; }
    }

    static final class HistoryItem {
        final long entryId, durationMs, discNo, trackNo;
        final MediaRef media;
        final String origin, videoId, title, artist, album, artistId, albumId, kind;
        HistoryItem(long entryId, MediaRef media, String origin, String videoId, String title, String artist, String album,
                long durationMs, String artistId, String albumId, long discNo, long trackNo, String kind) {
            this.entryId = Math.max(0, entryId);
            this.media = media;
            this.origin = origin == null || origin.isEmpty() ? "queue" : origin;
            this.videoId = videoId == null ? "" : videoId;
            this.title = title == null ? "" : title;
            this.artist = artist == null ? "" : artist;
            this.album = album == null ? "" : album;
            this.durationMs = Math.max(0, durationMs);
            this.artistId = artistId == null ? "" : artistId;
            this.albumId = albumId == null ? "" : albumId;
            this.discNo = Math.max(0, discNo);
            this.trackNo = Math.max(0, trackNo);
            this.kind = kind == null ? "" : kind;
        }
        String key() { return media == null ? "" : media.key(); }
    }

    static final class PlayHistory {
        String profile = PROFILE_GUEST;
        boolean paused;
        final ArrayList<HistoryItem> entries = new ArrayList<>();
    }

    static MediaRef mediaRefOf(Song song) {
        if (song == null) return new MediaRef("", "", "");
        if (song.file != null) return new MediaRef("local", "file", song.file.toString());
        return new MediaRef("youtube_music", "track", song.id);
    }

    static MediaRef artistRefOf(Song song) {
        if (song == null || song.artist.trim().isEmpty()) return null;
        String source = song.file != null ? "local" : "youtube_music";
        String id = song.artistId.trim().isEmpty() ? "legacy:" + song.artist.trim() : song.artistId.trim();
        return new MediaRef(source, "artist", id);
    }

    static MediaRef albumRefOf(Song song) {
        if (song == null || song.album.trim().isEmpty()) return null;
        String source = song.file != null ? "local" : "youtube_music";
        String id = song.albumId.trim().isEmpty() ? "legacy:" + song.album.trim() : song.albumId.trim();
        return new MediaRef(source, "album", id);
    }

    private static MediaRef queuePlaylistRef() {
        return new MediaRef("local", "playlist", "queue");
    }

    private static boolean sameMedia(Song first, Song second) {
        return first != null && second != null && mediaRefOf(first).key().equals(mediaRefOf(second).key());
    }

    static HistoryItem historyItemOf(Song song) {
        MediaRef media = mediaRefOf(song);
        return new HistoryItem(song.entryId, media, song.origin, song.file == null ? song.id : "", song.name,
            song.artist, song.album, song.durationMs, song.artistId, song.albumId, song.discNo, song.trackNo, song.kind);
    }

    static Song songFromHistory(HistoryItem item) {
        if (item == null || item.media == null || !item.media.valid()) return null;
        boolean local = "local".equals(item.media.source);
        Uri file = local ? Uri.parse(item.media.id) : null;
        String songId = local ? item.media.id : (item.videoId.isEmpty() ? item.media.id : item.videoId);
        String title = item.title.isEmpty() ? item.media.id : item.title;
        return new Song(title, item.artist, item.album, item.durationMs, songId, file, 0, "history",
            item.artistId, item.albumId, item.discNo, item.trackNo, item.kind);
    }

    private static boolean validHistoryMedia(MediaRef media) {
        if (media == null) return false;
        if (media.source.isEmpty() || media.source.length() > 64) return false;
        if (media.kind.isEmpty() || media.kind.length() > 64) return false;
        if (media.id.isEmpty() || media.id.length() > 8192) return false;
        return !("local".equals(media.source) && !"file".equals(media.kind));
    }

    private static boolean validHistoryItem(HistoryItem item) {
        if (item == null || item.entryId <= 0 || !validHistoryMedia(item.media)) return false;
        if (item.origin.length() > 256 || item.kind.length() > 64) return false;
        return item.videoId.length() <= 4096 && item.title.length() <= 16384
            && item.artist.length() <= 16384 && item.album.length() <= 16384;
    }

    private static boolean validProfileName(String profile) {
        if (profile == null || profile.isEmpty() || profile.length() > 64) return false;
        for (int i = 0; i < profile.length(); i++) {
            char c = profile.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '_' || c == '-';
            if (!ok) return false;
        }
        return true;
    }

    static void addPlayHistory(PlayHistory history, HistoryItem item) {
        if (history == null || !validHistoryItem(item)) return;
        String key = item.media.key();
        for (int i = history.entries.size() - 1; i >= 0; i--) {
            HistoryItem old = history.entries.get(i);
            if (key.equals(old.key()) || (item.entryId > 0 && old.entryId == item.entryId)) history.entries.remove(i);
        }
        history.entries.add(0, item);
        while (history.entries.size() > PLAY_HISTORY_LIMIT) history.entries.remove(history.entries.size() - 1);
    }

    static boolean removePlayHistory(PlayHistory history, long entryId, String mediaKey) {
        if (history == null) return false;
        boolean removed = false;
        for (int i = history.entries.size() - 1; i >= 0; i--) {
            HistoryItem old = history.entries.get(i);
            if ((entryId > 0 && old.entryId == entryId) || (mediaKey != null && !mediaKey.isEmpty() && mediaKey.equals(old.key()))) {
                history.entries.remove(i);
                removed = true;
            }
        }
        return removed;
    }

    static int clearPlayHistory(PlayHistory history) {
        if (history == null) return 0;
        int removed = history.entries.size();
        history.entries.clear();
        return removed;
    }

    private static HistoryItem parseHistoryItem(JSONObject object) {
        if (object == null) return null;
        Long entryId = nonNegativeLong(object, "entry_id");
        if (entryId == null || entryId.longValue() <= 0) return null;
        JSONObject mediaValue = object.optJSONObject("media");
        JSONObject trackValue = object.optJSONObject("track");
        if (mediaValue == null || trackValue == null) return null;
        String source = stringValue(mediaValue, "source", false);
        String mediaKind = stringValue(mediaValue, "kind", false);
        String mediaId = stringValue(mediaValue, "id", false);
        if (source == null || mediaKind == null || mediaId == null) return null;
        if (!validHistoryMedia(new MediaRef(source, mediaKind, mediaId))) return null;
        String origin = stringValue(object, "origin", true);
        if (origin == null) return null;
        String videoId = stringValue(trackValue, "video_id", true);
        String title = stringValue(trackValue, "title", true);
        String artist = stringValue(trackValue, "artist", true);
        String album = stringValue(trackValue, "album", true);
        Long durationMs = nonNegativeLong(trackValue, "duration_ms");
        if (videoId == null || title == null || artist == null || album == null || durationMs == null) return null;
        String artistId = "";
        if (trackValue.has("artist_id")) {
            artistId = stringValue(trackValue, "artist_id", true);
            if (artistId == null) return null;
        }
        String albumId = "";
        if (trackValue.has("album_id")) {
            albumId = stringValue(trackValue, "album_id", true);
            if (albumId == null) return null;
        }
        String kind = "";
        if (trackValue.has("kind")) {
            kind = stringValue(trackValue, "kind", true);
            if (kind == null) return null;
        }
        Long discNo = trackValue.has("disc_no") ? nonNegativeLong(trackValue, "disc_no") : Long.valueOf(0);
        Long trackNo = trackValue.has("track_no") ? nonNegativeLong(trackValue, "track_no") : Long.valueOf(0);
        if (discNo == null || trackNo == null) return null;
        HistoryItem item = new HistoryItem(entryId.longValue(), new MediaRef(source, mediaKind, mediaId), origin, videoId,
            title, artist, album, durationMs.longValue(), artistId, albumId, discNo.longValue(), trackNo.longValue(), kind);
        return validHistoryItem(item) ? item : null;
    }

    private static JSONObject encodeHistoryItem(HistoryItem item) throws JSONException {
        JSONObject media = new JSONObject();
        media.put("source", item.media.source);
        media.put("kind", item.media.kind);
        media.put("id", item.media.id);
        JSONObject track = new JSONObject();
        track.put("video_id", item.videoId);
        track.put("title", item.title);
        track.put("artist", item.artist);
        track.put("album", item.album);
        track.put("duration_ms", item.durationMs);
        track.put("artist_id", item.artistId);
        track.put("album_id", item.albumId);
        track.put("disc_no", item.discNo);
        track.put("track_no", item.trackNo);
        track.put("kind", item.kind);
        JSONObject entry = new JSONObject();
        entry.put("entry_id", item.entryId);
        entry.put("media", media);
        entry.put("origin", item.origin);
        entry.put("track", track);
        return entry;
    }

    static PlayHistory parsePlayHistory(String raw) {
        if (raw == null || raw.trim().isEmpty()) return null;
        if (raw.getBytes(StandardCharsets.UTF_8).length > PLAY_HISTORY_MAX_BYTES) return null;
        try {
            JSONObject root = new JSONObject(raw);
            Long version = nonNegativeLong(root, "version");
            if (version == null || version.longValue() != 1) return null;
            String profile = stringValue(root, "profile", false);
            if (profile == null || !validProfileName(profile)) return null;
            Object pausedValue = root.opt("paused");
            if (!(pausedValue instanceof Boolean)) return null;
            JSONArray array = root.optJSONArray("entries");
            if (array == null || array.length() > PLAY_HISTORY_LIMIT) return null;
            PlayHistory parsed = new PlayHistory();
            parsed.profile = profile;
            parsed.paused = ((Boolean)pausedValue).booleanValue();
            LinkedHashSet<String> mediaKeys = new LinkedHashSet<>();
            LinkedHashSet<Long> entryIds = new LinkedHashSet<>();
            for (int i = 0; i < array.length(); i++) {
                HistoryItem item = parseHistoryItem(array.optJSONObject(i));
                if (item == null || !mediaKeys.add(item.key())) return null;
                if (item.entryId > 0 && !entryIds.add(Long.valueOf(item.entryId))) return null;
                parsed.entries.add(item);
            }
            return parsed;
        } catch (Exception failure) {
            return null;
        }
    }

    static String encodePlayHistory(PlayHistory history, String profile) {
        if (history == null) return null;
        try {
            String name = safeProfile(profile);
            if (!validProfileName(name)) return null;
            PlayHistory normalized = new PlayHistory();
            normalized.profile = name;
            normalized.paused = history.paused;
            LinkedHashSet<String> mediaKeys = new LinkedHashSet<>();
            LinkedHashSet<Long> entryIds = new LinkedHashSet<>();
            for (HistoryItem item : history.entries) {
                if (!validHistoryItem(item) || !mediaKeys.add(item.key()) || !entryIds.add(Long.valueOf(item.entryId))) continue;
                normalized.entries.add(item);
                if (normalized.entries.size() >= PLAY_HISTORY_LIMIT) break;
            }
            JSONObject root = new JSONObject();
            root.put("version", 1);
            root.put("profile", normalized.profile);
            root.put("paused", normalized.paused);
            JSONArray array = new JSONArray();
            for (HistoryItem item : normalized.entries) array.put(encodeHistoryItem(item));
            root.put("entries", array);
            return root.toString();
        } catch (Exception failure) {
            return null;
        }
    }

    static File playHistoryFile(Context context, String profile) {
        String safe = safeProfile(profile);
        return new File(new File(context.getFilesDir(), "profiles"), safe + ".plays.json");
    }

    static boolean savePlayHistory(Context context, String profile, PlayHistory history) {
        if (context == null || history == null) return false;
        String raw = encodePlayHistory(history, profile);
        if (raw == null) return false;
        File file = playHistoryFile(context, profile);
        File dir = file.getParentFile();
        if (dir != null && !dir.isDirectory() && !dir.mkdirs()) return false;
        File temp = new File(dir, file.getName() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(temp)) {
            out.write(raw.getBytes(StandardCharsets.UTF_8));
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

    static PlayHistory loadPlayHistory(Context context, String profile) {
        String name = safeProfile(profile);
        PlayHistory empty = new PlayHistory();
        empty.profile = name;
        if (context == null) return empty;
        File file = playHistoryFile(context, name);
        if (!file.exists()) return empty;
        try {
            if (file.length() > PLAY_HISTORY_MAX_BYTES) {
                deletePlayHistoryFile(context, name);
                return empty;
            }
            PlayHistory parsed = parsePlayHistory(readSnapshotFile(file));
            if (parsed == null || !name.equals(parsed.profile)) {
                deletePlayHistoryFile(context, name);
                return empty;
            }
            return parsed;
        } catch (Exception failure) {
            deletePlayHistoryFile(context, name);
            return empty;
        }
    }

    static boolean deletePlayHistoryFile(Context context, String profile) {
        if (context == null) return false;
        File file = playHistoryFile(context, profile);
        File temp = new File(file.getParentFile(), file.getName() + ".tmp");
        boolean removed = false;
        if (file.exists()) removed = file.delete() || removed;
        if (temp.exists()) removed = temp.delete() || removed;
        return removed;
    }

    static File savedDetailsFile(Context context, String profile) {
        String safe = safeProfile(profile);
        return new File(new File(context.getFilesDir(), "profiles"), safe + ".saved.json");
    }

    static MediaRef parseMediaRefKey(String key) {
        if (key == null) return null;
        String text = key.trim();
        if (text.isEmpty() || text.length() > 4096) return null;
        int first = text.indexOf(':');
        if (first <= 0) return null;
        int second = text.indexOf(':', first + 1);
        if (second <= first + 1 || second == text.length() - 1) return null;
        MediaRef ref = new MediaRef(text.substring(0, first), text.substring(first + 1, second), text.substring(second + 1));
        return ref.valid() ? ref : null;
    }

    private static ArrayList<String> decodeSavedDetails(String raw) {
        if (raw == null || raw.trim().isEmpty()) return null;
        try {
            JSONArray array = new JSONArray(raw);
            if (array.length() > SAVED_DETAILS_LIMIT) return null;
            ArrayList<String> out = new ArrayList<>();
            for (int i = 0; i < array.length(); i++) {
                Object value = array.opt(i);
                if (!(value instanceof String)) return null;
                MediaRef ref = parseMediaRefKey((String)value);
                if (ref == null || out.contains(ref.key())) return null;
                out.add(ref.key());
            }
            return out;
        } catch (Exception failure) {
            return null;
        }
    }

    static ArrayList<String> parseSavedDetails(String raw) {
        ArrayList<String> parsed = decodeSavedDetails(raw);
        return parsed == null ? new ArrayList<>() : parsed;
    }

    static String encodeSavedDetails(List<String> refs) {
        LinkedHashSet<String> seen = new LinkedHashSet<>();
        if (refs != null) {
            for (String raw : refs) {
                MediaRef ref = parseMediaRefKey(raw);
                if (ref != null && seen.size() < SAVED_DETAILS_LIMIT) seen.add(ref.key());
            }
        }
        JSONArray array = new JSONArray();
        for (String key : seen) array.put(key);
        return array.toString();
    }

    static ArrayList<String> loadSavedDetails(Context context, String profile) {
        if (context == null) return new ArrayList<>();
        String name = safeProfile(profile);
        File file = savedDetailsFile(context, name);
        if (!file.exists()) return new ArrayList<>();
        try {
            ArrayList<String> parsed = decodeSavedDetails(readSnapshotFile(file));
            if (parsed == null) {
                deleteSavedDetailsFile(context, name);
                return new ArrayList<>();
            }
            return parsed;
        } catch (Exception failure) {
            deleteSavedDetailsFile(context, name);
            return new ArrayList<>();
        }
    }

    static boolean saveSavedDetails(Context context, String profile, List<String> refs) {
        if (context == null) return false;
        String name = safeProfile(profile);
        File file = savedDetailsFile(context, name);
        File dir = file.getParentFile();
        if (dir != null && !dir.isDirectory() && !dir.mkdirs()) return false;
        File temp = new File(dir, file.getName() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(temp)) {
            out.write(encodeSavedDetails(refs).getBytes(StandardCharsets.UTF_8));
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

    static boolean deleteSavedDetailsFile(Context context, String profile) {
        if (context == null) return false;
        File file = savedDetailsFile(context, profile);
        File temp = new File(file.getParentFile(), file.getName() + ".tmp");
        boolean removed = false;
        if (file.exists()) removed = file.delete() || removed;
        if (temp.exists()) removed = temp.delete() || removed;
        return removed;
    }

    static ArrayList<Song> orderAlbumTracks(List<Song> tracks) {
        ArrayList<Song> out = new ArrayList<>();
        if (tracks != null) {
            for (Song song : tracks) if (song != null) out.add(song);
        }
        Collections.sort(out, new Comparator<Song>() {
            @Override public int compare(Song first, Song second) {
                int disc = Long.compare(first.discNo, second.discNo);
                if (disc != 0) return disc;
                return Long.compare(first.trackNo, second.trackNo);
            }
        });
        return out;
    }

    static ArrayList<Song> tracksForDetail(List<Song> source, MediaRef ref) {
        ArrayList<Song> out = new ArrayList<>();
        if (source == null || ref == null || !ref.valid()) return out;
        if ("album".equals(ref.kind)) {
            for (Song song : source) {
                if (song != null && ref.equals(albumRefOf(song))) out.add(song);
            }
            return orderAlbumTracks(out);
        }
        if ("artist".equals(ref.kind)) {
            for (Song song : source) {
                if (song != null && ref.equals(artistRefOf(song))) out.add(song);
            }
            return out;
        }
        if ("track".equals(ref.kind)) {
            for (Song song : source) {
                if (song != null && ref.equals(mediaRefOf(song))) out.add(song);
            }
            return out;
        }
        if ("playlist".equals(ref.kind)) {
            for (Song song : source) if (song != null) out.add(song);
        }
        return out;
    }

    static String homeMoodLabel(int index) {
        int bounded = Math.max(0, Math.min(index, HOME_MOODS.length - 1));
        return HOME_MOODS[bounded];
    }

    static ArrayList<Song> filterHomeQuickPicks(List<Song> tracks, int moodIndex) {
        ArrayList<Song> out = new ArrayList<>();
        if (tracks == null) return out;
        int bounded = Math.max(0, Math.min(moodIndex, HOME_MOODS.length - 1));
        if (bounded == 0) {
            for (Song song : tracks) if (song != null) out.add(song);
            return out;
        }
        String[][] keywords = {
            {},
            {"senja", "akustik", "acoustic", "chill", "sore"},
            {"fokus", "focus", "instrumental", "belajar", "study", "lofi", "lo-fi"},
            {"jazz", "malam", "night", "blues", "smooth"},
            {"indie", "lokal", "local", "daerah"}
        };
        for (Song song : tracks) {
            if (song == null) continue;
            String haystack = (song.name + " " + song.artist + " " + song.album + " " + song.kind).toLowerCase(Locale.ROOT);
            for (String keyword : keywords[bounded]) {
                if (haystack.contains(keyword)) {
                    out.add(song);
                    break;
                }
            }
        }
        return out;
    }

    static String shareText(MediaRef ref, String title, List<Song> tracks) {
        if (ref == null || !ref.valid()) return null;
        String url = safeShareUrl(ref);
        if (url != null) return url;
        if ("local".equals(ref.source) && "playlist".equals(ref.kind) && tracks != null && !tracks.isEmpty()) {
            StringBuilder out = new StringBuilder();
            for (Song song : tracks) {
                if (song == null || song.name.trim().isEmpty()) continue;
                if (out.length() > 0) out.append('\n');
                out.append(singleLineText(song.name));
                if (!song.artist.trim().isEmpty()) out.append(" - ").append(singleLineText(song.artist));
            }
            return out.length() == 0 ? null : out.toString();
        }
        return null;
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

    static final class DeviceFile {
        String id, title, artist, album, folder, mime;
        long durationMs, sizeBytes, lastModified;
        boolean selected = true;
        final LinkedHashSet<String> tags = new LinkedHashSet<>();
        DeviceFile(String id, String title, String artist, String album, String folder, String mime,
                long durationMs, long sizeBytes, long lastModified, boolean selected) {
            this.id = id == null ? "" : id;
            this.title = title == null ? "" : title;
            this.artist = artist == null ? "" : artist;
            this.album = album == null ? "" : album;
            this.folder = folder == null ? "" : folder;
            this.mime = mime == null ? "" : mime;
            this.durationMs = Math.max(0, durationMs);
            this.sizeBytes = Math.max(0, sizeBytes);
            this.lastModified = Math.max(0, lastModified);
            this.selected = selected;
        }
    }

    static final class Library {
        String profile = PROFILE_GUEST;
        final LinkedHashMap<String, String> reactions = new LinkedHashMap<>();
        final LinkedHashSet<String> saved = new LinkedHashSet<>();
        final LinkedHashSet<String> followedArtists = new LinkedHashSet<>();
        final LinkedHashSet<String> podcasts = new LinkedHashSet<>();
        final LinkedHashSet<String> downloads = new LinkedHashSet<>();
        final ArrayList<DeviceFile> deviceFiles = new ArrayList<>();
    }

    static boolean validLibraryKey(String key) {
        return parseMediaRefKey(key) != null;
    }

    static String reactionOf(Library library, String key) {
        if (library == null || key == null) return "";
        String value = library.reactions.get(key);
        return "like".equals(value) || "dislike".equals(value) ? value : "";
    }

    static boolean likeItem(Library library, String key) {
        if (library == null || !validLibraryKey(key)) return false;
        library.reactions.remove(key);
        library.reactions.put(key, "like");
        return true;
    }

    static boolean dislikeItem(Library library, String key) {
        if (library == null || !validLibraryKey(key)) return false;
        library.reactions.remove(key);
        library.reactions.put(key, "dislike");
        return true;
    }

    static boolean unlikeItem(Library library, String key) {
        if (library == null || key == null) return false;
        return library.reactions.remove(key) != null;
    }

    static ArrayList<String> likedKeys(Library library) {
        ArrayList<String> out = new ArrayList<>();
        if (library == null) return out;
        for (Map.Entry<String, String> entry : library.reactions.entrySet()) {
            if ("like".equals(entry.getValue()) && validLibraryKey(entry.getKey())) out.add(entry.getKey());
        }
        return out;
    }

    static ArrayList<String> dislikedKeys(Library library) {
        ArrayList<String> out = new ArrayList<>();
        if (library == null) return out;
        for (Map.Entry<String, String> entry : library.reactions.entrySet()) {
            if ("dislike".equals(entry.getValue()) && validLibraryKey(entry.getKey())) out.add(entry.getKey());
        }
        return out;
    }

    static boolean saveItem(Library library, String key) {
        if (library == null || !validLibraryKey(key)) return false;
        return library.saved.add(key);
    }

    static boolean removeSavedItem(Library library, String key) {
        if (library == null || key == null) return false;
        return library.saved.remove(key);
    }

    static boolean isSavedItem(Library library, String key) {
        return library != null && key != null && library.saved.contains(key);
    }

    static boolean followArtist(Library library, MediaRef ref) {
        return ref != null && followArtist(library, ref.key());
    }

    static boolean followArtist(Library library, String key) {
        if (library == null || !validLibraryKey(key)) return false;
        return library.followedArtists.add(key);
    }

    static boolean unfollowArtist(Library library, String key) {
        if (library == null || key == null) return false;
        return library.followedArtists.remove(key);
    }

    static boolean isFollowedArtist(Library library, String key) {
        return library != null && key != null && library.followedArtists.contains(key);
    }

    static boolean isFollowedArtist(Library library, MediaRef ref) {
        return ref != null && isFollowedArtist(library, ref.key());
    }

    static boolean addPodcast(Library library, String key) {
        if (library == null || !validLibraryKey(key)) return false;
        return library.podcasts.add(key);
    }

    static boolean removePodcast(Library library, String key) {
        if (library == null || key == null) return false;
        return library.podcasts.remove(key);
    }

    static boolean isPodcast(Library library, String key) {
        return library != null && key != null && library.podcasts.contains(key);
    }

    static boolean addDownload(Library library, String key) {
        if (library == null || !validLibraryKey(key)) return false;
        return library.downloads.add(key);
    }

    static boolean removeDownload(Library library, String key) {
        if (library == null || key == null) return false;
        return library.downloads.remove(key);
    }

    static boolean isDownload(Library library, String key) {
        return library != null && key != null && library.downloads.contains(key);
    }

    static boolean isDeviceMedia(MediaRef ref) {
        return ref != null && ref.valid() && "local".equals(ref.source) && "file".equals(ref.kind);
    }

    static boolean isOnlineMedia(MediaRef ref) {
        return ref != null && ref.valid() && "youtube_music".equals(ref.source);
    }

    private static String deviceFolder(Uri uri) {
        if (uri == null) return "";
        String path = uri.getPath();
        if (path == null) return "";
        int slash = path.lastIndexOf('/');
        return slash > 0 ? path.substring(0, slash) : "";
    }

    static DeviceFile deviceFileFromSong(Song song) {
        if (song == null || song.file == null) return null;
        return new DeviceFile(song.file.toString(), song.name, song.artist, song.album, deviceFolder(song.file),
            "", song.durationMs, 0, 0, true);
    }

    static Song songFromDeviceFile(DeviceFile file) {
        if (file == null || file.id.isEmpty()) return null;
        String title = file.title.isEmpty() ? file.id : file.title;
        return new Song(title, file.artist, file.album, file.durationMs, file.id, Uri.parse(file.id), 0, "device");
    }

    private static boolean validDeviceFile(DeviceFile file) {
        if (file == null || file.id.isEmpty() || file.id.length() > 4096) return false;
        if (file.id.indexOf('\n') >= 0 || file.id.indexOf('\r') >= 0) return false;
        if (file.title.length() > 16384 || file.artist.length() > 16384 || file.album.length() > 16384) return false;
        if (file.folder.length() > 4096 || file.mime.length() > 128) return false;
        if (file.durationMs < 0 || file.sizeBytes < 0 || file.lastModified < 0) return false;
        if (file.tags.size() > 64) return false;
        for (String tag : file.tags) {
            if (tag == null || tag.isEmpty() || tag.length() > 64) return false;
        }
        return true;
    }

    static int addDeviceFiles(Library library, List<DeviceFile> files) {
        if (library == null || files == null) return 0;
        LinkedHashSet<String> seen = new LinkedHashSet<>();
        for (DeviceFile existing : library.deviceFiles) if (validDeviceFile(existing)) seen.add(existing.id);
        int added = 0;
        for (DeviceFile file : files) {
            if (!validDeviceFile(file) || !seen.add(file.id)) continue;
            if (library.deviceFiles.size() >= LIBRARY_MAX_DEVICE_FILES) break;
            library.deviceFiles.add(file);
            added++;
        }
        return added;
    }

    static ArrayList<DeviceFile> mergeDeviceScan(List<DeviceFile> existing, List<DeviceFile> scanned) {
        ArrayList<DeviceFile> out = new ArrayList<>();
        LinkedHashSet<String> seen = new LinkedHashSet<>();
        if (existing != null) {
            for (DeviceFile file : existing) {
                if (!validDeviceFile(file) || !seen.add(file.id) || out.size() >= LIBRARY_MAX_DEVICE_FILES) continue;
                out.add(file);
            }
        }
        if (scanned != null) {
            for (DeviceFile file : scanned) {
                if (!validDeviceFile(file) || !seen.add(file.id) || out.size() >= LIBRARY_MAX_DEVICE_FILES) continue;
                out.add(file);
            }
        }
        return out;
    }

    static int rescanDeviceFiles(Library library, List<DeviceFile> scanned) {
        if (library == null) return 0;
        ArrayList<DeviceFile> merged = mergeDeviceScan(library.deviceFiles, scanned);
        int added = Math.max(0, merged.size() - library.deviceFiles.size());
        library.deviceFiles.clear();
        library.deviceFiles.addAll(merged);
        return added;
    }

    static boolean removeDeviceFile(Library library, String id) {
        if (library == null || id == null) return false;
        for (int i = library.deviceFiles.size() - 1; i >= 0; i--) {
            if (id.equals(library.deviceFiles.get(i).id)) {
                library.deviceFiles.remove(i);
                return true;
            }
        }
        return false;
    }

    static boolean tagDeviceFile(Library library, String id, String tag) {
        if (library == null || id == null || tag == null) return false;
        String value = tag.trim();
        if (value.isEmpty() || value.length() > 64) return false;
        for (DeviceFile file : library.deviceFiles) {
            if (id.equals(file.id)) {
                if (file.tags.contains(value) || file.tags.size() >= 64) return false;
                file.tags.add(value);
                return true;
            }
        }
        return false;
    }

    static boolean untagDeviceFile(Library library, String id, String tag) {
        if (library == null || id == null || tag == null) return false;
        for (DeviceFile file : library.deviceFiles) {
            if (id.equals(file.id)) return file.tags.remove(tag);
        }
        return false;
    }

    static ArrayList<DeviceFile> deviceFilesInFolder(Library library, String folder) {
        ArrayList<DeviceFile> out = new ArrayList<>();
        if (library == null) return out;
        String wanted = folder == null ? "" : folder;
        for (DeviceFile file : library.deviceFiles) if (wanted.equals(file.folder)) out.add(file);
        return out;
    }

    private static JSONObject encodeDeviceFile(DeviceFile file) throws JSONException {
        JSONObject object = new JSONObject();
        object.put("id", file.id);
        object.put("title", file.title);
        object.put("artist", file.artist);
        object.put("album", file.album);
        object.put("folder", file.folder);
        object.put("mime", file.mime);
        object.put("duration_ms", file.durationMs);
        object.put("size", file.sizeBytes);
        object.put("modified", file.lastModified);
        object.put("selected", file.selected);
        JSONArray tags = new JSONArray();
        for (String tag : file.tags) tags.put(tag);
        object.put("tags", tags);
        return object;
    }

    private static DeviceFile parseDeviceFile(JSONObject object) {
        if (object == null) return null;
        String id = stringValue(object, "id", false);
        String title = stringValue(object, "title", true);
        String artist = stringValue(object, "artist", true);
        String album = stringValue(object, "album", true);
        String folder = stringValue(object, "folder", true);
        String mime = stringValue(object, "mime", true);
        Long durationMs = nonNegativeLong(object, "duration_ms");
        Long size = nonNegativeLong(object, "size");
        Long modified = nonNegativeLong(object, "modified");
        Object selectedValue = object.opt("selected");
        JSONArray tagsValue = object.optJSONArray("tags");
        if (id == null || title == null || artist == null || album == null || folder == null || mime == null
                || durationMs == null || size == null || modified == null || !(selectedValue instanceof Boolean)
                || tagsValue == null || tagsValue.length() > 64) return null;
        DeviceFile file = new DeviceFile(id, title, artist, album, folder, mime, durationMs.longValue(),
            size.longValue(), modified.longValue(), ((Boolean)selectedValue).booleanValue());
        for (int i = 0; i < tagsValue.length(); i++) {
            Object raw = tagsValue.opt(i);
            if (!(raw instanceof String)) return null;
            String tag = (String)raw;
            if (tag.isEmpty() || tag.length() > 64 || !file.tags.add(tag)) return null;
        }
        return validDeviceFile(file) ? file : null;
    }

    private static JSONArray encodeLibraryKeys(Iterable<String> keys) throws JSONException {
        JSONArray array = new JSONArray();
        LinkedHashSet<String> seen = new LinkedHashSet<>();
        for (String key : keys) {
            if (!validLibraryKey(key) || !seen.add(key) || seen.size() > LIBRARY_MAX_ITEMS) continue;
            array.put(key);
        }
        return array;
    }

    private static ArrayList<String> parseLibraryKeys(JSONArray array, int max) {
        if (array == null || array.length() > max) return null;
        ArrayList<String> out = new ArrayList<>();
        LinkedHashSet<String> seen = new LinkedHashSet<>();
        for (int i = 0; i < array.length(); i++) {
            Object raw = array.opt(i);
            if (!(raw instanceof String)) return null;
            String key = (String)raw;
            if (!validLibraryKey(key) || !seen.add(key)) return null;
            out.add(key);
        }
        return out;
    }

    static String encodeLibrary(Library library, String profile) {
        if (library == null) return null;
        String name = safeProfile(profile);
        if (!validProfileName(name)) return null;
        try {
            JSONObject root = new JSONObject();
            root.put("version", 1);
            root.put("profile", name);
            JSONArray likes = new JSONArray();
            JSONArray dislikes = new JSONArray();
            LinkedHashSet<String> seenReactions = new LinkedHashSet<>();
            for (Map.Entry<String, String> entry : library.reactions.entrySet()) {
                String key = entry.getKey();
                String value = entry.getValue();
                if (!validLibraryKey(key) || !seenReactions.add(key) || seenReactions.size() > LIBRARY_MAX_ITEMS) continue;
                if ("like".equals(value)) likes.put(key);
                else if ("dislike".equals(value)) dislikes.put(key);
            }
            root.put("likes", likes);
            root.put("dislikes", dislikes);
            root.put("saved", encodeLibraryKeys(library.saved));
            root.put("followed_artists", encodeLibraryKeys(library.followedArtists));
            root.put("podcasts", encodeLibraryKeys(library.podcasts));
            root.put("downloads", encodeLibraryKeys(library.downloads));
            JSONArray device = new JSONArray();
            LinkedHashSet<String> seenDevice = new LinkedHashSet<>();
            for (DeviceFile file : library.deviceFiles) {
                if (!validDeviceFile(file) || !seenDevice.add(file.id) || device.length() >= LIBRARY_MAX_DEVICE_FILES) continue;
                device.put(encodeDeviceFile(file));
            }
            root.put("device_files", device);
            return root.toString();
        } catch (Exception failure) {
            return null;
        }
    }

    static Library parseLibrary(String raw) {
        if (raw == null || raw.trim().isEmpty()) return null;
        if (raw.getBytes(StandardCharsets.UTF_8).length > LIBRARY_MAX_BYTES) return null;
        try {
            JSONObject root = new JSONObject(raw);
            Long version = nonNegativeLong(root, "version");
            if (version == null || version.longValue() != 1) return null;
            String profile = stringValue(root, "profile", false);
            if (profile == null || !validProfileName(profile)) return null;
            ArrayList<String> likes = parseLibraryKeys(root.optJSONArray("likes"), LIBRARY_MAX_ITEMS);
            ArrayList<String> dislikes = parseLibraryKeys(root.optJSONArray("dislikes"), LIBRARY_MAX_ITEMS);
            ArrayList<String> saved = parseLibraryKeys(root.optJSONArray("saved"), LIBRARY_MAX_ITEMS);
            ArrayList<String> followed = parseLibraryKeys(root.optJSONArray("followed_artists"), LIBRARY_MAX_ITEMS);
            ArrayList<String> podcasts = parseLibraryKeys(root.optJSONArray("podcasts"), LIBRARY_MAX_ITEMS);
            ArrayList<String> downloads = parseLibraryKeys(root.optJSONArray("downloads"), LIBRARY_MAX_ITEMS);
            if (likes == null || dislikes == null || saved == null || followed == null || podcasts == null || downloads == null) return null;
            for (String key : likes) if (dislikes.contains(key)) return null;
            JSONArray deviceValue = root.optJSONArray("device_files");
            if (deviceValue == null || deviceValue.length() > LIBRARY_MAX_DEVICE_FILES) return null;
            Library library = new Library();
            library.profile = profile;
            for (String key : likes) library.reactions.put(key, "like");
            for (String key : dislikes) library.reactions.put(key, "dislike");
            library.saved.addAll(saved);
            library.followedArtists.addAll(followed);
            library.podcasts.addAll(podcasts);
            library.downloads.addAll(downloads);
            LinkedHashSet<String> seenDevice = new LinkedHashSet<>();
            for (int i = 0; i < deviceValue.length(); i++) {
                DeviceFile file = parseDeviceFile(deviceValue.optJSONObject(i));
                if (file == null || !seenDevice.add(file.id)) return null;
                library.deviceFiles.add(file);
            }
            return library;
        } catch (Exception failure) {
            return null;
        }
    }

    static File libraryFile(Context context, String profile) {
        String safe = safeProfile(profile);
        return new File(new File(context.getFilesDir(), "profiles"), safe + ".library.json");
    }

    private static boolean writeAtomicFile(File file, String raw) {
        if (file == null || raw == null) return false;
        File dir = file.getParentFile();
        if (dir != null && !dir.isDirectory() && !dir.mkdirs()) return false;
        File temp = new File(dir, file.getName() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(temp)) {
            out.write(raw.getBytes(StandardCharsets.UTF_8));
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

    private static boolean deleteFileAndTemp(File file) {
        if (file == null) return false;
        File temp = new File(file.getParentFile(), file.getName() + ".tmp");
        boolean removed = false;
        if (file.exists()) removed = file.delete() || removed;
        if (temp.exists()) removed = temp.delete() || removed;
        return removed;
    }

    static boolean saveLibrary(Context context, String profile, Library library) {
        if (context == null || library == null) return false;
        String name = safeProfile(profile);
        String raw = encodeLibrary(library, name);
        if (raw == null) return false;
        return writeAtomicFile(libraryFile(context, name), raw);
    }

    static Library loadLibrary(Context context, String profile) {
        String name = safeProfile(profile);
        Library empty = new Library();
        empty.profile = name;
        if (context == null) return empty;
        File file = libraryFile(context, name);
        if (!file.exists()) return empty;
        try {
            if (file.length() > LIBRARY_MAX_BYTES) {
                deleteLibraryFile(context, name);
                return empty;
            }
            Library parsed = parseLibrary(readSnapshotFile(file));
            if (parsed == null || !name.equals(parsed.profile)) {
                deleteLibraryFile(context, name);
                return empty;
            }
            return parsed;
        } catch (Exception failure) {
            deleteLibraryFile(context, name);
            return empty;
        }
    }

    static boolean deleteLibraryFile(Context context, String profile) {
        if (context == null) return false;
        return deleteFileAndTemp(libraryFile(context, profile));
    }

    static final class Playlist {
        String id, owner, title, description, cover, visibility = "private";
        final LinkedHashMap<String, String> roles = new LinkedHashMap<>();
        final ArrayList<HistoryItem> items = new ArrayList<>();
        long nextOccurrence = 1;
    }

    static final class PlaylistStore {
        String profile = PROFILE_GUEST;
        long nextId = 1;
        final ArrayList<Playlist> playlists = new ArrayList<>();
    }

    private static final String VIS_PUBLIC = "public", VIS_UNLISTED = "unlisted", VIS_PRIVATE = "private";
    private static final String ROLE_OWNER = "owner", ROLE_COLLABORATOR = "collaborator", ROLE_READER = "reader";

    static boolean validVisibility(String visibility) {
        return VIS_PUBLIC.equals(visibility) || VIS_UNLISTED.equals(visibility) || VIS_PRIVATE.equals(visibility);
    }

    private static boolean validRole(String role) {
        return ROLE_OWNER.equals(role) || ROLE_COLLABORATOR.equals(role) || ROLE_READER.equals(role);
    }

    private static boolean validPlaylistId(String id) {
        if (id == null || id.isEmpty() || id.length() > 64) return false;
        for (int i = 0; i < id.length(); i++) {
            char c = id.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '_' || c == '-';
            if (!ok) return false;
        }
        return true;
    }

    private static String normalizePlaylistTitle(String raw) {
        if (raw == null) return null;
        String text = raw.trim();
        if (text.isEmpty()) return null;
        return text.length() > 200 ? text.substring(0, 200) : text;
    }

    private static String normalizePlaylistText(String raw, int max) {
        if (raw == null) return "";
        String text = raw.trim();
        return text.length() > max ? text.substring(0, max) : text;
    }

    static Playlist findPlaylist(PlaylistStore store, String id) {
        if (store == null || id == null) return null;
        for (Playlist playlist : store.playlists) {
            if (playlist != null && id.equals(playlist.id)) return playlist;
        }
        return null;
    }

    static Playlist findPlaylistById(PlaylistStore store, String id) {
        return findPlaylist(store, id);
    }

    static String playlistRole(Playlist playlist, String profile) {
        if (playlist == null || profile == null) return "";
        String role = playlist.roles.get(profile);
        return validRole(role) ? role : "";
    }

    static boolean canViewPlaylist(Playlist playlist, String profile) {
        if (playlist == null || !validProfileName(profile)) return false;
        String role = playlistRole(playlist, profile);
        if (!role.isEmpty()) return true;
        return VIS_PUBLIC.equals(playlist.visibility) || VIS_UNLISTED.equals(playlist.visibility);
    }

    static boolean canEditPlaylist(Playlist playlist, String profile) {
        String role = playlistRole(playlist, profile);
        return ROLE_OWNER.equals(role) || ROLE_COLLABORATOR.equals(role);
    }

    static boolean canManagePlaylist(Playlist playlist, String profile) {
        return ROLE_OWNER.equals(playlistRole(playlist, profile));
    }

    static Playlist createPlaylist(PlaylistStore store, String profile, String title, String description, String cover) {
        if (store == null || !validProfileName(profile) || store.playlists.size() >= PLAYLIST_MAX_COUNT) return null;
        String name = normalizePlaylistTitle(title);
        if (name == null) return null;
        long sequence = Math.max(1, store.nextId);
        while (findPlaylist(store, "pl-" + sequence) != null) sequence++;
        Playlist playlist = new Playlist();
        playlist.id = "pl-" + sequence;
        playlist.owner = profile;
        playlist.title = name;
        playlist.description = normalizePlaylistText(description, 2000);
        playlist.cover = normalizePlaylistText(cover, 4096);
        playlist.visibility = VIS_PRIVATE;
        playlist.roles.put(profile, ROLE_OWNER);
        store.nextId = sequence + 1;
        store.playlists.add(playlist);
        return playlist;
    }

    static boolean renamePlaylist(Playlist playlist, String title, String actor) {
        if (playlist == null || !canEditPlaylist(playlist, actor)) return false;
        String name = normalizePlaylistTitle(title);
        if (name == null) return false;
        playlist.title = name;
        return true;
    }

    static boolean updatePlaylistMeta(Playlist playlist, String title, String description, String cover, String actor) {
        if (playlist == null || !canEditPlaylist(playlist, actor)) return false;
        String name = normalizePlaylistTitle(title);
        if (name == null) return false;
        playlist.title = name;
        playlist.description = normalizePlaylistText(description, 2000);
        playlist.cover = normalizePlaylistText(cover, 4096);
        return true;
    }

    static boolean setPlaylistVisibility(Playlist playlist, String visibility, String actor) {
        if (playlist == null || !canManagePlaylist(playlist, actor) || !validVisibility(visibility)) return false;
        playlist.visibility = visibility;
        return true;
    }

    static boolean setPlaylistRole(Playlist playlist, String member, String role, String actor) {
        if (playlist == null || !canManagePlaylist(playlist, actor) || !validProfileName(member)) return false;
        if (member.equals(playlist.owner)) return false;
        if (role == null || role.isEmpty() || "none".equals(role)) {
            return playlist.roles.remove(member) != null;
        }
        if (!ROLE_COLLABORATOR.equals(role) && !ROLE_READER.equals(role)) return false;
        playlist.roles.put(member, role);
        return true;
    }

    static Playlist copyPlaylist(PlaylistStore store, Playlist source, String actor) {
        return copyPlaylist(store, source, actor, null);
    }

    static Playlist copyPlaylist(PlaylistStore store, Playlist source, String actor, String title) {
        if (store == null || source == null || !canViewPlaylist(source, actor)) return null;
        String copyTitle = title == null || title.trim().isEmpty() ? source.title + " (salinan)" : title;
        Playlist copy = createPlaylist(store, actor, copyTitle, source.description, source.cover);
        if (copy == null) return null;
        for (HistoryItem item : source.items) {
            if (!validHistoryItem(item) || copy.items.size() >= PLAYLIST_MAX_ITEMS) continue;
            long occurrenceId = nextPlaylistOccurrence(copy);
            HistoryItem duplicate = new HistoryItem(occurrenceId, item.media, "playlist", item.videoId, item.title,
                item.artist, item.album, item.durationMs, item.artistId, item.albumId, item.discNo, item.trackNo, item.kind);
            if (validHistoryItem(duplicate)) copy.items.add(duplicate);
        }
        return copy;
    }

    static boolean deletePlaylist(PlaylistStore store, String playlistId, String actor) {
        if (store == null || playlistId == null) return false;
        for (int i = 0; i < store.playlists.size(); i++) {
            Playlist playlist = store.playlists.get(i);
            if (playlist != null && playlistId.equals(playlist.id)) {
                if (!canManagePlaylist(playlist, actor)) return false;
                store.playlists.remove(i);
                return true;
            }
        }
        return false;
    }

    static boolean saveOtherPlaylist(Library library, Playlist playlist, String profile) {
        if (library == null || playlist == null || !validProfileName(profile) || !canViewPlaylist(playlist, profile)) return false;
        if (canEditPlaylist(playlist, profile)) return false;
        return saveItem(library, new MediaRef("local", "playlist", playlist.id).key());
    }

    static boolean isPlaylistSaved(Library library, Playlist playlist) {
        return library != null && playlist != null && isSavedItem(library, new MediaRef("local", "playlist", playlist.id).key());
    }

    private static long nextPlaylistOccurrence(Playlist playlist) {
        long next = Math.max(1, playlist.nextOccurrence);
        for (HistoryItem item : playlist.items) if (item.entryId >= next) next = item.entryId + 1;
        playlist.nextOccurrence = next + 1;
        return next;
    }

    static HistoryItem playlistItemOf(Song song, long occurrenceId) {
        if (song == null || occurrenceId <= 0) return null;
        MediaRef media = mediaRefOf(song);
        if (!validHistoryMedia(media)) return null;
        HistoryItem item = new HistoryItem(occurrenceId, media, "playlist", song.file == null ? song.id : "",
            song.name, song.artist, song.album, song.durationMs, song.artistId, song.albumId, song.discNo, song.trackNo, song.kind);
        return validHistoryItem(item) ? item : null;
    }

    static Song songFromPlaylistItem(HistoryItem item) {
        if (item == null || item.media == null || !item.media.valid()) return null;
        boolean local = "local".equals(item.media.source);
        Uri file = local ? Uri.parse(item.media.id) : null;
        String songId = local ? item.media.id : (item.videoId.isEmpty() ? item.media.id : item.videoId);
        String title = item.title.isEmpty() ? item.media.id : item.title;
        return new Song(title, item.artist, item.album, item.durationMs, songId, file, 0, "playlist",
            item.artistId, item.albumId, item.discNo, item.trackNo, item.kind);
    }

    static int addPlaylistItem(Playlist playlist, Song song, String actor) {
        if (playlist == null || song == null || !canEditPlaylist(playlist, actor) || playlist.items.size() >= PLAYLIST_MAX_ITEMS) return 0;
        if (!validHistoryMedia(mediaRefOf(song))) return 0;
        HistoryItem item = playlistItemOf(song, nextPlaylistOccurrence(playlist));
        if (item == null) return 0;
        playlist.items.add(item);
        return 1;
    }

    static int addPlaylistItems(Playlist playlist, List<Song> songs, String actor) {
        if (playlist == null || songs == null || !canEditPlaylist(playlist, actor)) return 0;
        int added = 0;
        for (Song song : songs) {
            if (song == null || playlist.items.size() >= PLAYLIST_MAX_ITEMS) continue;
            if (!validHistoryMedia(mediaRefOf(song))) continue;
            HistoryItem item = playlistItemOf(song, nextPlaylistOccurrence(playlist));
            if (item == null) continue;
            playlist.items.add(item);
            added++;
        }
        return added;
    }

    static int addPlaylistHistoryItems(Playlist playlist, List<HistoryItem> entries, String actor) {
        if (playlist == null || entries == null || !canEditPlaylist(playlist, actor)) return 0;
        int added = 0;
        for (HistoryItem entry : entries) {
            if (entry == null || !validHistoryItem(entry) || playlist.items.size() >= PLAYLIST_MAX_ITEMS) continue;
            long occurrenceId = nextPlaylistOccurrence(playlist);
            HistoryItem item = new HistoryItem(occurrenceId, entry.media, "playlist", entry.videoId, entry.title,
                entry.artist, entry.album, entry.durationMs, entry.artistId, entry.albumId, entry.discNo, entry.trackNo, entry.kind);
            if (!validHistoryItem(item)) continue;
            playlist.items.add(item);
            added++;
        }
        return added;
    }

    static boolean removePlaylistOccurrence(Playlist playlist, long occurrenceId, String actor) {
        if (playlist == null || !canEditPlaylist(playlist, actor)) return false;
        for (int i = 0; i < playlist.items.size(); i++) {
            if (playlist.items.get(i).entryId == occurrenceId) {
                playlist.items.remove(i);
                return true;
            }
        }
        return false;
    }

    static int removePlaylistOccurrences(Playlist playlist, List<Long> occurrenceIds, String actor) {
        if (playlist == null || occurrenceIds == null || !canEditPlaylist(playlist, actor)) return 0;
        int removed = 0;
        for (Long id : occurrenceIds) {
            if (id != null && removePlaylistOccurrence(playlist, id.longValue(), actor)) removed++;
        }
        return removed;
    }

    static boolean movePlaylistOccurrence(Playlist playlist, long occurrenceId, int toIndex, String actor) {
        if (playlist == null || !canEditPlaylist(playlist, actor) || playlist.items.isEmpty()) return false;
        int from = -1;
        for (int i = 0; i < playlist.items.size(); i++) {
            if (playlist.items.get(i).entryId == occurrenceId) {
                from = i;
                break;
            }
        }
        if (from < 0) return false;
        int target = Math.max(0, Math.min(toIndex, playlist.items.size() - 1));
        if (from == target) return true;
        HistoryItem item = playlist.items.remove(from);
        playlist.items.add(target, item);
        return true;
    }

    static boolean sortPlaylist(Playlist playlist, String key, final boolean descending, String actor) {
        if (playlist == null || !canEditPlaylist(playlist, actor) || key == null) return false;
        final String field = key.trim().toLowerCase(Locale.ROOT);
        if (!"title".equals(field) && !"artist".equals(field) && !"album".equals(field) && !"duration".equals(field)) return false;
        Collections.sort(playlist.items, new Comparator<HistoryItem>() {
            private String compareText(HistoryItem item) {
                String value = "title".equals(field) ? item.title : ("artist".equals(field) ? item.artist : item.album);
                return value == null ? "" : value.toLowerCase(Locale.ROOT);
            }
            @Override public int compare(HistoryItem first, HistoryItem second) {
                int result = "duration".equals(field)
                    ? Long.compare(first.durationMs, second.durationMs)
                    : compareText(first).compareTo(compareText(second));
                return descending ? -result : result;
            }
        });
        return true;
    }

    static boolean playlistHasDuplicates(Playlist playlist) {
        if (playlist == null) return false;
        LinkedHashSet<String> seen = new LinkedHashSet<>();
        for (HistoryItem item : playlist.items) {
            if (item == null || item.media == null) continue;
            if (!seen.add(item.media.key())) return true;
        }
        return false;
    }

    static int dedupePlaylist(Playlist playlist, String actor) {
        if (playlist == null || !canEditPlaylist(playlist, actor)) return 0;
        LinkedHashSet<String> seen = new LinkedHashSet<>();
        int removed = 0;
        for (int i = 0; i < playlist.items.size(); ) {
            HistoryItem item = playlist.items.get(i);
            String key = item == null || item.media == null ? "" : item.media.key();
            if (key.isEmpty() || !seen.add(key)) {
                playlist.items.remove(i);
                removed++;
            } else {
                i++;
            }
        }
        return removed;
    }

    private static boolean safeShareId(String id) {
        if (id == null || id.isEmpty() || id.length() > 128) return false;
        for (int i = 0; i < id.length(); i++) {
            char c = id.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '_' || c == '-';
            if (!ok) return false;
        }
        return true;
    }

    static String safeShareUrl(MediaRef ref) {
        if (ref == null || !ref.valid() || !"youtube_music".equals(ref.source) || !safeShareId(ref.id)) return null;
        if ("track".equals(ref.kind)) return "https://music.youtube.com/watch?v=" + ref.id;
        if ("playlist".equals(ref.kind)) return "https://music.youtube.com/playlist?list=" + ref.id;
        return null;
    }

    private static String singleLineText(String raw) {
        if (raw == null) return "";
        return raw.replace('\r', ' ').replace('\n', ' ').replace('\t', ' ').trim();
    }

    static String sharePlaylistText(Playlist playlist, String viewer) {
        if (playlist == null || !canViewPlaylist(playlist, viewer)) return null;
        StringBuilder out = new StringBuilder();
        String title = singleLineText(playlist.title);
        out.append(title.isEmpty() ? "Playlist" : title);
        for (HistoryItem item : playlist.items) {
            if (item == null) continue;
            String itemTitle = singleLineText(item.title);
            String artist = singleLineText(item.artist);
            out.append('\n');
            out.append(itemTitle.isEmpty() ? "Lagu" : itemTitle);
            if (!artist.isEmpty()) out.append(" - ").append(artist);
            String url = safeShareUrl(item.media);
            if (url != null) out.append('\n').append(url);
        }
        return out.toString();
    }

    private static boolean validPlaylist(Playlist playlist) {
        if (playlist == null || !validPlaylistId(playlist.id) || !validProfileName(playlist.owner)) return false;
        if (playlist.title == null || playlist.title.length() > 200 || playlist.title.trim().isEmpty()) return false;
        if (playlist.description == null || playlist.description.length() > 2000) return false;
        if (playlist.cover == null || playlist.cover.length() > 4096) return false;
        if (!validVisibility(playlist.visibility)) return false;
        if (playlist.roles.isEmpty() || playlist.roles.size() > 1000) return false;
        boolean ownerPresent = false;
        for (Map.Entry<String, String> entry : playlist.roles.entrySet()) {
            if (!validProfileName(entry.getKey()) || !validRole(entry.getValue())) return false;
            if (ROLE_OWNER.equals(entry.getValue())) {
                if (!entry.getKey().equals(playlist.owner)) return false;
                ownerPresent = true;
            }
        }
        if (!ownerPresent) return false;
        if (playlist.nextOccurrence < 1 || playlist.items.size() > PLAYLIST_MAX_ITEMS) return false;
        LinkedHashSet<Long> ids = new LinkedHashSet<>();
        for (HistoryItem item : playlist.items) {
            if (!validHistoryItem(item) || !ids.add(Long.valueOf(item.entryId))) return false;
        }
        return true;
    }

    private static JSONObject encodePlaylist(Playlist playlist) throws JSONException {
        JSONObject object = new JSONObject();
        object.put("id", playlist.id);
        object.put("owner", playlist.owner);
        object.put("title", playlist.title);
        object.put("description", playlist.description);
        object.put("cover", playlist.cover);
        object.put("visibility", playlist.visibility);
        JSONObject roles = new JSONObject();
        for (Map.Entry<String, String> entry : playlist.roles.entrySet()) roles.put(entry.getKey(), entry.getValue());
        object.put("roles", roles);
        object.put("next_occurrence", playlist.nextOccurrence);
        JSONArray items = new JSONArray();
        for (HistoryItem item : playlist.items) items.put(encodeHistoryItem(item));
        object.put("items", items);
        return object;
    }

    private static ArrayList<HistoryItem> parsePlaylistItems(JSONArray array) {
        if (array == null || array.length() > PLAYLIST_MAX_ITEMS) return null;
        ArrayList<HistoryItem> items = new ArrayList<>();
        LinkedHashSet<Long> ids = new LinkedHashSet<>();
        for (int i = 0; i < array.length(); i++) {
            HistoryItem item = parseHistoryItem(array.optJSONObject(i));
            if (item == null || !ids.add(Long.valueOf(item.entryId))) return null;
            items.add(item);
        }
        return items;
    }

    private static Playlist parsePlaylistObject(JSONObject object) {
        if (object == null) return null;
        String id = stringValue(object, "id", false);
        String owner = stringValue(object, "owner", false);
        String title = stringValue(object, "title", false);
        String description = stringValue(object, "description", true);
        String cover = stringValue(object, "cover", true);
        String visibility = stringValue(object, "visibility", false);
        JSONObject rolesValue = object.optJSONObject("roles");
        Long nextOccurrenceValue = nonNegativeLong(object, "next_occurrence");
        JSONArray itemsValue = object.optJSONArray("items");
        if (id == null || owner == null || title == null || description == null || cover == null || visibility == null
                || rolesValue == null || nextOccurrenceValue == null || itemsValue == null) return null;
        if (title.length() > 200 || description.length() > 2000 || cover.length() > 4096 || rolesValue.length() > 1000) return null;
        Playlist playlist = new Playlist();
        playlist.id = id;
        playlist.owner = owner;
        playlist.title = title;
        playlist.description = description;
        playlist.cover = cover;
        playlist.visibility = visibility;
        try {
            Iterator<String> keys = rolesValue.keys();
            while (keys.hasNext()) {
                String member = keys.next();
                Object rawRole = rolesValue.opt(member);
                if (!(rawRole instanceof String)) return null;
                playlist.roles.put(member, (String)rawRole);
            }
        } catch (RuntimeException failure) {
            return null;
        }
        ArrayList<HistoryItem> items = parsePlaylistItems(itemsValue);
        if (items == null) return null;
        playlist.items.addAll(items);
        long maxOccurrence = 0;
        for (HistoryItem item : items) if (item.entryId > maxOccurrence) maxOccurrence = item.entryId;
        playlist.nextOccurrence = Math.max(nextOccurrenceValue.longValue(), maxOccurrence + 1);
        return validPlaylist(playlist) ? playlist : null;
    }

    static String encodePlaylistStore(PlaylistStore store, String profile) {
        if (store == null) return null;
        String name = safeProfile(profile);
        if (!validProfileName(name) || store.playlists.size() > PLAYLIST_MAX_COUNT) return null;
        try {
            JSONObject root = new JSONObject();
            root.put("version", 1);
            root.put("profile", name);
            long nextId = Math.max(1, store.nextId);
            JSONArray list = new JSONArray();
            LinkedHashSet<String> seenIds = new LinkedHashSet<>();
            for (Playlist playlist : store.playlists) {
                if (!validPlaylist(playlist) || !seenIds.add(playlist.id)) return null;
                if (playlist.id.startsWith("pl-")) {
                    try {
                        long number = Long.parseLong(playlist.id.substring(3));
                        if (number >= nextId) nextId = number + 1;
                    } catch (NumberFormatException ignored) { }
                }
                list.put(encodePlaylist(playlist));
            }
            root.put("next_id", nextId);
            root.put("playlists", list);
            return root.toString();
        } catch (Exception failure) {
            return null;
        }
    }

    static PlaylistStore parsePlaylistStore(String raw) {
        if (raw == null || raw.trim().isEmpty()) return null;
        if (raw.getBytes(StandardCharsets.UTF_8).length > PLAYLIST_MAX_BYTES) return null;
        try {
            JSONObject root = new JSONObject(raw);
            Long version = nonNegativeLong(root, "version");
            if (version == null || version.longValue() != 1) return null;
            String profile = stringValue(root, "profile", false);
            if (profile == null || !validProfileName(profile)) return null;
            Long nextId = nonNegativeLong(root, "next_id");
            JSONArray list = root.optJSONArray("playlists");
            if (nextId == null || nextId.longValue() < 1 || list == null || list.length() > PLAYLIST_MAX_COUNT) return null;
            PlaylistStore store = new PlaylistStore();
            store.profile = profile;
            store.nextId = nextId.longValue();
            LinkedHashSet<String> ids = new LinkedHashSet<>();
            for (int i = 0; i < list.length(); i++) {
                Playlist playlist = parsePlaylistObject(list.optJSONObject(i));
                if (playlist == null || !ids.add(playlist.id)) return null;
                if (playlist.id.startsWith("pl-")) {
                    try {
                        long number = Long.parseLong(playlist.id.substring(3));
                        if (number >= store.nextId) store.nextId = number + 1;
                    } catch (NumberFormatException ignored) { }
                }
                store.playlists.add(playlist);
            }
            return store;
        } catch (Exception failure) {
            return null;
        }
    }

    static String exportPlaylist(Playlist playlist, String actor) {
        if (playlist == null || !validPlaylist(playlist) || !canViewPlaylist(playlist, actor)) return null;
        try {
            JSONObject root = new JSONObject();
            root.put("version", 1);
            root.put("format", "bloodwave.playlist");
            root.put("title", playlist.title);
            root.put("description", playlist.description);
            root.put("cover", playlist.cover);
            root.put("visibility", playlist.visibility);
            JSONArray items = new JSONArray();
            for (HistoryItem item : playlist.items) items.put(encodeHistoryItem(item));
            root.put("items", items);
            return root.toString();
        } catch (Exception failure) {
            return null;
        }
    }

    static Playlist importPlaylist(PlaylistStore store, String profile, String raw) {
        if (store == null || !validProfileName(profile) || raw == null || raw.trim().isEmpty()) return null;
        if (raw.getBytes(StandardCharsets.UTF_8).length > PLAYLIST_MAX_BYTES) return null;
        try {
            JSONObject root = new JSONObject(raw);
            Long version = nonNegativeLong(root, "version");
            if (version == null || version.longValue() != 1 || !"bloodwave.playlist".equals(stringValue(root, "format", false))) return null;
            String title = stringValue(root, "title", false);
            String description = stringValue(root, "description", true);
            String cover = stringValue(root, "cover", true);
            String visibility = stringValue(root, "visibility", false);
            JSONArray itemsValue = root.optJSONArray("items");
            if (title == null || title.trim().isEmpty() || title.length() > 200) return null;
            if (description == null || description.length() > 2000 || cover == null || cover.length() > 4096) return null;
            if (!validVisibility(visibility) || itemsValue == null) return null;
            ArrayList<HistoryItem> items = parsePlaylistItems(itemsValue);
            if (items == null) return null;
            Playlist created = createPlaylist(store, profile, title, description, cover);
            if (created == null) return null;
            created.visibility = visibility;
            created.items.addAll(items);
            long maxOccurrence = 0;
            for (HistoryItem item : items) if (item.entryId > maxOccurrence) maxOccurrence = item.entryId;
            created.nextOccurrence = Math.max(created.nextOccurrence, maxOccurrence + 1);
            return created;
        } catch (Exception failure) {
            return null;
        }
    }

    static File playlistStoreFile(Context context, String profile) {
        String safe = safeProfile(profile);
        return new File(new File(context.getFilesDir(), "profiles"), safe + ".playlists.json");
    }

    static boolean savePlaylistStore(Context context, String profile, PlaylistStore store) {
        if (context == null || store == null) return false;
        String name = safeProfile(profile);
        String raw = encodePlaylistStore(store, name);
        if (raw == null) return false;
        return writeAtomicFile(playlistStoreFile(context, name), raw);
    }

    static PlaylistStore loadPlaylistStore(Context context, String profile) {
        String name = safeProfile(profile);
        PlaylistStore empty = new PlaylistStore();
        empty.profile = name;
        if (context == null) return empty;
        File file = playlistStoreFile(context, name);
        if (!file.exists()) return empty;
        try {
            if (file.length() > PLAYLIST_MAX_BYTES) {
                deletePlaylistStoreFile(context, name);
                return empty;
            }
            PlaylistStore parsed = parsePlaylistStore(readSnapshotFile(file));
            if (parsed == null || !name.equals(parsed.profile)) {
                deletePlaylistStoreFile(context, name);
                return empty;
            }
            return parsed;
        } catch (Exception failure) {
            deletePlaylistStoreFile(context, name);
            return empty;
        }
    }

    static boolean deletePlaylistStoreFile(Context context, String profile) {
        if (context == null) return false;
        return deleteFileAndTemp(playlistStoreFile(context, profile));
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
                String artistId = "";
                if (trackValue.has("artist_id")) {
                    artistId = stringValue(trackValue, "artist_id", true);
                    if (artistId == null) return null;
                }
                String albumId = "";
                if (trackValue.has("album_id")) {
                    albumId = stringValue(trackValue, "album_id", true);
                    if (albumId == null) return null;
                }
                Long discNo = trackValue.has("disc_no") ? nonNegativeLong(trackValue, "disc_no") : Long.valueOf(0);
                Long trackNo = trackValue.has("track_no") ? nonNegativeLong(trackValue, "track_no") : Long.valueOf(0);
                if (discNo == null || trackNo == null) return null;
                String trackKind = "";
                if (trackValue.has("kind")) {
                    trackKind = stringValue(trackValue, "kind", true);
                    if (trackKind == null) return null;
                }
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
                if (!artistId.isEmpty()) track.put("artist_id", artistId);
                if (!albumId.isEmpty()) track.put("album_id", albumId);
                if (discNo.longValue() > 0) track.put("disc_no", discNo.longValue());
                if (trackNo.longValue() > 0) track.put("track_no", trackNo.longValue());
                if (!trackKind.isEmpty()) track.put("kind", trackKind);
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
                deleteSnapshotFile(context, name);
                return null;
            }
            return normalized.toString();
        } catch (Exception failure) {
            deleteSnapshotFile(context, name);
            return null;
        }
    }

    static boolean deleteSnapshotFile(Context context, String profile) {
        if (context == null) return false;
        File file = profileFile(context, profile);
        File temp = new File(file.getParentFile(), file.getName() + ".tmp");
        boolean removed = false;
        if (file.exists()) removed = file.delete() || removed;
        if (temp.exists()) removed = temp.delete() || removed;
        return removed;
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
        removed = deletePlayHistoryFile(context, name) || removed;
        removed = deleteSavedDetailsFile(context, name) || removed;
        removed = deleteLibraryFile(context, name) || removed;
        removed = deletePlaylistStoreFile(context, name) || removed;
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
            Artwork.clear(v);
            v.setText("B");
            v.setTextColor(ACCENT);
            v.setBackground(UiKit.rounded(this, CONTROL, radiusDp));
            return;
        }
        v.setText(UiKit.initials(song.name));
        v.setTextColor(0xffffffff);
        v.setBackground(UiKit.coverBg(this, song.name, radiusDp));
        if (song.file == null) {
            Artwork.bind(this, v, song.id, radiusDp);
        } else {
            Artwork.clear(v);
        }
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
        return library.deviceFiles.size();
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
            source.id, source.file, nextEntryId++, source.origin,
            source.artistId, source.albumId, source.discNo, source.trackNo, source.kind);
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
        if (!song.artistId.isEmpty()) track.put("artist_id", song.artistId);
        if (!song.albumId.isEmpty()) track.put("album_id", song.albumId);
        if (song.discNo > 0) track.put("disc_no", song.discNo);
        if (song.trackNo > 0) track.put("track_no", song.trackNo);
        if (!song.kind.isEmpty()) track.put("kind", song.kind);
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
                String artistId = track.optString("artist_id", "");
                String albumId = track.optString("album_id", "");
                long discNo = track.optLong("disc_no", 0);
                long trackNo = track.optLong("track_no", 0);
                String trackKind = track.optString("kind", "");
                boolean local = "local".equals(source);
                Uri file = local ? Uri.parse(mediaId) : null;
                String songId = local ? mediaId : (videoId.isEmpty() ? mediaId : videoId);
                if (title.isEmpty()) title = songId;
                Song song = new Song(title, artist, album, durationMs, songId, file, entryId, origin,
                    artistId, albumId, discNo, trackNo, trackKind);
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
            deleteSnapshotFile(this, PROFILE_GUEST);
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

    private void notice(String message) {
        if (message == null || message.isEmpty()) return;
        try {
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
        } catch (RuntimeException ignored) { }
    }

    private static boolean playableSong(Song song) {
        if (song == null) return false;
        if (song.file != null) return true;
        return song.id != null && !song.id.trim().isEmpty();
    }

    private void playResolvedSong(Song song) {
        if (!playableSong(song)) {
            notice("Item ini tidak memiliki sumber yang dapat diputar.");
            return;
        }
        if (song.entryId > 0 && findEntry(song.entryId) >= 0) {
            selectEntry(song.entryId);
            return;
        }
        ArrayList<Song> single = new ArrayList<>();
        single.add(song);
        playContext(single, 0);
    }

    private void playNextResolved(Song song) {
        if (!playableSong(song)) {
            notice("Item ini tidak memiliki sumber yang dapat diputar.");
            return;
        }
        insertAfterCurrent(song);
    }

    private void addQueueResolved(Song song) {
        if (!playableSong(song)) {
            notice("Item ini tidak memiliki sumber yang dapat diputar.");
            return;
        }
        addToQueue(song);
    }

    private void playCollection(List<Song> tracks, boolean shuffle) {
        ArrayList<Song> playable = new ArrayList<>();
        if (tracks != null) {
            for (Song song : tracks) if (playableSong(song)) playable.add(song);
        }
        if (playable.isEmpty()) {
            notice("Tidak ada lagu yang dapat diputar di sini.");
            return;
        }
        if (shuffle) Collections.shuffle(playable);
        playContext(playable, 0);
    }

    private int queueIndexForMedia(MediaRef ref) {
        if (ref == null || !ref.valid()) return -1;
        for (int i = 0; i < queue.size(); i++) {
            if (ref.equals(mediaRefOf(queue.get(i)))) return i;
        }
        return -1;
    }

    private ArrayList<Song> detailUniverse() {
        LinkedHashMap<String, Song> unique = new LinkedHashMap<>();
        for (Song song : queue) {
            MediaRef ref = mediaRefOf(song);
            if (ref.valid() && !unique.containsKey(ref.key())) unique.put(ref.key(), song);
        }
        for (Song song : searchAllResults) {
            MediaRef ref = mediaRefOf(song);
            if (ref.valid() && !unique.containsKey(ref.key())) unique.put(ref.key(), song);
        }
        for (Song song : searchResults) {
            MediaRef ref = mediaRefOf(song);
            if (ref.valid() && !unique.containsKey(ref.key())) unique.put(ref.key(), song);
        }
        for (HistoryItem item : playHistory.entries) {
            Song song = songFromHistory(item);
            MediaRef ref = mediaRefOf(song);
            if (ref.valid() && !unique.containsKey(ref.key())) unique.put(ref.key(), song);
        }
        for (DeviceFile file : library.deviceFiles) {
            Song song = songFromDeviceFile(file);
            MediaRef ref = mediaRefOf(song);
            if (ref.valid() && !unique.containsKey(ref.key())) unique.put(ref.key(), song);
        }
        return new ArrayList<>(unique.values());
    }

    private void playHistoryItem(HistoryItem item) {
        if (item == null || item.media == null || !item.media.valid()) {
            notice("Item riwayat ini tidak tersedia.");
            return;
        }
        int queuePos = queueIndexForMedia(item.media);
        if (queuePos >= 0) {
            selectIndex(queuePos);
            return;
        }
        ArrayList<Song> songs = new ArrayList<>();
        int start = -1;
        for (HistoryItem entry : playHistory.entries) {
            Song song = songFromHistory(entry);
            if (!playableSong(song)) continue;
            if (item.media.key().equals(entry.key())) start = songs.size();
            songs.add(song);
        }
        if (start < 0) {
            notice("Item riwayat ini tidak dapat diputar.");
            return;
        }
        playContext(songs, start);
    }

    private void showTrackMenu(View anchor, final TrackMenuTarget source) {
        PopupMenu menu = new PopupMenu(this, anchor);
        menu.getMenu().add("Putar sekarang").setOnMenuItemClickListener(item -> {
            Song song = source.resolve();
            if (song == null) notice("Item ini sudah tidak tersedia.");
            else playResolvedSong(song);
            return true;
        });
        menu.getMenu().add("Putar berikutnya").setOnMenuItemClickListener(item -> {
            Song song = source.resolve();
            if (song == null) notice("Item ini sudah tidak tersedia.");
            else playNextResolved(song);
            return true;
        });
        menu.getMenu().add("Tambah ke antrean").setOnMenuItemClickListener(item -> {
            Song song = source.resolve();
            if (song == null) notice("Item ini sudah tidak tersedia.");
            else addQueueResolved(song);
            return true;
        });
        addPlaylistQuickMenuItems(menu, source);
        menu.getMenu().add("Detail lagu").setOnMenuItemClickListener(item -> {
            Song song = source.resolve();
            if (song == null) notice("Item ini sudah tidak tersedia.");
            else openTrackDetail(song);
            return true;
        });
        menu.getMenu().add("Lihat artis").setOnMenuItemClickListener(item -> {
            Song song = source.resolve();
            MediaRef ref = artistRefOf(song);
            if (ref == null) notice("Artis untuk item ini tidak tersedia.");
            else openArtist(ref, song.artist);
            return true;
        });
        menu.getMenu().add("Lihat album").setOnMenuItemClickListener(item -> {
            Song song = source.resolve();
            MediaRef ref = albumRefOf(song);
            if (ref == null) notice("Album untuk item ini tidak tersedia.");
            else openAlbum(ref, song.album);
            return true;
        });
        menu.getMenu().add("Bagikan").setOnMenuItemClickListener(item -> {
            Song song = source.resolve();
            if (song == null) notice("Item ini sudah tidak tersedia.");
            else shareSong(song);
            return true;
        });
        menu.getMenu().add("Tutup");
        menu.show();
    }

    private void showQueueMenu(View anchor, final RowTarget target) {
        showTrackMenu(anchor, () -> queueTargetSong(target));
    }

    private void showHistoryMenu(View anchor, final HistoryItem item) {
        final long entryId = item.entryId;
        final String mediaKey = item.key();
        PopupMenu menu = new PopupMenu(this, anchor);
        menu.getMenu().add("Putar sekarang").setOnMenuItemClickListener(choice -> {
            HistoryItem current = findHistoryItem(entryId, mediaKey);
            if (current == null) notice("Item riwayat ini sudah dihapus.");
            else playHistoryItem(current);
            return true;
        });
        menu.getMenu().add("Putar berikutnya").setOnMenuItemClickListener(choice -> {
            HistoryItem current = findHistoryItem(entryId, mediaKey);
            Song song = current == null ? null : songFromHistory(current);
            if (song == null) notice("Item riwayat ini sudah dihapus.");
            else playNextResolved(song);
            return true;
        });
        menu.getMenu().add("Tambah ke antrean").setOnMenuItemClickListener(choice -> {
            HistoryItem current = findHistoryItem(entryId, mediaKey);
            Song song = current == null ? null : songFromHistory(current);
            if (song == null) notice("Item riwayat ini sudah dihapus.");
            else addQueueResolved(song);
            return true;
        });
        menu.getMenu().add("Detail lagu").setOnMenuItemClickListener(choice -> {
            HistoryItem current = findHistoryItem(entryId, mediaKey);
            Song song = current == null ? null : songFromHistory(current);
            if (song == null) notice("Item riwayat ini sudah dihapus.");
            else openTrackDetail(song);
            return true;
        });
        addPlaylistQuickMenuItems(menu, () -> {
            HistoryItem current = findHistoryItem(entryId, mediaKey);
            return current == null ? null : songFromHistory(current);
        });
        menu.getMenu().add("Hapus dari riwayat").setOnMenuItemClickListener(choice -> {
            if (removePlayHistory(playHistory, entryId, mediaKey)) {
                savePlayHistory(this, PROFILE_GUEST, playHistory);
                rebuildLists();
            }
            return true;
        });
        menu.getMenu().add("Tutup");
        menu.show();
    }

    private HistoryItem findHistoryItem(long entryId, String mediaKey) {
        for (HistoryItem entry : playHistory.entries) {
            if ((entryId > 0 && entry.entryId == entryId) || (mediaKey != null && mediaKey.equals(entry.key()))) return entry;
        }
        return null;
    }

    private void persistLibrary() {
        if (!saveLibrary(this, PROFILE_GUEST, library)) notice("Gagal menyimpan pustaka.");
    }

    private void persistPlaylists() {
        if (!savePlaylistStore(this, PROFILE_GUEST, playlists)) notice("Gagal menyimpan playlist.");
    }

    private void toggleSaved(MediaRef ref, String title, List<Song> tracks) {
        if (ref == null || !ref.valid()) {
            notice("Item ini tidak dapat disimpan.");
            return;
        }
        String key = ref.key();
        if (isSavedItem(library, key)) {
            removeSavedItem(library, key);
            persistLibrary();
            notice("Dihapus dari tersimpan.");
        } else {
            saveItem(library, key);
            persistLibrary();
            if (title != null && !title.isEmpty()) detailNames.put(key, title);
            notice("Disimpan di perangkat ini.");
        }
        rebuildLists();
    }

    private void toggleLike(Song song) {
        if (song == null) return;
        MediaRef ref = mediaRefOf(song);
        if (!ref.valid()) {
            notice("Lagu ini tidak dapat disukai.");
            return;
        }
        String key = ref.key();
        if ("like".equals(reactionOf(library, key))) {
            unlikeItem(library, key);
            notice("Batal suka.");
        } else {
            likeItem(library, key);
            detailNames.put(key, song.name);
            notice("Disukai.");
        }
        persistLibrary();
        rebuildLists();
    }

    private void toggleDislike(Song song) {
        if (song == null) return;
        MediaRef ref = mediaRefOf(song);
        if (!ref.valid()) {
            notice("Lagu ini tidak dapat ditandai.");
            return;
        }
        String key = ref.key();
        if ("dislike".equals(reactionOf(library, key))) {
            unlikeItem(library, key);
            notice("Batal tidak suka.");
        } else {
            dislikeItem(library, key);
            detailNames.put(key, song.name);
            notice("Ditandai tidak suka.");
        }
        persistLibrary();
        rebuildLists();
    }

    private void toggleFollow(MediaRef ref, String title) {
        if (ref == null || !ref.valid()) {
            notice("Artis ini tidak dapat diikuti.");
            return;
        }
        String key = ref.key();
        if (isFollowedArtist(library, key)) {
            unfollowArtist(library, key);
            notice("Berhenti mengikuti artis.");
        } else {
            followArtist(library, key);
            if (title != null && !title.isEmpty()) detailNames.put(key, title);
            notice("Mengikuti artis.");
        }
        persistLibrary();
        rebuildLists();
    }

    private void shareSong(Song song) {
        MediaRef ref = mediaRefOf(song);
        if (ref == null || !"youtube_music".equals(ref.source)) {
            notice("File atau item lokal ini tidak dapat dibagikan dari aplikasi.");
            return;
        }
        shareDetail(ref, song.name, null);
    }

    private void shareDetail(MediaRef ref, String title, List<Song> tracks) {
        String text = shareText(ref, title, tracks);
        if (text == null || text.trim().isEmpty()) {
            if (ref != null && "local".equals(ref.source) && "file".equals(ref.kind)) notice("File lokal ini tidak dapat dibagikan dari aplikasi.");
            else notice("Berbagi untuk item ini belum didukung di perangkat ini.");
            return;
        }
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_TEXT, text);
        try {
            startActivity(Intent.createChooser(send, "Bagikan"));
        } catch (RuntimeException failure) {
            notice("Tidak ada aplikasi untuk membagikan item ini.");
        }
    }

    private interface TextCallback {
        void run(String text);
    }

    private void promptText(String heading, String initial, boolean multiline, final TextCallback callback) {
        final EditText input = new EditText(this);
        input.setText(initial == null ? "" : initial);
        input.setSelection(input.getText().length());
        input.setTextColor(TEXT);
        input.setHintTextColor(MUTED);
        if (multiline) {
            input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
            input.setMinLines(4);
            input.setMaxLines(10);
            input.setGravity(Gravity.TOP | Gravity.START);
        } else {
            input.setInputType(InputType.TYPE_CLASS_TEXT);
        }
        new AlertDialog.Builder(this).setTitle(heading).setView(input)
            .setPositiveButton("Simpan", (dialog, which) -> callback.run(input.getText().toString()))
            .setNegativeButton("Batal", null).show();
    }

    private String visibilityLabel(String visibility) {
        if (VIS_PUBLIC.equals(visibility)) return "Publik";
        if (VIS_UNLISTED.equals(visibility)) return "Tidak tercantum";
        return "Privat";
    }

    private String roleLabel(String role) {
        if (ROLE_OWNER.equals(role)) return "Pemilik";
        if (ROLE_COLLABORATOR.equals(role)) return "Kolaborator";
        if (ROLE_READER.equals(role)) return "Pembaca";
        return "Pembaca";
    }

    private void createPlaylistFlow() {
        promptText("Playlist baru", "", false, text -> {
            String title = text.trim().isEmpty() ? "Playlist baru" : text;
            Playlist created = createPlaylist(playlists, PROFILE_GUEST, title, "", "");
            if (created == null) {
                notice("Playlist tidak dapat dibuat.");
                return;
            }
            persistPlaylists();
            openDetail(new MediaRef("local", "playlist", created.id), S_PLAYLIST, created.title);
        });
    }

    private void importPlaylistFlow() {
        promptText("Impor referensi playlist", "", true, text -> {
            Playlist imported = importPlaylist(playlists, PROFILE_GUEST, text);
            if (imported == null) {
                notice("Data playlist tidak valid.");
                return;
            }
            persistPlaylists();
            openDetail(new MediaRef("local", "playlist", imported.id), S_PLAYLIST, imported.title);
        });
    }

    private void exportPlaylistFlow(Playlist playlist) {
        String raw = exportPlaylist(playlist, PROFILE_GUEST);
        if (raw == null) {
            notice("Playlist ini tidak dapat diekspor.");
            return;
        }
        ClipboardManager clipboard = (ClipboardManager)getSystemService(CLIPBOARD_SERVICE);
        if (clipboard != null) clipboard.setPrimaryClip(ClipData.newPlainText("BloodWave playlist", raw));
        notice("Referensi playlist diekspor ke papan klip.");
    }

    private void sharePlaylistFlow(Playlist playlist) {
        String text = sharePlaylistText(playlist, PROFILE_GUEST);
        if (text == null || text.trim().isEmpty()) {
            notice("Playlist ini tidak dapat dibagikan.");
            return;
        }
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_TEXT, text);
        try {
            startActivity(Intent.createChooser(send, "Bagikan playlist"));
        } catch (RuntimeException failure) {
            notice("Tidak ada aplikasi untuk membagikan playlist ini.");
        }
    }

    private void confirmDeletePlaylist(final Playlist playlist) {
        if (playlist == null) return;
        new AlertDialog.Builder(this).setTitle("Hapus playlist?")
            .setMessage("Hapus \"" + playlist.title + "\"? Tindakan ini tidak dapat dibatalkan.")
            .setPositiveButton("Hapus", (dialog, which) -> {
                if (deletePlaylist(playlists, playlist.id, PROFILE_GUEST)) {
                    persistPlaylists();
                    if (playlistDetailRef != null && playlist.id.equals(playlistDetailRef.id)) playlistDetailRef = null;
                    rebuildLists();
                    showSection(S_PLAYLIST);
                    notice("Playlist dihapus.");
                } else {
                    notice("Playlist ini tidak dapat dihapus.");
                }
            })
            .setNegativeButton("Batal", null).show();
    }

    private void choosePlaylistVisibility(final Playlist playlist) {
        final String[] labels = {"Publik", "Tidak tercantum", "Privat"};
        final String[] values = {VIS_PUBLIC, VIS_UNLISTED, VIS_PRIVATE};
        int checked = 0;
        for (int i = 0; i < values.length; i++) if (values[i].equals(playlist.visibility)) checked = i;
        final AlertDialog[] holder = new AlertDialog[1];
        holder[0] = new AlertDialog.Builder(this).setTitle("Visibilitas playlist")
            .setSingleChoiceItems(labels, checked, (dialog, which) -> {
                if (setPlaylistVisibility(playlist, values[which], PROFILE_GUEST)) {
                    persistPlaylists();
                    rebuildLists();
                } else {
                    notice("Hanya pemilik yang dapat mengubah visibilitas.");
                }
                if (holder[0] != null) holder[0].dismiss();
            })
            .setNegativeButton("Batal", null).show();
    }

    private void copyPlaylistFlow(final Playlist playlist) {
        Playlist copy = copyPlaylist(playlists, playlist, PROFILE_GUEST, null);
        if (copy == null) {
            notice("Playlist ini tidak dapat disalin.");
            return;
        }
        persistPlaylists();
        notice("Playlist disalin.");
        openDetail(new MediaRef("local", "playlist", copy.id), S_PLAYLIST, copy.title);
    }

    private void showPlaylistMenu(View anchor, final Playlist playlist) {
        if (playlist == null) return;
        PopupMenu menu = new PopupMenu(this, anchor);
        final boolean canEdit = canEditPlaylist(playlist, PROFILE_GUEST);
        final boolean canManage = canManagePlaylist(playlist, PROFILE_GUEST);
        if (canEdit) {
            menu.getMenu().add("Ubah nama").setOnMenuItemClickListener(item -> {
                promptText("Ubah nama playlist", playlist.title, false, text -> {
                    if (renamePlaylist(playlist, text, PROFILE_GUEST)) {
                        persistPlaylists();
                        rebuildLists();
                    } else notice("Nama playlist tidak valid.");
                });
                return true;
            });
            menu.getMenu().add("Ubah deskripsi").setOnMenuItemClickListener(item -> {
                promptText("Deskripsi playlist", playlist.description, true, text -> {
                    if (updatePlaylistMeta(playlist, playlist.title, text, playlist.cover, PROFILE_GUEST)) {
                        persistPlaylists();
                        rebuildLists();
                    }
                });
                return true;
            });
            menu.getMenu().add("Ubah sampul").setOnMenuItemClickListener(item -> {
                promptText("Sampul playlist", playlist.cover, false, text -> {
                    if (updatePlaylistMeta(playlist, playlist.title, playlist.description, text, PROFILE_GUEST)) {
                        persistPlaylists();
                        rebuildLists();
                    }
                });
                return true;
            });
            menu.getMenu().add("Urutkan judul A-Z").setOnMenuItemClickListener(item -> {
                sortPlaylist(playlist, "title", false, PROFILE_GUEST);
                persistPlaylists();
                rebuildLists();
                return true;
            });
            menu.getMenu().add("Urutkan artis A-Z").setOnMenuItemClickListener(item -> {
                sortPlaylist(playlist, "artist", false, PROFILE_GUEST);
                persistPlaylists();
                rebuildLists();
                return true;
            });
            menu.getMenu().add("Hapus duplikat").setOnMenuItemClickListener(item -> {
                int removed = dedupePlaylist(playlist, PROFILE_GUEST);
                persistPlaylists();
                rebuildLists();
                notice(removed > 0 ? removed + " duplikat dihapus." : "Tidak ada duplikat.");
                return true;
            });
        }
        if (canManage) {
            menu.getMenu().add("Visibilitas").setOnMenuItemClickListener(item -> {
                choosePlaylistVisibility(playlist);
                return true;
            });
            menu.getMenu().add("Hapus playlist").setOnMenuItemClickListener(item -> {
                confirmDeletePlaylist(playlist);
                return true;
            });
        }
        menu.getMenu().add("Salin playlist").setOnMenuItemClickListener(item -> {
            copyPlaylistFlow(playlist);
            return true;
        });
        menu.getMenu().add("Ekspor referensi").setOnMenuItemClickListener(item -> {
            exportPlaylistFlow(playlist);
            return true;
        });
        menu.getMenu().add("Tutup");
        menu.show();
    }

    private void addQueueToPlaylist(final Playlist playlist) {
        if (queue.isEmpty()) {
            notice("Antrean kosong.");
            return;
        }
        int added = addPlaylistItems(playlist, new ArrayList<>(queue), PROFILE_GUEST);
        persistPlaylists();
        rebuildLists();
        notice(added > 0 ? added + " lagu ditambahkan ke playlist." : "Tidak ada lagu yang dapat ditambahkan.");
    }

    private void choosePlaylistForSongs(final List<Song> songs) {
        if (songs == null || songs.isEmpty()) {
            notice("Tidak ada lagu untuk ditambahkan.");
            return;
        }
        final ArrayList<Playlist> editable = new ArrayList<>();
        for (Playlist playlist : playlists.playlists) if (canEditPlaylist(playlist, PROFILE_GUEST)) editable.add(playlist);
        String[] labels = new String[editable.size() + 1];
        for (int i = 0; i < editable.size(); i++) labels[i] = editable.get(i).title + " (" + editable.get(i).items.size() + ")";
        labels[editable.size()] = "Buat playlist baru";
        new AlertDialog.Builder(this).setTitle("Tambah ke playlist").setItems(labels, (dialog, which) -> {
            if (which == editable.size()) {
                promptText("Playlist baru", "", false, text -> {
                    String title = text.trim().isEmpty() ? "Playlist baru" : text;
                    Playlist created = createPlaylist(playlists, PROFILE_GUEST, title, "", "");
                    if (created == null) {
                        notice("Playlist tidak dapat dibuat.");
                        return;
                    }
                    int added = addPlaylistItems(created, songs, PROFILE_GUEST);
                    persistPlaylists();
                    rebuildLists();
                    notice(added + " lagu ditambahkan ke playlist baru.");
                });
                return;
            }
            Playlist target = editable.get(which);
            int added = addPlaylistItems(target, songs, PROFILE_GUEST);
            persistPlaylists();
            rebuildLists();
            notice(added + " lagu ditambahkan ke " + target.title + ".");
        }).show();
    }

    private void addPlaylistQuickMenuItems(PopupMenu menu, final TrackMenuTarget source) {
        Song probe = source.resolve();
        if (probe == null) return;
        final MediaRef ref = mediaRefOf(probe);
        if (!ref.valid()) return;
        final String key = ref.key();
        final String reaction = reactionOf(library, key);
        if ("like".equals(reaction)) {
            menu.getMenu().add("Batal suka").setOnMenuItemClickListener(item -> {
                Song song = source.resolve();
                if (song != null) toggleLike(song);
                return true;
            });
        } else {
            menu.getMenu().add("Suka").setOnMenuItemClickListener(item -> {
                Song song = source.resolve();
                if (song != null) toggleLike(song);
                return true;
            });
        }
        if ("dislike".equals(reaction)) {
            menu.getMenu().add("Batal tidak suka").setOnMenuItemClickListener(item -> {
                Song song = source.resolve();
                if (song != null) toggleDislike(song);
                return true;
            });
        } else {
            menu.getMenu().add("Tidak suka").setOnMenuItemClickListener(item -> {
                Song song = source.resolve();
                if (song != null) toggleDislike(song);
                return true;
            });
        }
        menu.getMenu().add(isSavedItem(library, key) ? "Hapus tersimpan" : "Simpan").setOnMenuItemClickListener(item -> {
            Song song = source.resolve();
            if (song == null) notice("Item ini sudah tidak tersedia.");
            else toggleSaved(mediaRefOf(song), song.name, null);
            return true;
        });
        menu.getMenu().add("Tambah ke playlist").setOnMenuItemClickListener(item -> {
            Song song = source.resolve();
            if (song == null) {
                notice("Item ini sudah tidak tersedia.");
                return true;
            }
            ArrayList<Song> single = new ArrayList<>();
            single.add(song);
            choosePlaylistForSongs(single);
            return true;
        });
    }

    private void rescanDeviceIndex() {
        ArrayList<DeviceFile> scanned = new ArrayList<>();
        for (Song song : queue) {
            DeviceFile file = deviceFileFromSong(song);
            if (file != null) scanned.add(file);
        }
        int added = rescanDeviceFiles(library, scanned);
        persistLibrary();
        rebuildLists();
        notice("Pemindaian selesai. " + library.deviceFiles.size() + " file di indeks"
            + (added > 0 ? ", " + added + " baru." : "."));
    }

    private void showDeviceFileMenu(View anchor, final DeviceFile file) {
        PopupMenu menu = new PopupMenu(this, anchor);
        menu.getMenu().add("Putar").setOnMenuItemClickListener(item -> {
            Song song = songFromDeviceFile(file);
            if (song != null) playResolvedSong(song);
            return true;
        });
        menu.getMenu().add("Tambah tag").setOnMenuItemClickListener(item -> {
            promptText("Tambah tag", "", false, text -> {
                if (tagDeviceFile(library, file.id, text)) {
                    persistLibrary();
                    rebuildLists();
                } else notice("Tag tidak valid atau sudah ada.");
            });
            return true;
        });
        menu.getMenu().add("Hapus dari indeks").setOnMenuItemClickListener(item -> {
            if (removeDeviceFile(library, file.id)) {
                persistLibrary();
                rebuildLists();
                notice("File dihapus dari indeks.");
            }
            return true;
        });
        menu.getMenu().add("Tutup");
        menu.show();
    }

    private void addPlaylistTrackRows(LinearLayout parent, final Playlist playlist) {
        int index = 0;
        for (final HistoryItem item : new ArrayList<>(playlist.items)) {
            final int rowIndex = index;
            final Song song = songFromPlaylistItem(item);
            if (song == null) {
                index++;
                continue;
            }
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(UiKit.dp(this, 64));
            row.setPadding(0, UiKit.dp(this, 8), 0, UiKit.dp(this, 8));
            row.setTag("playlist.item." + item.entryId);
            parent.addView(row, new LinearLayout.LayoutParams(-1, -2));
            addSongNumber(row, rowIndex + 1, sameMedia(currentSong(), song));
            TextView cover = UiKit.makeCover(this, 15);
            bindCover(cover, song, 10);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(UiKit.dp(this, 48), UiKit.dp(this, 48));
            clp.setMargins(UiKit.dp(this, 8), 0, UiKit.dp(this, 12), 0);
            row.addView(cover, clp);
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            row.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
            addSongTexts(col, song, sameMedia(currentSong(), song), false);
            if (canEditPlaylist(playlist, PROFILE_GUEST)) {
                FrameLayout menu = iconButton(GlyphView.DOTS, SECONDARY, 0, false, 40, 18,
                    "Menu item playlist " + song.name, v -> showPlaylistItemMenu(v, playlist, item.entryId, rowIndex));
                row.addView(menu, new LinearLayout.LayoutParams(UiKit.dp(this, 40), UiKit.dp(this, 48)));
            }
            row.setOnClickListener(v -> playPlaylistFrom(playlist, rowIndex));
            index++;
        }
    }

    private void showPlaylistItemMenu(View anchor, final Playlist playlist, final long occurrenceId, final int index) {
        PopupMenu menu = new PopupMenu(this, anchor);
        menu.getMenu().add("Putar sekarang").setOnMenuItemClickListener(item -> {
            playPlaylistFrom(playlist, index);
            return true;
        });
        if (canEditPlaylist(playlist, PROFILE_GUEST)) {
            menu.getMenu().add("Pindah ke atas").setOnMenuItemClickListener(item -> {
                if (movePlaylistOccurrence(playlist, occurrenceId, index - 1, PROFILE_GUEST)) {
                    persistPlaylists();
                    rebuildLists();
                }
                return true;
            });
            menu.getMenu().add("Pindah ke bawah").setOnMenuItemClickListener(item -> {
                if (movePlaylistOccurrence(playlist, occurrenceId, index + 1, PROFILE_GUEST)) {
                    persistPlaylists();
                    rebuildLists();
                }
                return true;
            });
            menu.getMenu().add("Hapus dari playlist").setOnMenuItemClickListener(item -> {
                if (removePlaylistOccurrence(playlist, occurrenceId, PROFILE_GUEST)) {
                    persistPlaylists();
                    rebuildLists();
                }
                return true;
            });
        }
        menu.getMenu().add("Tutup");
        menu.show();
    }

    private ArrayList<Song> playlistSongs(Playlist playlist) {
        ArrayList<Song> out = new ArrayList<>();
        if (playlist == null) return out;
        for (HistoryItem item : playlist.items) {
            Song song = songFromPlaylistItem(item);
            if (playableSong(song)) out.add(song);
        }
        return out;
    }

    private void playPlaylistFrom(Playlist playlist, int itemIndex) {
        if (playlist == null) return;
        ArrayList<Song> songs = new ArrayList<>();
        int start = -1;
        for (int i = 0; i < playlist.items.size(); i++) {
            Song song = songFromPlaylistItem(playlist.items.get(i));
            if (!playableSong(song)) continue;
            if (i == itemIndex) start = songs.size();
            songs.add(song);
        }
        if (songs.isEmpty()) {
            notice("Playlist ini belum memiliki lagu.");
            return;
        }
        if (start < 0) start = 0;
        playContext(songs, start);
    }

    private void playPlaylistAll(Playlist playlist, boolean shuffle) {
        ArrayList<Song> songs = playlistSongs(playlist);
        if (songs.isEmpty()) {
            notice("Playlist ini belum memiliki lagu.");
            return;
        }
        if (shuffle) Collections.shuffle(songs);
        playContext(songs, 0);
    }

    private void renderPlaylistList() {
        LinearLayout list = playlistDyn;
        list.removeAllViews();
        playlistShuffle = null;
        HorizontalScrollView tools = new HorizontalScrollView(this);
        tools.setHorizontalScrollBarEnabled(false);
        LinearLayout toolRow = new LinearLayout(this);
        toolRow.setOrientation(LinearLayout.HORIZONTAL);
        toolRow.setGravity(Gravity.CENTER_VERTICAL);
        tools.addView(toolRow, new HorizontalScrollView.LayoutParams(-2, UiKit.dp(this, 48)));
        list.addView(tools, new LinearLayout.LayoutParams(-1, UiKit.dp(this, 48)));
        addActionButton(toolRow, actionPill("Buat playlist", "playlist.create", true, v -> createPlaylistFlow()), 0);
        addActionButton(toolRow, actionPill("Impor", "playlist.import", false, v -> importPlaylistFlow()), 8);
        LinearLayout queueRow = detailRow("Antrean saat ini", queue.size() + " lagu", "playlist.queue",
            v -> openDetail(queuePlaylistRef(), S_PLAYLIST, "Antrean saat ini"));
        list.addView(queueRow, new LinearLayout.LayoutParams(-1, -2));
        if (playlists.playlists.isEmpty()) {
            emptyState(list, "Belum ada playlist", "Buat playlist baru atau impor referensi playlist.");
            return;
        }
        countHeading(list, "Playlist kamu", playlists.playlists.size() + " playlist");
        for (final Playlist playlist : playlists.playlists) {
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(UiKit.dp(this, 64));
            row.setTag("playlist.row." + playlist.id);
            list.addView(row, new LinearLayout.LayoutParams(-1, -2));
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            row.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
            TextView title = UiKit.label(this, playlist.title, 16, TEXT, 600);
            title.setMaxLines(1);
            title.setEllipsize(TextUtils.TruncateAt.END);
            col.addView(title, new LinearLayout.LayoutParams(-1, -2));
            String sub = visibilityLabel(playlist.visibility) + " \u00b7 " + playlist.items.size() + " lagu";
            if (!playlist.description.isEmpty()) sub += " \u00b7 " + playlist.description;
            TextView meta = UiKit.label(this, sub, 13, SECONDARY, 400);
            meta.setMaxLines(1);
            meta.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(-1, -2);
            mlp.topMargin = UiKit.dp(this, 3);
            col.addView(meta, mlp);
            row.setOnClickListener(v -> openDetail(new MediaRef("local", "playlist", playlist.id), S_PLAYLIST, playlist.title));
            FrameLayout options = iconButton(GlyphView.DOTS, SECONDARY, 0, false, 40, 18,
                "Opsi playlist " + playlist.title, v -> showPlaylistMenu(v, playlist));
            row.addView(options, new LinearLayout.LayoutParams(UiKit.dp(this, 40), UiKit.dp(this, 48)));
        }
    }

    private void renderQueuePlaylist() {
        LinearLayout list = playlistDyn;
        list.removeAllViews();
        playlistShuffle = null;
        MediaRef ref = queuePlaylistRef();
        String name = "Antrean saat ini";
        if (queue.isEmpty()) {
            emptyState(list, "Playlist kosong", "Antreanmu kosong. Cari lagu atau buka file untuk membuat playlist.");
            return;
        }
        TextView h = UiKit.tv(this, list, name, 26, TEXT);
        h.setTypeface(Typeface.DEFAULT_BOLD);
        h.setPadding(0, UiKit.dp(this, 16), 0, 0);
        long totalMs = 0;
        for (Song song : queue) totalMs += song.durationMs;
        String duration = totalMs > 0 ? " \u00b7 " + fmt((int)Math.min(totalMs, Integer.MAX_VALUE)) : "";
        UiKit.tv(this, list, "Oleh kamu \u00b7 Hanya di perangkat ini \u00b7 " + queue.size() + " lagu" + duration,
            14, SECONDARY).setPadding(0, UiKit.dp(this, 6), 0, 0);
        UiKit.tv(this, list, "Antrean dan lagu yang kamu kumpulkan di perangkat ini.", 14, SECONDARY)
            .setPadding(0, UiKit.dp(this, 4), 0, 0);
        View actions = detailActions(new ArrayList<>(queue), ref, name, true);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(-1, UiKit.dp(this, 52));
        alp.setMargins(0, UiKit.dp(this, 12), 0, 0);
        list.addView(actions, alp);
        TextView listHeading = UiKit.tv(this, list, "Daftar putar", 20, TEXT);
        listHeading.setTypeface(Typeface.DEFAULT_BOLD);
        listHeading.setPadding(0, UiKit.dp(this, 18), 0, UiKit.dp(this, 8));
        for (int i = 0; i < queue.size(); i++) songRow(list, i, i + 1, false, false);
    }

    private void renderPlaylistDetail(final Playlist playlist) {
        LinearLayout list = playlistDyn;
        list.removeAllViews();
        playlistShuffle = null;
        boolean canEdit = canEditPlaylist(playlist, PROFILE_GUEST);
        boolean canManage = canManagePlaylist(playlist, PROFILE_GUEST);
        String role = playlistRole(playlist, PROFILE_GUEST);
        TextView h = UiKit.tv(this, list, playlist.title, 26, TEXT);
        h.setTypeface(Typeface.DEFAULT_BOLD);
        h.setTag("playlist.detail.title");
        h.setPadding(0, UiKit.dp(this, 16), 0, 0);
        long totalMs = 0;
        for (HistoryItem item : playlist.items) totalMs += item.durationMs;
        String duration = totalMs > 0 ? " \u00b7 " + fmt((int)Math.min(totalMs, Integer.MAX_VALUE)) : "";
        String meta = "Oleh " + playlist.owner + " \u00b7 " + roleLabel(role) + " \u00b7 "
            + visibilityLabel(playlist.visibility) + " \u00b7 " + playlist.items.size() + " lagu" + duration;
        UiKit.tv(this, list, meta, 14, SECONDARY).setPadding(0, UiKit.dp(this, 6), 0, 0);
        if (!playlist.description.isEmpty()) {
            UiKit.tv(this, list, playlist.description, 14, SECONDARY).setPadding(0, UiKit.dp(this, 4), 0, 0);
        }
        if (!playlist.cover.isEmpty()) {
            UiKit.tv(this, list, "Sampul: " + playlist.cover, 12, MUTED).setPadding(0, UiKit.dp(this, 4), 0, 0);
        }
        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        scroll.addView(row, new HorizontalScrollView.LayoutParams(-2, UiKit.dp(this, 52)));
        list.addView(scroll, new LinearLayout.LayoutParams(-1, UiKit.dp(this, 56)));
        addActionButton(row, actionPill("Putar semua", "playlist.playall", true, v -> playPlaylistAll(playlist, false)), 0);
        addActionButton(row, actionPill("Acak", "playlist.shuffle", false, v -> playPlaylistAll(playlist, true)), 8);
        addActionButton(row, actionPill("Bagikan", "playlist.share", false, v -> sharePlaylistFlow(playlist)), 8);
        if (canEdit) {
            addActionButton(row, actionPill("Tambah dari antrean", "playlist.addqueue", false, v -> addQueueToPlaylist(playlist)), 8);
        }
        if (!canEdit && canViewPlaylist(playlist, PROFILE_GUEST)) {
            final boolean saved = isPlaylistSaved(library, playlist);
            addActionButton(row, actionPill(saved ? "Tersimpan" : "Simpan", "playlist.save", false, v -> {
                if (isPlaylistSaved(library, playlist)) {
                    removeSavedItem(library, new MediaRef("local", "playlist", playlist.id).key());
                } else {
                    saveOtherPlaylist(library, playlist, PROFILE_GUEST);
                }
                persistLibrary();
                rebuildLists();
            }), 8);
            addActionButton(row, actionPill("Salin", "playlist.copy", false, v -> copyPlaylistFlow(playlist)), 8);
        }
        if (canEdit || canViewPlaylist(playlist, PROFILE_GUEST)) {
            addActionButton(row, actionPill("Kelola", "playlist.manage", false, v -> showPlaylistMenu(v, playlist)), 8);
        }
        if (canManage) {
            addActionButton(row, actionPill("Hapus", "playlist.delete", false, v -> confirmDeletePlaylist(playlist)), 8);
        }
        TextView listHeading = UiKit.tv(this, list, "Daftar putar", 20, TEXT);
        listHeading.setTypeface(Typeface.DEFAULT_BOLD);
        listHeading.setPadding(0, UiKit.dp(this, 18), 0, UiKit.dp(this, 8));
        if (playlist.items.isEmpty()) {
            emptyState(list, "Playlist kosong", canEdit
                ? "Tambahkan lagu dari hasil pencarian, album, atau antrean."
                : "Playlist ini belum memiliki lagu.");
            return;
        }
        addPlaylistTrackRows(list, playlist);
    }

    private interface TrackMenuTarget {
        Song resolve();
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
        if (menu) addSongMenuButton(r, target, song);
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

    private void addSongMenuButton(LinearLayout r, RowTarget target, Song song) {
        FrameLayout m = iconButton(GlyphView.DOTS, SECONDARY, 0, false, 40, 18, "Menu koleksi untuk " + song.name,
            v -> showQueueMenu(v, target));
        r.addView(m, new LinearLayout.LayoutParams(UiKit.dp(this, 40), UiKit.dp(this, 48)));
    }

    private void collectionRow(LinearLayout parent, final List<Song> tracks, final int pos, int number) {
        if (tracks == null || pos < 0 || pos >= tracks.size()) return;
        final Song song = tracks.get(pos);
        boolean active = sameMedia(currentSong(), song);
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setMinimumHeight(UiKit.dp(this, 64));
        r.setPadding(0, UiKit.dp(this, 8), 0, UiKit.dp(this, 8));
        int shown = song.trackNo > 0 ? (int)Math.min(song.trackNo, 9999) : number;
        addSongNumber(r, shown, active);
        TextView cover = UiKit.makeCover(this, 15);
        bindCover(cover, song, 10);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(UiKit.dp(this, 48), UiKit.dp(this, 48));
        clp.setMargins(number > 0 ? UiKit.dp(this, 8) : 0, 0, UiKit.dp(this, 12), 0);
        r.addView(cover, clp);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        r.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
        addSongTexts(col, song, active, false);
        if (active) {
            LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(-2, -2);
            wlp.setMargins(0, 0, UiKit.dp(this, 10), 0);
            r.addView(waveView(), wlp);
        }
        FrameLayout m = iconButton(GlyphView.DOTS, SECONDARY, 0, false, 40, 18, "Menu lagu untuk " + song.name,
            v -> showTrackMenu(v, () -> song));
        r.addView(m, new LinearLayout.LayoutParams(UiKit.dp(this, 40), UiKit.dp(this, 48)));
        r.setOnClickListener(v -> {
            if (!playableSong(song)) {
                notice("Item ini tidak memiliki sumber yang dapat diputar.");
                return;
            }
            ArrayList<Song> copy = new ArrayList<>();
            int start = 0;
            for (int i = 0; i < tracks.size(); i++) {
                Song entry = tracks.get(i);
                if (!playableSong(entry)) continue;
                if (i == pos) start = copy.size();
                copy.add(entry);
            }
            if (copy.isEmpty()) notice("Tidak ada lagu yang dapat diputar di sini.");
            else playContext(copy, start);
        });
        parent.addView(r, new LinearLayout.LayoutParams(-1, -2));
    }

    private void historyRow(LinearLayout parent, final List<HistoryItem> history, final int pos) {
        if (history == null || pos < 0 || pos >= history.size()) return;
        final HistoryItem item = history.get(pos);
        final Song song = songFromHistory(item);
        if (song == null) return;
        boolean active = sameMedia(currentSong(), song);
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setMinimumHeight(UiKit.dp(this, 64));
        r.setPadding(0, UiKit.dp(this, 8), 0, UiKit.dp(this, 8));
        addSongNumber(r, pos + 1, active);
        TextView cover = UiKit.makeCover(this, 15);
        bindCover(cover, song, 10);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(UiKit.dp(this, 48), UiKit.dp(this, 48));
        clp.setMargins(0, 0, UiKit.dp(this, 12), 0);
        r.addView(cover, clp);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        r.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
        addSongTexts(col, song, active, false);
        FrameLayout m = iconButton(GlyphView.DOTS, SECONDARY, 0, false, 40, 18, "Menu riwayat untuk " + song.name,
            v -> showHistoryMenu(v, item));
        r.addView(m, new LinearLayout.LayoutParams(UiKit.dp(this, 40), UiKit.dp(this, 48)));
        r.setOnClickListener(v -> {
            HistoryItem current = findHistoryItem(item.entryId, item.key());
            if (current == null) notice("Item riwayat ini sudah dihapus.");
            else playHistoryItem(current);
        });
        parent.addView(r, new LinearLayout.LayoutParams(-1, -2));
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
                PlayerActivity.this.bindCover(h.cover, song, 12);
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
        buildTrackDetail();
        buildSaved();
        buildPodcasts();
        buildDownloads();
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
        PlayHistory loadedHistory = loadPlayHistory(this, PROFILE_GUEST);
        playHistory.profile = loadedHistory.profile;
        playHistory.paused = loadedHistory.paused;
        playHistory.entries.clear();
        playHistory.entries.addAll(loadedHistory.entries);
        Library loadedLibrary = loadLibrary(this, PROFILE_GUEST);
        library.profile = loadedLibrary.profile;
        library.reactions.clear();
        library.reactions.putAll(loadedLibrary.reactions);
        library.saved.clear();
        library.saved.addAll(loadedLibrary.saved);
        library.followedArtists.clear();
        library.followedArtists.addAll(loadedLibrary.followedArtists);
        library.podcasts.clear();
        library.podcasts.addAll(loadedLibrary.podcasts);
        library.downloads.clear();
        library.downloads.addAll(loadedLibrary.downloads);
        library.deviceFiles.clear();
        library.deviceFiles.addAll(loadedLibrary.deviceFiles);
        for (String key : loadSavedDetails(this, PROFILE_GUEST)) {
            if (!library.saved.contains(key)) library.saved.add(key);
        }
        PlaylistStore loadedPlaylists = loadPlaylistStore(this, PROFILE_GUEST);
        playlists.profile = loadedPlaylists.profile;
        playlists.nextId = loadedPlaylists.nextId;
        playlists.playlists.clear();
        playlists.playlists.addAll(loadedPlaylists.playlists);
        detailNames.put(queuePlaylistRef().key(), "Playlist kamu");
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
        String[] labels = HOME_MOODS;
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
                homeQuickLimit = 9;
                restyleMoods();
                rebuildHome();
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
        searchList = list;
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
        recap.setOnClickListener(v -> openPage(S_RECAP));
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
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, UiKit.dp(this, 72 * 8 + 4));
        clp.topMargin = UiKit.dp(this, 19);
        body.addView(card, clp);
        libLikedRight = libEntry(card, GlyphView.HEART, "Lagu Disukai", v -> openPage(S_LIKED));
        divider(card);
        libPlaylistRight = libEntry(card, GlyphView.PLAYLIST, "Playlist", v -> openPlaylistDetail());
        divider(card);
        libFollowingRight = libEntry(card, GlyphView.HEADPHONES, "Artis Diikuti", v -> openFollowedArtists());
        divider(card);
        libSavedRight = libEntry(card, GlyphView.LIBRARY, "Tersimpan", v -> openPage(S_SAVED));
        divider(card);
        libPodcastRight = libEntry(card, GlyphView.MIC, "Podcast", v -> openPage(S_PODCASTS));
        divider(card);
        libDownloadRight = libEntry(card, GlyphView.QUEUE, "Unduhan", v -> openPage(S_DOWNLOADS));
        divider(card);
        libDeviceRight = libEntry(card, GlyphView.DEVICE, "Lagu di Perangkat", v -> openPage(S_DEVICE));
        divider(card);
        libRecentRight = libEntry(card, GlyphView.RECENT, "Baru Diputar", v -> openPage(S_RECENT));
        LinearLayout settingsCard = new LinearLayout(this);
        settingsCard.setOrientation(LinearLayout.VERTICAL);
        settingsCard.setBackground(UiKit.rounded(this, SURFACE, 20));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, UiKit.dp(this, 72));
        slp.topMargin = UiKit.dp(this, 20);
        body.addView(settingsCard, slp);
        libEntry(settingsCard, GlyphView.SETTINGS, "Pengaturan", v -> openPage(S_SETTINGS));
        addSection(sc);
    }

    private void buildDevice() {
        ScrollView sc = scrollSection();
        LinearLayout body = sectionBody(sc);
        detailHeader(body, "Lagu di Perangkat", v -> goBackOrLibrary());
        TextView h = UiKit.tv(this, body, "File audio", 22, TEXT);
        h.setTypeface(Typeface.DEFAULT_BOLD);
        h.setPadding(0, UiKit.dp(this, 16), 0, 0);
        UiKit.tv(this, body, "Pilih file MP3, M4A, atau WAV.", 15, SECONDARY).setPadding(0, UiKit.dp(this, 6), 0, 0);
        LinearLayout actions = new LinearLayout(this);
        actions.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(-1, UiKit.dp(this, 48));
        alp.setMargins(0, UiKit.dp(this, 14), 0, 0);
        body.addView(actions, alp);
        TextView buka = actionPill("Buka file", "device.open", false, v -> openFile());
        addActionButton(actions, buka, 0);
        TextView rescan = actionPill("Pindai ulang", "device.rescan", false, v -> rescanDeviceIndex());
        addActionButton(actions, rescan, 8);
        deviceDyn = new LinearLayout(this);
        deviceDyn.setOrientation(LinearLayout.VERTICAL);
        body.addView(deviceDyn, new LinearLayout.LayoutParams(-1, -2));
        addSection(sc);
    }

    private void buildRecent() {
        ScrollView sc = scrollSection();
        LinearLayout body = sectionBody(sc);
        detailHeader(body, "Baru Diputar", v -> goBackOrLibrary());
        recentDyn = new LinearLayout(this);
        recentDyn.setOrientation(LinearLayout.VERTICAL);
        body.addView(recentDyn, new LinearLayout.LayoutParams(-1, -2));
        addSection(sc);
    }

    private void buildLiked() {
        ScrollView sc = scrollSection();
        LinearLayout body = sectionBody(sc);
        detailHeader(body, "Lagu Disukai", v -> goBackOrLibrary());
        likedDyn = new LinearLayout(this);
        likedDyn.setOrientation(LinearLayout.VERTICAL);
        body.addView(likedDyn, new LinearLayout.LayoutParams(-1, -2));
        addSection(sc);
    }

    private void buildArtist() {
        ScrollView sc = scrollSection();
        LinearLayout body = sectionBody(sc);
        detailHeader(body, "Artis", v -> goBackOrLibrary());
        artistDyn = new LinearLayout(this);
        artistDyn.setOrientation(LinearLayout.VERTICAL);
        body.addView(artistDyn, new LinearLayout.LayoutParams(-1, -2));
        addSection(sc);
    }

    private void buildAlbum() {
        ScrollView sc = scrollSection();
        LinearLayout body = sectionBody(sc);
        detailHeader(body, "Album", v -> goBackOrLibrary());
        albumDyn = new LinearLayout(this);
        albumDyn.setOrientation(LinearLayout.VERTICAL);
        body.addView(albumDyn, new LinearLayout.LayoutParams(-1, -2));
        addSection(sc);
    }

    private void buildPlaylist() {
        ScrollView sc = scrollSection();
        LinearLayout body = sectionBody(sc);
        detailHeader(body, "Playlist", v -> goBackOrLibrary());
        playlistDyn = new LinearLayout(this);
        playlistDyn.setOrientation(LinearLayout.VERTICAL);
        body.addView(playlistDyn, new LinearLayout.LayoutParams(-1, -2));
        addSection(sc);
    }

    private void buildTrackDetail() {
        ScrollView sc = scrollSection();
        LinearLayout body = sectionBody(sc);
        detailHeader(body, "Detail lagu", v -> goBackOrLibrary());
        trackDetailDyn = new LinearLayout(this);
        trackDetailDyn.setOrientation(LinearLayout.VERTICAL);
        body.addView(trackDetailDyn, new LinearLayout.LayoutParams(-1, -2));
        addSection(sc);
    }

    private void buildSaved() {
        ScrollView sc = scrollSection();
        LinearLayout body = sectionBody(sc);
        detailHeader(body, "Tersimpan", v -> goBackOrLibrary());
        savedDyn = new LinearLayout(this);
        savedDyn.setOrientation(LinearLayout.VERTICAL);
        body.addView(savedDyn, new LinearLayout.LayoutParams(-1, -2));
        addSection(sc);
    }

    private void buildPodcasts() {
        ScrollView sc = scrollSection();
        LinearLayout body = sectionBody(sc);
        detailHeader(body, "Podcast", v -> goBackOrLibrary());
        podcastDyn = new LinearLayout(this);
        podcastDyn.setOrientation(LinearLayout.VERTICAL);
        body.addView(podcastDyn, new LinearLayout.LayoutParams(-1, -2));
        addSection(sc);
    }

    private void buildDownloads() {
        ScrollView sc = scrollSection();
        LinearLayout body = sectionBody(sc);
        detailHeader(body, "Unduhan", v -> goBackOrLibrary());
        downloadDyn = new LinearLayout(this);
        downloadDyn.setOrientation(LinearLayout.VERTICAL);
        body.addView(downloadDyn, new LinearLayout.LayoutParams(-1, -2));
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
        detailHeader(body, "Pengaturan", v -> goBackOrLibrary());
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
        detailHeader(body, "Rekap 2026", v -> goBackOrLibrary());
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
        FrameLayout down = iconButton(GlyphView.CHEV_DOWN, TEXT, CONTROL, true, 48, 18, "Tutup pemutar", v -> { int target = closeOverlayTarget(); showSection(target); overlayReturn = -1; });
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

        FrameLayout down = iconButton(GlyphView.CHEV_DOWN, TEXT, CONTROL, true, 48, 18, "Tutup antrean", v -> { int target = closeOverlayTarget(); showSection(target); overlayReturn = -1; });
        FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(UiKit.dp(this, 48), UiKit.dp(this, 48), Gravity.START | Gravity.TOP);
        dlp.leftMargin = UiKit.dp(this, 17);
        dlp.topMargin = UiKit.dp(this, 18);
        top.addView(down, dlp);
        FrameLayout activeQ = iconButton(GlyphView.QUEUE, TEXT, RED, false, 48, 21, "Antrean aktif", v -> { int target = closeOverlayTarget(); showSection(target); overlayReturn = -1; });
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
        tab.setOnClickListener(v -> { backStack.clear(); showSection(target); });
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

    private void rememberScroll(int s) {
        if (s < 0 || s >= sections.size() || s >= sectionScroll.length) return;
        if (s == S_SEARCH && searchList != null) {
            sectionScroll[s] = searchList.getFirstVisiblePosition();
            View first = searchList.getChildAt(0);
            searchScrollTop = first == null ? 0 : first.getTop();
            return;
        }
        View view = sections.get(s);
        if (view instanceof ScrollView) sectionScroll[s] = ((ScrollView)view).getScrollY();
    }

    private void restoreScroll(int s, int y) {
        if (s < 0 || s >= sections.size() || s >= sectionScroll.length) return;
        if (s == S_SEARCH && searchList != null) {
            searchList.post(() -> { if (section == s) searchList.setSelectionFromTop(Math.max(0, y), searchScrollTop); });
            return;
        }
        final View view = sections.get(s);
        if (!(view instanceof ScrollView)) return;
        final int target = Math.max(0, y);
        view.post(() -> { if (section == s) ((ScrollView)view).scrollTo(0, target); });
    }

    private void pushBackState() {
        rememberScroll(section);
        BackState state = new BackState();
        state.section = section;
        state.moodSelected = moodSelected;
        state.searchFilterSelected = searchFilterSelected;
        state.scrollY = section >= 0 && section < sectionScroll.length ? sectionScroll[section] : 0;
        state.homeHistoryLimit = homeHistoryLimit;
        state.homeQuickLimit = homeQuickLimit;
        state.recentLimit = recentLimit;
        state.artistRef = artistDetailRef;
        state.albumRef = albumDetailRef;
        state.playlistRef = playlistDetailRef;
        state.trackRef = trackDetailRef;
        state.artistsFollowedOnly = artistsFollowedOnly;
        state.queryText = query == null ? "" : query.getText().toString();
        if (backStack.size() >= 32) backStack.remove(0);
        backStack.add(state);
    }

    private void restoreBackState(BackState state) {
        moodSelected = state.moodSelected;
        searchFilterSelected = state.searchFilterSelected;
        homeHistoryLimit = state.homeHistoryLimit;
        homeQuickLimit = state.homeQuickLimit;
        recentLimit = state.recentLimit;
        artistDetailRef = state.artistRef;
        albumDetailRef = state.albumRef;
        playlistDetailRef = state.playlistRef;
        trackDetailRef = state.trackRef;
        artistsFollowedOnly = state.artistsFollowedOnly;
        if (query != null && !query.getText().toString().equals(state.queryText)) query.setText(state.queryText);
        restyleMoods();
        restyleChips(searchChips, searchFilterSelected);
        rebuildLists();
        showSection(state.section);
        if (state.section >= 0 && state.section < sectionScroll.length) sectionScroll[state.section] = state.scrollY;
        restoreScroll(state.section, state.scrollY);
    }

    private boolean goBack() {
        if (backStack.isEmpty()) return false;
        restoreBackState(backStack.remove(backStack.size() - 1));
        return true;
    }

    private void goBackOrLibrary() {
        if (goBack()) return;
        artistDetailRef = null;
        albumDetailRef = null;
        playlistDetailRef = null;
        trackDetailRef = null;
        artistsFollowedOnly = false;
        rebuildLists();
        showSection(S_LIBRARY);
    }

    private void openPage(int target) {
        pushBackState();
        rebuildLists();
        showSection(target);
    }

    private void openDetail(MediaRef ref, int target, String name) {
        if (ref == null || !ref.valid()) {
            notice("Detail ini tidak tersedia.");
            return;
        }
        pushBackState();
        if (name != null && !name.isEmpty()) detailNames.put(ref.key(), name);
        if (target == S_ARTIST) artistDetailRef = ref;
        else if (target == S_ALBUM) albumDetailRef = ref;
        else if (target == S_PLAYLIST) playlistDetailRef = ref;
        else if (target == S_TRACK) trackDetailRef = ref;
        rebuildLists();
        showSection(target);
    }

    private void openPlaylistDetail() {
        pushBackState();
        playlistDetailRef = null;
        rebuildLists();
        showSection(S_PLAYLIST);
    }

    private void openFollowedArtists() {
        pushBackState();
        artistDetailRef = null;
        albumDetailRef = null;
        playlistDetailRef = null;
        trackDetailRef = null;
        artistsFollowedOnly = true;
        rebuildLists();
        showSection(S_ARTIST);
    }

    private void openArtist(MediaRef ref, String name) {
        openDetail(ref, S_ARTIST, name);
    }

    private void openAlbum(MediaRef ref, String name) {
        openDetail(ref, S_ALBUM, name);
    }

    private void openTrackDetail(Song song) {
        if (song == null) {
            notice("Lagu ini tidak tersedia.");
            return;
        }
        MediaRef ref = mediaRefOf(song);
        if (!ref.valid()) {
            notice("Lagu ini tidak memiliki sumber yang dapat diputar.");
            return;
        }
        openDetail(ref, S_TRACK, song.name);
    }

    private int closeOverlayTarget() {
        return overlayReturn >= 0 ? overlayReturn : lastTab;
    }

    private void showSection(int s) {
        rememberScroll(section);
        boolean overlay = s == S_PLAYER || s == S_QUEUE || s == S_LYRICS;
        boolean wasOverlay = section == S_PLAYER || section == S_QUEUE || section == S_LYRICS;
        if (overlay && !wasOverlay) overlayReturn = section;
        else if (!overlay && wasOverlay) overlayReturn = -1;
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
        if (s >= 0 && s < sectionScroll.length) restoreScroll(s, sectionScroll[s]);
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

    private TextView actionPill(String text, String tag, boolean primary, View.OnClickListener action) {
        TextView button = pillLabel(text, 14, 0xffffffff, 600, primary ? RED : CONTROL, !primary, 44, 16);
        button.setTag(tag);
        button.setContentDescription(text);
        button.setOnClickListener(action);
        return button;
    }

    private void addActionButton(LinearLayout row, TextView button, int leftMargin) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, UiKit.dp(this, 44));
        if (leftMargin > 0) lp.leftMargin = UiKit.dp(this, leftMargin);
        row.addView(button, lp);
    }

    private void playPlaylistQueue() {
        if (queue.isEmpty()) {
            notice("Playlist ini belum memiliki lagu.");
            return;
        }
        ArrayList<Long> order = playbackOrder();
        Song first = order.isEmpty() ? null : entryById(order.get(0));
        if (first == null) first = queue.get(0);
        selectEntry(first.entryId);
    }

    private View detailActions(final List<Song> tracks, final MediaRef ref, final String title, final boolean playlistMode) {
        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        scroll.addView(row, new HorizontalScrollView.LayoutParams(-2, UiKit.dp(this, 52)));
        addActionButton(row, actionPill("Putar semua", "detail.playall", true, v -> {
            if (playlistMode) playPlaylistQueue();
            else playCollection(tracks, false);
        }), 0);
        addActionButton(row, actionPill("Acak", "detail.shuffle", false, v -> {
            if (playlistMode) {
                if (queue.isEmpty()) notice("Playlist ini belum memiliki lagu.");
                else toggleShuffle();
            } else playCollection(tracks, true);
        }), 8);
        String saveLabel = ref != null && isSavedItem(library, ref.key()) ? "Tersimpan" : "Simpan";
        addActionButton(row, actionPill(saveLabel, "detail.save", false, v -> toggleSaved(ref, title, tracks)), 8);
        if (tracks != null && !tracks.isEmpty()) {
            addActionButton(row, actionPill("Ke playlist", "detail.playlist", false, v -> choosePlaylistForSongs(new ArrayList<>(tracks))), 8);
        }
        addActionButton(row, actionPill("Bagikan", "detail.share", false, v -> shareDetail(ref, title, tracks)), 8);
        return scroll;
    }

    private LinearLayout buildHistoryCard(HistoryItem item, boolean active) {
        final Song song = songFromHistory(item);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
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
        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams trlp = new LinearLayout.LayoutParams(cw, -2);
        trlp.topMargin = UiKit.dp(this, 7);
        card.addView(titleRow, trlp);
        TextView title = UiKit.label(this, song == null ? item.title : song.name, 14, active ? ACCENT : TEXT, 600);
        title.setMaxLines(1);
        title.setEllipsize(TextUtils.TruncateAt.END);
        titleRow.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        FrameLayout menu = iconButton(GlyphView.DOTS, SECONDARY, 0, false, 40, 16,
            "Menu riwayat untuk " + (song == null ? item.title : song.name), v -> showHistoryMenu(v, item));
        titleRow.addView(menu, new LinearLayout.LayoutParams(UiKit.dp(this, 40), UiKit.dp(this, 40)));
        TextView artist = UiKit.label(this, song == null ? "" : artistLine(song), 14, SECONDARY, 400);
        artist.setMaxLines(1);
        artist.setEllipsize(TextUtils.TruncateAt.END);
        card.addView(artist, new LinearLayout.LayoutParams(cw, -2));
        card.setOnClickListener(v -> {
            HistoryItem current = findHistoryItem(item.entryId, item.key());
            if (current == null) notice("Item riwayat ini sudah dihapus.");
            else playHistoryItem(current);
        });
        return card;
    }

    private LinearLayout buildQuickRow(int queueIndex, Song song, boolean active) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setLayoutParams(new LinearLayout.LayoutParams(-1, UiKit.dp(this, 60)));
        final RowTarget target = new RowTarget(QUEUE_LIST_ID, queueRevision, song.entryId, queueIndex);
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
            "Opsi lainnya untuk " + song.name, v -> showQueueMenu(v, target));
        row.addView(menu, new LinearLayout.LayoutParams(UiKit.dp(this, 40), UiKit.dp(this, 48)));
        return row;
    }

    private void rebuildHome() {
        if (homeDyn == null) return;
        homeDyn.removeAllViews();
        int historyCount = playHistory.entries.size();
        boolean showHistory = historyCount > 0;
        ArrayList<Song> quickAll = filterHomeQuickPicks(queue, moodSelected);
        boolean showQuick = !quickAll.isEmpty();
        if (!showHistory && !showQuick) {
            emptyState(homeDyn, "Belum ada lagu", "Cari lagu atau buka file audio untuk mulai mendengarkan.");
            return;
        }
        if (showHistory) {
            headingRow(homeDyn, "Dengarkan lagi", "Riwayat", v -> openPage(S_RECENT));
            View gap = new View(this);
            homeDyn.addView(gap, new LinearLayout.LayoutParams(-1, UiKit.dp(this, 3)));
            HorizontalScrollView cardScroll = new HorizontalScrollView(this);
            cardScroll.setHorizontalScrollBarEnabled(false);
            homeDyn.addView(cardScroll, new LinearLayout.LayoutParams(-1, UiKit.dp(this, 224)));
            LinearLayout cards = new LinearLayout(this);
            cards.setOrientation(LinearLayout.HORIZONTAL);
            cardScroll.addView(cards, new HorizontalScrollView.LayoutParams(-2, -2));
            int visible = Math.min(historyCount, homeHistoryLimit);
            Song cur = currentSong();
            for (int i = 0; i < visible; i++) {
                HistoryItem item = playHistory.entries.get(i);
                Song song = songFromHistory(item);
                boolean active = sameMedia(cur, song);
                LinearLayout card = buildHistoryCard(item, active);
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(UiKit.dp(this, 166), -2);
                if (i < visible - 1) clp.rightMargin = UiKit.dp(this, 13);
                cards.addView(card, clp);
            }
            if (historyCount > visible) {
                TextView more = pillLabel("Muat lebih banyak", 14, TEXT, 600, CONTROL, true, 44, 16);
                more.setTag("home.history.more");
                more.setOnClickListener(v -> { homeHistoryLimit += 8; rebuildHome(); });
                LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(-2, UiKit.dp(this, 44));
                mlp.topMargin = UiKit.dp(this, 10);
                homeDyn.addView(more, mlp);
            }
        }
        if (showHistory && showQuick) {
            View gap2 = new View(this);
            homeDyn.addView(gap2, new LinearLayout.LayoutParams(-1, UiKit.dp(this, 19)));
        }
        if (showQuick) {
            headingRow(homeDyn, "Pilihan cepat", "Cari lagu", v -> showSection(S_SEARCH));
            TextView caption = UiKit.label(this, "Sumber: antrean saat ini \u00b7 Filter: " + homeMoodLabel(moodSelected), 13, SECONDARY, 500);
            caption.setPadding(0, 0, 0, UiKit.dp(this, 4));
            homeDyn.addView(caption, new LinearLayout.LayoutParams(-1, -2));
            int visible = Math.min(quickAll.size(), homeQuickLimit);
            HorizontalScrollView quickScroll = new HorizontalScrollView(this);
            quickScroll.setHorizontalScrollBarEnabled(false);
            homeDyn.addView(quickScroll, new LinearLayout.LayoutParams(-1, UiKit.dp(this, 192)));
            LinearLayout cols = new LinearLayout(this);
            cols.setOrientation(LinearLayout.HORIZONTAL);
            quickScroll.addView(cols, new HorizontalScrollView.LayoutParams(-2, UiKit.dp(this, 192)));
            int colWidth = getResources().getDisplayMetrics().widthPixels - UiKit.dp(this, 40);
            int columns = (visible + 2) / 3;
            Song cur = currentSong();
            for (int c = 0; c < columns; c++) {
                LinearLayout col = new LinearLayout(this);
                col.setOrientation(LinearLayout.VERTICAL);
                LinearLayout.LayoutParams colLp = new LinearLayout.LayoutParams(colWidth, UiKit.dp(this, 192));
                if (c < columns - 1) colLp.rightMargin = UiKit.dp(this, 20);
                cols.addView(col, colLp);
                for (int k = 0; k < 3; k++) {
                    int ix = c * 3 + k;
                    if (ix >= visible) break;
                    Song song = quickAll.get(ix);
                    int queueIndex = queue.indexOf(song);
                    if (queueIndex < 0) queueIndex = findEntry(song.entryId);
                    if (queueIndex < 0) continue;
                    LinearLayout row = buildQuickRow(queueIndex, song, sameMedia(cur, song) && queueIndex == index);
                    LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, UiKit.dp(this, 60));
                    if (k > 0) rlp.topMargin = UiKit.dp(this, 6);
                    col.addView(row, rlp);
                }
            }
            if (quickAll.size() > visible) {
                TextView more = pillLabel("Muat lebih banyak", 14, TEXT, 600, CONTROL, true, 44, 16);
                more.setTag("home.quick.more");
                more.setOnClickListener(v -> { homeQuickLimit += 9; rebuildHome(); });
                LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(-2, UiKit.dp(this, 44));
                mlp.topMargin = UiKit.dp(this, 10);
                homeDyn.addView(more, mlp);
            }
        }
    }

    private void rebuildDevice() {
        if (deviceDyn == null) return;
        deviceDyn.removeAllViews();
        int local = library.deviceFiles.size();
        countHeading(deviceDyn, "Indeks file perangkat", local + " file");
        if (local == 0) {
            TextView m = UiKit.tv(this, deviceDyn, "Belum ada file di perangkat ini. Pilih file lalu pindai ulang.", 15, SECONDARY);
            m.setPadding(0, UiKit.dp(this, 10), 0, 0);
            return;
        }
        for (final DeviceFile file : library.deviceFiles) {
            final Song song = songFromDeviceFile(file);
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(UiKit.dp(this, 64));
            row.setTag("device.file." + file.id);
            deviceDyn.addView(row, new LinearLayout.LayoutParams(-1, -2));
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            row.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
            TextView title = UiKit.label(this, song == null ? file.id : song.name, 16, TEXT, 600);
            title.setMaxLines(1);
            title.setEllipsize(TextUtils.TruncateAt.END);
            col.addView(title, new LinearLayout.LayoutParams(-1, -2));
            StringBuilder meta = new StringBuilder();
            if (!file.folder.isEmpty()) meta.append(file.folder);
            if (!file.artist.isEmpty()) meta.append(meta.length() > 0 ? " \u00b7 " : "").append(file.artist);
            if (!file.tags.isEmpty()) meta.append(meta.length() > 0 ? " \u00b7 " : "").append("#").append(TextUtils.join(" #", file.tags));
            TextView sub = UiKit.label(this, meta.toString(), 13, SECONDARY, 400);
            sub.setMaxLines(1);
            sub.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, -2);
            slp.topMargin = UiKit.dp(this, 3);
            col.addView(sub, slp);
            FrameLayout menu = iconButton(GlyphView.DOTS, SECONDARY, 0, false, 40, 18,
                "Menu file perangkat " + file.title, v -> showDeviceFileMenu(v, file));
            row.addView(menu, new LinearLayout.LayoutParams(UiKit.dp(this, 40), UiKit.dp(this, 48)));
            row.setOnClickListener(v -> {
                Song playable = songFromDeviceFile(file);
                if (playable != null) playResolvedSong(playable);
            });
        }
    }

    private void rebuildRecent() {
        if (recentDyn == null) return;
        recentDyn.removeAllViews();
        countHeading(recentDyn, "Riwayat diputar", playHistory.entries.size() + " lagu");
        HorizontalScrollView tools = new HorizontalScrollView(this);
        tools.setHorizontalScrollBarEnabled(false);
        LinearLayout toolRow = new LinearLayout(this);
        toolRow.setOrientation(LinearLayout.HORIZONTAL);
        toolRow.setGravity(Gravity.CENTER_VERTICAL);
        tools.addView(toolRow, new HorizontalScrollView.LayoutParams(-2, UiKit.dp(this, 48)));
        recentDyn.addView(tools, new LinearLayout.LayoutParams(-1, UiKit.dp(this, 48)));
        TextView pause = actionPill(playHistory.paused ? "Lanjutkan riwayat" : "Jeda riwayat", "recent.pause", false, v -> {
            playHistory.paused = !playHistory.paused;
            savePlayHistory(this, PROFILE_GUEST, playHistory);
            rebuildLists();
        });
        addActionButton(toolRow, pause, 0);
        TextView clear = actionPill("Hapus semua", "recent.clear", false, v -> {
            clearPlayHistory(playHistory);
            savePlayHistory(this, PROFILE_GUEST, playHistory);
            rebuildLists();
        });
        addActionButton(toolRow, clear, 8);
        if (playHistory.paused) {
            TextView flag = UiKit.label(this, "Pencatatan riwayat dijeda", 13, ACCENT, 500);
            flag.setPadding(0, UiKit.dp(this, 4), 0, UiKit.dp(this, 4));
            recentDyn.addView(flag, new LinearLayout.LayoutParams(-1, -2));
        }
        if (playHistory.entries.isEmpty()) {
            emptyState(recentDyn, "Belum ada riwayat", "Lagu yang benar-benar diputar akan muncul di sini.");
            return;
        }
        int visible = Math.min(playHistory.entries.size(), recentLimit);
        for (int i = 0; i < visible; i++) historyRow(recentDyn, playHistory.entries, i);
        if (playHistory.entries.size() > visible) {
            TextView more = pillLabel("Muat lebih banyak", 14, TEXT, 600, CONTROL, true, 44, 16);
            more.setTag("recent.more");
            more.setOnClickListener(v -> { recentLimit += 20; rebuildRecent(); });
            LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(-2, UiKit.dp(this, 44));
            mlp.topMargin = UiKit.dp(this, 10);
            recentDyn.addView(more, mlp);
        }
    }

    private void libraryKeyRow(LinearLayout parent, final String key, String actionLabel, final Runnable action) {
        MediaRef ref = parseMediaRefKey(key);
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(UiKit.dp(this, 56));
        row.setTag("library.row." + key);
        parent.addView(row, new LinearLayout.LayoutParams(-1, -2));
        TextView label = UiKit.label(this, detailLabel(ref, key), 16, TEXT, 600);
        label.setMaxLines(1);
        label.setEllipsize(TextUtils.TruncateAt.END);
        row.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
        if (ref != null) row.setOnClickListener(v -> openDetailForRef(ref));
        TextView button = actionPill(actionLabel, "library.action." + key, false, v -> action.run());
        row.addView(button, new LinearLayout.LayoutParams(-2, UiKit.dp(this, 44)));
    }

    private void rebuildKeyList(LinearLayout parent, final Collection<String> keys, String emptyHeading, String emptyMsg, String heading, String itemAction, final int kind) {
        parent.removeAllViews();
        if (keys.isEmpty()) {
            emptyState(parent, emptyHeading, emptyMsg);
            return;
        }
        countHeading(parent, heading, keys.size() + " item");
        for (final String key : keys) {
            libraryKeyRow(parent, key, itemAction, () -> {
                if (kind == 0) unlikeItem(library, key);
                else if (kind == 1) removeSavedItem(library, key);
                else if (kind == 2) removePodcast(library, key);
                else removeDownload(library, key);
                persistLibrary();
                rebuildLists();
            });
        }
    }

    private void rebuildLiked() {
        if (likedDyn == null) return;
        rebuildKeyList(likedDyn, likedKeys(library), "Belum ada lagu disukai",
            "Lagu yang ditandai disukai akan muncul di sini.", "Lagu disukai", "Batal suka", 0);
    }

    private void rebuildSaved() {
        if (savedDyn == null) return;
        rebuildKeyList(savedDyn, library.saved, "Belum ada item tersimpan",
            "Album, artis, atau playlist yang disimpan akan muncul di sini.", "Tersimpan", "Hapus", 1);
    }

    private void rebuildPodcasts() {
        if (podcastDyn == null) return;
        rebuildKeyList(podcastDyn, library.podcasts, "Belum ada podcast",
            "Podcast yang kamu simpan akan muncul di sini.", "Podcast", "Hapus", 2);
    }

    private void rebuildDownloads() {
        if (downloadDyn == null) return;
        rebuildKeyList(downloadDyn, library.downloads, "Belum ada unduhan",
            "Musik yang ditandai untuk didengarkan offline akan muncul di sini.", "Unduhan", "Hapus", 3);
    }

    private void openDetailForRef(MediaRef ref) {
        if (ref == null || !ref.valid()) {
            notice("Item ini tidak tersedia.");
            return;
        }
        if ("artist".equals(ref.kind)) openArtist(ref, detailLabel(ref, ref.id));
        else if ("album".equals(ref.kind)) openAlbum(ref, detailLabel(ref, ref.id));
        else if ("playlist".equals(ref.kind)) openDetail(ref, S_PLAYLIST, detailLabel(ref, ref.id));
        else if ("track".equals(ref.kind) || "file".equals(ref.kind)) openDetail(ref, S_TRACK, detailLabel(ref, ref.id));
        else notice("Detail untuk item ini tidak tersedia.");
    }

    private String detailLabel(MediaRef ref, String fallback) {
        if (ref == null) return fallback == null ? "" : fallback;
        String label = detailNames.get(ref.key());
        if (label != null && !label.isEmpty()) return label;
        if ("artist".equals(ref.kind)) {
            for (Song song : detailUniverse()) {
                if (ref.equals(artistRefOf(song))) return song.artist;
            }
        }
        if ("album".equals(ref.kind)) {
            for (Song song : detailUniverse()) {
                if (ref.equals(albumRefOf(song))) return song.album;
            }
        }
        return fallback == null || fallback.isEmpty() ? ref.id : fallback;
    }

    private LinearLayout detailRow(String title, String subtitle, String tag, View.OnClickListener action) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.VERTICAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setMinimumHeight(UiKit.dp(this, 64));
        r.setPadding(0, UiKit.dp(this, 8), 0, UiKit.dp(this, 8));
        r.setTag(tag);
        r.setOnClickListener(action);
        r.addView(UiKit.label(this, title, 16, TEXT, 600), new LinearLayout.LayoutParams(-1, -2));
        if (subtitle != null && !subtitle.isEmpty()) {
            TextView sub = UiKit.label(this, subtitle, 13, SECONDARY, 400);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, -2);
            slp.topMargin = UiKit.dp(this, 3);
            r.addView(sub, slp);
        }
        return r;
    }

    private void rebuildArtists() {
        if (artistDyn == null) return;
        artistDyn.removeAllViews();
        ArrayList<Song> universe = detailUniverse();
        if (artistDetailRef == null && artistsFollowedOnly) {
            if (library.followedArtists.isEmpty()) {
                emptyState(artistDyn, "Belum mengikuti artis", "Ikuti artis dari halaman detail lagu agar muncul di sini.");
                return;
            }
            countHeading(artistDyn, "Artis diikuti", library.followedArtists.size() + " artis");
            for (final String key : library.followedArtists) {
                final MediaRef ref = parseMediaRefKey(key);
                if (ref == null) continue;
                String label = detailLabel(ref, ref.id);
                ArrayList<Song> tracks = tracksForDetail(universe, ref);
                LinearLayout row = detailRow(label, tracks.size() + " lagu \u00b7 Diikuti", "following." + ref.id,
                    v -> openArtist(ref, label));
                artistDyn.addView(row, new LinearLayout.LayoutParams(-1, -2));
            }
            return;
        }
        if (artistDetailRef != null) {
            ArrayList<Song> tracks = tracksForDetail(universe, artistDetailRef);
            String name = detailLabel(artistDetailRef, "Artis");
            TextView h = UiKit.tv(this, artistDyn, name, 26, TEXT);
            h.setTypeface(Typeface.DEFAULT_BOLD);
            h.setPadding(0, UiKit.dp(this, 16), 0, 0);
            UiKit.tv(this, artistDyn, tracks.size() + " lagu", 14, SECONDARY).setPadding(0, UiKit.dp(this, 6), 0, 0);
            View actions = detailActions(tracks, artistDetailRef, name, false);
            LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(-1, UiKit.dp(this, 52));
            alp.topMargin = UiKit.dp(this, 12);
            artistDyn.addView(actions, alp);
            final MediaRef followRef = artistDetailRef;
            final boolean following = isFollowedArtist(library, followRef.key());
            LinearLayout followRow = new LinearLayout(this);
            followRow.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(-1, UiKit.dp(this, 52));
            flp.topMargin = UiKit.dp(this, 6);
            artistDyn.addView(followRow, flp);
            addActionButton(followRow, actionPill(following ? "Diikuti" : "Ikuti", "artist.follow", !following,
                v -> toggleFollow(followRef, name)), 0);
            TextView pop = UiKit.tv(this, artistDyn, "Lagu populer", 20, TEXT);
            pop.setTypeface(Typeface.DEFAULT_BOLD);
            pop.setPadding(0, UiKit.dp(this, 18), 0, UiKit.dp(this, 6));
            if (tracks.isEmpty()) {
                emptyState(artistDyn, "Belum ada lagu", "Tidak ada lagu artis ini yang dapat diputar saat ini.");
            } else {
                for (int i = 0; i < tracks.size(); i++) collectionRow(artistDyn, tracks, i, i + 1);
            }
            LinkedHashMap<String, Song> albums = new LinkedHashMap<>();
            for (Song song : tracks) {
                MediaRef ref = albumRefOf(song);
                if (ref != null && !albums.containsKey(ref.key())) albums.put(ref.key(), song);
            }
            if (!albums.isEmpty()) {
                TextView dh = UiKit.tv(this, artistDyn, "Diskografi", 20, TEXT);
                dh.setTypeface(Typeface.DEFAULT_BOLD);
                dh.setPadding(0, UiKit.dp(this, 22), 0, UiKit.dp(this, 6));
                for (Song song : albums.values()) {
                    MediaRef ref = albumRefOf(song);
                    if (ref == null) continue;
                    int count = tracksForDetail(universe, ref).size();
                    artistDyn.addView(detailRow(song.album, count + " lagu", "artist.album." + ref.id,
                        v -> openAlbum(ref, song.album)), new LinearLayout.LayoutParams(-1, -2));
                }
            }
            return;
        }
        LinkedHashMap<String, ArrayList<Song>> groups = new LinkedHashMap<>();
        for (Song song : universe) {
            MediaRef ref = artistRefOf(song);
            if (ref == null) continue;
            ArrayList<Song> list = groups.get(ref.key());
            if (list == null) {
                list = new ArrayList<>();
                groups.put(ref.key(), list);
            }
            list.add(song);
        }
        if (groups.isEmpty()) {
            emptyState(artistDyn, "Belum ada artis", "Artis dari lagu yang diputar atau dicari akan muncul di sini.");
            return;
        }
        countHeading(artistDyn, "Artis", groups.size() + " artis");
        for (ArrayList<Song> list : groups.values()) {
            Song first = list.get(0);
            MediaRef ref = artistRefOf(first);
            if (ref == null) continue;
            LinearLayout r = new LinearLayout(this);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setMinimumHeight(UiKit.dp(this, 64));
            r.setTag("artist." + ref.id);
            r.setOnClickListener(v -> openArtist(ref, first.artist));
            artistDyn.addView(r, new LinearLayout.LayoutParams(-1, -2));
            TextView cover = UiKit.makeCover(this, 16);
            cover.setText(UiKit.initials(first.artist));
            cover.setBackground(UiKit.coverBg(this, first.artist));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(UiKit.dp(this, 48), UiKit.dp(this, 48));
            clp.setMargins(0, 0, UiKit.dp(this, 12), 0);
            r.addView(cover, clp);
            TextView name = new TextView(this);
            name.setText(first.artist);
            name.setTextSize(16);
            name.setTypeface(Typeface.DEFAULT_BOLD);
            name.setTextColor(TEXT);
            name.setMaxLines(1);
            name.setEllipsize(TextUtils.TruncateAt.END);
            r.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
            TextView count = new TextView(this);
            count.setText(list.size() + " lagu" + (isFollowedArtist(library, ref.key()) ? " \u00b7 Diikuti" : ""));
            count.setTextSize(13);
            count.setTextColor(SECONDARY);
            r.addView(count, new LinearLayout.LayoutParams(-2, -2));
        }
    }

    private void rebuildAlbums() {
        if (albumDyn == null) return;
        albumDyn.removeAllViews();
        ArrayList<Song> universe = detailUniverse();
        if (albumDetailRef != null) {
            ArrayList<Song> tracks = tracksForDetail(universe, albumDetailRef);
            String name = detailLabel(albumDetailRef, "Album");
            TextView h = UiKit.tv(this, albumDyn, name, 26, TEXT);
            h.setTypeface(Typeface.DEFAULT_BOLD);
            h.setPadding(0, UiKit.dp(this, 16), 0, 0);
            String artistName = tracks.isEmpty() ? "" : tracks.get(0).artist;
            String meta = (artistName.isEmpty() ? "" : artistName + " \u00b7 ") + tracks.size() + " lagu";
            UiKit.tv(this, albumDyn, meta, 14, SECONDARY).setPadding(0, UiKit.dp(this, 6), 0, 0);
            View actions = detailActions(tracks, albumDetailRef, name, false);
            LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(-1, UiKit.dp(this, 52));
            alp.topMargin = UiKit.dp(this, 12);
            albumDyn.addView(actions, alp);
            if (tracks.isEmpty()) {
                emptyState(albumDyn, "Belum ada lagu", "Tidak ada lagu album ini yang dapat diputar saat ini.");
                return;
            }
            long lastDisc = -1;
            boolean multi = false;
            for (Song song : tracks) if (song.discNo > 0) multi = true;
            for (int i = 0; i < tracks.size(); i++) {
                Song song = tracks.get(i);
                if (multi && song.discNo != lastDisc) {
                    lastDisc = song.discNo;
                    TextView disc = UiKit.tv(this, albumDyn, "Disc " + (song.discNo == 0 ? 1 : song.discNo), 18, TEXT);
                    disc.setTypeface(Typeface.DEFAULT_BOLD);
                    disc.setPadding(0, UiKit.dp(this, 14), 0, UiKit.dp(this, 4));
                }
                collectionRow(albumDyn, tracks, i, i + 1);
            }
            return;
        }
        LinkedHashMap<String, ArrayList<Song>> groups = new LinkedHashMap<>();
        for (Song song : universe) {
            MediaRef ref = albumRefOf(song);
            if (ref == null) continue;
            ArrayList<Song> list = groups.get(ref.key());
            if (list == null) {
                list = new ArrayList<>();
                groups.put(ref.key(), list);
            }
            list.add(song);
        }
        if (groups.isEmpty()) {
            emptyState(albumDyn, "Belum ada album", "Album dari lagu yang diputar atau dicari akan muncul di sini.");
            return;
        }
        countHeading(albumDyn, "Album", groups.size() + " album");
        for (ArrayList<Song> list : groups.values()) {
            Song first = list.get(0);
            MediaRef ref = albumRefOf(first);
            if (ref == null) continue;
            LinearLayout r = new LinearLayout(this);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setMinimumHeight(UiKit.dp(this, 64));
            r.setTag("album." + ref.id);
            r.setOnClickListener(v -> openAlbum(ref, first.album));
            albumDyn.addView(r, new LinearLayout.LayoutParams(-1, -2));
            TextView cover = UiKit.makeCover(this, 16);
            cover.setText(UiKit.initials(first.album));
            cover.setBackground(UiKit.coverBg(this, first.album));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(UiKit.dp(this, 48), UiKit.dp(this, 48));
            clp.setMargins(0, 0, UiKit.dp(this, 12), 0);
            r.addView(cover, clp);
            TextView name = new TextView(this);
            name.setText(first.album);
            name.setTextSize(16);
            name.setTypeface(Typeface.DEFAULT_BOLD);
            name.setTextColor(TEXT);
            name.setMaxLines(1);
            name.setEllipsize(TextUtils.TruncateAt.END);
            r.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
            TextView count = new TextView(this);
            count.setText(list.size() + " lagu");
            count.setTextSize(13);
            count.setTextColor(SECONDARY);
            r.addView(count, new LinearLayout.LayoutParams(-2, -2));
        }
    }

    private void rebuildPlaylist() {
        if (playlistDyn == null) return;
        playlistDyn.removeAllViews();
        playlistShuffle = null;
        MediaRef ref = playlistDetailRef;
        if (ref == null) {
            renderPlaylistList();
            return;
        }
        if (queuePlaylistRef().equals(ref)) {
            renderQueuePlaylist();
            return;
        }
        Playlist playlist = "local".equals(ref.source) && "playlist".equals(ref.kind) ? findPlaylist(playlists, ref.id) : null;
        if (playlist == null) {
            emptyState(playlistDyn, "Playlist tidak ditemukan", "Playlist ini sudah dihapus atau tidak tersedia di perangkat ini.");
            return;
        }
        renderPlaylistDetail(playlist);
    }

    private void rebuildTrackDetail() {
        if (trackDetailDyn == null) return;
        trackDetailDyn.removeAllViews();
        MediaRef ref = trackDetailRef;
        if (ref == null || !ref.valid()) {
            emptyState(trackDetailDyn, "Lagu tidak tersedia", "Pilih lagu dari daftar untuk melihat detailnya.");
            return;
        }
        ArrayList<Song> tracks = tracksForDetail(detailUniverse(), ref);
        if (tracks.isEmpty()) {
            String name = detailLabel(ref, "Lagu");
            TextView h = UiKit.tv(this, trackDetailDyn, name, 26, TEXT);
            h.setTypeface(Typeface.DEFAULT_BOLD);
            h.setPadding(0, UiKit.dp(this, 16), 0, 0);
            UiKit.tv(this, trackDetailDyn, "Item ini tidak tersedia di perangkat atau katalog saat ini.", 14, SECONDARY)
                .setPadding(0, UiKit.dp(this, 6), 0, 0);
            View actions = detailActions(null, ref, name, false);
            LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(-1, UiKit.dp(this, 52));
            alp.topMargin = UiKit.dp(this, 12);
            trackDetailDyn.addView(actions, alp);
            return;
        }
        Song song = tracks.get(0);
        TextView cover = UiKit.makeCover(this, 46);
        bindCover(cover, song, 22);
        int size = Math.min(getResources().getDisplayMetrics().widthPixels - UiKit.dp(this, 80), UiKit.dp(this, 240));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(size, size);
        clp.setMargins(0, UiKit.dp(this, 16), 0, 0);
        trackDetailDyn.addView(cover, clp);
        TextView h = UiKit.tv(this, trackDetailDyn, song.name, 26, TEXT);
        h.setTypeface(Typeface.DEFAULT_BOLD);
        h.setPadding(0, UiKit.dp(this, 16), 0, 0);
        String sub = artistLine(song);
        if (!song.album.isEmpty()) sub = (sub.isEmpty() ? "" : sub + " \u00b7 ") + song.album;
        UiKit.tv(this, trackDetailDyn, sub, 15, SECONDARY).setPadding(0, UiKit.dp(this, 6), 0, 0);
        String meta = (song.duration.isEmpty() ? "" : song.duration + " \u00b7 ") + (song.file != null ? "File lokal" : "YouTube Music");
        if (song.trackNo > 0) meta += " \u00b7 Track " + song.trackNo;
        if (song.kind != null && !song.kind.trim().isEmpty()) meta += " \u00b7 " + song.kind.trim();
        UiKit.tv(this, trackDetailDyn, meta, 13, SECONDARY).setPadding(0, UiKit.dp(this, 4), 0, 0);
        View actions = detailActions(tracks, ref, song.name, false);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(-1, UiKit.dp(this, 52));
        alp.topMargin = UiKit.dp(this, 12);
        trackDetailDyn.addView(actions, alp);
        final Song targetSong = song;
        LinearLayout extra = new LinearLayout(this);
        extra.setOrientation(LinearLayout.HORIZONTAL);
        extra.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(-1, UiKit.dp(this, 52));
        elp.topMargin = UiKit.dp(this, 8);
        trackDetailDyn.addView(extra, elp);
        addActionButton(extra, actionPill("Putar berikutnya", "track.next", false, v -> playNextResolved(targetSong)), 0);
        addActionButton(extra, actionPill("Tambah ke antrean", "track.queue", false, v -> addQueueResolved(targetSong)), 8);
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
        if (libLikedRight != null) libLikedRight.setText(likedKeys(library).isEmpty() ? "Kosong" : likedKeys(library).size() + " lagu");
        if (libPlaylistRight != null) libPlaylistRight.setText(playlists.playlists.size() + " playlist");
        if (libFollowingRight != null) libFollowingRight.setText(library.followedArtists.isEmpty() ? "Kosong" : library.followedArtists.size() + " artis");
        if (libSavedRight != null) libSavedRight.setText(library.saved.isEmpty() ? "Kosong" : library.saved.size() + " item");
        if (libPodcastRight != null) libPodcastRight.setText(library.podcasts.isEmpty() ? "Kosong" : library.podcasts.size() + " podcast");
        if (libDownloadRight != null) libDownloadRight.setText(library.downloads.isEmpty() ? "Kosong" : library.downloads.size() + " lagu");
        if (libDeviceRight != null) libDeviceRight.setText(localCount() + " file");
        if (libRecentRight != null) libRecentRight.setText(playHistory.entries.isEmpty() ? "Kosong" : playHistory.entries.size() + " lagu");
        if (recapCardSub != null) recapCardSub.setText(queue.isEmpty() ? "Belum ada lagu di antrean" : queue.size() + " lagu di antrean saat ini");
        if (searchHeading != null) searchHeading.setText(searchResults.isEmpty() ? "Hasil pencarian" : "Hasil pencarian \u00b7 " + searchResults.size());
        if (queueCount != null) queueCount.setText(queue.size() + " lagu");
    }

    private void rebuildLists() {
        rebuildHome();
        rebuildDevice();
        rebuildRecent();
        rebuildLiked();
        rebuildSaved();
        rebuildPodcasts();
        rebuildDownloads();
        rebuildArtists();
        rebuildAlbums();
        rebuildPlaylist();
        rebuildTrackDetail();
        rebuildRecap();
        rebuildLibraryCounts();
    }

    @Override public void onBackPressed() {
        if (!backStack.isEmpty() && section != S_LYRICS && section != S_PLAYER && section != S_QUEUE) {
            goBack();
            return;
        }
        if (section == S_LYRICS) { showSection(S_PLAYER); return; }
        if (section == S_PLAYER || section == S_QUEUE) { int target = closeOverlayTarget(); showSection(target); overlayReturn = -1; return; }
        if (section == S_ARTIST && artistDetailRef != null) { artistDetailRef = null; rebuildArtists(); return; }
        if (section == S_ALBUM && albumDetailRef != null) { albumDetailRef = null; rebuildAlbums(); return; }
        if (section == S_HOME || section == S_SEARCH) { super.onBackPressed(); return; }
        artistsFollowedOnly = false;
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
        addPlaylistQuickMenuItems(menu, () -> searchTargetSong(target));
        menu.getMenu().add("Detail lagu").setOnMenuItemClickListener(item -> {
            Song song = searchTargetSong(target);
            if (song == null) notice("Hasil ini sudah berubah.");
            else openTrackDetail(song);
            return true;
        });
        menu.getMenu().add("Lihat artis").setOnMenuItemClickListener(item -> {
            Song song = searchTargetSong(target);
            MediaRef ref = artistRefOf(song);
            if (ref == null) notice("Artis untuk item ini tidak tersedia.");
            else openArtist(ref, song.artist);
            return true;
        });
        menu.getMenu().add("Lihat album").setOnMenuItemClickListener(item -> {
            Song song = searchTargetSong(target);
            MediaRef ref = albumRefOf(song);
            if (ref == null) notice("Album untuk item ini tidak tersedia.");
            else openAlbum(ref, song.album);
            return true;
        });
        menu.getMenu().add("Bagikan").setOnMenuItemClickListener(item -> {
            Song song = searchTargetSong(target);
            if (song == null) notice("Hasil ini sudah berubah.");
            else shareSong(song);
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
        artistDetailRef = null;
        albumDetailRef = null;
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
        String artistId = track.optString("artist_id", "");
        String albumId = track.optString("album_id", "");
        Object rawDisc = track.opt("disc_no");
        Object rawTrack = track.opt("track_no");
        long discNo = rawDisc instanceof Number ? Math.max(0, ((Number)rawDisc).longValue()) : 0;
        long trackNo = rawTrack instanceof Number ? Math.max(0, ((Number)rawTrack).longValue()) : 0;
        String kind = track.optString("kind", "");
        return new Song(name, artist, album, durationMs, id, null, 0, "search", artistId, albumId, discNo, trackNo, kind);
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
                    if (song == null) continue;
                    for (Song original : source) {
                        if (original != null && original.id.equals(song.id) && original.file == song.file) {
                            song = original;
                            break;
                        }
                    }
                    out.add(song);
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
        ArrayList<DeviceFile> picked = new ArrayList<>();
        for (int i = 0; i < (clips == null ? 1 : clips.getItemCount()); i++) {
            Uri uri = clips == null ? data.getData() : clips.getItemAt(i).getUri();
            if (uri == null || !"content".equals(uri.getScheme())) continue;
            takeReadPermission(uri);
            String name = "Audio " + (i + 1);
            try (Cursor c = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                if (c != null && c.moveToFirst() && !c.isNull(0)) name = c.getString(0);
            } catch (RuntimeException ignored) { }
            Song song = new Song(name, "", "", 0, uri.toString(), uri, 0, "local");
            songs.add(song);
            DeviceFile file = deviceFileFromSong(song);
            if (file != null) picked.add(file);
        }
        if (!picked.isEmpty()) {
            addDeviceFiles(library, picked);
            persistLibrary();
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
        recordPlayed(currentSong());
        syncPlayButtons();
        syncNow();
        main.removeCallbacks(update);
        main.post(update);
    }

    private void recordPlayed(Song song) {
        if (song == null || playHistory.paused || !ready) return;
        MediaRef media = mediaRefOf(song);
        if (!media.valid()) return;
        String key = media.key();
        if (key.equals(lastHistoryKey) && song.entryId == lastHistoryEntryId) return;
        addPlayHistory(playHistory, historyItemOf(song));
        lastHistoryKey = key;
        lastHistoryEntryId = song.entryId;
        savePlayHistory(this, PROFILE_GUEST, playHistory);
        rebuildHome();
        rebuildRecent();
        rebuildLibraryCounts();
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
    int sessionLikeCount() { return likedKeys(library).size(); }
    int sessionPlaylistCount() { return playlists.playlists.size(); }
    boolean sessionLibraryReady() { return library != null && playlists != null && library.profile != null; }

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
