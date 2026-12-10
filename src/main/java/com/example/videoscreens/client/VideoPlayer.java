package com.example.videoscreens.client;

import com.example.videoscreens.VideoScreensMod;
import com.example.videoscreens.block.ScreenBlockEntity;
import com.example.videoscreens.block.ScreenGroup;
import com.example.videoscreens.net.DurationPacket;
import com.example.videoscreens.net.Network;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.TextComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;
import org.apache.logging.log4j.LogManager;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Клиентский плеер одного (объединённого) экрана: ffmpeg -> текстура + OpenAL.
 * Видео и звук привязаны к общему таймлайну (be.currentPos(), он же у сервера и других игроков):
 * кадры, которые опоздали, пропускаются; звук догоняет; при большом рассинхроне сессия перезапускается.
 */
public class VideoPlayer {
    private static int COUNTER = 0;
    private static final int FPS = 30;
    private static final int CHUNK_MS = 100;

    final ScreenBlockEntity be;
    private VideoTexture tex;
    private ResourceLocation texLoc;
    private Session session;
    private ScreenAudio audio;
    private int appliedVersion = -1, appliedW = -1, appliedH = -1;
    private boolean reported;
    private int badTicks;
    private long lastResync;

    public VideoPlayer(ScreenBlockEntity be) {
        this.be = be;
    }

    public ResourceLocation texture() {
        return texLoc;
    }

    static int[] size(int w, int h) {
        int s = Math.min(360, 1024 / Math.max(w, h));
        return new int[]{Math.max((w * s) & ~1, 64), Math.max((h * s) & ~1, 64)};
    }

    public void tick(Minecraft mc, Vec3 cam, Vec3 center, ScreenGroup g) {
        int[] sz = size(g.w(), g.h());
        if (appliedVersion != be.version || appliedW != sz[0] || appliedH != sz[1]) {
            appliedVersion = be.version;
            appliedW = sz[0];
            appliedH = sz[1];
            startSession(sz[0], sz[1]);
        }
        if (audio != null) {
            double dist = cam.distanceTo(center);
            double range = 24 + 8 * Math.max(g.w(), g.h());
            double att = dist <= 4 ? 1 : Math.max(0, 1 - (dist - 4) / (range - 4));
            float gain = (float) (be.volume * att * mc.options.getSoundSourceVolume(SoundSource.RECORDS));
            long timeline = be.currentPos();
            audio.update(session != null ? session.audio : null, center, gain, timeline);
            watchdog(timeline);
        }
    }

    private void watchdog(long timeline) {
        if (session == null || !session.play || !be.playing) {
            badTicks = 0;
            return;
        }
        long now = System.currentTimeMillis();
        boolean needResync = false;
        long d = audio.drift(timeline);
        if (d != Long.MIN_VALUE && Math.abs(d) > 600) {
            if (++badTicks >= 4) needResync = true;
        } else badTicks = 0;
        // звук так и не заиграл (упал ffmpeg / оборвалась сеть)
        boolean atEnd = be.duration > 0 && timeline >= be.duration - 1000;
        if (!audio.isPlaying() && !atEnd && now - session.createdAt > 15000) needResync = true;

        if (needResync && now - lastResync > 15000) {
            lastResync = now;
            badTicks = 0;
            startSession(appliedW, appliedH);
        }
    }

    private void startSession(int w, int h) {
        stopSession();
        if (be.url.isEmpty()) return;
        ensureTexture(w, h);
        session = new Session(this, be.url, be.playing, w, h);
        if (be.playing && audio == null) audio = new ScreenAudio();
    }

    private void stopSession() {
        if (session != null) {
            session.stop();
            session = null;
        }
        if (audio != null) audio.flush();
    }

    private void ensureTexture(int w, int h) {
        if (tex != null && tex.w == w && tex.h == h) return;
        releaseTexture();
        tex = new VideoTexture(w, h);
        texLoc = new ResourceLocation(VideoScreensMod.MOD_ID, "screen/" + (COUNTER++));
        Minecraft.getInstance().getTextureManager().register(texLoc, tex);
        tex.init();
    }

    private void releaseTexture() {
        if (tex != null) {
            Minecraft.getInstance().getTextureManager().release(texLoc);
            tex = null;
            texLoc = null;
        }
    }

    /** Поток рендера: залить свежий кадр в текстуру. */
    public void prepareFrame() {
        Session s = session;
        if (s != null && tex != null && s.w == tex.w && s.h == tex.h) s.uploadIfFresh(tex);
    }

    public void dispose() {
        stopSession();
        if (audio != null) {
            audio.dispose();
            audio = null;
        }
        releaseTexture();
    }

    void report(String msg) {
        Minecraft mc = Minecraft.getInstance();
        mc.execute(() -> {
            if (mc.player != null) mc.player.displayClientMessage(new TextComponent("[VideoScreens] " + msg), false);
        });
    }

    void reportOnce(String msg) {
        if (reported) return;
        reported = true;
        report(msg);
    }

    // ------------------------------------------------------------------

    static final class Session {
        final VideoPlayer owner;
        final String url;
        final boolean play;
        final int w, h;
        final long createdAt = System.currentTimeMillis();
        final ByteBuffer frame;
        final Object frameLock = new Object();
        boolean fresh;
        final Queue<ScreenAudio.Chunk> audio = new ConcurrentLinkedQueue<>();
        volatile boolean stopped;
        volatile long startMs;
        Process vp, ap;

