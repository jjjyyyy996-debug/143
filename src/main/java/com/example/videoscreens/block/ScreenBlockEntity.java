package com.example.videoscreens.block;

import com.example.videoscreens.ModRegistry;
import com.example.videoscreens.net.ControlPacket;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Состояние видео хранится только в «главном» (origin) блоке группы.
 * Сервер — источник истины, клиенты получают снимок (url, playing, позиция в мс, громкость, длительность, повтор, version).
 */
public class ScreenBlockEntity extends BlockEntity {
    /** Только клиентский поток! */
    public static final Set<ScreenBlockEntity> CLIENT_INSTANCES = new LinkedHashSet<>();

    public String url = "";
    public boolean playing;
    public long basePos;
    public long baseTime = System.currentTimeMillis();
    public float volume = 1.0F;
    /** Длина видео в мс (0 = неизвестна). */
    public long duration;
    public boolean loop;
    /** Растёт при смене ссылки / play / pause / перемотке / повторе. Громкость и длительность его не меняют. */
    public int version;

    public ScreenGroup group;
    private int groupTimer;

    public ScreenBlockEntity(BlockPos pos, BlockState state) {
        super(ModRegistry.SCREEN_BE.get(), pos, state);
    }

    public long currentPos() {
        return playing ? basePos + (System.currentTimeMillis() - baseTime) : basePos;
    }

    public boolean isOrigin() {
        return group != null && group.origin().equals(worldPosition);
    }

    public void refreshGroup() {
        if (level != null) group = ScreenGroup.compute(level, worldPosition);
    }

    public void tickGroup() {
        if (group == null || ++groupTimer >= 10) {
            groupTimer = 0;
            refreshGroup();
        }
    }

    // ---------- сервер: конец видео ----------

    public static void serverTick(Level level, BlockPos pos, BlockState state, ScreenBlockEntity be) {
        be.tickServer();
    }

    private void tickServer() {
        if (!playing || duration <= 0 || level == null || level.getGameTime() % 2 != 0) return;
        long p = currentPos();
        if (p < duration) return;
        long now = System.currentTimeMillis();
        if (loop) {
            basePos = 0;
            baseTime = now - ((p - duration) % duration);
        } else {
            basePos = duration;
            playing = false;
            baseTime = now;
        }
        version++;
        sync();
    }

    // ---------- управление (сервер) ----------

    public void control(ControlPacket.Action a, String newUrl, long value, float vol) {
        long now = System.currentTimeMillis();
        long max = duration > 0 ? duration : Long.MAX_VALUE / 4;
        switch (a) {
            case SET_URL -> {
                String u = newUrl == null ? "" : newUrl.trim();
                String low = u.toLowerCase();
                if (u.isEmpty()) {
                    clearState();
                    return;
                }
                if (!(low.startsWith("http://") || low.startsWith("https://"))) return;
                url = u;
                duration = 0;
                basePos = 0;
                baseTime = now;
                playing = true;
                version++;
            }
            case PLAY -> {
                if (url.isEmpty() || playing) return;
                if (duration > 0 && basePos >= duration - 500) basePos = 0;
                playing = true;
                baseTime = now;
                version++;
            }
            case PAUSE -> {
                if (!playing) return;
                basePos = currentPos();
                playing = false;
                version++;
            }
            case SEEK_REL -> {
                if (url.isEmpty()) return;
                basePos = Math.max(0, Math.min(max, currentPos() + value));
                baseTime = now;
                version++;
            }
            case SEEK_ABS -> {
                if (url.isEmpty()) return;
                basePos = Math.max(0, Math.min(max, value));
                baseTime = now;
                version++;
            }
            case VOLUME -> volume = Math.max(0f, Math.min(1f, vol));
            case LOOP -> loop = !loop;
        }
        sync();
    }

    /** Длительность сообщает клиент (узнал через yt-dlp). Принимаем один раз для текущей ссылки. */
    public void setDuration(String forUrl, long ms) {
        if (duration != 0 || url.isEmpty() || !url.equals(forUrl)) return;
        if (ms < 1000 || ms > 48L * 3600 * 1000) return;
        duration = ms;
        sync();
    }

    public void adoptState(ScreenBlockEntity o) {
        url = o.url;
        playing = o.playing;
        basePos = o.currentPos();
        baseTime = System.currentTimeMillis();
        volume = o.volume;
        duration = o.duration;
        loop = o.loop;
        version = Math.max(version, o.version) + 1;
        sync();
    }

    public void clearState() {
        url = "";
        playing = false;
        basePos = 0;
        duration = 0;
        baseTime = System.currentTimeMillis();
        version++;
        sync();
    }

    private void sync() {
        setChanged();
        if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
    }

    // ---------- NBT / сеть ----------

    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        tag.putString("url", url);
        tag.putBoolean("playing", playing);
        tag.putLong("pos", currentPos());
        tag.putFloat("volume", volume);
        tag.putLong("duration", duration);
        tag.putBoolean("loop", loop);
        tag.putInt("version", version);
    }

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
        url = tag.getString("url");
        playing = tag.getBoolean("playing");
        basePos = tag.getLong("pos");
        baseTime = System.currentTimeMillis();
        volume = tag.contains("volume") ? tag.getFloat("volume") : 1.0F;
        duration = tag.getLong("duration");
        loop = tag.getBoolean("loop");
        version = tag.getInt("version");
    }

    @Override
    public CompoundTag getUpdateTag() {
        return saveWithoutMetadata();
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level == null) return;
        if (level.isClientSide) CLIENT_INSTANCES.add(this);
        else playing = false; // после перезапуска сервера видео на паузе
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        if (level != null && level.isClientSide) CLIENT_INSTANCES.remove(this);
    }

    @Override
    public void onChunkUnloaded() {
        super.onChunkUnloaded();
        if (level != null && level.isClientSide) CLIENT_INSTANCES.remove(this);
    }

    @Override
    public AABB getRenderBoundingBox() {
        if (group != null && isOrigin()) {
            return new AABB(group.origin()).minmax(new AABB(group.farCorner())).inflate(0.1);
        }
        return super.getRenderBoundingBox();
    }
}
