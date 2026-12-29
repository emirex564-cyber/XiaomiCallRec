package com.arama.kayit;

import android.media.AudioFormat;
import android.media.AudioRecord;

import java.io.File;
import java.io.RandomAccessFile;

/** In-app fallback recorder (no root helper needed; subject to normal Android capture rules). */
public class AppRec {
    private volatile boolean stop = false;
    private volatile boolean ok = false;
    private Thread thread;
    private String lastError = "";

    public String lastError() { return lastError; }

    public boolean start(final File wav, final int source, final int rate) {
        final java.util.concurrent.CountDownLatch latch = new java.util.concurrent.CountDownLatch(1);
        thread = new Thread(new Runnable() {
            public void run() {
                AudioRecord rec = null;
                try {
                    android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO);
                    int minBuf = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
                    if (minBuf <= 0) { lastError = "minbuf " + minBuf; latch.countDown(); return; }
                    int bufSize = Math.max(minBuf * 2, rate / 5);
                    rec = new AudioRecord(source, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufSize);
                    if (rec.getState() != AudioRecord.STATE_INITIALIZED) { lastError = "state " + rec.getState(); latch.countDown(); return; }
                    RandomAccessFile raf = new RandomAccessFile(wav, "rw");
                    raf.setLength(0);
                    Wav.writeHeader(raf, 0, rate, 1);
                    rec.startRecording();
                    ok = true;
                    latch.countDown();
                    byte[] buf = new byte[bufSize];
                    long total = 0, lastHdr = 0;
                    int errors = 0;
                    while (!stop) {
                        int n = rec.read(buf, 0, buf.length);
                        if (n > 0) {
                            raf.write(buf, 0, n);
                            total += n;
                            errors = 0;
                            if (total - lastHdr > (long) rate * 2 * 15) {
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
                    Wav.writeHeader(raf, total, rate, 1);
                    raf.close();
                } catch (Throwable t) {
                    lastError = String.valueOf(t);
                    if (!ok) latch.countDown();
                } finally {
                    if (rec != null) { try { rec.release(); } catch (Throwable ignored) {} }
                    latch.countDown();
                }
            }
        }, "apprec");
        thread.start();
        try { latch.await(4, java.util.concurrent.TimeUnit.SECONDS); } catch (InterruptedException ignored) {}
        return ok;
    }

    public void stopAndJoin() {
        stop = true;
        if (thread != null) {
            try { thread.join(2500); } catch (InterruptedException ignored) {}
        }
    }
}
