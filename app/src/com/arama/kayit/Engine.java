package com.arama.kayit;

import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.PowerManager;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.lang.reflect.Method;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/** Core engine: preferences, root helper lifecycle, MP3 conversion queue, logs. */
public final class Engine {
    public static final String PKG = "com.arama.kayit";
    public static final String PREFS = "cfg";

    public static volatile boolean recording = false;
    public static volatile boolean starting = false;
    public static volatile String recName = "";
    public static volatile long recStart = 0;
    public static volatile String lastResult = "";
    public static volatile int listVersion = 0;
    public static volatile String lastError = "";
    public static volatile boolean manualTesting = false;

    private static final ArrayDeque<String> logs = new ArrayDeque<>();
    private static Process rootProc;
    private static OutputStream rootStdin;
    private static AppRec appRec;
    private static File curWav;
    private static String curHint;
    private static PowerManager.WakeLock wakeLock;
    private static final ExecutorService exec = Executors.newSingleThreadExecutor();
    private static final ExecutorService encExec = Executors.newSingleThreadExecutor();
    private static Context appCtx;

    public static synchronized void init(Context c) {
        if (appCtx == null) appCtx = c.getApplicationContext();
    }

    public static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static void log(String m) {
        String ts = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date());
        synchronized (logs) {
            logs.addLast(ts + "  " + m);
            while (logs.size() > 80) logs.removeFirst();
        }
    }

    public static String logsText() {
        StringBuilder sb = new StringBuilder();
        synchronized (logs) {
            for (String l : logs) sb.append(l).append("\n");
        }
        return sb.toString().trim();
    }

    // ------------------------------------------------------------------ root

    public static boolean isRoot() {
        Process p = null;
        try {
            p = new ProcessBuilder("su", "-c", "id").redirectErrorStream(true).start();
            String out = readAll(p, 6000);
            p.waitFor(1000, TimeUnit.MILLISECONDS);
            return out != null && out.contains("uid=0");
        } catch (Throwable t) {
            return false;
        } finally {
            try { if (p != null) p.destroy(); } catch (Throwable ignored) {}
        }
    }

    private static String readAll(Process p, long timeoutMs) {
        try {
            final InputStream is = p.getInputStream();
            final StringBuilder sb = new StringBuilder();
            Thread t = new Thread(new Runnable() {
                public void run() {
                    try {
                        BufferedReader br = new BufferedReader(new InputStreamReader(is));
                        String l;
                        while ((l = br.readLine()) != null) sb.append(l).append('\n');
                    } catch (Throwable ignored) {}
                }
            });
            t.setDaemon(true);
            t.start();
            t.join(timeoutMs);
            return sb.toString();
        } catch (Throwable t) {
            return "";
        }
    }

    public static String runSu(String cmd, long timeoutMs) {
        Process p = null;
        try {
            p = new ProcessBuilder("su", "-c", cmd).redirectErrorStream(true).start();
            String out = readAll(p, timeoutMs);
            try { p.waitFor(1500, TimeUnit.MILLISECONDS); } catch (Throwable ignored) {}
            return out;
        } catch (Throwable t) {
            return "ERR " + t;
        } finally {
            try { if (p != null) p.destroy(); } catch (Throwable ignored) {}
        }
    }

    // ------------------------------------------------------------------ setup

    public static void setup(final Context ctx, final Runnable done) {
        exec.execute(new Runnable() {
            public void run() {
                try {
                    String script = buildSetupScript(ctx);
                    File f = new File(ctx.getFilesDir(), "setup.sh");
                    FileOutputStream fo = new FileOutputStream(f);
                    fo.write(script.getBytes("UTF-8"));
                    fo.close();
                    String out = runSu("sh '" + f.getAbsolutePath() + "'", 25000);
                    log("Kurulum: " + (out != null ? out.trim().replace('\n', ' ') : "?"));
                    installWatchdogFiles(ctx);
                    startWatchdog();
                    log("Watchdog kuruldu");
                } catch (Throwable t) {
                    log("Kurulum hatası: " + t);
                } finally {
                    if (done != null) done.run();
                }
            }
        });
    }

    private static String buildSetupScript(Context ctx) {
        String p = PKG;
        return "#!/system/bin/sh\n" +
                "pm grant " + p + " android.permission.READ_PHONE_STATE 2>/dev/null\n" +
                "pm grant " + p + " android.permission.READ_CONTACTS 2>/dev/null\n" +
                "pm grant " + p + " android.permission.READ_CALL_LOG 2>/dev/null\n" +
                "pm grant " + p + " android.permission.RECORD_AUDIO 2>/dev/null\n" +
                "pm grant " + p + " android.permission.POST_NOTIFICATIONS 2>/dev/null\n" +
                "pm grant " + p + " android.permission.CAPTURE_AUDIO_OUTPUT 2>/dev/null\n" +
                "appops set " + p + " AUTO_START allow 2>/dev/null\n" +
                "appops set " + p + " RUN_ANY_IN_BACKGROUND allow 2>/dev/null\n" +
                "appops set " + p + " RUN_IN_BACKGROUND allow 2>/dev/null\n" +
                "appops set " + p + " BACKGROUND_START_ACTIVITY allow 2>/dev/null\n" +
                "appops set " + p + " BOOT_COMPLETED allow 2>/dev/null\n" +
                "appops set " + p + " RECORD_AUDIO allow 2>/dev/null\n" +
                "appops set " + p + " WAKE_LOCK allow 2>/dev/null\n" +
                "dumpsys deviceidle whitelist +" + p + " >/dev/null 2>&1\n" +
                "cmd deviceidle whitelist +" + p + " >/dev/null 2>&1\n" +
                "am set-standby-bucket " + p + " active >/dev/null 2>&1\n" +
                "cmd appops set " + p + " AUTO_START allow 2>/dev/null\n" +
                "am start-foreground-service --user 0 -n " + p + "/.CallWatcherService >/dev/null 2>&1\n" +
                "echo SETUP_DONE\n";
    }

    private static void installWatchdogFiles(Context ctx) throws Exception {
        String wd = "#!/system/bin/sh\n" +
                "while true; do\n" +
                "  if ! pidof " + PKG + " >/dev/null 2>&1; then\n" +
                "    am start-foreground-service --user 0 -n " + PKG + "/.CallWatcherService >/dev/null 2>&1\n" +
                "  fi\n" +
                "  sleep 15\n" +
                "done\n";
        File f1 = new File(ctx.getFilesDir(), "wd.sh");
        FileOutputStream fo = new FileOutputStream(f1);
        fo.write(wd.getBytes("UTF-8"));
        fo.close();
        String boot = "#!/system/bin/sh\n" +
                "sleep 20\n" +
                "am start-foreground-service --user 0 -n " + PKG + "/.CallWatcherService >/dev/null 2>&1\n" +
                "pgrep -f xcr_wd.sh >/dev/null 2>&1 || setsid sh /data/local/tmp/xcr_wd.sh </dev/null >/dev/null 2>&1 &\n";
        File f2 = new File(ctx.getFilesDir(), "boot.sh");
        fo = new FileOutputStream(f2);
        fo.write(boot.getBytes("UTF-8"));
        fo.close();
        runSu("cp '" + f1.getAbsolutePath() + "' /data/local/tmp/xcr_wd.sh; chmod 755 /data/local/tmp/xcr_wd.sh; " +
                "mkdir -p /data/adb/service.d 2>/dev/null; cp '" + f2.getAbsolutePath() + "' /data/adb/service.d/xiaomi_callrec.sh 2>/dev/null; " +
                "chmod 755 /data/adb/service.d/xiaomi_callrec.sh 2>/dev/null; echo OK", 8000);
    }

    public static void startWatchdog() {
        try {
            if (appCtx != null && !prefs(appCtx).getBoolean("watchdog", true)) return;
        } catch (Throwable ignored) {}
        runSu("pgrep -f xcr_wd.sh >/dev/null 2>&1 || (setsid sh /data/local/tmp/xcr_wd.sh </dev/null >/dev/null 2>&1 &); echo OK", 5000);
    }

    // ------------------------------------------------------------------ recording

    public static void start(final Context ctx, final String numberHint) {
        startInternal(ctx, numberHint, null);
    }

    public static void startManual(final Context ctx) {
        manualTesting = true;
        startInternal(ctx, null, "Test Kaydı");
    }

    private static void startInternal(final Context ctx, final String numberHint, final String explicitName) {
        init(ctx);
        synchronized (Engine.class) {
            if (recording || starting) return;
            starting = true;
        }
        exec.execute(new Runnable() {
            public void run() {
                try {
                    if (recording) return;
                    SharedPreferences sp = prefs(ctx);
                    int src = sp.getInt("source", 4);
                    int rate = sp.getInt("rate", 16000);
                    boolean rootMode = sp.getBoolean("rootMode", true);
                    String name = explicitName != null ? explicitName : Store.cleanName(Store.resolveCallerName(ctx, numberHint));
                    File wav = new File(ctx.getFilesDir(), "rec_" + System.currentTimeMillis() + ".wav");
                    boolean ok = false;
                    if (rootMode) {
                        int[] list = order(new int[]{src, 7, 4, 3, 2, 1});
                        for (int i = 0; i < list.length && !ok; i++) {
                            ok = tryRoot(ctx, wav, list[i], rate, i == 0 ? 20000 : 5000);
                            if (ok) log("Root kayıt başladı (src=" + list[i] + ", " + rate + "Hz)");
                        }
                    }
                    if (!ok) {
                        int[] list = order(new int[]{src == 4 ? 7 : src, 7, 1, 6});
                        for (int i = 0; i < list.length && !ok; i++) {
                            AppRec ar = new AppRec();
                            if (ar.start(wav, list[i], rate)) {
                                appRec = ar;
                                ok = true;
                                log("Uygulama kaydı başladı (root yok, src=" + list[i] + ")");
                            } else {
                                lastError = ar.lastError();
                            }
                        }
                    }
                    if (!ok) {
                        log("Kayıt başlatılamadı: " + lastError);
                        wav.delete();
                        if (explicitName != null) manualTesting = false;
                        return;
                    }
                    curWav = wav;
                    curHint = numberHint;
                    recName = name;
                    recStart = System.currentTimeMillis();
                    recording = true;
                    acquireWake(ctx);
                    if (explicitName != null) manualTesting = true;
                    CallWatcherService.notifyUpdate(ctx);
                    if (explicitName == null) CallWatcherService.onRecordingStarted(ctx);
                } catch (Throwable t) {
                    log("Kayıt hatası: " + t);
                } finally {
                    synchronized (Engine.class) { starting = false; }
                }
            }
        });
    }

    private static int[] order(int[] raw) {
        int[] out = new int[raw.length];
        int n = 0;
        for (int v : raw) {
            boolean dup = false;
            for (int i = 0; i < n; i++) if (out[i] == v) dup = true;
            if (!dup && v > 0) out[n++] = v;
        }
        int[] res = new int[n];
        System.arraycopy(out, 0, res, 0, n);
        return res;
    }

    private static boolean tryRoot(Context ctx, File wav, int source, int rate, long timeoutMs) {
        Process p = null;
        try {
            String apk = ctx.getPackageCodePath();
            String cmd = "CLASSPATH='" + apk + "' app_process /system/bin com.arama.kayit.RootRec '" + wav.getAbsolutePath() + "' " + source + " " + rate;
            p = new ProcessBuilder("su", "-c", cmd).redirectErrorStream(true).start();
            final InputStream is = p.getInputStream();
            final LinkedBlockingQueue<String> q = new LinkedBlockingQueue<>();
            Thread t = new Thread(new Runnable() {
                public void run() {
                    try {
                        BufferedReader br = new BufferedReader(new InputStreamReader(is));
                        String l;
                        while ((l = br.readLine()) != null) q.offer(l);
                    } catch (Throwable ignored) {}
                    q.offer("__EOF__");
                }
            });
            t.setDaemon(true);
            t.start();
            long deadline = System.currentTimeMillis() + timeoutMs;
            while (true) {
                long left = deadline - System.currentTimeMillis();
                if (left <= 0) break;
                String l = q.poll(left, TimeUnit.MILLISECONDS);
                if (l == null) break;
                if (l.startsWith("OK")) {
                    rootProc = p;
                    rootStdin = p.getOutputStream();
                    return true;
                }
                if (l.startsWith("ERR") || l.equals("__EOF__")) {
                    log("Root denemesi: " + l + " (src=" + source + ")");
                    break;
                }
            }
            try { p.destroy(); } catch (Throwable ignored) {}
            return false;
        } catch (Throwable t) {
            log("Root hata: " + t);
            try { if (p != null) p.destroy(); } catch (Throwable ignored) {}
            return false;
        }
    }

    public static void stop(final Context ctx) {
        manualTesting = false;
        synchronized (Engine.class) {
            if (!recording) return;
            recording = false;
        }
        recName = "";
        final File wav = curWav;
        final String hint = curHint;
        curWav = null;
        curHint = null;
        releaseWake();
        CallWatcherService.notifyUpdate(ctx);
        exec.execute(new Runnable() {
            public void run() {
                try {
                    if (rootProc != null) {
                        try { rootStdin.write('s'); rootStdin.flush(); rootStdin.close(); } catch (Throwable ignored) {}
                        try { if (!rootProc.waitFor(2500, TimeUnit.MILLISECONDS)) rootProc.destroy(); } catch (Throwable ignored) {}
                        rootProc = null;
                        rootStdin = null;
                    }
                    if (appRec != null) {
                        appRec.stopAndJoin();
                        appRec = null;
                    }
                } catch (Throwable t) {
                    log("Durdurma hatası: " + t);
                }
                long minBytes = 44 + 8000; // >= ~0.25s at 16k mono
                if (wav == null || !wav.exists() || wav.length() < minBytes) {
                    log("Kayıt çok kısa/boş, atlandı");
                    try { if (wav != null) wav.delete(); } catch (Throwable ignored) {}
                    return;
                }
                log("Kayıt bitti, MP3'e çevriliyor…");
                enqueue(ctx.getApplicationContext(), wav, hint);
            }
        });
    }

    public static void enqueue(final Context ctx, final File wav, final String hint) {
        encExec.execute(new Runnable() {
            public void run() {
                File mp3 = new File(ctx.getCacheDir(), "enc_" + System.currentTimeMillis() + ".mp3");
                try {
                    int bitrate = prefs(ctx).getInt("bitrate", 64);
                    long dur = Mp3.encode(wav, mp3, bitrate);
                    String base = Store.resolveCallerName(ctx, hint);
                    String display = Store.publish(ctx, mp3, base, dur);
                    lastResult = display + " · " + Store.fmtDuration(dur);
                    log("Kaydedildi: " + display + " (" + Store.fmtDuration(dur) + ")");
                    wav.delete();
                    listVersion++;
                } catch (Throwable t) {
                    log("MP3 hatası: " + t);
                    try { Store.publishRaw(ctx, wav, hint != null ? hint : "Kayıt", 44100); lastResult = "WAV olarak kaydedildi"; wav.delete(); listVersion++; } catch (Throwable t2) { log("Yedek kayıt hatası: " + t2); }
                } finally {
                    try { mp3.delete(); } catch (Throwable ignored) {}
                }
            }
        });
    }

    /** Convert leftover wav files from a crash / earlier session. */
    public static void recover(final Context ctx) {
        exec.execute(new Runnable() {
            public void run() {
                try {
                    File[] fs = ctx.getFilesDir().listFiles();
                    if (fs == null) return;
                    for (File f : fs) {
                        if (f.getName().startsWith("rec_") && f.getName().endsWith(".wav") && f.length() > 44) {
                            log("Yarım kalan kayıt kurtarılıyor: " + f.getName());
                            enqueue(ctx.getApplicationContext(), f, null);
                        }
                    }
                } catch (Throwable ignored) {}
            }
        });
    }

    private static void acquireWake(Context ctx) {
        try {
            PowerManager pm = (PowerManager) ctx.getSystemService(Context.POWER_SERVICE);
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AramaKaydi:rec");
            wakeLock.setReferenceCounted(false);
            wakeLock.acquire(6 * 60 * 60 * 1000L);
        } catch (Throwable ignored) {}
    }

    private static void releaseWake() {
        try { if (wakeLock != null && wakeLock.isHeld()) wakeLock.release(); } catch (Throwable ignored) {}
        wakeLock = null;
    }
}
