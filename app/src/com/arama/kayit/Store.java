package com.arama.kayit;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.CallLog;
import android.provider.ContactsContract;
import android.provider.MediaStore;

import java.io.File;
import java.io.FileInputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Naming, contact lookup and MediaStore output. */
public final class Store {

    public static final String FOLDER = "CallRecorder";

    public static String relPath() {
        if (Build.VERSION.SDK_INT >= 31) return Environment.DIRECTORY_RECORDINGS + "/" + FOLDER + "/";
        return Environment.DIRECTORY_MUSIC + "/" + FOLDER + "/";
    }

    public static String publicPath() {
        return "/storage/emulated/0/" + relPath();
    }

    public static String cleanName(String s) {
        if (s == null) return "";
        String t = s.replaceAll("[\\\\/:*?\"<>|\\r\\n\\t]", " ");
        t = t.replaceAll("\\s+", " ").trim();
        while (t.startsWith(".")) t = t.substring(1).trim();
        if (t.length() > 70) t = t.substring(0, 70).trim();
        return t;
    }

    /** Contact name for a raw phone number, or null. */
    public static String contactName(Context ctx, String number) {
        if (number == null || number.trim().isEmpty()) return null;
        try {
            Uri uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number.trim()));
            Cursor c = ctx.getContentResolver().query(uri, new String[]{ContactsContract.PhoneLookup.DISPLAY_NAME}, null, null, null);
            if (c != null) {
                try {
                    if (c.moveToFirst()) {
                        String n = c.getString(0);
                        if (n != null && !n.trim().isEmpty()) return n.trim();
                    }
                } finally { c.close(); }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    /** Latest CallLog entry if it is recent enough (< maxAgeMin minutes old). Returns {number, cachedName} or null. */
    public static String[] latestCallLog(Context ctx, long maxAgeMin) {
        try {
            Cursor c = ctx.getContentResolver().query(CallLog.Calls.CONTENT_URI,
                    new String[]{CallLog.Calls.NUMBER, CallLog.Calls.CACHED_NAME, CallLog.Calls.DATE},
                    null, null, CallLog.Calls.DATE + " DESC");
            if (c != null) {
                try {
                    if (c.moveToFirst()) {
                        long d = c.getLong(2);
                        if (System.currentTimeMillis() - d <= maxAgeMin * 60_000L) {
                            return new String[]{c.getString(0), c.getString(1)};
                        }
                    }
                } finally { c.close(); }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    /**
     * Best caller label right now: CallLog (CACHED_NAME) -> Contacts -> raw number -> "Bilinmeyen Numara".
     */
    public static String resolveCallerName(Context ctx, String fallbackNumber) {
        String number = null, name = null;
        String[] log = latestCallLog(ctx, 30);
        if (log != null) {
            number = log[0];
            if (log[1] != null && !log[1].trim().isEmpty()) name = log[1].trim();
        }
        if ((number == null || number.trim().isEmpty()) && fallbackNumber != null && !fallbackNumber.trim().isEmpty())
            number = fallbackNumber.trim();
        if (name == null && number != null) {
            String cn = contactName(ctx, number);
            if (cn != null) name = cn;
        }
        if (name != null) {
            String c = cleanName(name);
            if (!c.isEmpty()) return c;
        }
        if (number != null) {
            String c = cleanName(number);
            if (!c.isEmpty()) return c;
        }
        return "Bilinmeyen Numara";
    }

    private static boolean exists(ContentResolver cr, String rel, String display) {
        try {
            Cursor c = cr.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, new String[]{MediaStore.MediaColumns._ID},
                    MediaStore.MediaColumns.RELATIVE_PATH + "=? AND " + MediaStore.MediaColumns.DISPLAY_NAME + "=?",
                    new String[]{rel, display}, null);
            if (c != null) {
                try { return c.moveToFirst(); } finally { c.close(); }
            }
        } catch (Throwable ignored) {}
        return false;
    }

    public static String uniqueName(ContentResolver cr, String rel, String base) {
        String candidate = base + ".mp3";
        if (!exists(cr, rel, candidate)) return candidate;
        for (int i = 2; i < 500; i++) {
            candidate = base + " (" + i + ").mp3";
            if (!exists(cr, rel, candidate)) return candidate;
        }
        return base + " " + System.currentTimeMillis() + ".mp3";
    }

    /** Insert mp3 file into MediaStore folder. Returns the final display name. */
    public static String publish(Context ctx, File mp3, String baseName, long durationMs) throws Exception {
        ContentResolver cr = ctx.getContentResolver();
        String base = cleanName(baseName);
        if (base.isEmpty()) base = "Bilinmeyen Numara";
        String[] paths = Build.VERSION.SDK_INT >= 31
                ? new String[]{Environment.DIRECTORY_RECORDINGS + "/" + FOLDER + "/", Environment.DIRECTORY_MUSIC + "/" + FOLDER + "/"}
                : new String[]{Environment.DIRECTORY_MUSIC + "/" + FOLDER + "/"};
        Exception last = null;
        for (String rel : paths) {
            Uri collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;
            String display = uniqueName(cr, rel, base);
            ContentValues v = new ContentValues();
            v.put(MediaStore.MediaColumns.DISPLAY_NAME, display);
            v.put(MediaStore.MediaColumns.MIME_TYPE, "audio/mpeg");
            v.put(MediaStore.MediaColumns.RELATIVE_PATH, rel);
            v.put(MediaStore.MediaColumns.IS_PENDING, 1);
            v.put(MediaStore.Audio.Media.TITLE, display.substring(0, display.length() - 4));
            v.put(MediaStore.Audio.Media.ALBUM, "Arama Kayıtları");
            if (durationMs > 0) v.put(MediaStore.Audio.Media.DURATION, durationMs);
            Uri item = null;
            OutputStream os = null;
            try {
                item = cr.insert(collection, v);
                if (item == null) throw new Exception("insert returned null");
                os = cr.openOutputStream(item);
                if (os == null) throw new Exception("openOutputStream null");
                FileInputStream in = new FileInputStream(mp3);
                try {
                    byte[] buf = new byte[65536];
                    int n;
                    while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
                } finally { in.close(); }
                os.close();
                os = null;
                ContentValues done = new ContentValues();
                done.put(MediaStore.MediaColumns.IS_PENDING, 0);
                cr.update(item, done, null, null);
                return display;
            } catch (Exception e) {
                last = e;
                try { if (os != null) os.close(); } catch (Throwable ignored) {}
                try { if (item != null) cr.delete(item, null, null); } catch (Throwable ignored) {}
            }
        }
        throw last != null ? last : new Exception("publish failed");
    }

    /** Fallback: publish any audio file (e.g. wav) into the folder. */
    public static String publishRaw(Context ctx, File file, String baseName, long durationMs) throws Exception {
        ContentResolver cr = ctx.getContentResolver();
        String base = cleanName(baseName);
        if (base.isEmpty()) base = "Bilinmeyen Numara";
        String rel = relPath();
        String display = base + ".wav";
        if (exists(cr, rel, display)) display = base + " " + System.currentTimeMillis() + ".wav";
        ContentValues v = new ContentValues();
        v.put(MediaStore.MediaColumns.DISPLAY_NAME, display);
        v.put(MediaStore.MediaColumns.MIME_TYPE, "audio/x-wav");
        v.put(MediaStore.MediaColumns.RELATIVE_PATH, rel);
        v.put(MediaStore.MediaColumns.IS_PENDING, 1);
        Uri item = cr.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, v);
        if (item == null) throw new Exception("insert null");
        OutputStream os = cr.openOutputStream(item);
        FileInputStream in = new FileInputStream(file);
        byte[] buf = new byte[65536];
        int n;
        while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
        in.close();
        os.close();
        ContentValues done = new ContentValues();
        done.put(MediaStore.MediaColumns.IS_PENDING, 0);
        cr.update(item, done, null, null);
        return display;
    }

    public static class Rec {
        public long id;
        public Uri uri;
        public String name;
        public long durationMs;
        public long size;
        public long dateAddedSec;
    }

    public static List<Rec> list(Context ctx) {
        List<Rec> out = new ArrayList<>();
        try {
            ContentResolver cr = ctx.getContentResolver();
            String[] rels = new String[]{Environment.DIRECTORY_RECORDINGS + "/" + FOLDER + "/", Environment.DIRECTORY_MUSIC + "/" + FOLDER + "/"};
            String sel = MediaStore.MediaColumns.RELATIVE_PATH + "=? OR " + MediaStore.MediaColumns.RELATIVE_PATH + "=?";
            String[] args = new String[]{rels[0], rels[1]};
            Cursor c = cr.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    new String[]{MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME,
                            MediaStore.Audio.Media.DURATION, MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.DATE_ADDED},
                    sel, args, MediaStore.MediaColumns.DATE_ADDED + " DESC");
            if (c != null) {
                try {
                    while (c.moveToNext()) {
                        Rec r = new Rec();
                        r.id = c.getLong(0);
                        r.uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, r.id);
                        r.name = c.getString(1);
                        r.durationMs = c.isNull(2) ? 0 : c.getLong(2);
                        r.size = c.isNull(3) ? 0 : c.getLong(3);
                        r.dateAddedSec = c.isNull(4) ? 0 : c.getLong(4);
                        if (r.name != null) out.add(r);
                    }
                } finally { c.close(); }
            }
        } catch (Throwable ignored) {}
        return out;
    }

    public static void delete(Context ctx, Uri uri) {
        try { ctx.getContentResolver().delete(uri, null, null); } catch (Throwable ignored) {}
    }

    public static String fmtDuration(long ms) {
        long s = ms / 1000;
        return String.format(Locale.US, "%d:%02d", s / 60, s % 60);
    }

    public static String fmtDate(long sec) {
        return new SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault()).format(new Date(sec * 1000L));
    }

    public static String fmtSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format(Locale.US, "%.0f KB", bytes / 1024.0);
        return String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0));
    }
}
