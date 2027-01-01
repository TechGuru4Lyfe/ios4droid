package com.techguru.ios4droid;

import android.media.*;
import java.io.*;

/** The emulator writes its sound (a WAV stream) into a pipe; this plays it. */
final class Sound extends Thread {
    private final File pipe;
    volatile boolean done;
    Sound(File pipe) { super("sound"); this.pipe = pipe; setDaemon(true); }

    @Override public void run() {
        AudioTrack t = null;
        try (InputStream in = new FileInputStream(pipe)) {
            int min = AudioTrack.getMinBufferSize(44100, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT), size = Math.max(min, 44100 * 4 / 5);
            t = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                .setAudioFormat(new AudioFormat.Builder().setSampleRate(44100).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
                .setBufferSizeInBytes(size).build();
            t.play();
            int skip = 44, have = 0;
            byte[] b = new byte[4096];
            for (int n; !done && (n = in.read(b, have, b.length - have)) > 0; ) {
                have += n;
                int from = Math.min(skip, have);
                skip -= from;
                int len = (have - from) & ~3;
                if (len > 0) t.write(b, from, len, AudioTrack.WRITE_NON_BLOCKING);   // behind: drop it, never hold the emulator up
                int rest = have - from - len;
                System.arraycopy(b, from + len, b, 0, rest);
                have = rest;
            }
        } catch (IOException | RuntimeException e) { /* no sound */ }
        finally { if (t != null) t.release(); }
    }
}
