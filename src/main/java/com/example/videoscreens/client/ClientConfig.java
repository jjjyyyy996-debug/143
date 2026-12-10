package com.example.videoscreens.client;

import net.minecraftforge.common.ForgeConfigSpec;

public class ClientConfig {
    public static final ForgeConfigSpec SPEC;
    public static final ForgeConfigSpec.ConfigValue<String> FFMPEG_PATH;
    public static final ForgeConfigSpec.ConfigValue<String> YTDLP_PATH;
    public static final ForgeConfigSpec.IntValue MAX_DISTANCE;
    public static final ForgeConfigSpec.IntValue MAX_HEIGHT;

    static {
        ForgeConfigSpec.Builder b = new ForgeConfigSpec.Builder();
        b.push("tools");
        FFMPEG_PATH = b.comment("Путь к своему ffmpeg. Пусто = мод сам скачает в <игра>/videoscreens/bin").define("ffmpegPath", "");
        YTDLP_PATH = b.comment("Путь к своему yt-dlp. Пусто = мод сам скачает и обновляет").define("ytdlpPath", "");
        b.pop();
        b.push("playback");
        MAX_DISTANCE = b.comment("Дальше этого расстояния (+8 за каждый блок размера экрана) видео не декодируется")
                .defineInRange("activeDistance", 64, 16, 256);
        MAX_HEIGHT = b.comment("Максимальная высота исходного потока (качество загрузки)")
                .defineInRange("maxVideoHeight", 720, 144, 1080);
        b.pop();
        SPEC = b.build();
    }
}
