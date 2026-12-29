package com.arama.kayit;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.media.AudioManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.telephony.PhoneStateListener;
import android.telephony.TelephonyCallback;
import android.telephony.TelephonyManager;

/** Always-on foreground service: watches call state (telephony callback + phone-state broadcast + audio-mode poller) and records calls. */
public class CallWatcherService extends Service {
    public static final String CH = "callrec";
    public static final int NID = 1101;
    public static volatile boolean running = false;
    private static volatile CallWatcherService inst;

    private TelephonyCallback telephonyCallback;
    private PhoneStateListener phoneStateListener;
    private BroadcastReceiver phoneRx;
    private Thread poller;
    private volatile boolean pollerRun = true;
    private volatile boolean callActive = false;
    private volatile long lastActiveTs = 0;
    private volatile String pendingNumber = null;
    private volatile String pendingName = null;
    private volatile long lastStartTry = 0;
    private volatile long suppressUntil = 0;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final Runnable restart = new Runnable() {
        public void run() {
            if (!CallWatcherService.running) {
                try { startForegroundService(new Intent(CallWatcherService.this, CallWatcherService.class)); } catch (Throwable ignored) {}
            }
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        Engine.init(this);
        running = true;
        inst = this;
        createChannel();
        goForeground();
        registerListeners();
        startPoller();
        Engine.recover(this);
        Engine.log("Servis başladı ✓");
    }

    private void goForeground() {
        Notification n = buildNotif();
        try {
            if (Build.VERSION.SDK_INT >= 34)
                startForeground(NID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            else startForeground(NID, n);
        } catch (Throwable t) {
            try { startForeground(NID, n); } catch (Throwable ignored) {}
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        running = true;
        inst = this;
        return START_STICKY;
    }

    private void createChannel() {
        try {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm.getNotificationChannel(CH) == null) {
                NotificationChannel c = new NotificationChannel(CH, "Arama Kaydı", NotificationManager.IMPORTANCE_LOW);
                c.setDescription("Aktif arama kaydedici");
                c.setShowBadge(false);
                c.enableVibration(false);
                c.setSound(null, null);
                nm.createNotificationChannel(c);
            }
        } catch (Throwable ignored) {}
    }

    private Notification buildNotif() {
        Intent i = new Intent(this, MainActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(this, 0, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        String title, text;
        if (Engine.recording) {
            title = "● Kaydediliyor: " + (Engine.recName.isEmpty() ? "Arama" : Engine.recName);
            text = "İki yön kayıt · " + Store.fmtDuration(System.currentTimeMillis() - Engine.recStart);
        } else if (pendingName != null && callActive) {
            title = "Çalıyor: " + pendingName;
            text = "Yanıtlanınca kayıt otomatik başlar";
        } else {
            title = "Arama Kaydı · Aktif";
            text = "Tüm aramalar otomatik kaydedilecek";
        }
        Notification.Builder b = new Notification.Builder(this, CH)
                .setSmallIcon(R.drawable.ic_notif)
                .setContentTitle(title)
                .setContentText(text)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setCategory(Notification.CATEGORY_SERVICE)
                .setContentIntent(pi);
        if (Build.VERSION.SDK_INT >= 31) b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        return b.build();
    }

    /** Called by Engine right after a recording actually started (so we can cancel if the call already ended). */
    public static void onRecordingStarted(Context ctx) {
        CallWatcherService s = inst;
        if (s != null && !s.callActive && !Engine.manualTesting) {
            Engine.log("Arama başlamadan bitti → kayıt iptal edildi");
            Engine.stop(ctx);
        }
        notifyUpdate(ctx);
    }

    public static void notifyUpdate(Context ctx) {
        try {
            CallWatcherService s = inst;
            if (s == null || !running) return;
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            nm.notify(NID, s.buildNotif());
        } catch (Throwable ignored) {}
    }

    /** Periodic 1s tick so the elapsed timer in the notification stays live while recording. */
    private final Runnable tick = new Runnable() {
        public void run() {
            if (Engine.recording) notifyUpdate(CallWatcherService.this);
            h.postDelayed(this, 1000);
        }
    };

    static class Cb31 extends TelephonyCallback implements TelephonyCallback.CallStateListener {
        private final CallWatcherService s;
        Cb31(CallWatcherService s) { this.s = s; }
        @Override
        public void onCallStateChanged(int state) {
            s.handleState(state, null);
        }
    }

    private void registerListeners() {
        try {
            TelephonyManager tm = (TelephonyManager) getSystemService(TELEPHONY_SERVICE);
            if (Build.VERSION.SDK_INT >= 31) {
                telephonyCallback = new Cb31(this);
                tm.registerTelephonyCallback(getMainExecutor(), telephonyCallback);
            } else {
                phoneStateListener = new PhoneStateListener() {
                    @Override
                    public void onCallStateChanged(int state, String phoneNumber) {
                        handleState(state, phoneNumber);
                    }
                };
                tm.listen(phoneStateListener, PhoneStateListener.LISTEN_CALL_STATE);
            }
        } catch (Throwable t) {
            Engine.log("Telefon dinleyici hatası: " + t);
        }
        try {
            phoneRx = new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    if (intent == null) return;
                    String st = intent.getStringExtra(TelephonyManager.EXTRA_STATE);
                    String num = intent.getStringExtra(TelephonyManager.EXTRA_INCOMING_NUMBER);
                    if (TelephonyManager.EXTRA_STATE_RINGING.equals(st))
                        handleState(TelephonyManager.CALL_STATE_RINGING, num);
                    else if (TelephonyManager.EXTRA_STATE_OFFHOOK.equals(st))
                        handleState(TelephonyManager.CALL_STATE_OFFHOOK, num);
                    else if (TelephonyManager.EXTRA_STATE_IDLE.equals(st))
                        handleState(TelephonyManager.CALL_STATE_IDLE, null);
                }
            };
            IntentFilter f = new IntentFilter(TelephonyManager.ACTION_PHONE_STATE_CHANGED);
            f.setPriority(1000);
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(phoneRx, f, Context.RECEIVER_EXPORTED);
            else registerReceiver(phoneRx, f);
        } catch (Throwable t) {
            Engine.log("PHONE_STATE alıcı hatası: " + t);
        }
    }

    private void startPoller() {
        poller = new Thread(new Runnable() {
            public void run() {
                AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
                while (pollerRun) {
                    try {
                        int mode = am.getMode();
                        boolean active = mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION;
                        long now = System.currentTimeMillis();
                        if (active) {
                            lastActiveTs = now;
                            if (now < suppressUntil) {
                                // just after a finished call: ignore the trailing audio-mode flap
                            } else if (!callActive) {
                                callActive = true;
                                maybeStart();
                            } else if (!Engine.recording && !Engine.starting && now - lastStartTry > 4000) {
                                maybeStart();
                            }
                        } else {
                            if (callActive && now - lastActiveTs > 1500) {
                                // call finished (audio mode left call)
                                callActive = false;
                                pendingNumber = null;
                                pendingName = null;
                                notifyUpdate(getApplicationContext());
                            }
                            if (Engine.recording && !Engine.manualTesting && now - lastActiveTs > 2500) {
                                Engine.log("Arama bitti (mod) → kayıt kapatılıyor");
                                suppressUntil = now + 3000;
                                Engine.stop(getApplicationContext());
                            }
                        }
                    } catch (Throwable ignored) {}
                    try { Thread.sleep(600); } catch (InterruptedException e) { break; }
                }
            }
        }, "mode-poller");
        poller.setDaemon(true);
        poller.start();
        h.postDelayed(tick, 1000);
    }

    private void handleState(int state, String number) {
        try {
            if (state == TelephonyManager.CALL_STATE_RINGING) {
                if (number != null && !number.trim().isEmpty()) pendingNumber = number.trim();
                callActive = true;
                final String num = pendingNumber;
                notifyUpdate(this);
                if (num != null) {
                    new Thread(new Runnable() {
                        public void run() {
                            String n = Store.contactName(getApplicationContext(), num);
                            if (n != null) {
                                pendingName = Store.cleanName(n);
                                notifyUpdate(getApplicationContext());
                            }
                        }
                    }).start();
                }
            } else if (state == TelephonyManager.CALL_STATE_OFFHOOK) {
                callActive = true;
                lastActiveTs = System.currentTimeMillis();
                suppressUntil = 0;
                maybeStart();
            } else if (state == TelephonyManager.CALL_STATE_IDLE) {
                if (callActive || Engine.recording) {
                    callActive = false;
                    if (Engine.recording && !Engine.manualTesting) {
                        Engine.log("Arama bitti → kayıt kapatılıyor");
                        Engine.stop(getApplicationContext());
                    }
                    suppressUntil = System.currentTimeMillis() + 3000;
                }
                pendingNumber = null;
                pendingName = null;
                notifyUpdate(this);
            }
        } catch (Throwable t) {
            Engine.log("Durum hatası: " + t);
        }
    }

    private void maybeStart() {
        SharedPreferences sp = Engine.prefs(this);
        if (!sp.getBoolean("enabled", true)) return;
        if (Engine.recording || Engine.starting) return;
        long now = System.currentTimeMillis();
        if (now - lastStartTry < 2500) return;
        lastStartTry = now;
        String hint = pendingName != null ? pendingName : pendingNumber;
        Engine.start(getApplicationContext(), pendingNumber != null ? pendingNumber : hint);
        notifyUpdate(this);
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        super.onTaskRemoved(rootIntent);
        try { startForegroundService(new Intent(this, CallWatcherService.class)); } catch (Throwable ignored) {}
    }

    @Override
    public void onDestroy() {
        running = false;
        inst = null;
        pollerRun = false;
        h.removeCallbacksAndMessages(null);
        try { if (poller != null) poller.interrupt(); } catch (Throwable ignored) {}
        try {
            if (phoneRx != null) unregisterReceiver(phoneRx);
        } catch (Throwable ignored) {}
        try {
            if (Build.VERSION.SDK_INT >= 31 && telephonyCallback != null) {
                TelephonyManager tm = (TelephonyManager) getSystemService(TELEPHONY_SERVICE);
                tm.unregisterTelephonyCallback(telephonyCallback);
            } else if (phoneStateListener != null) {
                TelephonyManager tm = (TelephonyManager) getSystemService(TELEPHONY_SERVICE);
                tm.listen(phoneStateListener, PhoneStateListener.LISTEN_NONE);
            }
        } catch (Throwable ignored) {}
        if (Engine.recording) Engine.stop(getApplicationContext());
        boolean enabled = true;
        try { enabled = Engine.prefs(this).getBoolean("enabled", true); } catch (Throwable ignored) {}
        if (enabled) {
            Engine.log("Servis yeniden başlatma planlandı");
            h.postDelayed(restart, 1200);
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