        Session(VideoPlayer owner, String url, boolean play, int w, int h) {
            this.owner = owner;
            this.url = url;
            this.play = play;
            this.w = w;
            this.h = h;
            this.frame = ByteBuffer.allocateDirect(w * h * 4);
            Thread t = new Thread(this::run, "VideoScreens-Session");
            t.setDaemon(true);
            t.start();
        }

        void uploadIfFresh(VideoTexture tex) {
            synchronized (frameLock) {
                if (fresh) {
                    tex.upload(frame);
                    fresh = false;
                }
            }
        }

        synchronized void stop() {
            stopped = true;
            if (vp != null) vp.destroyForcibly();
            if (ap != null) ap.destroyForcibly();
        }

        private Process launch(List<String> cmd, boolean video) throws IOException {
            ProcessBuilder pb = new ProcessBuilder(cmd);
            pb.redirectError(ProcessBuilder.Redirect.appendTo(Tools.logFile().toFile()));
            synchronized (this) {
                if (stopped) throw new IOException("stopped");
                Process p = pb.start();
                if (video) vp = p;
                else ap = p;
                return p;
            }
        }

        private List<String> base(Path ff, String src, double ss) {
            List<String> c = new ArrayList<>(List.of(ff.toString(), "-nostdin", "-hide_banner", "-loglevel", "error",
                    "-protocol_whitelist", "http,https,tcp,tls,crypto"));
            if (src.startsWith("http")) c.addAll(List.of("-reconnect", "1", "-reconnect_streamed", "1", "-reconnect_delay_max", "4"));
            if (ss > 0.01) c.addAll(List.of("-ss", String.format(Locale.ROOT, "%.3f", ss)));
            c.addAll(List.of("-i", src));
            return c;
        }

        private void run() {
            try {
                Path ff = Tools.ffmpeg(owner::report);
                Tools.Result res = Tools.resolve(url, owner::report);
                if (stopped) return;

                // длительность сообщаем серверу (нужна для повтора, конца видео и ползунка)
                if (res.durationMs() > 0 && owner.be.duration == 0) {
                    ScreenBlockEntity be = owner.be;
                    Minecraft.getInstance().execute(() -> {
                        if (Minecraft.getInstance().getConnection() != null)
                            Network.CHANNEL.sendToServer(new DurationPacket(be.getBlockPos(), url, res.durationMs()));
                    });
                }

                startMs = play ? owner.be.currentPos() : owner.be.basePos;
                double ss = startMs / 1000.0;
                String videoUrl = res.urls()[0];
                String audioUrl = res.urls().length > 1 ? res.urls()[1] : res.urls()[0];

                List<String> vc = base(ff, videoUrl, ss);
                vc.addAll(List.of("-an", "-sn", "-vf",
                        "fps=" + FPS + ",scale=" + w + ":" + h + ":force_original_aspect_ratio=decrease,"
                                + "pad=" + w + ":" + h + ":(ow-iw)/2:(oh-ih)/2:black,format=rgba"));
                if (!play) vc.addAll(List.of("-frames:v", "1"));
                vc.addAll(List.of("-f", "rawvideo", "-pix_fmt", "rgba", "pipe:1"));
                Process vproc = launch(vc, true);
                Thread vt = new Thread(() -> readVideo(vproc), "VideoScreens-Video");
                vt.setDaemon(true);
                vt.start();

                if (play) {
                    List<String> ac = base(ff, audioUrl, ss);
                    ac.addAll(List.of("-vn", "-sn", "-ac", "1", "-ar", "44100", "-f", "s16le", "pipe:1"));
                    Process aproc = launch(ac, false);
                    Thread at = new Thread(() -> readAudio(aproc), "VideoScreens-Audio");
                    at.setDaemon(true);
                    at.start();
                }
            } catch (Throwable t) {
                if (!stopped) {
                    LogManager.getLogger("VideoScreens").error("Playback error", t);
                    owner.reportOnce("Не удалось воспроизвести: " + t.getMessage());
                }
            }
        }

        private static boolean readFully(InputStream in, byte[] buf) throws IOException {
            int off = 0;
            while (off < buf.length) {
                int n = in.read(buf, off, buf.length - off);
                if (n < 0) return false;
                off += n;
            }
            return true;
        }

        private void readVideo(Process proc) {
            try (InputStream in = new BufferedInputStream(proc.getInputStream(), 1 << 20)) {
                byte[] tmp = new byte[w * h * 4];
                long n = 0;
                while (!stopped && readFully(in, tmp)) {
                    if (play && n > 0) {
                        // кадр n должен появиться, когда общий таймлайн дойдёт до его pts
                        long pts = startMs + n * 1000L / FPS;
                        long wait = pts - owner.be.currentPos();
                        if (wait > 0) Thread.sleep(wait);
                        else if (wait < -200) { // опоздали — пропускаем кадр, догоняем
                            n++;
                            continue;
                        }
                    }
                    synchronized (frameLock) {
                        frame.clear();
                        frame.put(tmp);
                        frame.flip();
                        fresh = true;
                    }
                    n++;
                    if (!play) break;
                }
            } catch (Throwable ignored) {
            }
        }

        private void readAudio(Process proc) {
            try (InputStream in = new BufferedInputStream(proc.getInputStream(), 1 << 16)) {
                byte[] chunk = new byte[44100 * 2 * CHUNK_MS / 1000]; // 100 мс моно s16
                long i = 0;
                while (!stopped) {
                    while (audio.size() >= 14 && !stopped) Thread.sleep(20);
                    if (!readFully(in, chunk)) break;
                    audio.add(new ScreenAudio.Chunk(chunk.clone(), startMs + i * CHUNK_MS));
                    i++;
                }
            } catch (Throwable ignored) {
            }
        }
    }
}
