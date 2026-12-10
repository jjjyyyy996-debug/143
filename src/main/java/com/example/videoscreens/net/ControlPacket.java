package com.example.videoscreens.net;

import com.example.videoscreens.block.ScreenBlockEntity;
import com.example.videoscreens.block.ScreenGroup;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Клиент -> сервер: команда управления экраном. */
public class ControlPacket {
    public enum Action { SET_URL, PLAY, PAUSE, SEEK_REL, SEEK_ABS, VOLUME, LOOP }

    private final BlockPos pos;
    private final Action action;
    private final String url;
    private final long value;
    private final float volume;

    public ControlPacket(BlockPos pos, Action action, String url, long value, float volume) {
        this.pos = pos;
        this.action = action;
        this.url = url;
        this.value = value;
        this.volume = volume;
    }

    public static void encode(ControlPacket p, FriendlyByteBuf buf) {
        buf.writeBlockPos(p.pos);
        buf.writeEnum(p.action);
        buf.writeUtf(p.url, 1024);
        buf.writeLong(p.value);
        buf.writeFloat(p.volume);
    }

    public static ControlPacket decode(FriendlyByteBuf buf) {
        return new ControlPacket(buf.readBlockPos(), buf.readEnum(Action.class), buf.readUtf(1024), buf.readLong(), buf.readFloat());
    }

    public static void handle(ControlPacket p, Supplier<NetworkEvent.Context> sup) {
        NetworkEvent.Context ctx = sup.get();
        ctx.enqueueWork(() -> {
            ServerPlayer player = ctx.getSender();
            if (player == null) return;
            Level level = player.level;
            if (!level.isLoaded(p.pos)) return;
            if (player.distanceToSqr(Vec3.atCenterOf(p.pos)) > 12 * 12) return;
            ScreenGroup g = ScreenGroup.compute(level, p.pos);
            if (g == null) return;
            if (level.getBlockEntity(g.origin()) instanceof ScreenBlockEntity be) {
                be.control(p.action, p.url, p.value, p.volume);
            }
        });
        ctx.setPacketHandled(true);
    }
}
