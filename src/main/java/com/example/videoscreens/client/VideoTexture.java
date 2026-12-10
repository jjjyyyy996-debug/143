package com.example.videoscreens.client;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.server.packs.resources.ResourceManager;
import org.lwjgl.opengl.GL11;

import java.nio.ByteBuffer;

/** Динамическая RGBA-текстура для кадров видео. Использовать только в потоке рендера. */
public class VideoTexture extends AbstractTexture {
    public final int w, h;

    public VideoTexture(int w, int h) {
        this.w = w;
        this.h = h;
    }

    @Override
    public void load(ResourceManager rm) {
    }

    public void init() {
        RenderSystem.bindTexture(getId());
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, 33071); // CLAMP_TO_EDGE
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, 33071);
        ByteBuffer black = ByteBuffer.allocateDirect(w * h * 4);
        for (int i = 3; i < black.capacity(); i += 4) black.put(i, (byte) 255);
        GL11.glPixelStorei(GL11.GL_UNPACK_ROW_LENGTH, 0);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, w, h, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, black);
    }

    public void upload(ByteBuffer buf) {
        RenderSystem.bindTexture(getId());
        GL11.glPixelStorei(GL11.GL_UNPACK_ROW_LENGTH, 0);
        GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, 4);
        GL11.glTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, w, h, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, buf);
    }
}
