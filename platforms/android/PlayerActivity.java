package com.nazrulfajar.bloodwave;

import android.app.Activity;
import android.content.*;
import android.database.Cursor;
import android.graphics.Typeface;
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
    private static final int INK = 0xff1d1420, PINK = 0xffff96b6, MUTED = 0xffd2becf;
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

    private static final class Song {
        final String name, id;
        final Uri file;
        Song(String name, String id, Uri file) {
            this.name = name;
            this.id = id;
            this.file = file;
        }
        @Override public String toString() { return name; }
    }

    private int dp(int size) { return Math.round(size * getResources().getDisplayMetrics().density); }

    private LinearLayout row(LinearLayout root) {
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        root.addView(bar, -1, -2);
        return bar;
    }

    private TextView label(LinearLayout root, String text, int size) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(size >= 18 ? 0xfffdf5fa : MUTED);
        view.setMaxLines(2);
        view.setEllipsize(TextUtils.TruncateAt.END);
        root.addView(view, new LinearLayout.LayoutParams(-1, -2, root.getOrientation() == 0 ? 1 : 0));
        return view;
    }

    private Button button(LinearLayout bar, String text, View.OnClickListener action) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextColor(PINK);
        b.setAllCaps(false);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(dp(6), 0, dp(6), 0);
        b.setOnClickListener(action);
        bar.addView(b, new LinearLayout.LayoutParams(-2, dp(50), 1));
        return b;
    }

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        // Force library loading at launch, including in the emulator smoke test.
        if (Catalog.next(0, 1, false) != -1) throw new IllegalStateException("Blood ABI mismatch");
        audio = getSystemService(AudioManager.class);
        focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setOnAudioFocusChangeListener(change -> { if (change < 0) pause(); }).build();
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(INK);
        root.setPadding(dp(16), dp(8), dp(16), dp(12));
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            root.setOnApplyWindowInsetsListener((v, insets) -> {
                android.graphics.Insets safe = insets.getInsets(WindowInsets.Type.systemBars()
                    | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                v.setPadding(dp(16) + safe.left, dp(8) + safe.top, dp(16) + safe.right, dp(12) + safe.bottom);
                return insets;
            });
        }
        LinearLayout header = row(root);
        label(header, "BloodWave", 25).setTypeface(Typeface.DEFAULT_BOLD);
        button(header, "Open audio", v -> startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE).setType("audio/*")
            .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true), 1));
        LinearLayout search = row(root);
        query = new EditText(this);
        query.setSingleLine();
        query.setHint("Search YouTube Music");
        query.setHintTextColor(MUTED);
        query.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        query.setOnEditorActionListener((v, id, event) -> { search(); return true; });
        search.addView(query, new LinearLayout.LayoutParams(0, dp(52), 1));
        button(search, "Search", v -> search());
        status = label(root, "Search for a song or open an audio file.", 15);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        ListView list = new ListView(this);
        rows = new ArrayAdapter<Song>(this, android.R.layout.simple_list_item_1, queue) {
            @Override public View getView(int i, View recycled, ViewGroup parent) {
                TextView cell = (TextView)super.getView(i, recycled, parent);
                cell.setTextColor(i == index ? PINK : 0xfffdf5fa);
                cell.setMaxLines(2);
                cell.setEllipsize(TextUtils.TruncateAt.END);
                return cell;
            }
        };
        list.setAdapter(rows);
        list.setOnItemClickListener((parent, item, i, id) -> select(i));
        root.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        title = label(root, "Nothing playing", 18);
        position = new SeekBar(this);
        position.setContentDescription("Track position");
        position.setEnabled(false);
        position.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onStartTrackingTouch(SeekBar bar) {}
            public void onStopTrackingTouch(SeekBar bar) {
                if (ready) player.seekTo(bar.getProgress());
            }
            public void onProgressChanged(SeekBar bar, int progress, boolean user) {}
        });
        root.addView(position, -1, dp(44));
        LinearLayout controls = row(root);
        button(controls, "Prev", v -> {
            if (ready && player.getCurrentPosition() > 3000) player.seekTo(0);
            else if (index > 0) select(index - 1);
            else if (repeat) select(queue.size() - 1);
            else if (index == 0) select(0);
        });
        toggle = button(controls, "Play", v -> {
            if (!ready) select(Math.max(index, 0));
            else if (player.isPlaying()) pause();
            else start();
        });
        button(controls, "Next", v -> next());
        button(controls, "Repeat off", v -> {
            repeat = !repeat;
            ((Button)v).setText(repeat ? "Repeat all" : "Repeat off");
        });
        setContentView(root);
    }

    private void replace(List<Song> songs) {
        clear();
        queue.clear();
        queue.addAll(songs);
        index = -1;
        title.setText("Select a track");
        rows.notifyDataSetChanged();
        status.setText(songs.size() + " in queue");
    }

    private void search() {
        String text = query.getText().toString().trim();
        if (text.isEmpty()) return;
        getSystemService(InputMethodManager.class).hideSoftInputFromWindow(query.getWindowToken(), 0);
        int token = ++generation;
        status.setText("Searching…");
        worker.execute(() -> {
            try {
                JSONArray results = new JSONArray(Catalog.fetch(false, text));
                ArrayList<Song> songs = new ArrayList<>();
                for (int i = 0; i < results.length(); i++) {
                    JSONObject t = results.getJSONObject(i);
                    String id = t.getString("video_id");
                    String name = t.optString("title"), artist = t.optString("artist");
                    if (!id.isEmpty()) songs.add(new Song((name.isEmpty() ? id : name)
                        + (artist.isEmpty() ? "" : " · " + artist), id, null));
                }
                main.post(() -> {
                    if (token != generation) return;
                    if (songs.isEmpty()) status.setText("No tracks found.");
                    else replace(songs);
                });
            } catch (Exception e) {
                main.post(() -> { if (token == generation) status.setText("Search failed. Try again or open audio."); });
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
            } catch (RuntimeException ignored) { /* Some providers omit display metadata. */ }
            songs.add(new Song(name, "", uri));
        }
        if (!songs.isEmpty()) replace(songs);
    }

    private void select(int i) {
        if (i < 0 || i >= queue.size()) return;
        clear();
        index = i;
        rows.notifyDataSetChanged();
        Song song = queue.get(i);
        title.setText(song.name);
        status.setText("Loading…");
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

    private void prepare(Uri uri) {
        MediaPlayer p = new MediaPlayer();
        player = p;
        try {
            p.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build());
            p.setOnPreparedListener(mp -> {
                if (player != mp) return;
                ready = true;
                position.setEnabled(mp.getDuration() > 0);
                position.setMax(Math.max(1, mp.getDuration()));
                if (foreground) start();
                else status.setText("Ready");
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
            status.setText("End of queue");
        }
    }

    private final Runnable update = new Runnable() {
        public void run() {
            if (!ready || !player.isPlaying()) return;
            if (!position.isPressed()) position.setProgress(player.getCurrentPosition());
            main.postDelayed(this, 400);
        }
    };

    private void start() {
        if (audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            status.setText("Audio busy. Press Play to retry.");
            return;
        }
        player.start();
        toggle.setText("Pause");
        status.setText("Playing");
        main.removeCallbacks(update);
        main.post(update);
    }

    private void pause() {
        if (ready && player.isPlaying()) {
            player.pause();
            toggle.setText("Play");
            status.setText("Paused");
            audio.abandonAudioFocusRequest(focus);
        }
    }

    private void clear() {
        generation++;
        main.removeCallbacks(update);
        ready = false;
        if (player != null) player.release();
        player = null;
        audio.abandonAudioFocusRequest(focus);
        position.setEnabled(false);
        position.setProgress(0);
        toggle.setText("Play");
    }

    private void failed() { clear(); status.setText("Track unavailable. Choose another song."); }
    @Override protected void onStart() { super.onStart(); foreground = true; }
    @Override protected void onStop() { foreground = false; pause(); super.onStop(); }
    @Override protected void onDestroy() {
        clear();
        worker.shutdownNow();
        main.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}
