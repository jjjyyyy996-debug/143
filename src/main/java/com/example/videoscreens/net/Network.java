package com.example.videoscreens.net;

import com.example.videoscreens.VideoScreensMod;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;

public class Network {
    private static final String PROTOCOL = "1";
    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(VideoScreensMod.MOD_ID, "main"), () -> PROTOCOL, PROTOCOL::equals, PROTOCOL::equals);

    public static void register() {
        CHANNEL.registerMessage(0, ControlPacket.class, ControlPacket::encode, ControlPacket::decode, ControlPacket::handle);
        CHANNEL.registerMessage(1, DurationPacket.class, DurationPacket::encode, DurationPacket::decode, DurationPacket::handle);
    }
}
