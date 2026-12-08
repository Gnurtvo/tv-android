package com.example.vntv;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;

import com.google.android.exoplayer2.DefaultLoadControl;
import com.google.android.exoplayer2.ExoPlaybackException;
import com.google.android.exoplayer2.ExoPlayer;
import com.google.android.exoplayer2.MediaItem;
import com.google.android.exoplayer2.PlaybackException;
import com.google.android.exoplayer2.Player;
import com.google.android.exoplayer2.source.MediaSource;
import com.google.android.exoplayer2.source.ProgressiveMediaSource;
import com.google.android.exoplayer2.source.hls.HlsMediaSource;
import com.google.android.exoplayer2.ui.PlayerView;
import com.google.android.exoplayer2.upstream.DefaultHttpDataSource;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {

    /** Danh sách kênh Việt Nam do cộng đồng iptv-org duy trì. Có thể đổi trong app. */
    static final String DEFAULT_PLAYLIST = "https://raw.githubusercontent.com/Gnurtvo/iptv/refs/heads/main/list-iptv.m3u";
    static final String UA = "Mozilla/5.0 (Linux; Android 7.1.2) VnTvBox/1.0";

    private static final String PREF_PLAYLIST = "playlist_url";
    private static final String PREF_LAST = "last_url";
    private static final String CACHE_FILE = "playlist_cache.m3u";

    private PlayerView playerView;
    private View panel;
    private ListView listView;
    private TextView infoView;
    private TextView statusView;
    private ProgressBar loading;

    private ExoPlayer player;
    private final List<Channel> channels = new ArrayList<>();
    private ArrayAdapter<Channel> adapter;
    private int current = -1;
    private boolean triedFallback;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private SharedPreferences prefs;

    private final StringBuilder digits = new StringBuilder();
    private final Runnable hideInfo = new Runnable() {
        @Override public void run() { infoView.setVisibility(View.GONE); }
    };
    private final Runnable jumpToNumber = new Runnable() {
        @Override public void run() {
            try {
                int n = Integer.parseInt(digits.toString());
                if (n >= 1 && n <= channels.size()) play(n - 1);
            } catch (NumberFormatException ignored) { }
            digits.setLength(0);
        }
    };

    // ---------------------------------------------------------------- vòng đời

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        prefs = getSharedPreferences("vntv", MODE_PRIVATE);

        playerView = (PlayerView) findViewById(R.id.player_view);
        panel = findViewById(R.id.panel);
        listView = (ListView) findViewById(R.id.channel_list);
        infoView = (TextView) findViewById(R.id.info);
        statusView = (TextView) findViewById(R.id.status);
        loading = (ProgressBar) findViewById(R.id.loading);

        adapter = new ArrayAdapter<>(this, R.layout.item_channel, android.R.id.text1, channels);
        listView.setAdapter(adapter);
        listView.setOnItemClickListener((parent, view, position, id) -> {
            play(position);
            hidePanel();
        });
        findViewById(R.id.btn_source).setOnClickListener(v -> showSourceDialog());

        loadPlaylist();
    }

    @Override
    protected void onStart() {
        super.onStart();
        initPlayer();
        if (current >= 0) play(current);
    }

    @Override
    protected void onStop() {
        super.onStop();
        releasePlayer();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        io.shutdownNow();
        ui.removeCallbacksAndMessages(null);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        }
    }

    // ---------------------------------------------------------------- player

    private void initPlayer() {
        if (player != null) return;
        // Buffer vừa phải để đỡ tốn RAM trên box cấu hình thấp (RK3128).
        DefaultLoadControl loadControl = new DefaultLoadControl.Builder()
                .setBufferDurationsMs(15000, 30000, 1500, 3000)
                .build();
        player = new ExoPlayer.Builder(this).setLoadControl(loadControl).build();
        player.addListener(playerListener);
        playerView.setPlayer(player);
    }

    private void releasePlayer() {
        if (player == null) return;
        player.removeListener(playerListener);
        playerView.setPlayer(null);
        player.release();
        player = null;
    }

    private final Player.Listener playerListener = new Player.Listener() {
        @Override
        public void onPlaybackStateChanged(int state) {
            loading.setVisibility(state == Player.STATE_BUFFERING ? View.VISIBLE : View.GONE);
            if (state == Player.STATE_READY) statusView.setVisibility(View.GONE);
        }

        @Override
        public void onPlayerError(PlaybackException e) {
            if (current < 0 || current >= channels.size()) return;
            Channel c = channels.get(current);
            if (e.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                startSource(c.url, guessHls(c.url));          // luồng live bị trễ: nạp lại
                return;
            }
            if (e instanceof ExoPlaybackException
                    && ((ExoPlaybackException) e).type == ExoPlaybackException.TYPE_SOURCE) {
                if (!triedFallback) {                          // thử kiểu nguồn còn lại 1 lần
                    triedFallback = true;
                    startSource(c.url, !guessHls(c.url));
                    return;
                }
            }
            loading.setVisibility(View.GONE);
            showStatus("Không phát được kênh:\n" + c.name
                    + "\n\nBấm ◀ hoặc OK để chọn kênh khác");
        }
    };

    private static boolean guessHls(String url) {
        String u = url.toLowerCase();
        return !u.matches(".*\\.(mp4|mkv|avi|ts|flv)(\\?.*)?$");
    }

    private void startSource(String url, boolean hls) {
        if (player == null) return;
        DefaultHttpDataSource.Factory http = new DefaultHttpDataSource.Factory()
                .setUserAgent(UA)
                .setConnectTimeoutMs(8000)
                .setReadTimeoutMs(15000)
                .setAllowCrossProtocolRedirects(true);
        MediaItem item = MediaItem.fromUri(Uri.parse(url));
        MediaSource src = hls
                ? new HlsMediaSource.Factory(http).createMediaSource(item)
                : new ProgressiveMediaSource.Factory(http).createMediaSource(item);
        player.setMediaSource(src);
        player.prepare();
        player.setPlayWhenReady(true);
    }

    private void play(int index) {
        if (index < 0 || index >= channels.size()) return;
        current = index;
        Channel c = channels.get(index);
        prefs.edit().putString(PREF_LAST, c.url).apply();
        triedFallback = false;
        statusView.setVisibility(View.GONE);
        startSource(c.url, guessHls(c.url));
        showInfo((index + 1) + "   " + c.name);
    }

    private void step(int delta) {
        if (channels.isEmpty()) return;
        int n = channels.size();
        int base = current < 0 ? 0 : current;
        play(((base + delta) % n + n) % n);
    }

    // ---------------------------------------------------------------- danh sách kênh

    private void loadPlaylist() {
        showStatus("Đang tải danh sách kênh…");
        loading.setVisibility(View.VISIBLE);
        final String url = prefs.getString(PREF_PLAYLIST, DEFAULT_PLAYLIST);

        io.execute(() -> {
            List<Channel> list = null;
            String err = null;
            try {
                String text = download(url);
                list = M3uParser.parse(text);
                if (!list.isEmpty()) writeCache(text);
            } catch (Exception e) {
                err = String.valueOf(e.getMessage());
            }
            if (list == null || list.isEmpty()) {   // mất mạng -> dùng bản đã lưu
                try { list = M3uParser.parse(readCache()); } catch (Exception ignored) { }
            }
            if (list == null || list.isEmpty()) {   // chưa có cache -> file đi kèm app
                try { list = M3uParser.parse(readAsset()); } catch (Exception ignored) { }
            }
            final List<Channel> result = list;
            final String error = err;
            ui.post(() -> onPlaylistLoaded(result, error));
        });
    }

    private void onPlaylistLoaded(List<Channel> list, String error) {
        loading.setVisibility(View.GONE);
        statusView.setVisibility(View.GONE);

        if (list == null || list.isEmpty()) {
            channels.clear();
            adapter.notifyDataSetChanged();
            showStatus("Chưa có kênh nào."
                    + (error != null ? "\n(" + error + ")" : "")
                    + "\nBấm MENU hoặc chọn \"Đổi nguồn\" để nhập link M3U.");
            showPanel();
            return;
        }

        // Đưa VTV / HTV / SCTV lên đầu (giữ nguyên thứ tự còn lại).
        Collections.sort(list, new Comparator<Channel>() {
            @Override public int compare(Channel a, Channel b) {
                return priority(a) - priority(b);
            }
        });

        channels.clear();
        channels.addAll(list);
        adapter.notifyDataSetChanged();

        String last = prefs.getString(PREF_LAST, null);
        int idx = 0;
        for (int i = 0; i < channels.size(); i++) {
            if (channels.get(i).url.equals(last)) { idx = i; break; }
        }
        play(idx);
    }

    private static int priority(Channel c) {
        String n = c.name.toLowerCase();
        return (n.contains("vtv") || n.contains("htv") || n.contains("sctv")) ? 0 : 1;
    }

    private void showSourceDialog() {
        final EditText et = new EditText(this);
        et.setSingleLine();
        et.setText(prefs.getString(PREF_PLAYLIST, DEFAULT_PLAYLIST));
        new AlertDialog.Builder(this)
                .setTitle("Link danh sách kênh (.m3u)")
                .setView(et)
                .setPositiveButton("Tải lại", (d, w) -> {
                    String u = et.getText().toString().trim();
                    SharedPreferences.Editor ed = prefs.edit();
                    if (u.isEmpty()) ed.remove(PREF_PLAYLIST); else ed.putString(PREF_PLAYLIST, u);
                    ed.apply();
                    loadPlaylist();
                })
                .setNeutralButton("Mặc định", (d, w) -> {
                    prefs.edit().remove(PREF_PLAYLIST).apply();
                    loadPlaylist();
                })
                .setNegativeButton("Hủy", null)
                .show();
    }

    // ---------------------------------------------------------------- mạng + cache

    private static String download(String address) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(address).openConnection();
        conn.setConnectTimeout(10000);
        conn.setReadTimeout(15000);
        conn.setRequestProperty("User-Agent", UA);
        try {
            if (conn.getResponseCode() != 200) {
                throw new Exception("HTTP " + conn.getResponseCode());
            }
            return readAll(conn.getInputStream());
        } finally {
            conn.disconnect();
        }
    }

    private static String readAll(InputStream in) throws Exception {
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                bos.write(buf, 0, n);
                if (bos.size() > 8 * 1024 * 1024) throw new Exception("Danh sách quá lớn");
            }
            return new String(bos.toByteArray(), Charset.forName("UTF-8"));
        } finally {
            in.close();
        }
    }

    private void writeCache(String text) {
        try (FileOutputStream out = new FileOutputStream(new File(getFilesDir(), CACHE_FILE))) {
            out.write(text.getBytes(Charset.forName("UTF-8")));
        } catch (Exception ignored) { }
    }

    private String readCache() throws Exception {
        return readAll(new FileInputStream(new File(getFilesDir(), CACHE_FILE)));
    }

    private String readAsset() throws Exception {
        return readAll(getAssets().open("channels.m3u"));
    }

    // ---------------------------------------------------------------- giao diện

    private void showPanel() {
        panel.setVisibility(View.VISIBLE);
        listView.requestFocus();
        if (current >= 0) listView.setSelection(current);
    }

    private void hidePanel() {
        panel.setVisibility(View.GONE);
    }

    private void showInfo(String text) {
        infoView.setText(text);
        infoView.setVisibility(View.VISIBLE);
        ui.removeCallbacks(hideInfo);
        ui.postDelayed(hideInfo, 4000);
    }

    private void showStatus(String text) {
        statusView.setText(text);
        statusView.setVisibility(View.VISIBLE);
    }

    // ---------------------------------------------------------------- điều khiển remote

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (e.getAction() == KeyEvent.ACTION_DOWN) {
            if (e.getKeyCode() == KeyEvent.KEYCODE_MENU) {
                showSourceDialog();
                return true;
            }
            if (panel.getVisibility() != View.VISIBLE && handleKey(e.getKeyCode())) {
                return true;
            }
        }
        return super.dispatchKeyEvent(e);
    }

    /** Điều khiển khi đang xem toàn màn hình (danh sách kênh đang ẩn). */
    private boolean handleKey(int key) {
        switch (key) {
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
            case KeyEvent.KEYCODE_DPAD_LEFT:
                showPanel();
                return true;
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_CHANNEL_DOWN:
                step(-1);
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
            case KeyEvent.KEYCODE_CHANNEL_UP:
                step(1);
                return true;
            default:
                if (key >= KeyEvent.KEYCODE_0 && key <= KeyEvent.KEYCODE_9) {
                    digits.append(key - KeyEvent.KEYCODE_0);
                    showInfo(digits.toString());
                    ui.removeCallbacks(jumpToNumber);
                    ui.postDelayed(jumpToNumber, 1500);
                    return true;
                }
                return false;
        }
    }

    @Override
    public void onBackPressed() {
        if (panel.getVisibility() == View.VISIBLE) {
            hidePanel();
        } else {
            super.onBackPressed();
        }
    }
}
