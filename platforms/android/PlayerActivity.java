package com.nazrulfajar.bloodwave;

import android.app.Activity;
import android.content.*;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.*;
import android.net.Uri;
import android.os.*;
import android.provider.OpenableColumns;
import android.text.TextUtils;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;
import org.json.*;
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
    private static final int S_HOME = 0, S_SEARCH = 1, S_LIBRARY = 2, S_DEVICE = 3, S_RECENT = 4;
    private static final int S_LIKED = 5, S_ARTIST = 6, S_ALBUM = 7, S_PLAYLIST = 8, S_SETTINGS = 9;
    private static final int S_RECAP = 10, S_PLAYER = 11, S_QUEUE = 12, S_LYRICS = 13;

    private final ExecutorService worker = Executors.newFixedThreadPool(2);
    private final ArrayList<Song> queue = new ArrayList<>();
    private int index = -1, generation;
    private boolean ready, repeat, foreground;
    private MediaPlayer player;
    private AudioManager audio;
    private AudioFocusRequest focus;
    private TextView status, title;
    private EditText query;
    private Button toggle;
    private SeekBar position;
    private ArrayAdapter<Song> rows;
    private final Handler main = new Handler(Looper.getMainLooper());

    private ArrayAdapter<Song> queueRows;
    private Button miniToggle, shuffleButton, repeatButton;
    private TextView miniArtist, miniCover, curTime, durationLabel, playerTitle, playerArtist;
    private TextView playerState, playerCover, searchHeading, queueCount, queueTitle, queueArtist;
    private TextView queueState, queueCover, lyricsTitle, lyricsArtist, lyricsCover, recapCardSub;
    private TextView libLikedRight, libPlaylistRight, libDeviceRight, libRecentRight;
    private TextView nextTitle, nextArtist, nextCover;
    private View miniPlayer, tabBar, lyricsWave;
    private LinearLayout nextCard;
    private ProgressBar miniProgress;
    private FrameLayout contentFrame;
    private final ArrayList<View> sections = new ArrayList<>();
    private final ArrayList<TextView> moodChips = new ArrayList<>();
    private final ArrayList<TextView> searchChips = new ArrayList<>();
    private final LinearLayout[] tabRoots = new LinearLayout[3];
    private final TextView[] tabIcons = new TextView[3];
    private final TextView[] tabLabels = new TextView[3];
    private LinearLayout homeDyn, deviceDyn, recentDyn, likedDyn, artistDyn, albumDyn, playlistDyn, recapDyn;
    private int section = S_HOME, lastTab = S_HOME, moodSelected, searchFilterSelected;
    private boolean shuffleState;
    private String artistDetail, albumDetail;

    private static final class Song {
        final String name, artist, album, duration, id;
        final Uri file;
        Song(String name, String id, Uri file) {
            this(name, "", "", "", id, file);
        }
        Song(String name, String artist, String album, String duration, String id, Uri file) {
            this.name = name;
            this.artist = artist == null ? "" : artist;
            this.album = album == null ? "" : album;
            this.duration = duration == null ? "" : duration;
            this.id = id;
            this.file = file;
        }
        @Override public String toString() { return name; }
    }

    private void bindCover(TextView v, Song song) {
        if (v == null) return;
        String name = song == null ? "BloodWave" : song.name;
        v.setText(UiKit.initials(name));
        v.setBackground(UiKit.coverBg(this, name));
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
            .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true), 1);
    }

    private void togglePlay() {
        if (!ready) select(Math.max(index, 0));
        else if (player.isPlaying()) pause();
        else start();
    }

    private void prevTrack() {
        if (ready && player != null && player.getCurrentPosition() > 3000) player.seekTo(0);
        else if (index > 0) select(index - 1);
        else if (repeat) select(queue.size() - 1);
        else if (index == 0) select(0);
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
    }

    private void showCollectionMenu(View anchor) {
        PopupMenu menu = new PopupMenu(this, anchor);
        menu.getMenu().add("Putar");
        menu.getMenu().add("Acak");
        menu.getMenu().add("Lihat artis");
        menu.getMenu().add("Tutup");
        menu.setOnMenuItemClickListener(item -> true);
        menu.show();
    }

    private LinearLayout waveView() {
        LinearLayout w = new LinearLayout(this);
        w.setOrientation(LinearLayout.HORIZONTAL);
        w.setGravity(Gravity.BOTTOM);
        int[] heights = {UiKit.dp(this, 6), UiKit.dp(this, 14), UiKit.dp(this, 9)};
        for (int i = 0; i < heights.length; i++) {
            View bar = new View(this);
            bar.setBackgroundColor(ACCENT);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(UiKit.dp(this, 3), heights[i]);
            lp.setMargins(0, 0, i < heights.length - 1 ? UiKit.dp(this, 3) : 0, 0);
            w.addView(bar, lp);
        }
        return w;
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
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        parent.addView(bar, new LinearLayout.LayoutParams(-1, UiKit.dp(this, 52)));
        UiKit.circleButton(this, bar, "\u2039", "Kembali", back);
        TextView t = new TextView(this);
        t.setText(heading);
        t.setTextSize(17);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextColor(TEXT);
        t.setGravity(Gravity.CENTER);
        bar.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        View spacer = new View(this);
        bar.addView(spacer, new LinearLayout.LayoutParams(UiKit.dp(this, 48), UiKit.dp(this, 48)));
    }

    private void restyleChips(ArrayList<TextView> chips, int selected) {
        for (int i = 0; i < chips.size(); i++) {
            TextView c = chips.get(i);
            boolean on = i == selected;
            c.setBackground(UiKit.rounded(this, on ? RED : SURFACE, 11));
            c.setTextColor(on ? 0xffffffff : TEXT);
        }
    }

    private void buildChips(LinearLayout parent, String[] labels, ArrayList<TextView> store, boolean mood) {
        for (int i = 0; i < labels.length; i++) {
            final int pos = i;
            TextView c = new TextView(this);
            c.setText(labels[i]);
            c.setTextSize(15);
            c.setTypeface(Typeface.DEFAULT_BOLD);
            c.setGravity(Gravity.CENTER);
            c.setMinHeight(UiKit.dp(this, 40));
            c.setPadding(UiKit.dp(this, 16), UiKit.dp(this, 8), UiKit.dp(this, 16), UiKit.dp(this, 8));
            c.setOnClickListener(v -> {
                if (mood) { moodSelected = pos; restyleChips(moodChips, moodSelected); }
                else { searchFilterSelected = pos; restyleChips(searchChips, searchFilterSelected); }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.setMargins(0, 0, UiKit.dp(this, 10), 0);
            parent.addView(c, lp);
            store.add(c);
        }
    }

    private void emptyState(LinearLayout parent, String heading, String msg) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.START);
        box.setPadding(0, UiKit.dp(this, 32), 0, UiKit.dp(this, 24));
        parent.addView(box, new LinearLayout.LayoutParams(-1, -2));
        TextView h = UiKit.tv(this, box, heading, 23, TEXT);
        h.setTypeface(Typeface.DEFAULT_BOLD);
        h.setGravity(Gravity.START);
        TextView m = UiKit.tv(this, box, msg, 14, SECONDARY);
        m.setGravity(Gravity.START);
        m.setPadding(0, UiKit.dp(this, 4), 0, 0);
        LinearLayout actions = new LinearLayout(this);
        actions.setGravity(Gravity.CENTER_VERTICAL);
        actions.setPadding(0, UiKit.dp(this, 16), 0, 0);
        box.addView(actions, new LinearLayout.LayoutParams(-2, -2));
        Button cari = new Button(this);
        cari.setText("Cari lagu");
        cari.setTextSize(15);
        cari.setTextColor(0xffffffff);
        cari.setAllCaps(false);
        cari.setBackground(UiKit.rounded(this, RED, 26));
        cari.setOnClickListener(v -> showSection(S_SEARCH));
        actions.addView(cari, new LinearLayout.LayoutParams(-2, UiKit.dp(this, 52)));
        Button buka = new Button(this);
        buka.setText("Buka file");
        buka.setTextSize(15);
        buka.setTextColor(TEXT);
        buka.setAllCaps(false);
        buka.setBackground(UiKit.rounded(this, CONTROL, 26));
        buka.setOnClickListener(v -> openFile());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, UiKit.dp(this, 52));
        lp.setMargins(UiKit.dp(this, 12), 0, 0, 0);
        actions.addView(buka, lp);
    }

    private void headingRow(LinearLayout parent, String heading, String link, View.OnClickListener action) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, UiKit.dp(this, 20), 0, UiKit.dp(this, 10));
        parent.addView(r, new LinearLayout.LayoutParams(-1, -2));
        TextView h = new TextView(this);
        h.setText(heading);
        h.setTextSize(21);
        h.setTypeface(Typeface.DEFAULT_BOLD);
        h.setTextColor(TEXT);
        r.addView(h, new LinearLayout.LayoutParams(0, -2, 1));
        TextView l = new TextView(this);
        l.setText(link);
        l.setTextSize(15);
        l.setTextColor(ACCENT);
        l.setMinHeight(UiKit.dp(this, 48));
        l.setGravity(Gravity.CENTER_VERTICAL);
        l.setPadding(UiKit.dp(this, 8), 0, UiKit.dp(this, 8), 0);
        l.setOnClickListener(action);
        r.addView(l, new LinearLayout.LayoutParams(-2, -2));
    }

    private void countHeading(LinearLayout parent, String heading, String right) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, UiKit.dp(this, 16), 0, UiKit.dp(this, 8));
        parent.addView(r, new LinearLayout.LayoutParams(-1, -2));
        TextView h = new TextView(this);
        h.setText(heading);
        h.setTextSize(20);
        h.setTypeface(Typeface.DEFAULT_BOLD);
        h.setTextColor(TEXT);
        r.addView(h, new LinearLayout.LayoutParams(0, -2, 1));
        TextView c = new TextView(this);
        c.setText(right);
        c.setTextSize(13);
        c.setTextColor(SECONDARY);
        r.addView(c, new LinearLayout.LayoutParams(-2, -2));
    }

    private void songRow(LinearLayout parent, int queueIndex, int number, boolean menu, boolean durationInArtist) {
        final int pos = queueIndex;
        Song song = queue.get(pos);
        boolean active = pos == index;
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setMinimumHeight(UiKit.dp(this, 64));
        r.setPadding(0, UiKit.dp(this, 6), 0, UiKit.dp(this, 6));
        addSongNumber(r, number, active);
        TextView cover = UiKit.makeCover(this, 15);
        bindCover(cover, song);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(UiKit.dp(this, 48), UiKit.dp(this, 48));
        clp.setMargins(0, 0, UiKit.dp(this, 12), 0);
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
            TextView d = new TextView(this);
            d.setText(song.duration);
            d.setTextSize(13);
            d.setTextColor(active ? ACCENT : SECONDARY);
            r.addView(d, new LinearLayout.LayoutParams(-2, -2));
        }
        if (menu) addSongMenuButton(r, song);
        r.setOnClickListener(v -> select(pos));
        parent.addView(r, new LinearLayout.LayoutParams(-1, -2));
    }

    private void addSongNumber(LinearLayout r, int number, boolean active) {
        if (number <= 0) return;
        TextView n = new TextView(this);
        n.setText(String.format(Locale.US, "%02d", number));
        n.setTextSize(13);
        n.setTextColor(active ? ACCENT : SECONDARY);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(UiKit.dp(this, 32), -2);
        r.addView(n, lp);
    }

    private void addSongTexts(LinearLayout col, Song song, boolean active, boolean durationInArtist) {
        TextView name = UiKit.tv(this, col, song.name, 16, active ? ACCENT : TEXT);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        name.setMaxLines(1);
        String sub = artistLine(song);
        if (durationInArtist && !song.duration.isEmpty()) sub = sub + " \u00b7 " + song.duration;
        TextView artist = UiKit.tv(this, col, sub, 14, SECONDARY);
        artist.setMaxLines(1);
    }

    private void addSongMenuButton(LinearLayout r, Song song) {
        Button m = new Button(this);
        m.setText("\u22ee");
        m.setTextSize(20);
        m.setTextColor(SECONDARY);
        m.setAllCaps(false);
        m.setBackground(null);
        m.setContentDescription("Menu koleksi untuk " + song.name);
        m.setOnClickListener(v -> showCollectionMenu(v));
        r.addView(m, new LinearLayout.LayoutParams(UiKit.dp(this, 48), UiKit.dp(this, 48)));
    }

    private final class Holder {
        TextView number, cover, name, artist, duration;
        View wave;
    }

    private final class SongRows extends ArrayAdapter<Song> {
        private final boolean numbered;
        SongRows(boolean numbered) {
            super(PlayerActivity.this, 0, queue);
            this.numbered = numbered;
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
            Song song = queue.get(pos);
            boolean active = pos == index;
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
            r.setBackground(active ? UiKit.rounded(PlayerActivity.this, 0xff2b2126, 14) : null);
            return r;
        }
        private View buildRow() {
            LinearLayout r = new LinearLayout(PlayerActivity.this);
            r.setOrientation(LinearLayout.HORIZONTAL);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setMinimumHeight(UiKit.dp(PlayerActivity.this, 64));
            r.setPadding(UiKit.dp(PlayerActivity.this, 10), UiKit.dp(PlayerActivity.this, 8), UiKit.dp(PlayerActivity.this, 10), UiKit.dp(PlayerActivity.this, 8));
            Holder h = new Holder();
            if (numbered) {
                TextView n = new TextView(PlayerActivity.this);
                n.setTextSize(13);
                r.addView(n, new LinearLayout.LayoutParams(UiKit.dp(PlayerActivity.this, 32), -2));
                h.number = n;
            }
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
        root.setBackgroundColor(CANVAS);
        root.setPadding(0, UiKit.dp(this, 8), 0, UiKit.dp(this, 4));
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            root.setOnApplyWindowInsetsListener((v, insets) -> {
                android.graphics.Insets safe = insets.getInsets(WindowInsets.Type.systemBars()
                    | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                v.setPadding(safe.left, UiKit.dp(this, 8) + safe.top, safe.right, safe.bottom);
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
        tlp.setMargins(UiKit.dp(this, 16), 0, UiKit.dp(this, 16), UiKit.dp(this, 8));
        root.addView(tabBar, tlp);
        setContentView(root);
        rebuildLists();
        syncNow();
        showSection(lastTab);
    }

    private void buildHome() {
        ScrollView sc = scrollSection();
        GradientDrawable glow = new GradientDrawable();
        glow.setOrientation(GradientDrawable.Orientation.TOP_BOTTOM);
        glow.setColors(new int[]{0x7A671323, 0x5C41111D, 0x000E0E0E}, new float[]{0f, 0.47f, 1f});
        sc.setBackground(glow);
        LinearLayout body = sectionBody(sc);
        LinearLayout brand = new LinearLayout(this);
        brand.setGravity(Gravity.CENTER_VERTICAL);
        body.addView(brand, new LinearLayout.LayoutParams(-1, -2));
        TextView mark = new TextView(this);
        mark.setText("\u275a\u275a\u275a");
        mark.setTextSize(15);
        mark.setTextColor(RED);
        mark.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(-2, -2);
        mlp.setMargins(0, 0, UiKit.dp(this, 8), 0);
        brand.addView(mark, mlp);
        TextView name = new TextView(this);
        name.setText("BloodWave");
        name.setTextSize(26);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        name.setTextColor(TEXT);
        brand.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        UiKit.circleButton(this, brand, "\u2315", "Cari", v -> showSection(S_SEARCH));
        HorizontalScrollView moodScroll = new HorizontalScrollView(this);
        moodScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout.LayoutParams mslp = new LinearLayout.LayoutParams(-1, -2);
        mslp.setMargins(0, UiKit.dp(this, 16), 0, UiKit.dp(this, 4));
        body.addView(moodScroll, mslp);
        LinearLayout moodRow = new LinearLayout(this);
        moodRow.setOrientation(LinearLayout.HORIZONTAL);
        moodScroll.addView(moodRow, new HorizontalScrollView.LayoutParams(-2, -2));
        buildChips(moodRow, new String[]{"Semua", "Senja akustik", "Fokus", "Jazz malam", "Indie lokal"}, moodChips, true);
        restyleChips(moodChips, moodSelected);
        homeDyn = new LinearLayout(this);
        homeDyn.setOrientation(LinearLayout.VERTICAL);
        body.addView(homeDyn, new LinearLayout.LayoutParams(-1, -2));
        addSection(sc);
    }

    private void buildSearch() {
        LinearLayout s = plainSection();
        TextView heading = UiKit.tv(this, s, "Cari", 34, TEXT);
        heading.setTypeface(Typeface.DEFAULT_BOLD);
        heading.setPadding(0, UiKit.dp(this, 8), 0, 0);
        buildSearchBar(s);
        buildSearchFilters(s);
        status = UiKit.tv(this, s, "Cari lagu atau buka file audio.", 14, SECONDARY);
        status.setPadding(0, UiKit.dp(this, 12), 0, 0);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        searchHeading = UiKit.tv(this, s, "Hasil pencarian", 20, TEXT);
        searchHeading.setTypeface(Typeface.DEFAULT_BOLD);
        searchHeading.setPadding(0, UiKit.dp(this, 14), 0, UiKit.dp(this, 6));
        buildSearchResults(s);
        addSection(s);
    }

    private void buildSearchBar(LinearLayout s) {
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, UiKit.dp(this, 52));
        blp.setMargins(0, UiKit.dp(this, 14), 0, 0);
        s.addView(bar, blp);
        query = new EditText(this);
        query.setSingleLine();
        query.setHint("Cari lagu, artis, atau album");
        query.setHintTextColor(SECONDARY);
        query.setTextColor(TEXT);
        query.setTextSize(16);
        query.setBackground(UiKit.rounded(this, CONTROL, 26));
        query.setPadding(UiKit.dp(this, 18), 0, UiKit.dp(this, 8), 0);
        query.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        query.setOnEditorActionListener((v, id, event) -> { search(); return true; });
        bar.addView(query, new LinearLayout.LayoutParams(0, UiKit.dp(this, 52), 1));
        Button clearBtn = new Button(this);
        clearBtn.setText("\u00d7");
        clearBtn.setTextSize(19);
        clearBtn.setTextColor(SECONDARY);
        clearBtn.setAllCaps(false);
        clearBtn.setBackground(null);
        clearBtn.setContentDescription("Hapus teks pencarian");
        clearBtn.setOnClickListener(v -> query.setText(""));
        bar.addView(clearBtn, new LinearLayout.LayoutParams(UiKit.dp(this, 48), UiKit.dp(this, 52)));
        Button cari = new Button(this);
        cari.setText("Cari");
        cari.setTextSize(15);
        cari.setTypeface(Typeface.DEFAULT_BOLD);
        cari.setTextColor(0xffffffff);
        cari.setAllCaps(false);
        cari.setBackground(UiKit.rounded(this, RED, 26));
        cari.setOnClickListener(v -> search());
        bar.addView(cari, new LinearLayout.LayoutParams(UiKit.dp(this, 76), UiKit.dp(this, 52)));
    }

    private void buildSearchFilters(LinearLayout s) {
        HorizontalScrollView filterScroll = new HorizontalScrollView(this);
        filterScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(-1, -2);
        flp.setMargins(0, UiKit.dp(this, 14), 0, 0);
        s.addView(filterScroll, flp);
        LinearLayout filterRow = new LinearLayout(this);
        filterRow.setOrientation(LinearLayout.HORIZONTAL);
        filterScroll.addView(filterRow, new HorizontalScrollView.LayoutParams(-2, -2));
        buildChips(filterRow, new String[]{"Semua", "Lagu", "Album", "Playlist", "Artis", "Pengguna"}, searchChips, false);
        restyleChips(searchChips, searchFilterSelected);
    }

    private void buildSearchResults(LinearLayout s) {
        ListView list = new ListView(this);
        rows = new SongRows(false);
        list.setAdapter(rows);
        list.setDivider(null);
        list.setBackgroundColor(CANVAS);
        list.setOnItemClickListener((parent, item, i, id) -> select(i));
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

    private TextView libEntry(LinearLayout card, String icon, String label, View.OnClickListener action) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setOnClickListener(action);
        card.addView(r, new LinearLayout.LayoutParams(-1, UiKit.dp(this, 62)));
        TextView ic = new TextView(this);
        ic.setText(icon);
        ic.setTextSize(20);
        ic.setTextColor(ACCENT);
        ic.setGravity(Gravity.CENTER);
        r.addView(ic, new LinearLayout.LayoutParams(UiKit.dp(this, 40), -2));
        TextView lb = new TextView(this);
        lb.setText(label);
        lb.setTextSize(16);
        lb.setTextColor(TEXT);
        r.addView(lb, new LinearLayout.LayoutParams(0, -2, 1));
        TextView right = new TextView(this);
        right.setTextSize(13);
        right.setTextColor(SECONDARY);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-2, -2);
        rlp.setMargins(0, 0, UiKit.dp(this, 8), 0);
        r.addView(right, rlp);
        TextView chev = new TextView(this);
        chev.setText("\u203a");
        chev.setTextSize(22);
        chev.setTextColor(SECONDARY);
        r.addView(chev, new LinearLayout.LayoutParams(-2, -2));
        return right;
    }

    private void divider(LinearLayout parent) {
        View d = new View(this);
        d.setBackgroundColor(CONTROL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, UiKit.dp(this, 1));
        lp.setMargins(0, UiKit.dp(this, 4), 0, UiKit.dp(this, 4));
        parent.addView(d, lp);
    }

    private void buildLibrary() {
        ScrollView sc = scrollSection();
        LinearLayout body = sectionBody(sc);
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        body.addView(head, new LinearLayout.LayoutParams(-1, -2));
        TextView h = new TextView(this);
        h.setText("Pustaka");
        h.setTextSize(34);
        h.setTypeface(Typeface.DEFAULT_BOLD);
        h.setTextColor(TEXT);
        head.addView(h, new LinearLayout.LayoutParams(0, -2, 1));
        UiKit.circleButton(this, head, "\u2315", "Cari", v -> showSection(S_SEARCH));
        LinearLayout recap = new LinearLayout(this);
        recap.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable rg = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{0xff7a1b2e, 0xff330d18});
        rg.setCornerRadius(UiKit.dp(this, 20));
        recap.setBackground(rg);
        recap.setPadding(UiKit.dp(this, 20), UiKit.dp(this, 18), UiKit.dp(this, 20), UiKit.dp(this, 18));
        recap.setOnClickListener(v -> showSection(S_RECAP));
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
        rlp.setMargins(0, UiKit.dp(this, 16), 0, 0);
        body.addView(recap, rlp);
        TextView rt = UiKit.tv(this, recap, "Rekap 2026", 24, 0xffffffff);
        rt.setTypeface(Typeface.DEFAULT_BOLD);
        UiKit.tv(this, recap, "Musikmu tahun ini", 14, TEXT).setPadding(0, UiKit.dp(this, 4), 0, 0);
        LinearLayout recapRow = new LinearLayout(this);
        recapRow.setGravity(Gravity.CENTER_VERTICAL);
        recapRow.setPadding(0, UiKit.dp(this, 10), 0, 0);
        recap.addView(recapRow, new LinearLayout.LayoutParams(-1, -2));
        recapCardSub = new TextView(this);
        recapCardSub.setTextSize(13);
        recapCardSub.setTextColor(0xfff3c2cc);
        recapRow.addView(recapCardSub, new LinearLayout.LayoutParams(0, -2, 1));
        TextView chev = new TextView(this);
        chev.setText("\u203a");
        chev.setTextSize(26);
        chev.setTextColor(0xffffffff);
        recapRow.addView(chev, new LinearLayout.LayoutParams(-2, -2));
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(UiKit.rounded(this, SURFACE, 20));
        card.setPadding(UiKit.dp(this, 16), UiKit.dp(this, 8), UiKit.dp(this, 16), UiKit.dp(this, 8));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, -2);
        clp.setMargins(0, UiKit.dp(this, 16), 0, 0);
        body.addView(card, clp);
        libLikedRight = libEntry(card, "\u2665", "Lagu Disukai", v -> showSection(S_LIKED));
        divider(card);
        libPlaylistRight = libEntry(card, "\u2630", "Playlist", v -> showSection(S_PLAYLIST));
        divider(card);
        libDeviceRight = libEntry(card, "\u25a2", "Lagu di Perangkat", v -> showSection(S_DEVICE));
        divider(card);
        libRecentRight = libEntry(card, "\u21ba", "Baru Diputar", v -> showSection(S_RECENT));
        LinearLayout settingsCard = new LinearLayout(this);
        settingsCard.setOrientation(LinearLayout.VERTICAL);
        settingsCard.setBackground(UiKit.rounded(this, SURFACE, 20));
        settingsCard.setPadding(UiKit.dp(this, 16), UiKit.dp(this, 8), UiKit.dp(this, 16), UiKit.dp(this, 8));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, -2);
        slp.setMargins(0, UiKit.dp(this, 14), 0, 0);
        body.addView(settingsCard, slp);
        libEntry(settingsCard, "\u2699", "Pengaturan", v -> showSection(S_SETTINGS));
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
        ScrollView sc = scrollSection();
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable pg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0xff5c1626, CANVAS});
        body.setBackground(pg);
        body.setPadding(UiKit.dp(this, 20), UiKit.dp(this, 12), UiKit.dp(this, 20), UiKit.dp(this, 24));
        sc.addView(body, new ScrollView.LayoutParams(-1, -2));
        buildPlayerTopBar(body);
        buildPlayerHeader(body);
        buildPlayerSeek(body);
        buildPlayerControls(body);
        buildPlayerShuffleRepeat(body);
        buildPlayerNextCard(body);
        addSection(sc);
    }

    private void buildPlayerTopBar(LinearLayout body) {
        LinearLayout handleWrap = new LinearLayout(this);
        handleWrap.setGravity(Gravity.CENTER_HORIZONTAL);
        body.addView(handleWrap, new LinearLayout.LayoutParams(-1, -2));
        View handle = new View(this);
        handle.setBackground(UiKit.rounded(this, 0xff8e6a72, 2));
        handleWrap.addView(handle, new LinearLayout.LayoutParams(UiKit.dp(this, 44), UiKit.dp(this, 4)));
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-1, UiKit.dp(this, 52));
        tlp.setMargins(0, UiKit.dp(this, 10), 0, 0);
        body.addView(top, tlp);
        UiKit.circleButton(this, top, "\u2304", "Tutup pemutar", v -> showSection(lastTab));
        TextView heading = new TextView(this);
        heading.setText("Pemutar");
        heading.setTextSize(16);
        heading.setTypeface(Typeface.DEFAULT_BOLD);
        heading.setTextColor(TEXT);
        heading.setGravity(Gravity.CENTER);
        top.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
        UiKit.circleButton(this, top, "\u266a", "Lirik", v -> showSection(S_LYRICS));
        LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(UiKit.dp(this, 48), UiKit.dp(this, 48));
        qlp.setMargins(UiKit.dp(this, 8), 0, 0, 0);
        Button queueBtn = new Button(this);
        queueBtn.setText("\u2630");
        queueBtn.setTextSize(19);
        queueBtn.setTextColor(TEXT);
        queueBtn.setAllCaps(false);
        queueBtn.setBackground(UiKit.circleBg(this, CONTROL));
        queueBtn.setContentDescription("Antrean");
        queueBtn.setOnClickListener(v -> showSection(S_QUEUE));
        top.addView(queueBtn, qlp);
    }

    private void buildPlayerHeader(LinearLayout body) {
        playerCover = UiKit.makeCover(this, 44);
        bindCover(playerCover, null);
        LinearLayout.LayoutParams cvlp = new LinearLayout.LayoutParams(-1, UiKit.dp(this, 240));
        cvlp.setMargins(0, UiKit.dp(this, 18), 0, 0);
        body.addView(playerCover, cvlp);
        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams trlp = new LinearLayout.LayoutParams(-1, -2);
        trlp.setMargins(0, UiKit.dp(this, 18), 0, 0);
        body.addView(titleRow, trlp);
        playerTitle = new TextView(this);
        playerTitle.setText("Belum ada lagu");
        playerTitle.setTextSize(23);
        playerTitle.setTypeface(Typeface.DEFAULT_BOLD);
        playerTitle.setTextColor(TEXT);
        playerTitle.setMaxLines(2);
        playerTitle.setEllipsize(TextUtils.TruncateAt.END);
        titleRow.addView(playerTitle, new LinearLayout.LayoutParams(0, -2, 1));
        playerState = new TextView(this);
        playerState.setTextSize(13);
        playerState.setTextColor(ACCENT);
        titleRow.addView(playerState, new LinearLayout.LayoutParams(-2, -2));
        playerArtist = UiKit.tv(this, body, "", 15, SECONDARY);
        playerArtist.setPadding(0, UiKit.dp(this, 4), 0, 0);
    }

    private void buildPlayerSeek(LinearLayout body) {
        position = new SeekBar(this);
        position.setContentDescription("Posisi lagu");
        position.setEnabled(false);
        if (Build.VERSION.SDK_INT >= 21) {
            position.setProgressTintList(ColorStateList.valueOf(RED));
            position.setThumbTintList(ColorStateList.valueOf(RED));
        }
        position.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {
                if (ready) player.seekTo(bar.getProgress());
                if (curTime != null) curTime.setText(fmt(bar.getProgress()));
            }
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean user) {}
        });
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, UiKit.dp(this, 44));
        slp.setMargins(0, UiKit.dp(this, 10), 0, 0);
        body.addView(position, slp);
        LinearLayout times = new LinearLayout(this);
        body.addView(times, new LinearLayout.LayoutParams(-1, -2));
        curTime = new TextView(this);
        curTime.setText("0:00");
        curTime.setTextSize(13);
        curTime.setTextColor(SECONDARY);
        times.addView(curTime, new LinearLayout.LayoutParams(0, -2, 1));
        durationLabel = new TextView(this);
        durationLabel.setText("0:00");
        durationLabel.setTextSize(13);
        durationLabel.setTextColor(SECONDARY);
        times.addView(durationLabel, new LinearLayout.LayoutParams(-2, -2));
    }

    private void buildPlayerControls(LinearLayout body) {
        LinearLayout controls = new LinearLayout(this);
        controls.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams colP = new LinearLayout.LayoutParams(-1, UiKit.dp(this, 80));
        colP.setMargins(0, UiKit.dp(this, 6), 0, 0);
        waveControls = new WaveControls(this, controls, this::waveAction);
        body.addView(waveControls, colP);
        Button prev = new Button(this);
        prev.setText("\u00ab");
        prev.setTextSize(24);
        prev.setTextColor(TEXT);
        prev.setAllCaps(false);
        prev.setBackground(null);
        prev.setContentDescription("Sebelumnya");
        prev.setOnClickListener(v -> prevTrack());
        controls.addView(prev, new LinearLayout.LayoutParams(UiKit.dp(this, 48), UiKit.dp(this, 56)));
        Button back10 = new Button(this);
        back10.setText("-10d");
        back10.setTextSize(13);
        back10.setTextColor(TEXT);
        back10.setAllCaps(false);
        back10.setBackground(null);
        back10.setContentDescription("Mundur 10 detik");
        back10.setOnClickListener(v -> seekBy(-10000));
        controls.addView(back10, new LinearLayout.LayoutParams(UiKit.dp(this, 56), UiKit.dp(this, 56)));
        toggle = new Button(this);
        toggle.setText("\u25b6");
        toggle.setTextSize(24);
        toggle.setTextColor(0xffffffff);
        toggle.setAllCaps(false);
        toggle.setBackground(UiKit.circleBg(this, RED));
        toggle.setContentDescription("Putar");
        toggle.setOnClickListener(v -> togglePlay());
        LinearLayout.LayoutParams tglp = new LinearLayout.LayoutParams(UiKit.dp(this, 72), UiKit.dp(this, 72));
        tglp.setMargins(UiKit.dp(this, 8), 0, UiKit.dp(this, 8), 0);
        controls.addView(toggle, tglp);
        Button fwd10 = new Button(this);
        fwd10.setText("+10d");
        fwd10.setTextSize(13);
        fwd10.setTextColor(TEXT);
        fwd10.setAllCaps(false);
        fwd10.setBackground(null);
        fwd10.setContentDescription("Maju 10 detik");
        fwd10.setOnClickListener(v -> seekBy(10000));
        controls.addView(fwd10, new LinearLayout.LayoutParams(UiKit.dp(this, 56), UiKit.dp(this, 56)));
        Button next = new Button(this);
        next.setText("\u00bb");
        next.setTextSize(24);
        next.setTextColor(TEXT);
        next.setAllCaps(false);
        next.setBackground(null);
        next.setContentDescription("Berikutnya");
        next.setOnClickListener(v -> next());
        controls.addView(next, new LinearLayout.LayoutParams(UiKit.dp(this, 48), UiKit.dp(this, 56)));
    }

    private void buildPlayerShuffleRepeat(LinearLayout body) {
        LinearLayout secondaryRow = new LinearLayout(this);
        secondaryRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams srlp = new LinearLayout.LayoutParams(-1, UiKit.dp(this, 52));
        srlp.setMargins(0, UiKit.dp(this, 8), 0, 0);
        body.addView(secondaryRow, srlp);
        shuffleButton = new Button(this);
        shuffleButton.setText("Acak");
        shuffleButton.setTextSize(14);
        shuffleButton.setTextColor(TEXT);
        shuffleButton.setAllCaps(false);
        shuffleButton.setBackground(UiKit.rounded(this, CONTROL, 24));
        shuffleButton.setContentDescription("Acak mati");
        shuffleButton.setOnClickListener(v -> {
            shuffleState = !shuffleState;
            updateShuffleButton();
        });
        secondaryRow.addView(shuffleButton, new LinearLayout.LayoutParams(UiKit.dp(this, 118), UiKit.dp(this, 48)));
        repeatButton = new Button(this);
        repeatButton.setText("Ulangi mati");
        repeatButton.setTextSize(14);
        repeatButton.setTextColor(TEXT);
        repeatButton.setAllCaps(false);
        repeatButton.setBackground(UiKit.rounded(this, CONTROL, 24));
        repeatButton.setContentDescription("Ulangi mati");
        repeatButton.setOnClickListener(v -> {
            repeat = !repeat;
            updateRepeatButton();
        });
        LinearLayout.LayoutParams rlp2 = new LinearLayout.LayoutParams(UiKit.dp(this, 132), UiKit.dp(this, 48));
        rlp2.setMargins(UiKit.dp(this, 10), 0, 0, 0);
        secondaryRow.addView(repeatButton, rlp2);
    }

    private void buildPlayerNextCard(LinearLayout body) {
        nextCard = new LinearLayout(this);
        nextCard.setOrientation(LinearLayout.VERTICAL);
        nextCard.setBackground(UiKit.rounded(this, SURFACE, 16));
        nextCard.setPadding(UiKit.dp(this, 16), UiKit.dp(this, 14), UiKit.dp(this, 16), UiKit.dp(this, 14));
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(-1, -2);
        nlp.setMargins(0, UiKit.dp(this, 16), 0, 0);
        body.addView(nextCard, nlp);
        LinearLayout nextHead = new LinearLayout(this);
        nextHead.setGravity(Gravity.CENTER_VERTICAL);
        nextCard.addView(nextHead, new LinearLayout.LayoutParams(-1, -2));
        TextView nh = new TextView(this);
        nh.setText("Berikutnya");
        nh.setTextSize(16);
        nh.setTypeface(Typeface.DEFAULT_BOLD);
        nh.setTextColor(TEXT);
        nextHead.addView(nh, new LinearLayout.LayoutParams(0, -2, 1));
        TextView nchev = new TextView(this);
        nchev.setText("\u2303");
        nchev.setTextSize(18);
        nchev.setTextColor(SECONDARY);
        nextHead.addView(nchev, new LinearLayout.LayoutParams(-2, -2));
        LinearLayout nextRow = new LinearLayout(this);
        nextRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams nrlp = new LinearLayout.LayoutParams(-1, -2);
        nrlp.setMargins(0, UiKit.dp(this, 10), 0, 0);
        nextCard.addView(nextRow, nrlp);
        nextCover = UiKit.makeCover(this, 15);
        LinearLayout.LayoutParams nclp = new LinearLayout.LayoutParams(UiKit.dp(this, 48), UiKit.dp(this, 48));
        nclp.setMargins(0, 0, UiKit.dp(this, 12), 0);
        nextRow.addView(nextCover, nclp);
        LinearLayout nextCol = new LinearLayout(this);
        nextCol.setOrientation(LinearLayout.VERTICAL);
        nextRow.addView(nextCol, new LinearLayout.LayoutParams(0, -2, 1));
        nextTitle = new TextView(this);
        nextTitle.setTextSize(16);
        nextTitle.setTypeface(Typeface.DEFAULT_BOLD);
        nextTitle.setTextColor(TEXT);
        nextTitle.setMaxLines(1);
        nextTitle.setEllipsize(TextUtils.TruncateAt.END);
        nextCol.addView(nextTitle, new LinearLayout.LayoutParams(-1, -2));
        nextArtist = new TextView(this);
        nextArtist.setTextSize(13);
        nextArtist.setTextColor(SECONDARY);
        nextArtist.setMaxLines(1);
        nextArtist.setEllipsize(TextUtils.TruncateAt.END);
        nextCol.addView(nextArtist, new LinearLayout.LayoutParams(-1, -2));
    }

    private void buildQueue() {
        LinearLayout s = plainSection();
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        s.addView(head, new LinearLayout.LayoutParams(-1, UiKit.dp(this, 52)));
        UiKit.circleButton(this, head, "\u2304", "Kembali", v -> showSection(lastTab));
        TextView heading = new TextView(this);
        heading.setText("Antrean");
        heading.setTextSize(16);
        heading.setTypeface(Typeface.DEFAULT_BOLD);
        heading.setTextColor(TEXT);
        heading.setGravity(Gravity.CENTER);
        head.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
        TextView badge = new TextView(this);
        badge.setText("\u2630");
        badge.setTextSize(19);
        badge.setTextColor(0xffffffff);
        badge.setGravity(Gravity.CENTER);
        badge.setBackground(UiKit.circleBg(this, RED));
        head.addView(badge, new LinearLayout.LayoutParams(UiKit.dp(this, 48), UiKit.dp(this, 48)));
        LinearLayout now = new LinearLayout(this);
        now.setGravity(Gravity.CENTER_VERTICAL);
        now.setBackground(UiKit.rounded(this, SURFACE, 16));
        now.setPadding(UiKit.dp(this, 12), UiKit.dp(this, 12), UiKit.dp(this, 12), UiKit.dp(this, 12));
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(-1, -2);
        nlp.setMargins(0, UiKit.dp(this, 14), 0, 0);
        s.addView(now, nlp);
        queueCover = UiKit.makeCover(this, 15);
        LinearLayout.LayoutParams qclp = new LinearLayout.LayoutParams(UiKit.dp(this, 48), UiKit.dp(this, 48));
        qclp.setMargins(0, 0, UiKit.dp(this, 12), 0);
        now.addView(queueCover, qclp);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        now.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
        queueTitle = new TextView(this);
        queueTitle.setTextSize(16);
        queueTitle.setTypeface(Typeface.DEFAULT_BOLD);
        queueTitle.setTextColor(TEXT);
        queueTitle.setMaxLines(1);
        queueTitle.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(queueTitle, new LinearLayout.LayoutParams(-1, -2));
        queueArtist = new TextView(this);
        queueArtist.setTextSize(13);
        queueArtist.setTextColor(SECONDARY);
        queueArtist.setMaxLines(1);
        queueArtist.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(queueArtist, new LinearLayout.LayoutParams(-1, -2));
        queueState = new TextView(this);
        queueState.setTextSize(13);
        queueState.setTextColor(ACCENT);
        now.addView(queueState, new LinearLayout.LayoutParams(-2, -2));
        LinearLayout countRow = new LinearLayout(this);
        countRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams crlp = new LinearLayout.LayoutParams(-1, -2);
        crlp.setMargins(0, UiKit.dp(this, 18), 0, UiKit.dp(this, 6));
        s.addView(countRow, crlp);
        TextView dh = new TextView(this);
        dh.setText("Daftar putar");
        dh.setTextSize(20);
        dh.setTypeface(Typeface.DEFAULT_BOLD);
        dh.setTextColor(TEXT);
        countRow.addView(dh, new LinearLayout.LayoutParams(0, -2, 1));
        queueCount = new TextView(this);
        queueCount.setTextSize(13);
        queueCount.setTextColor(SECONDARY);
        countRow.addView(queueCount, new LinearLayout.LayoutParams(-2, -2));
        ListView list = new ListView(this);
        queueRows = new SongRows(true);
        list.setAdapter(queueRows);
        list.setDivider(null);
        list.setBackgroundColor(CANVAS);
        list.setOnItemClickListener((parent, item, i, id) -> select(i));
        s.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        TextView empty = new TextView(this);
        empty.setText("Antrean kosong");
        empty.setTextSize(15);
        empty.setTextColor(SECONDARY);
        empty.setGravity(Gravity.CENTER);
        empty.setPadding(0, UiKit.dp(this, 48), 0, 0);
        s.addView(empty, new LinearLayout.LayoutParams(-1, -2));
        list.setEmptyView(empty);
        addSection(s);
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
        LinearLayout mini = new LinearLayout(this);
        mini.setOrientation(LinearLayout.VERTICAL);
        mini.setBackground(UiKit.rounded(this, 0xff302429, 20));
        mini.setPadding(UiKit.dp(this, 8), UiKit.dp(this, 6), UiKit.dp(this, 6), UiKit.dp(this, 4));
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        mini.addView(row, new LinearLayout.LayoutParams(-1, 0, 1));
        miniCover = UiKit.makeCover(this, 15);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(UiKit.dp(this, 48), UiKit.dp(this, 48));
        clp.setMargins(0, 0, UiKit.dp(this, 10), 0);
        row.addView(miniCover, clp);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        row.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
        title = new TextView(this);
        title.setText("Belum ada lagu");
        title.setTextSize(16);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(TEXT);
        title.setMaxLines(1);
        title.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(title, new LinearLayout.LayoutParams(-1, -2));
        miniArtist = new TextView(this);
        miniArtist.setTextSize(14);
        miniArtist.setTextColor(SECONDARY);
        miniArtist.setMaxLines(1);
        miniArtist.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(miniArtist, new LinearLayout.LayoutParams(-1, -2));
        Button prev = new Button(this);
        prev.setText("\u00ab");
        prev.setTextSize(22);
        prev.setTextColor(TEXT);
        prev.setAllCaps(false);
        prev.setBackground(null);
        prev.setContentDescription("Sebelumnya");
        prev.setOnClickListener(v -> prevTrack());
        row.addView(prev, new LinearLayout.LayoutParams(UiKit.dp(this, 48), UiKit.dp(this, 48)));
        miniToggle = new Button(this);
        miniToggle.setText("\u25b6");
        miniToggle.setTextSize(19);
        miniToggle.setTextColor(TEXT);
        miniToggle.setAllCaps(false);
        miniToggle.setBackground(null);
        miniToggle.setContentDescription("Putar");
        miniToggle.setOnClickListener(v -> togglePlay());
        row.addView(miniToggle, new LinearLayout.LayoutParams(UiKit.dp(this, 48), UiKit.dp(this, 48)));
        Button next = new Button(this);
        next.setText("\u00bb");
        next.setTextSize(22);
        next.setTextColor(TEXT);
        next.setAllCaps(false);
        next.setBackground(null);
        next.setContentDescription("Berikutnya");
        next.setOnClickListener(v -> next());
        row.addView(next, new LinearLayout.LayoutParams(UiKit.dp(this, 48), UiKit.dp(this, 48)));
        miniProgress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        miniProgress.setMax(1000);
        miniProgress.setProgress(0);
        miniProgress.setFocusable(false);
        if (Build.VERSION.SDK_INT >= 21) {
            miniProgress.setProgressTintList(ColorStateList.valueOf(RED));
            miniProgress.setIndeterminateTintList(null);
        }
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-1, UiKit.dp(this, 3));
        plp.setMargins(UiKit.dp(this, 12), UiKit.dp(this, 4), UiKit.dp(this, 12), 0);
        mini.addView(miniProgress, plp);
        mini.setOnClickListener(v -> openPlayer());
        return mini;
    }

    private View buildTabBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setBackground(UiKit.rounded(this, 0xff252427, 33));
        bar.setPadding(UiKit.dp(this, 5), UiKit.dp(this, 5), UiKit.dp(this, 5), UiKit.dp(this, 5));
        addTab(bar, 0, "\u2302", "Beranda", S_HOME);
        addTab(bar, 1, "\u2315", "Cari", S_SEARCH);
        addTab(bar, 2, "\u2630", "Pustaka", S_LIBRARY);
        return bar;
    }

    private void addTab(LinearLayout bar, int slot, String icon, String labelText, final int target) {
        LinearLayout tab = new LinearLayout(this);
        tab.setOrientation(LinearLayout.VERTICAL);
        tab.setGravity(Gravity.CENTER);
        tab.setClickable(true);
        tab.setFocusable(true);
        tab.setContentDescription(labelText);
        tab.setOnClickListener(v -> showSection(target));
        bar.addView(tab, new LinearLayout.LayoutParams(0, -1, 1));
        TextView ic = new TextView(this);
        ic.setText(icon);
        ic.setTextSize(18);
        ic.setGravity(Gravity.CENTER);
        tab.addView(ic, new LinearLayout.LayoutParams(-1, -2));
        TextView lb = new TextView(this);
        lb.setText(labelText);
        lb.setTextSize(12);
        lb.setGravity(Gravity.CENTER);
        tab.addView(lb, new LinearLayout.LayoutParams(-1, -2));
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
            tabRoots[i].setBackground(on ? UiKit.rounded(this, 0xff48252E, 28) : null);
            tabIcons[i].setTextColor(on ? ACCENT : SECONDARY);
            tabLabels[i].setTextColor(on ? ACCENT : SECONDARY);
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
        refreshTabs();
    }

    private void syncPlayButtons() {
        boolean playing = playingNow();
        if (waveControls != null) waveControls.setPlaying(playing);
        if (toggle != null) {
            toggle.setText(playing ? "\u275a\u275a" : "\u25b6");
            toggle.setContentDescription(playing ? "Jeda" : "Putar");
        }
        if (miniToggle != null) {
            miniToggle.setText(playing ? "\u275a\u275a" : "\u25b6");
            miniToggle.setContentDescription(playing ? "Jeda" : "Putar");
        }
    }

    private void updateShuffleButton() {
        if (shuffleButton == null) return;
        shuffleButton.setTextColor(shuffleState ? ACCENT : TEXT);
        shuffleButton.setContentDescription(shuffleState ? "Acak aktif" : "Acak mati");
    }

    private void updateRepeatButton() {
        if (repeatButton == null) return;
        repeatButton.setText(repeat ? "Ulangi semua" : "Ulangi mati");
        repeatButton.setTextColor(repeat ? ACCENT : TEXT);
        repeatButton.setContentDescription(repeat ? "Ulangi semua aktif" : "Ulangi mati");
    }

    private void syncNow() {
        Song cur = index >= 0 && index < queue.size() ? queue.get(index) : null;
        String heading = cur == null ? (queue.isEmpty() ? "Belum ada lagu" : "Pilih lagu") : cur.name;
        if (title != null) title.setText(heading);
        if (miniArtist != null) miniArtist.setText(cur == null ? "Ketuk untuk memutar" : artistLine(cur));
        bindCover(miniCover, cur);
        if (playerTitle != null) playerTitle.setText(heading);
        if (playerArtist != null) playerArtist.setText(cur == null ? "Pilih lagu dari Beranda atau Cari" : sourceLine(cur));
        bindCover(playerCover, cur);
        if (playerState != null) {
            boolean playing = playingNow();
            playerState.setText(playing ? "\u266a Diputar" : (ready ? "Jeda" : (cur != null ? "Memuat\u2026" : "")));
        }
        bindCover(queueCover, cur);
        if (queueTitle != null) queueTitle.setText(heading);
        if (queueArtist != null) queueArtist.setText(cur == null ? "Belum ada lagu" : sourceLine(cur));
        if (queueState != null) queueState.setText(playingNow() ? "Diputar" : (ready ? "Jeda" : ""));
        bindCover(lyricsCover, cur);
        if (lyricsTitle != null) lyricsTitle.setText(heading);
        if (lyricsArtist != null) lyricsArtist.setText(cur == null ? "Belum ada lagu" : artistLine(cur));
        if (lyricsWave != null) lyricsWave.setVisibility(playingNow() ? View.VISIBLE : View.GONE);
        int nextIndex = index + 1;
        if (nextIndex >= 0 && nextIndex < queue.size()) {
            final int ni = nextIndex;
            Song nxt = queue.get(ni);
            if (nextTitle != null) nextTitle.setText(nxt.name);
            if (nextArtist != null) nextArtist.setText(artistLine(nxt));
            bindCover(nextCover, nxt);
            if (nextCard != null) nextCard.setOnClickListener(v -> select(ni));
        } else {
            if (nextTitle != null) nextTitle.setText("Tidak ada lagu berikutnya");
            if (nextArtist != null) nextArtist.setText(index >= 0 ? "Antrean selesai" : "Pilih lagu untuk melihat berikutnya");
            bindCover(nextCover, null);
            if (nextCard != null) nextCard.setOnClickListener(null);
        }
        if (ready && player != null) {
            if (curTime != null) curTime.setText(fmt(player.getCurrentPosition()));
            if (durationLabel != null && player.getDuration() > 0) durationLabel.setText(fmt(player.getDuration()));
        }
        syncPlayButtons();
        updateShuffleButton();
        updateRepeatButton();
    }

    private void rebuildHome() {
        if (homeDyn == null) return;
        homeDyn.removeAllViews();
        if (queue.isEmpty()) {
            emptyState(homeDyn, "Belum ada lagu", "Cari lagu atau buka file audio untuk mulai mendengarkan.");
            return;
        }
        headingRow(homeDyn, "Dengarkan lagi", "Antrean \u203a", v -> showSection(S_QUEUE));
        HorizontalScrollView hsv = new HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);
        homeDyn.addView(hsv, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout cards = new LinearLayout(this);
        cards.setOrientation(LinearLayout.HORIZONTAL);
        hsv.addView(cards, new HorizontalScrollView.LayoutParams(-2, -2));
        for (int i = 0; i < queue.size(); i++) {
            final int pos = i;
            Song song = queue.get(i);
            boolean active = i == index;
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setOnClickListener(v -> select(pos));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(UiKit.dp(this, 152), -2);
            clp.setMargins(0, 0, UiKit.dp(this, 14), 0);
            cards.addView(card, clp);
            TextView cover = UiKit.makeCover(this, 32);
            bindCover(cover, song);
            card.addView(cover, new LinearLayout.LayoutParams(UiKit.dp(this, 150), UiKit.dp(this, 150)));
            TextView name = new TextView(this);
            name.setText(song.name);
            name.setTextSize(16);
            name.setTypeface(Typeface.DEFAULT_BOLD);
            name.setTextColor(active ? ACCENT : TEXT);
            name.setMaxLines(1);
            name.setEllipsize(TextUtils.TruncateAt.END);
            name.setPadding(0, UiKit.dp(this, 10), 0, 0);
            card.addView(name, new LinearLayout.LayoutParams(-1, -2));
            TextView artist = new TextView(this);
            artist.setText(artistLine(song));
            artist.setTextSize(13);
            artist.setTextColor(SECONDARY);
            artist.setMaxLines(1);
            artist.setEllipsize(TextUtils.TruncateAt.END);
            card.addView(artist, new LinearLayout.LayoutParams(-1, -2));
        }
        headingRow(homeDyn, "Pilihan cepat", "Cari lagu \u203a", v -> showSection(S_SEARCH));
        for (int i = 0; i < queue.size(); i++) songRow(homeDyn, i, 0, true, true);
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
        play.setOnClickListener(v -> select(0));
        actions.addView(play, new LinearLayout.LayoutParams(0, UiKit.dp(this, 52), 1));
        Button acak = new Button(this);
        acak.setText("Acak");
        acak.setTextSize(15);
        acak.setTextColor(TEXT);
        acak.setAllCaps(false);
        acak.setBackground(UiKit.rounded(this, CONTROL, 26));
        acak.setOnClickListener(v -> { shuffleState = !shuffleState; updateShuffleButton(); });
        LinearLayout.LayoutParams acalp = new LinearLayout.LayoutParams(0, UiKit.dp(this, 52), 1);
        acalp.setMargins(UiKit.dp(this, 12), 0, 0, 0);
        actions.addView(acak, acalp);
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
        if (searchHeading != null) searchHeading.setText(queue.isEmpty() ? "Hasil pencarian" : "Hasil pencarian \u00b7 " + queue.size());
        if (queueCount != null) queueCount.setText(queue.size() + " lagu");
    }

    private void rebuildLists() {
        if (rows != null) rows.notifyDataSetChanged();
        if (queueRows != null) queueRows.notifyDataSetChanged();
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

    private void replace(List<Song> songs) {
        clear();
        queue.clear();
        queue.addAll(songs);
        index = -1;
        artistDetail = null;
        albumDetail = null;
        if (title != null) title.setText("Pilih lagu");
        if (rows != null) rows.notifyDataSetChanged();
        if (status != null) status.setText(songs.size() + " lagu di antrean");
        rebuildLists();
        syncNow();
    }

    private void search() {
        String text = query.getText().toString().trim();
        if (text.isEmpty()) return;
        getSystemService(InputMethodManager.class).hideSoftInputFromWindow(query.getWindowToken(), 0);
        int token = ++generation;
        status.setText("Mencari\u2026");
        worker.execute(() -> {
            try {
                JSONArray results = new JSONArray(Catalog.fetch(false, text));
                ArrayList<Song> songs = new ArrayList<>();
                for (int i = 0; i < results.length(); i++) {
                    JSONObject t = results.getJSONObject(i);
                    String id = t.optString("video_id");
                    String name = t.optString("title");
                    String artist = t.optString("artist");
                    String album = t.optString("album");
                    String duration = t.optString("duration");
                    if (!id.isEmpty()) songs.add(new Song(name.isEmpty() ? id : name, artist, album, duration, id, null));
                }
                main.post(() -> {
                    if (token != generation) return;
                    if (songs.isEmpty()) status.setText("Tidak ada lagu ditemukan.");
                    else replace(songs);
                });
            } catch (Exception e) {
                main.post(() -> { if (token == generation) status.setText("Pencarian gagal. Coba lagi atau buka file audio."); });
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
            String name = "Audio " + (i + 1);
            try (Cursor c = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                if (c != null && c.moveToFirst() && !c.isNull(0)) name = c.getString(0);
            } catch (RuntimeException ignored) { }
            songs.add(new Song(name, "", uri));
        }
        if (!songs.isEmpty()) replace(songs);
    }

    private void select(int i) {
        if (i < 0 || i >= queue.size()) return;
        clear();
        index = i;
        if (rows != null) rows.notifyDataSetChanged();
        if (queueRows != null) queueRows.notifyDataSetChanged();
        Song song = queue.get(i);
        if (title != null) title.setText(song.name);
        if (status != null) status.setText("Memuat\u2026");
        rebuildLists();
        syncNow();
        if (song.file != null) prepare(song.file);
        else {
            int token = generation;
            worker.execute(() -> {
                try {
                    Uri uri = Uri.parse(Catalog.fetch(true, song.id));
                    main.post(() -> { if (token == generation) prepare(uri); });
                } catch (Exception e) {
                    main.post(() -> { if (token == generation) failed(); });
                }
            });
        }
    }

    void prepare(Uri uri) {
        MediaPlayer p = new MediaPlayer();
        player = p;
        try {
            p.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build());
            p.setOnPreparedListener(mp -> {
                if (player != mp) return;
                ready = true;
                position.setEnabled(mp.getDuration() > 0);
                position.setMax(Math.max(1, mp.getDuration()));
                if (durationLabel != null) durationLabel.setText(mp.getDuration() > 0 ? fmt(mp.getDuration()) : "0:00");
                if (foreground) start();
                else {
                    if (status != null) status.setText("Siap");
                    syncNow();
                }
            });
            p.setOnErrorListener((mp, what, extra) -> { if (mp == player) failed(); return true; });
            p.setOnCompletionListener(mp -> { if (mp == player) next(); });
            p.setDataSource(this, uri);
            p.prepareAsync();
        } catch (Exception e) { failed(); }
    }

    private void next() {
        int i = Catalog.next(index, queue.size(), repeat);
        if (i >= 0) select(i);
        else if (index >= 0) {
            clear();
            if (status != null) status.setText("Antrean selesai");
            syncNow();
        }
    }

    private final Runnable update = new Runnable() {
        public void run() {
            if (!ready || !player.isPlaying()) return;
            if (!position.isPressed()) {
                int pos = player.getCurrentPosition();
                position.setProgress(pos);
                if (curTime != null) curTime.setText(fmt(pos));
                if (durationLabel != null && player.getDuration() > 0) durationLabel.setText(fmt(player.getDuration()));
                if (miniProgress != null && position.getMax() > 0) {
                    miniProgress.setProgress((int) (pos * 1000L / position.getMax()));
                }
            }
            main.postDelayed(this, 400);
        }
    };

    private void start() {
        if (audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            if (status != null) status.setText("Audio sibuk. Tekan Putar untuk mencoba lagi.");
            syncPlayButtons();
            return;
        }
        player.start();
        syncPlayButtons();
        if (status != null) status.setText("Diputar");
        syncNow();
        main.removeCallbacks(update);
        main.post(update);
    }

    private void pause() {
        if (ready && player.isPlaying()) {
            player.pause();
            syncPlayButtons();
            if (status != null) status.setText("Dijeda");
            syncNow();
            audio.abandonAudioFocusRequest(focus);
        }
    }

    private void clear() {
        generation++;
        main.removeCallbacks(update);
        ready = false;
        if (player != null) player.release();
        player = null;
        if (audio != null && focus != null) audio.abandonAudioFocusRequest(focus);
        if (position != null) {
            position.setEnabled(false);
            position.setProgress(0);
        }
        if (curTime != null) curTime.setText("0:00");
        if (durationLabel != null) durationLabel.setText("0:00");
        if (miniProgress != null) miniProgress.setProgress(0);
        syncPlayButtons();
    }

    private void failed() {
        clear();
        if (status != null) status.setText("Lagu tidak tersedia. Pilih lagu lain.");
        syncNow();
    }

    @Override protected void onStart() { super.onStart(); foreground = true; }
    @Override protected void onStop() { foreground = false; pause(); super.onStop(); }
    @Override protected void onDestroy() {
        clear();
        worker.shutdownNow();
        main.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}
