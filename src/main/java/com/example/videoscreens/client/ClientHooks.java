package com.example.videoscreens.client;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

public class ClientHooks {
    public static void openGui(BlockPos pos) {
        Minecraft.getInstance().setScreen(new ControlGui(pos));
    }
}
