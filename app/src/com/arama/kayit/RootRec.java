package com.arama.kayit;

import android.media.AudioFormat;
import android.media.AudioRecord;
import android.os.Process;

import java.io.RandomAccessFile;

/**
 * Root helper. Started by: su -c "CLASSPATH='<base.apk>' app_process /system/bin com.arama.kayit.RootRec <wav> <source> <rate>"
 * Runs as uid 0, so MediaRecorder.AudioSource.VOICE_CALL is allowed and captures both sides
 * (downlink + uplink) with no announcement. Records PCM16 mono into a WAV file.
 * Stops when stdin is closed (app closed the pipe) or on SIGTERM.
 */
public class RootRec {
    private static volatile boolean stop = false;

    public static void main(String[] args) {
        try {
            if (args.length < 3) {
                System.out.println("ERR args");
                System.exit(2);
            }
            String path = args[0];
            int source = Integer.parseInt(args[1]);
            int rate = Integer.parseInt(args[2]);
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO);

            int minBuf = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            if (minBuf <= 0) {
                System.out.println("ERR minbuf " + minBuf);
                System.exit(3);
            }
            int bufSize = Math.max(minBuf * 2, rate / 5); // ~200ms
            AudioRecord ar = null;
            try {
                ar = new AudioRecord(source, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufSize);
            } catch (Throwable t) {
                System.out.println("ERR ctor " + t);
                System.exit(4);
            }
            if (ar.getState() != AudioRecord.STATE_INITIALIZED) {
                System.out.println("ERR state " + ar.getState());
                try { ar.release(); } catch (Throwable ignored) {}
                System.exit(5);
            }

            final AudioRecord rec = ar;
            Thread in = new Thread(new Runnable() {
                public void run() {
                    try {
                        while (!stop) {
                            int c = System.in.read();
                            if (c < 0) { stop = true; break; }
                            if (c == 's' || c == 'S') stop = true;
                        }
                    } catch (Throwable ignored) { stop = true; }
                }
            });
            in.setDaemon(true);
            in.start();

            try {
                Runtime.getRuntime().addShutdownHook(new Thread(new Runnable() {
                    public void run() { stop = true; }
                }));
            } catch (Throwable ignored) {}

            RandomAccessFile raf = new RandomAccessFile(path, "rw");
            raf.setLength(0);
            Wav.writeHeader(raf, 0, rate, 1);

            rec.startRecording();
            System.out.println("OK " + rate + " " + source);
            System.out.flush();

            byte[] buf = new byte[bufSize];
            long total = 0, lastHdr = 0;
            int errors = 0;
            while (!stop) {
                int n = rec.read(buf, 0, buf.length);
                if (n > 0) {
                    raf.write(buf, 0, n);
                    total += n;
                    errors = 0;
                    if (total - lastHdr > (long) rate * 2 * 15) { // refresh header every ~15s so a crash leaves a playable file
                        lastHdr = total;
                        Wav.writeHeader(raf, total, rate, 1);
                        raf.seek(44 + total);
                    }
                } else if (n < 0) {
                    errors++;
                    if (errors > 200) break;
                    try { Thread.sleep(10); } catch (InterruptedException ignored) {}
                }
            }
            try { rec.stop(); } catch (Throwable ignored) {}
            try { rec.release(); } catch (Throwable ignored) {}
            Wav.writeHeader(raf, total, rate, 1);
            raf.close();
            try { android.system.Os.chmod(path, 0666); } catch (Throwable t) {
                try { new java.io.File(path).setReadable(true, false); } catch (Throwable ignored) {}
            }
            System.out.println("DONE " + total);
            System.out.flush();
            System.exit(0);
        } catch (Throwable t) {
            System.out.println("ERR " + t);
            t.printStackTrace(System.out);
            System.out.flush();
            System.exit(9);
        }
    }
}
