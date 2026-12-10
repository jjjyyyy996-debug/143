package com.example.videoscreens.client;

import com.example.videoscreens.block.ScreenBlockEntity;
import com.example.videoscreens.block.ScreenGroup;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Matrix4f;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;

public class ScreenRenderer implements BlockEntityRenderer<ScreenBlockEntity> {
    public ScreenRenderer(BlockEntityRendererProvider.Context ctx) {
    }

    @Override
    public int getViewDistance() {
        return 160;
    }

    @Override
    public void render(ScreenBlockEntity be, float partial, PoseStack ps, MultiBufferSource buffers, int light, int overlay) {
        ScreenGroup g = be.group;
        if (g == null || !be.isOrigin()) return;
        VideoPlayer player = VideoManager.get(be);
        if (player == null) return;
        player.prepareFrame();
        ResourceLocation tex = player.texture();
        if (tex == null) return;

        Direction n = g.facing();
        Direction r = g.right();
        double eps = 0.002;
        float x0 = (float) (0.5 - n.getStepX() * (0.375 - eps) - r.getStepX() * 0.5);
        float z0 = (float) (0.5 - n.getStepZ() * (0.375 - eps) - r.getStepZ() * 0.5);
        float y0 = 0f;
        float dx = r.getStepX() * g.w();
        float dz = r.getStepZ() * g.w();
        float h = g.h();

        VertexConsumer vc = buffers.getBuffer(RenderType.text(tex));
        Matrix4f m = ps.last().pose();
        int full = LightTexture.FULL_BRIGHT;
        // лицевая сторона (против часовой)
        v(vc, m, x0, y0, z0, 0, 1, full);
        v(vc, m, x0 + dx, y0, z0 + dz, 1, 1, full);
        v(vc, m, x0 + dx, y0 + h, z0 + dz, 1, 0, full);
        v(vc, m, x0, y0 + h, z0, 0, 0, full);
        // тот же квад с обратной намоткой — лишний отсечётся cull'ом
        v(vc, m, x0, y0 + h, z0, 0, 0, full);
        v(vc, m, x0 + dx, y0 + h, z0 + dz, 1, 0, full);
        v(vc, m, x0 + dx, y0, z0 + dz, 1, 1, full);
        v(vc, m, x0, y0, z0, 0, 1, full);
    }

    private static void v(VertexConsumer vc, Matrix4f m, float x, float y, float z, float u, float v, int light) {
        vc.vertex(m, x, y, z).color(255, 255, 255, 255).uv(u, v).uv2(light).endVertex();
    }
}
