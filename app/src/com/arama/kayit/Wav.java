package com.arama.kayit;

import java.io.IOException;
import java.io.RandomAccessFile;

/** Minimal PCM16 WAV writer helpers shared by the root helper and the in-app recorder. */
public final class Wav {
    public static void writeHeader(RandomAccessFile f, long dataLen, int rate, int ch) throws IOException {
        long byteRate = (long) rate * ch * 2L;
        f.seek(0);
        f.writeBytes("RIFF");
        writeIntLE(f, (int) (36 + dataLen));
        f.writeBytes("WAVE");
        f.writeBytes("fmt ");
        writeIntLE(f, 16);
        writeShortLE(f, 1);
        writeShortLE(f, ch);
        writeIntLE(f, rate);
        writeIntLE(f, (int) byteRate);
        writeShortLE(f, ch * 2);
        writeShortLE(f, 16);
        f.writeBytes("data");
        writeIntLE(f, (int) dataLen);
    }

    public static void writeIntLE(RandomAccessFile f, int v) throws IOException {
        f.write(v & 0xFF);
        f.write((v >>> 8) & 0xFF);
        f.write((v >>> 16) & 0xFF);
        f.write((v >>> 24) & 0xFF);
    }

    public static void writeShortLE(RandomAccessFile f, int v) throws IOException {
        f.write(v & 0xFF);
        f.write((v >>> 8) & 0xFF);
    }
}
