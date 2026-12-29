package com.arama.kayit;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity {

    static final int BG = 0xFF0B0F14, CARD = 0xFF121A23, BORDER = 0xFF22303E,
            TXT = 0xFFE6EDF3, SUB = 0xFF8FA0B3, ACCENT = 0xFF34D399,
            GREEN = 0xFF22C55E, RED = 0xFFF87171, BTN = 0xFF1E2A37, AMBER = 0xFFFBBF24;

    static final String[] ALL_PERMS = {
            Manifest.permission.READ_PHONE_STATE, Manifest.permission.READ_CONTACTS,
            Manifest.permission.READ_CALL_LOG, Manifest.permission.RECORD_AUDIO,
            "android.permission.POST_NOTIFICATIONS"};

    static final int[] SRC_VALUES = {4, 7, 1, 6, 2, 3, 9};
    static final String[] SRC_LABELS = {"VOICE_CALL (root · iki yön)", "VOICE_COMMUNICATION", "MIC (mikrofon)",
            "VOICE_RECOGNITION", "VOICE_UPLINK", "VOICE_DOWNLINK", "VOICE_UNPROCESSED"};
    static final int[] RATE_VALUES = {16000, 44100, 48000, 8000};
    static final String[] RATE_LABELS = {"16000 Hz (önerilen)", "44100 Hz", "48000 Hz", "8000 Hz"};
    static final int[] BR_VALUES = {64, 96, 128, 32};
    static final String[] BR_LABELS = {"64 kbps (önerilen)", "96 kbps", "128 kbps", "32 kbps"};

    private TextView rootTxt, svcTxt, recTxt, lastTxt, logTxt, testBtn, recCount;
    private LinearLayout recBox;
    private Switch swAuto, swRoot, swWd;
    private Spinner spSrc, spRate, spBr;
    private MediaPlayer mp;
    private Uri playingUri;
    private Handler h = new Handler(Looper.getMainLooper());
    private volatile boolean rootChecked = false, rootOk = false;
    private boolean resumed = false;
    private boolean binding = false;
    private long lastRecQuery = 0;

    // ------------------------------------------------------------ helpers

    private int dp(int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    private TextView tv(String s, float sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setLineSpacing(0f, 1.15f);
        return t;
    }

    private GradientDrawable round(int fill, int stroke, int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(radiusDp));
        if (stroke != 0) g.setStroke(dp(1), stroke);
        return g;
    }

    private LinearLayout card(String title) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(round(CARD, BORDER, 16));
        c.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(10), 0, 0);
        c.setLayoutParams(lp);
        if (title != null) {
            TextView t = tv(title.toUpperCase(Locale.getDefault()), 11, SUB, true);
            t.setLetterSpacing(0.12f);
            c.addView(t);
        }
        return c;
    }

    private TextView btn(String text, int bg, int fg) {
        TextView b = tv(text, 14, fg, true);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(12), dp(12), dp(12), dp(12));
        b.setBackground(round(bg, BORDER, 12));
        b.setClickable(true);
        b.setFocusable(true);
        return b;
    }

    private LinearLayout.LayoutParams weightLp(boolean rightMargin) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        if (rightMargin) lp.setMargins(0, 0, dp(8), 0);
        return lp;
    }

    private TextView rowLabel(String s) {
        TextView t = tv(s, 13, TXT, false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        t.setLayoutParams(lp);
        t.setPadding(0, dp(8), dp(8), dp(8));
        return t;
    }

    private Switch mkSwitch(boolean on, final String key) {
        Switch s = new Switch(this);
        s.setChecked(on);
        s.setTextColor(TXT);
        s.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            public void onCheckedChanged(android.widget.CompoundButton b, boolean v) {
                if (binding) return;
                Engine.prefs(MainActivity.this).edit().putBoolean(key, v).apply();
                if (key.equals("enabled") && v) startSvc();
            }
        });
        return s;
    }

    private Spinner mkSpinner(final String key, final int[] values, final String[] labels, int def) {
        Spinner sp = new Spinner(this);
        sp.setAdapter(new ArrayAdapter<String>(this, android.R.layout.simple_spinner_dropdown_item, labels));
        int idx = 0;
        for (int i = 0; i < values.length; i++) if (values[i] == def) idx = i;
        sp.setSelection(idx);
        sp.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                if (binding) return;
                Engine.prefs(MainActivity.this).edit().putInt(key, values[pos]).apply();
            }
            public void onNothingSelected(AdapterView<?> p) {}
        });
        return sp;
    }

    private LinearLayout settingRow(String label, View control) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.addView(rowLabel(label));
        if (control instanceof TextView) ((TextView) control).setTextColor(TXT);
        r.addView(control);
        return r;
    }

    // ------------------------------------------------------------ lifecycle

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Engine.init(this);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        build();
        requestMissingPerms(false);
        startSvc();
        checkRoot();
        SharedPreferences sp = Engine.prefs(this);
        if (!sp.getBoolean("setupDone", false)) {
            sp.edit().putBoolean("setupDone", true).apply();
            Engine.setup(this, null);
        } else {
            new Thread(new Runnable() { public void run() { Engine.startWatchdog(); } }).start();
        }
    }

    private void startSvc() {
        try {
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(new Intent(this, CallWatcherService.class));
            else startService(new Intent(this, CallWatcherService.class));
        } catch (Throwable t) {
            Engine.log("Servis başlatma hatası: " + t);
        }
    }

    private void checkRoot() {
        new Thread(new Runnable() {
            public void run() {
                final boolean ok = Engine.isRoot();
                runOnUiThread(new Runnable() {
                    public void run() { rootChecked = true; rootOk = ok; refresh(); }
                });
            }
        }).start();
    }

    private void requestMissingPerms(boolean force) {
        List<String> miss = new ArrayList<>();
        for (String p : ALL_PERMS) if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) miss.add(p);
        if (!miss.isEmpty()) requestPermissions(miss.toArray(new String[0]), 42);
    }

    // ------------------------------------------------------------ UI

    private void build() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BG);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(18), dp(16), dp(40));
        scroll.addView(root);
        setContentView(scroll);

        // header
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView logo = tv("●", 26, ACCENT, true);
        logo.setPadding(0, 0, dp(10), 0);
        head.addView(logo);
        LinearLayout hl = new LinearLayout(this);
        hl.setOrientation(LinearLayout.VERTICAL);
        hl.addView(tv("Arama Kaydı", 24, TXT, true));
        hl.addView(tv("Root · iki yön · sessiz · kesintisiz", 12, SUB, false));
        head.addView(hl);
        root.addView(head);

        // status card
        LinearLayout st = card("DURUM");
        rootTxt = tv("Root: kontrol ediliyor…", 14, TXT, true);
        rootTxt.setPadding(0, dp(8), 0, 0);
        svcTxt = tv("Servis: —", 14, TXT, true);
        svcTxt.setPadding(0, dp(4), 0, 0);
        recTxt = tv("Durum: bekliyor", 14, ACCENT, true);
        recTxt.setPadding(0, dp(4), 0, 0);
        lastTxt = tv("Son kayıt: —", 12, SUB, false);
        lastTxt.setPadding(0, dp(6), 0, 0);
        TextView pathTxt = tv("Klasör: " + Store.publicPath(), 11, SUB, false);
        pathTxt.setTextIsSelectable(true);
        pathTxt.setPadding(0, dp(2), 0, 0);
        st.addView(rootTxt);
        st.addView(svcTxt);
        st.addView(recTxt);
        st.addView(lastTxt);
        st.addView(pathTxt);

        LinearLayout brow = new LinearLayout(this);
        brow.setOrientation(LinearLayout.HORIZONTAL);
        brow.setPadding(0, dp(12), 0, 0);
        final TextView bKur = btn("Kur & Root İzni", 0xFF0E3B2E, ACCENT);
        bKur.setLayoutParams(weightLp(true));
        bKur.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                requestMissingPerms(true);
                Engine.log("Kurulum çalıştırılıyor…");
                Engine.setup(MainActivity.this, new Runnable() {
                    public void run() { runOnUiThread(new Runnable() { public void run() { checkRoot(); refresh(); } }); }
                });
                startSvc();
            }
        });
        final TextView bSvc = btn("Servisi Başlat", BTN, TXT);
        bSvc.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        bSvc.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                startSvc();
                checkRoot();
                Engine.log("Servis başlatıldı");
            }
        });
        brow.addView(bKur);
        brow.addView(bSvc);
        st.addView(brow);
        root.addView(st);

        // auto switch
        LinearLayout autoCard = card(null);
        LinearLayout autoRow = new LinearLayout(this);
        autoRow.setOrientation(LinearLayout.HORIZONTAL);
        autoRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout al = new LinearLayout(this);
        al.setOrientation(LinearLayout.VERTICAL);
        al.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        al.addView(tv("Otomatik kayıt", 16, TXT, true));
        al.addView(tv("Her aramada kendiliğinden başlar, arama bitince durur", 11, SUB, false));
        autoRow.addView(al);
        swAuto = mkSwitch(Engine.prefs(this).getBoolean("enabled", true), "enabled");
        autoRow.addView(swAuto);
        autoCard.addView(autoRow);
        root.addView(autoCard);

        // settings
        LinearLayout sc = card("AYARLAR");
        binding = true;
        spSrc = mkSpinner("source", SRC_VALUES, SRC_LABELS, Engine.prefs(this).getInt("source", 4));
        spRate = mkSpinner("rate", RATE_VALUES, RATE_LABELS, Engine.prefs(this).getInt("rate", 16000));
        spBr = mkSpinner("bitrate", BR_VALUES, BR_LABELS, Engine.prefs(this).getInt("bitrate", 64));
        binding = false;
        sc.addView(settingRow("Ses kaynağı", spSrc));
        sc.addView(settingRow("Örnekleme", spRate));
        sc.addView(settingRow("MP3 kalite", spBr));
        LinearLayout r1 = new LinearLayout(this);
        r1.setOrientation(LinearLayout.HORIZONTAL);
        r1.setGravity(Gravity.CENTER_VERTICAL);
        r1.addView(rowLabel("Root yardımcı (app_process · VOICE_CALL)"));
        swRoot = mkSwitch(Engine.prefs(this).getBoolean("rootMode", true), "rootMode");
        r1.addView(swRoot);
        sc.addView(r1);
        LinearLayout r2 = new LinearLayout(this);
        r2.setOrientation(LinearLayout.HORIZONTAL);
        r2.setGravity(Gravity.CENTER_VERTICAL);
        r2.addView(rowLabel("Watchdog (kapanırsa 15 sn'de geri açar)"));
        swWd = mkSwitch(Engine.prefs(this).getBoolean("watchdog", true), "watchdog");
        r2.addView(swWd);
        sc.addView(r2);
        root.addView(sc);

        // test button
        testBtn = btn("Test Kaydı Başlat", 0xFF16324A, TXT);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.setMargins(0, dp(10), 0, 0);
        testBtn.setLayoutParams(tlp);
        testBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (Engine.recording) Engine.stop(getApplicationContext());
                else Engine.startManual(getApplicationContext());
            }
        });
        root.addView(testBtn);

        // recordings
        LinearLayout rc = card(null);
        LinearLayout rch = new LinearLayout(this);
        rch.setOrientation(LinearLayout.HORIZONTAL);
        rch.setGravity(Gravity.CENTER_VERTICAL);
        TextView rt = tv("KAYITLAR", 11, SUB, true);
        rt.setLetterSpacing(0.12f);
        rt.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        rch.addView(rt);
        recCount = tv("0", 12, ACCENT, true);
        rch.addView(recCount);
        rc.addView(rch);
        recBox = new LinearLayout(this);
        recBox.setOrientation(LinearLayout.VERTICAL);
        rc.addView(recBox);
        root.addView(rc);

        // log
        LinearLayout lc = card("GÜNLÜK");
        logTxt = tv("…", 10, SUB, false);
        logTxt.setTypeface(Typeface.MONOSPACE);
        logTxt.setTextIsSelectable(true);
        logTxt.setPadding(0, dp(8), 0, 0);
        lc.addView(logTxt);
        root.addView(lc);
    }

    private void refresh() {
        SharedPreferences sp = Engine.prefs(this);
        rootTxt.setText("Root: " + (!rootChecked ? "kontrol ediliyor…" : (rootOk ? "✓ erişim var (su)" : "✗ yok — 'Kur & Root İzni'ne bas, Magisk/KernelSU izni ver")));
        rootTxt.setTextColor(rootChecked ? (rootOk ? GREEN : RED) : TXT);
        svcTxt.setText("Servis: " + (CallWatcherService.running ? "● aktif · arka planda çalışıyor" : "kapalı — 'Servisi Başlat'a bas"));
        svcTxt.setTextColor(CallWatcherService.running ? GREEN : RED);
        if (Engine.recording) {
            long el = System.currentTimeMillis() - Engine.recStart;
            recTxt.setText("● KAYIT: " + Engine.recName + " · " + Store.fmtDuration(el) + " · iki yön");
            recTxt.setTextColor(AMBER);
        } else if (Engine.starting) {
            recTxt.setText("Kayıt başlatılıyor…");
            recTxt.setTextColor(ACCENT);
        } else {
            recTxt.setText("Durum: bekliyor · arama gelince otomatik kaydeder");
            recTxt.setTextColor(ACCENT);
        }
        lastTxt.setText("Son kayıt: " + (Engine.lastResult.isEmpty() ? "—" : Engine.lastResult));
        testBtn.setText(Engine.recording ? "■ Test Kaydını Durdur" : "▶ Test Kaydı Başlat");
        logTxt.setText(Engine.logsText());
        long now = System.currentTimeMillis();
        if (now - lastRecQuery > 1500) {
            lastRecQuery = now;
            refreshRecords();
        }
    }

    private void refreshRecords() {
        List<Store.Rec> recs = Store.list(this);
        recCount.setText(String.valueOf(recs.size()));
        recBox.removeAllViews();
        if (recs.isEmpty()) {
            TextView e = tv("Henüz kayıt yok. Bir arama yap ya da 'Test Kaydı Başlat'a bas.", 12, SUB, false);
            e.setPadding(0, dp(10), 0, dp(4));
            recBox.addView(e);
            return;
        }
        boolean playingChanged = false;
        for (final Store.Rec r : recs) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(round(0xFF0E1620, BORDER, 12));
            row.setPadding(dp(12), dp(10), dp(8), dp(10));
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.setMargins(0, dp(8), 0, 0);
            row.setLayoutParams(rlp);
            LinearLayout info = new LinearLayout(this);
            info.setOrientation(LinearLayout.VERTICAL);
            info.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            String title = r.name != null && r.name.toLowerCase(Locale.US).endsWith(".mp3") ? r.name.substring(0, r.name.length() - 4) : r.name;
            info.addView(tv(title, 14, TXT, true));
            info.addView(tv(Store.fmtDuration(r.durationMs) + "  ·  " + Store.fmtSize(r.size) + "  ·  " + Store.fmtDate(r.dateAddedSec), 11, SUB, false));
            row.addView(info);
            final boolean playing = playingUri != null && playingUri.equals(r.uri);
            TextView play = btn(playing ? "■" : "▶", playing ? 0xFF3B2A12 : 0xFF0E3B2E, playing ? AMBER : ACCENT);
            play.setPadding(dp(14), dp(8), dp(14), dp(8));
            play.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { togglePlay(r); }
            });
            row.addView(play);
            TextView del = btn("✕", 0xFF2A1518, RED);
            del.setPadding(dp(12), dp(8), dp(12), dp(8));
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            dlp.setMargins(dp(6), 0, 0, 0);
            del.setLayoutParams(dlp);
            del.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { confirmDelete(r); }
            });
            row.addView(del);
            row.setOnLongClickListener(new View.OnLongClickListener() {
                public boolean onLongClick(View v) { confirmDelete(r); return true; }
            });
            recBox.addView(row);
        }
        if (playingChanged) {}
    }

    private void togglePlay(Store.Rec r) {
        if (playingUri != null && playingUri.equals(r.uri)) {
            stopPlay();
            refreshRecords();
            return;
        }
        stopPlay();
        try {
            mp = new MediaPlayer();
            mp.setDataSource(this, r.uri);
            mp.prepare();
            mp.start();
            playingUri = r.uri;
            mp.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                public void onCompletion(MediaPlayer m) { stopPlay(); refreshRecords(); }
            });
        } catch (Throwable t) {
            Engine.log("Oynatma hatası: " + t);
            stopPlay();
        }
        refreshRecords();
    }

    private void stopPlay() {
        if (mp != null) {
            try { mp.stop(); } catch (Throwable ignored) {}
            try { mp.release(); } catch (Throwable ignored) {}
            mp = null;
        }
        playingUri = null;
    }

    private void confirmDelete(final Store.Rec r) {
        new AlertDialog.Builder(this)
                .setTitle("Kaydı sil")
                .setMessage(r.name + " silinsin mi?")
                .setPositiveButton("Sil", new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface d, int w) {
                        if (playingUri != null && playingUri.equals(r.uri)) stopPlay();
                        Store.delete(MainActivity.this, r.uri);
                        lastRecQuery = 0;
                        refreshRecords();
                    }
                })
                .setNegativeButton("Vazgeç", null)
                .show();
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        h.post(new Runnable() {
            public void run() {
                if (!resumed) return;
                refresh();
                h.postDelayed(this, 700);
            }
        });
    }

    @Override
    protected void onPause() {
        super.onPause();
        resumed = false;
        h.removeCallbacksAndMessages(null);
    }

    @Override
    protected void onDestroy() {
        stopPlay();
        super.onDestroy();
    }
}
