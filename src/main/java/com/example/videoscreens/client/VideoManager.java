package com.example.videoscreens.client;

import com.example.videoscreens.VideoScreensMod;
import com.example.videoscreens.block.ScreenBlockEntity;
import com.example.videoscreens.block.ScreenGroup;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;

@Mod.EventBusSubscriber(modid = VideoScreensMod.MOD_ID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.FORGE)
public class VideoManager {
    private static final Map<ScreenBlockEntity, VideoPlayer> PLAYERS = new HashMap<>();

    public static VideoPlayer get(ScreenBlockEntity be) {
        return PLAYERS.get(be);
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            disposeAll();
            return;
        }
        Vec3 cam = mc.gameRenderer.getMainCamera().getPosition();
        Set<ScreenBlockEntity> active = new HashSet<>();
        for (ScreenBlockEntity be : new ArrayList<>(ScreenBlockEntity.CLIENT_INSTANCES)) {
            be.tickGroup();
            ScreenGroup g = be.group;
            if (g == null || !be.isOrigin()) continue;
            Vec3 c = g.center();
            double radius = ClientConfig.MAX_DISTANCE.get() + 8.0 * Math.max(g.w(), g.h());
            if (c.distanceTo(cam) > radius) continue;
            active.add(be);
            PLAYERS.computeIfAbsent(be, VideoPlayer::new).tick(mc, cam, c, g);
        }
        Iterator<Map.Entry<ScreenBlockEntity, VideoPlayer>> it = PLAYERS.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<ScreenBlockEntity, VideoPlayer> en = it.next();
            if (!active.contains(en.getKey())) {
                en.getValue().dispose();
                it.remove();
            }
        }
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggedOutEvent e) {
        disposeAll();
        ScreenBlockEntity.CLIENT_INSTANCES.clear();
    }

    private static void disposeAll() {
        if (PLAYERS.isEmpty()) return;
        for (VideoPlayer p : PLAYERS.values()) p.dispose();
        PLAYERS.clear();
    }
}
