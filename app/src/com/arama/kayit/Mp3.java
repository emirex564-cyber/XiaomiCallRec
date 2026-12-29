package com.arama.kayit;

import de.sciss.jump3r.mp3.BitStream;
import de.sciss.jump3r.mp3.GainAnalysis;
import de.sciss.jump3r.mp3.GetAudio;
import de.sciss.jump3r.mp3.ID3Tag;
import de.sciss.jump3r.mp3.Lame;
import de.sciss.jump3r.mp3.LameGlobalFlags;
import de.sciss.jump3r.mp3.MPEGMode;
import de.sciss.jump3r.mp3.Parse;
import de.sciss.jump3r.mp3.Presets;
import de.sciss.jump3r.mp3.Quantize;
import de.sciss.jump3r.mp3.QuantizePVT;
import de.sciss.jump3r.mp3.Reservoir;
import de.sciss.jump3r.mp3.Takehiro;
import de.sciss.jump3r.mp3.VBRTag;
import de.sciss.jump3r.mp3.VbrMode;
import de.sciss.jump3r.mp3.Version;
import de.sciss.jump3r.mpg.Common;
import de.sciss.jump3r.mpg.Interface;
import de.sciss.jump3r.mpg.MPGLib;

import java.io.File;
import java.io.FileOutputStream;
import java.io.RandomAccessFile;

/** PCM16 WAV -> MP3 using the pure-Java LAME port (jump3r), no native libs, no javax.sound. */
public final class Mp3 {

