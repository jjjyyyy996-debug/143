package com.example.videoscreens.client;

import net.minecraftforge.fml.loading.FMLPaths;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Автозагрузка ffmpeg / yt-dlp / deno при первом использовании + получение прямых ссылок и длительности. */
public final class Tools {
    private static final Logger LOG = LogManager.getLogger("VideoScreens");
    private static final Map<String, Resolved> CACHE = new HashMap<>();
    private static boolean forcedUpdate, denoFailed;

    public record Result(String[] urls, long durationMs) {
    }

    private record Resolved(Result result, long time) {
    }

    public static Path dir() throws IOException {
        Path d = FMLPaths.GAMEDIR.get().resolve("videoscreens").resolve("bin");
        Files.createDirectories(d);
        return d;
    }

    public static Path logFile() {
        try {
            return dir().getParent().resolve("ffmpeg.log");
        } catch (IOException e) {
            return Path.of("videoscreens-ffmpeg.log");
        }
    }

    private static String os() {
        String n = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (n.contains("win")) return "win";
        if (n.contains("mac") || n.contains("darwin")) return "mac";
        return "linux";
    }

    private static boolean arm() {
        String a = System.getProperty("os.arch", "").toLowerCase(Locale.ROOT);
        return a.contains("aarch64") || a.contains("arm");
    }

    private static boolean works(String exe, String arg) {
        try {
            Process p = new ProcessBuilder(exe, arg).redirectErrorStream(true).start();
            p.getInputStream().readAllBytes();
            return p.waitFor(15, TimeUnit.SECONDS) && p.exitValue() == 0;
        } catch (Exception e) {
            return false;
        }
    }

