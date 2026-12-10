package com.example.videoscreens.client;

import net.minecraft.world.phys.Vec3;
import org.apache.logging.log4j.LogManager;
import org.lwjgl.openal.AL10;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;

/**
 * Позиционный звук: один OpenAL-источник в точке экрана (моно 44.1 кГц, 16 бит).
 * Каждый кусок звука несёт метку времени (pts), поэтому звук догоняет общий «таймлайн» экрана
 * и можно измерить рассинхрон. Громкость по расстоянию считаем сами (rolloff=0).
 * Вызывать только из главного потока клиента.
 */
public class ScreenAudio {
    public record Chunk(byte[] data, long ptsMs) {
    }

    private static final int BUFFERS = 10;
    private static final int RATE = 44100;

    private int source = -1;
    private final ArrayDeque<Integer> free = new ArrayDeque<>();
    private final ArrayDeque<Long> queuedPts = new ArrayDeque<>();
    private final List<Integer> all = new ArrayList<>();
    private boolean failed;
    private boolean playingNow;

    private void init() {
        source = AL10.alGenSources();
        AL10.alSourcef(source, AL10.AL_ROLLOFF_FACTOR, 0f);
        AL10.alSourcei(source, AL10.AL_SOURCE_RELATIVE, AL10.AL_FALSE);
        for (int i = 0; i < BUFFERS; i++) {
            int b = AL10.alGenBuffers();
            all.add(b);
            free.add(b);
        }
    }

    public boolean isPlaying() {
        return playingNow;
    }

    public void update(Queue<Chunk> chunks, Vec3 pos, float gain, long timelineMs) {
        if (failed) return;
        try {
            if (source == -1) init();
            AL10.alSource3f(source, AL10.AL_POSITION, (float) pos.x, (float) pos.y, (float) pos.z);
            AL10.alSourcef(source, AL10.AL_GAIN, Math.max(0f, Math.min(1f, gain)));

            int processed = AL10.alGetSourcei(source, AL10.AL_BUFFERS_PROCESSED);
            while (processed-- > 0) {
                free.add(AL10.alSourceUnqueueBuffers(source));
                queuedPts.poll();
            }

            if (chunks != null) {
                Chunk c;
                while (!free.isEmpty() && (c = chunks.poll()) != null) {
                    // звук ещё не играет и этот кусок уже «прошёл» — пропускаем, чтобы догнать общее время
                    if (queuedPts.isEmpty() && c.ptsMs() < timelineMs - 50) continue;
                    int b = free.poll();
                    ByteBuffer bb = MemoryUtil.memAlloc(c.data().length);
                    bb.put(c.data());
                    bb.flip();
                    AL10.alBufferData(b, AL10.AL_FORMAT_MONO16, bb, RATE);
                    MemoryUtil.memFree(bb);
                    AL10.alSourceQueueBuffers(source, b);
                    queuedPts.add(c.ptsMs());
                }
            }
            int state = AL10.alGetSourcei(source, AL10.AL_SOURCE_STATE);
            if (state != AL10.AL_PLAYING && queuedPts.size() >= 3) {
                AL10.alSourcePlay(source);
                state = AL10.AL_PLAYING;
            }
            playingNow = state == AL10.AL_PLAYING;
        } catch (Throwable t) {
            failed = true;
            LogManager.getLogger("VideoScreens").error("OpenAL error", t);
        }
    }

    /** Насколько звук опережает (+) или отстаёт (-) от таймлайна, мс. MIN_VALUE — неизвестно. */
    public long drift(long timelineMs) {
        if (failed || source == -1 || !playingNow || queuedPts.isEmpty()) return Long.MIN_VALUE;
        try {
            long cur = queuedPts.peek() + (long) (AL10.alGetSourcef(source, AL10.AL_SEC_OFFSET) * 1000);
            return cur - timelineMs;
        } catch (Throwable t) {
            return Long.MIN_VALUE;
        }
    }

    public void flush() {
        if (source == -1 || failed) return;
        try {
            AL10.alSourceStop(source);
            int q = AL10.alGetSourcei(source, AL10.AL_BUFFERS_QUEUED);
            while (q-- > 0) free.add(AL10.alSourceUnqueueBuffers(source));
            queuedPts.clear();
            playingNow = false;
        } catch (Throwable t) {
            failed = true;
        }
    }

    public void dispose() {
        if (source == -1) return;
        try {
            AL10.alSourceStop(source);
            AL10.alSourcei(source, AL10.AL_BUFFER, 0);
            AL10.alDeleteSources(source);
            for (int b : all) AL10.alDeleteBuffers(b);
        } catch (Throwable ignored) {
        }
        source = -1;
        all.clear();
        free.clear();
        queuedPts.clear();
    }
}