    /** @return duration in milliseconds */
    public static long encode(File wav, File mp3, int bitrateKbps) throws Exception {
        RandomAccessFile rf = new RandomAccessFile(wav, "r");
        int channels = 1, rate = 16000, bits = 16;
        long dataStart = 44, dataLen = Math.max(0, rf.length() - 44);
        try {
            byte[] h = new byte[12];
            rf.readFully(h);
            if (h[0] != 'R' || h[1] != 'I' || h[2] != 'F' || h[3] != 'F')
                throw new Exception("not a wav");
            rf.seek(12);
            while (rf.getFilePointer() + 8 <= rf.length()) {
                byte[] id = new byte[4];
                rf.readFully(id);
                byte[] sz = new byte[4];
                rf.readFully(sz);
                int size = (sz[0] & 0xFF) | ((sz[1] & 0xFF) << 8) | ((sz[2] & 0xFF) << 16) | ((sz[3] & 0xFF) << 24);
                String cid = new String(id, "US-ASCII");
                if (cid.equals("fmt ")) {
                    byte[] fmt = new byte[16];
                    rf.readFully(fmt);
                    channels = (fmt[2] & 0xFF) | ((fmt[3] & 0xFF) << 8);
                    rate = (fmt[4] & 0xFF) | ((fmt[5] & 0xFF) << 8) | ((fmt[6] & 0xFF) << 16) | ((fmt[7] & 0xFF) << 24);
                    bits = (fmt[14] & 0xFF) | ((fmt[15] & 0xFF) << 8);
                    if (size > 16) rf.seek(rf.getFilePointer() + (size - 16) + (size & 1));
                } else if (cid.equals("data")) {
                    dataStart = rf.getFilePointer();
                    dataLen = Math.min(size, rf.length() - dataStart);
                    break;
                } else {
                    rf.seek(rf.getFilePointer() + size + (size & 1));
                }
            }
            if (channels < 1) channels = 1;
            if (bits != 16) throw new Exception("unsupported wav bits " + bits);
            rf.seek(dataStart);

            Lame lame = new Lame();
            GainAnalysis ga = new GainAnalysis();
            BitStream bs = new BitStream();
            Presets p = new Presets();
            QuantizePVT qupvt = new QuantizePVT();
            Quantize qu = new Quantize();
            VBRTag vbr = new VBRTag();
            Version ver = new Version();
            ID3Tag id3 = new ID3Tag();
            Reservoir rv = new Reservoir();
            Takehiro tak = new Takehiro();
            Parse parse = new Parse();
            GetAudio gaud = new GetAudio();
            MPGLib mpg = new MPGLib();
            Interface intf = new Interface();
            Common common = new Common();
            lame.setModules(ga, bs, p, qupvt, qu, vbr, ver, id3, mpg);
            bs.setModules(ga, mpg, ver, vbr);
            id3.setModules(bs, ver);
            p.setModules(lame);
            qu.setModules(bs, rv, qupvt, tak);
            qupvt.setModules(tak, rv, lame.enc.psy);
            rv.setModules(bs);
            tak.setModules(qupvt);
            vbr.setModules(lame, bs, ver);
            gaud.setModules(parse, mpg);
            parse.setModules(ver, id3, p);
            mpg.setModules(intf, common);
            intf.setModules(vbr, common);
            LameGlobalFlags gf = lame.lame_init();
            gf.num_channels = channels;
            gf.in_samplerate = rate;
            gf.out_samplerate = rate;
            gf.brate = bitrateKbps;
            gf.mode = channels == 1 ? MPEGMode.MONO : MPEGMode.JOINT_STEREO;
            gf.quality = 5;
            gf.VBR = VbrMode.vbr_off;
            gf.bWriteVbrTag = false;
            gf.write_id3tag_automatic = false;
            int rc = lame.lame_init_params(gf);
            if (rc < 0) throw new Exception("lame_init_params rc=" + rc);

            final int frames = 1152 * 4;
            int[] left = new int[frames];
            int[] right = new int[frames];
            byte[] inBuf = new byte[frames * channels * 2];
            byte[] outBuf = new byte[frames * 5 / 4 + 8192];
            FileOutputStream os = new FileOutputStream(mp3);
            long totalFrames = 0;
            long remaining = dataLen;
            int frameBytes = channels * 2;
            int carry = 0;
            try {
                while (true) {
                    int space = inBuf.length - carry;
                    int got = 0;
                    if (remaining > 0 && space > 0) {
                        got = rf.read(inBuf, carry, (int) Math.min(space, remaining));
                        if (got > 0) remaining -= got;
                    }
                    int avail = carry + got;
                    int nframes = avail / frameBytes;
                    int used = avail % frameBytes;
                    if (nframes > 0) {
                        int pos = 0;
                        for (int i = 0; i < nframes; i++) {
                            int sL = (inBuf[pos] & 0xFF) | (inBuf[pos + 1] << 8);
                            pos += 2;
                            if (channels == 1) {
                                left[i] = sL << 16; // jump3r int API expects 32-bit PCM (16-bit sample left-aligned)
                                right[i] = sL << 16;
                            } else {
                                int sR = (inBuf[pos] & 0xFF) | (inBuf[pos + 1] << 8);
                                pos += 2;
                                left[i] = sL << 16;
                                right[i] = sR << 16;
                            }
                        }
                        totalFrames += nframes;
                        int n = lame.lame_encode_buffer_int(gf, left, right, nframes, outBuf, 0, outBuf.length);
                        if (n < 0) throw new Exception("lame_encode rc=" + n);
                        if (n > 0) os.write(outBuf, 0, n);
                    }
                    if (used > 0) System.arraycopy(inBuf, nframes * frameBytes, inBuf, 0, used);
                    carry = used;
                    if (got <= 0 && nframes == 0) break;
                }
                int n = lame.lame_encode_flush(gf, outBuf, 0, outBuf.length);
                if (n > 0) os.write(outBuf, 0, n);
                os.flush();
            } finally {
                try { os.close(); } catch (Throwable ignored) {}
                try { lame.lame_close(gf); } catch (Throwable ignored) {}
            }
            return totalFrames * 1000L / Math.max(1, rate);
        } finally {
            try { rf.close(); } catch (Throwable ignored) {}
        }
    }
}
