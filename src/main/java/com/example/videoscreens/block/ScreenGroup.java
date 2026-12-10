package com.example.videoscreens.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Прямоугольник из соединённых экранов. origin = левый нижний блок (с точки зрения зрителя). */
public record ScreenGroup(BlockPos origin, int w, int h, Direction facing) {
    public static final int MAX_BLOCKS = 256;

    public Direction right() {
        return facing.getCounterClockWise();
    }

    public BlockPos farCorner() {
        return origin.relative(right(), w - 1).above(h - 1);
    }

    public List<BlockPos> members() {
        List<BlockPos> l = new ArrayList<>();
        for (int i = 0; i < w; i++)
            for (int j = 0; j < h; j++)
                l.add(origin.relative(right(), i).above(j));
        return l;
    }

    /** Центр видимой плоскости экрана в мировых координатах. */
    public Vec3 center() {
        Direction r = right();
        double cx = origin.getX() + 0.5 + r.getStepX() * (w - 1) / 2.0 - facing.getStepX() * 0.375;
        double cy = origin.getY() + 0.5 + (h - 1) / 2.0;
        double cz = origin.getZ() + 0.5 + r.getStepZ() * (w - 1) / 2.0 - facing.getStepZ() * 0.375;
        return new Vec3(cx, cy, cz);
    }

    private static int r(BlockPos p, Direction right) {
        return p.getX() * right.getStepX() + p.getZ() * right.getStepZ();
    }

    public static ScreenGroup compute(BlockGetter level, BlockPos pos) {
        BlockState st = level.getBlockState(pos);
        if (!(st.getBlock() instanceof ScreenBlock)) return null;
        Direction f = st.getValue(ScreenBlock.FACING);
        Direction right = f.getCounterClockWise();
        ScreenGroup single = new ScreenGroup(pos, 1, 1, f);

        Set<BlockPos> seen = new HashSet<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        seen.add(pos);
        queue.add(pos);
        int minR = r(pos, right), maxR = minR, minY = pos.getY(), maxY = minY;
        Direction[] dirs = {right, right.getOpposite(), Direction.UP, Direction.DOWN};

        while (!queue.isEmpty()) {
            BlockPos p = queue.poll();
            for (Direction d : dirs) {
                BlockPos n = p.relative(d);
                if (seen.contains(n)) continue;
                BlockState ns = level.getBlockState(n);
                if (ns.getBlock() instanceof ScreenBlock && ns.getValue(ScreenBlock.FACING) == f) {
                    seen.add(n);
                    if (seen.size() > MAX_BLOCKS) return single;
                    queue.add(n);
                    int rr = r(n, right);
                    minR = Math.min(minR, rr);
                    maxR = Math.max(maxR, rr);
                    minY = Math.min(minY, n.getY());
                    maxY = Math.max(maxY, n.getY());
                }
            }
        }
        int w = maxR - minR + 1, h = maxY - minY + 1;
        if (seen.size() != w * h) return single; // не прямоугольник — каждый блок сам по себе
        for (BlockPos p : seen) {
            if (r(p, right) == minR && p.getY() == minY) return new ScreenGroup(p, w, h, f);
        }
        return single;
    }
}