    private static void download(String url, Path target) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setInstanceFollowRedirects(true);
        c.setConnectTimeout(15000);
        c.setReadTimeout(30000);
        c.setRequestProperty("User-Agent", "VideoScreens-Mod");
        Path tmp = target.resolveSibling(target.getFileName() + ".part");
        try (InputStream in = c.getInputStream()) {
            Files.copy(in, tmp, StandardCopyOption.REPLACE_EXISTING);
        }
        Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
    }

    /** Достаёт из zip первый файл, чьё имя (без пути) совпадает с одним из names. */
    private static void extract(Path zip, Path target, String... names) throws IOException {
        try (ZipInputStream zin = new ZipInputStream(Files.newInputStream(zip))) {
            ZipEntry e;
            while ((e = zin.getNextEntry()) != null) {
                if (e.isDirectory()) continue;
                String n = e.getName().toLowerCase(Locale.ROOT);
                n = n.substring(n.lastIndexOf('/') + 1);
                for (String want : names) {
                    if (n.equals(want)) {
                        Files.copy(zin, target, StandardCopyOption.REPLACE_EXISTING);
                        return;
                    }
                }
            }
        }
        throw new IOException("в архиве нет " + names[0]);
    }

    // ---------------- ffmpeg ----------------

    private static List<String> ffmpegUrls() {
        String ff = "https://github.com/ffbinaries/ffbinaries-prebuilt/releases/download/";
        List<String> l = new ArrayList<>();
        switch (os()) {
            case "win" -> {
                l.add(ff + "v6.1/ffmpeg-6.1-win-64.zip");
                l.add("https://github.com/BtbN/FFmpeg-Builds/releases/download/latest/ffmpeg-master-latest-win64-gpl.zip");
            }
            case "mac" -> {
                l.add(ff + "v6.1/ffmpeg-6.1-osx-64.zip");
                l.add("https://evermeet.cx/ffmpeg/getrelease/zip");
            }
            default -> {
                String p = arm() ? "linux-arm-64" : "linux-64";
                l.add(ff + "v6.1/ffmpeg-6.1-" + p + ".zip");
                l.add(ff + "v4.4.1/ffmpeg-4.4.1-" + p + ".zip");
            }
        }
        return l;
    }

    public static synchronized Path ffmpeg(Consumer<String> msg) throws IOException {
        String custom = ClientConfig.FFMPEG_PATH.get();
        if (!custom.isBlank()) return Path.of(custom);
        boolean win = os().equals("win");
        Path exe = dir().resolve(win ? "ffmpeg.exe" : "ffmpeg");
        if (Files.exists(exe)) return exe;
        if (works("ffmpeg", "-version")) return Path.of("ffmpeg"); // уже установлен в системе

        msg.accept("Скачиваю ffmpeg (один раз)...");
        Path zip = dir().resolve("ffmpeg.zip");
        IOException last = null;
        for (String u : ffmpegUrls()) {
            try {
                download(u, zip);
                extract(zip, exe, "ffmpeg", "ffmpeg.exe");
                Files.deleteIfExists(zip);
                exe.toFile().setExecutable(true);
                if (works(exe.toString(), "-version")) {
                    msg.accept("ffmpeg установлен.");
                    return exe;
                }
                Files.deleteIfExists(exe);
                last = new IOException("скачанный ffmpeg не запускается");
            } catch (IOException e) {
                last = e;
                LOG.warn("ffmpeg: {} -> {}", u, e.toString());
            }
        }
        Files.deleteIfExists(zip);
        throw new IOException("Не удалось получить ffmpeg (" + last + "). Установите его вручную и укажите путь в конфиге.", last);
    }

    // ---------------- yt-dlp ----------------

    private static String ytdlpUrl() {
        String base = "https://github.com/yt-dlp/yt-dlp/releases/latest/download/";
        return base + switch (os()) {
            case "win" -> "yt-dlp.exe";
            case "mac" -> "yt-dlp_macos";
            default -> arm() ? "yt-dlp_linux_aarch64" : "yt-dlp_linux";
        };
    }

    public static synchronized Path ytdlp(Consumer<String> msg, boolean force) throws IOException {
        String custom = ClientConfig.YTDLP_PATH.get();
        if (!custom.isBlank()) return Path.of(custom);
        boolean win = os().equals("win");
        Path exe = dir().resolve(win ? "yt-dlp.exe" : "yt-dlp");
        boolean exists = Files.exists(exe);
        boolean old = exists && System.currentTimeMillis() - exe.toFile().lastModified() > TimeUnit.DAYS.toMillis(3);
        if (!exists || old || force) {
            if (!exists) msg.accept("Скачиваю yt-dlp (один раз)...");
            try {
                download(ytdlpUrl(), exe);
                exe.toFile().setExecutable(true);
            } catch (IOException e) {
                if (!exists) throw e;
                LOG.warn("Не удалось обновить yt-dlp: {}", e.toString());
            }
        }
        return exe;
    }

    // ---------------- deno (JS-движок, без него YouTube отдаёт не все форматы) ----------------

    private static String denoUrl() {
        String t = switch (os()) {
            case "win" -> "x86_64-pc-windows-msvc";
            case "mac" -> arm() ? "aarch64-apple-darwin" : "x86_64-apple-darwin";
            default -> arm() ? "aarch64-unknown-linux-gnu" : "x86_64-unknown-linux-gnu";
        };
        return "https://github.com/denoland/deno/releases/latest/download/deno-" + t + ".zip";
    }

    private static synchronized Path denoOrNull(Consumer<String> msg) {
        if (denoFailed) return null;
        try {
            Path exe = dir().resolve(os().equals("win") ? "deno.exe" : "deno");
            if (Files.exists(exe)) return exe;
            msg.accept("Скачиваю deno (нужен для YouTube, один раз)...");
            Path zip = dir().resolve("deno.zip");
            download(denoUrl(), zip);
            extract(zip, exe, "deno", "deno.exe");
            Files.deleteIfExists(zip);
            exe.toFile().setExecutable(true);
            if (!works(exe.toString(), "--version")) throw new IOException("deno не запускается");
            return exe;
        } catch (Exception e) {
            denoFailed = true;
            LOG.warn("deno недоступен, YouTube может работать хуже: {}", e.toString());
            return null;
        }
    }

    private static Result run(Path yt, Path deno, String url) throws Exception {
        int hh = ClientConfig.MAX_HEIGHT.get();
        String fmt = "bv*[height<=" + hh + "]+ba/b[height<=" + hh + "]/bv*+ba/b";
        List<String> cmd = new ArrayList<>(List.of(yt.toString(), "--print", "DUR:%(duration)s", "--print", "urls",
                "--no-playlist", "--no-warnings", "--socket-timeout", "15", "-f", fmt));
        if (deno != null) {
            cmd.add("--js-runtimes");
            cmd.add("deno:" + deno);
        }
        cmd.add(url);
        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.redirectError(ProcessBuilder.Redirect.appendTo(logFile().toFile()));
        Process p = pb.start();
        List<String> urls = new ArrayList<>();
        long dur = 0;
        try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
            String l;
            while ((l = br.readLine()) != null) {
                l = l.trim();
                if (l.startsWith("DUR:")) {
                    try {
                        dur = (long) (Double.parseDouble(l.substring(4)) * 1000);
                    } catch (NumberFormatException ignored) {
                    }
                } else if (l.startsWith("http")) urls.add(l);
            }
        }
        if (!p.waitFor(90, TimeUnit.SECONDS)) p.destroyForcibly();
        if (urls.isEmpty()) return null;
        return new Result(urls.size() >= 2 ? new String[]{urls.get(0), urls.get(1)} : new String[]{urls.get(0)}, dur);
    }

    /** Прямые ссылки на поток: [видео] или [видео, аудио] + длительность. */
    public static Result resolve(String url, Consumer<String> msg) throws Exception {
        synchronized (CACHE) {
            Resolved r = CACHE.get(url);
            if (r != null && System.currentTimeMillis() - r.time < TimeUnit.MINUTES.toMillis(20)) return r.result;
        }
        Path yt = ytdlp(msg, false);
        Path deno = denoOrNull(msg);
        Result r = run(yt, deno, url);
        if (r == null) { // возможно yt-dlp устарел — обновляем и пробуем снова
            boolean doUpdate;
            synchronized (Tools.class) {
                doUpdate = !forcedUpdate;
                forcedUpdate = true;
            }
            if (doUpdate) {
                msg.accept("Обновляю yt-dlp и пробую снова...");
                try {
                    yt = ytdlp(msg, true);
                } catch (IOException ignored) {
                }
                r = run(yt, deno, url);
            }
        }
        if (r == null && deno != null) r = run(yt, null, url); // на случай старого yt-dlp без --js-runtimes
        if (r == null) {
            if (url.toLowerCase(Locale.ROOT).startsWith("http")) r = new Result(new String[]{url}, 0); // прямая ссылка на файл
            else throw new IOException("yt-dlp не вернул ссылку на видео");
        }
        synchronized (CACHE) {
            CACHE.put(url, new Resolved(r, System.currentTimeMillis()));
        }
        return r;
    }

    private Tools() {
    }
}
