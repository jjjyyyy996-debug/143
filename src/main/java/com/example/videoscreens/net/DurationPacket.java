package com.example.videoscreens.net;

import com.example.videoscreens.block.ScreenBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Клиент -> сервер: длина видео (узнаёт клиент через yt-dlp). Принимается один раз на ссылку. */
public class DurationPacket {
    private final BlockPos pos;
    private final String url;
    private final long ms;

    public DurationPacket(BlockPos pos, String url, long ms) {
        this.pos = pos;
        this.url = url;
        this.ms = ms;
    }

    public static void encode(DurationPacket p, FriendlyByteBuf buf) {
        buf.writeBlockPos(p.pos);
        buf.writeUtf(p.url, 1024);
        buf.writeLong(p.ms);
    }

    public static DurationPacket decode(FriendlyByteBuf buf) {
        return new DurationPacket(buf.readBlockPos(), buf.readUtf(1024), buf.readLong());
    }

    public static void handle(DurationPacket p, Supplier<NetworkEvent.Context> sup) {
        NetworkEvent.Context ctx = sup.get();
        ctx.enqueueWork(() -> {
            ServerPlayer player = ctx.getSender();
            if (player == null) return;
            Level level = player.level;
            if (!level.isLoaded(p.pos)) return;
            if (level.getBlockEntity(p.pos) instanceof ScreenBlockEntity be) be.setDuration(p.url, p.ms);
        });
        ctx.setPacketHandled(true);
    }
}
