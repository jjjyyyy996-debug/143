package com.example.videoscreens.client;

import com.example.videoscreens.block.ScreenBlockEntity;
import com.example.videoscreens.block.ScreenGroup;
import com.example.videoscreens.net.ControlPacket;
import com.example.videoscreens.net.Network;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.TextComponent;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;

public class ControlGui extends Screen {
    private final BlockPos clicked;
    private EditBox urlBox, timeBox;
    private Button playBtn, loopBtn;
    private SeekSlider seek;

    public ControlGui(BlockPos clicked) {
        super(new TextComponent("Видеоэкран"));
        this.clicked = clicked;
    }

    private ScreenBlockEntity be() {
        Level l = Minecraft.getInstance().level;
        if (l == null) return null;
        ScreenGroup g = ScreenGroup.compute(l, clicked);
        if (g == null) return null;
        return l.getBlockEntity(g.origin()) instanceof ScreenBlockEntity s ? s : null;
    }

    private void send(ControlPacket.Action a, String url, long value, float vol) {
        Network.CHANNEL.sendToServer(new ControlPacket(clicked, a, url, value, vol));
    }

    @Override
    protected void init() {
        int cx = width / 2;
        ScreenBlockEntity be = be();

        urlBox = new EditBox(font, cx - 150, 32, 300, 20, new TextComponent("URL"));
        urlBox.setMaxLength(1024);
        urlBox.setValue(be != null ? be.url : "");
        addRenderableWidget(urlBox);

        addRenderableWidget(new Button(cx - 150, 56, 300, 20, new TextComponent("Открыть ссылку"),
                b -> send(ControlPacket.Action.SET_URL, urlBox.getValue().trim(), 0, 0)));

        int bw = 58, gap = 2;
        int x = cx - 150, y = 82;
        addRenderableWidget(new Button(x, y, bw, 20, new TextComponent("-60с"), b -> send(ControlPacket.Action.SEEK_REL, "", -60000, 0)));
        addRenderableWidget(new Button(x + (bw + gap), y, bw, 20, new TextComponent("-10с"), b -> send(ControlPacket.Action.SEEK_REL, "", -10000, 0)));
        playBtn = new Button(x + 2 * (bw + gap), y, bw, 20, new TextComponent("Пауза"), b -> {
            ScreenBlockEntity s = be();
            if (s != null) send(s.playing ? ControlPacket.Action.PAUSE : ControlPacket.Action.PLAY, "", 0, 0);
        });
        addRenderableWidget(playBtn);
        addRenderableWidget(new Button(x + 3 * (bw + gap), y, bw, 20, new TextComponent("+10с"), b -> send(ControlPacket.Action.SEEK_REL, "", 10000, 0)));
        addRenderableWidget(new Button(x + 4 * (bw + gap), y, bw, 20, new TextComponent("+60с"), b -> send(ControlPacket.Action.SEEK_REL, "", 60000, 0)));

        seek = new SeekSlider(cx - 150, 108, 300, 20);
        addRenderableWidget(seek);

        timeBox = new EditBox(font, cx - 150, 134, 70, 20, new TextComponent("time"));
        timeBox.setMaxLength(12);
        timeBox.setValue("0:00");
        addRenderableWidget(timeBox);
        addRenderableWidget(new Button(cx - 78, 134, 110, 20, new TextComponent("Перейти (мм:сс)"), b -> {
            long ms = parseTime(timeBox.getValue());
            if (ms >= 0) send(ControlPacket.Action.SEEK_ABS, "", ms, 0);
        }));
        loopBtn = new Button(cx + 34, 134, 116, 20, new TextComponent("Повтор: выкл"), b -> send(ControlPacket.Action.LOOP, "", 0, 0));
        addRenderableWidget(loopBtn);

        addRenderableWidget(new VolumeSlider(cx - 150, 160, 300, 20, be != null ? be.volume : 1f));
    }

    static long parseTime(String s) {
        try {
            long sec = 0;
            for (String p : s.trim().split(":")) sec = sec * 60 + Long.parseLong(p.trim());
            return sec * 1000;
        } catch (Exception e) {
            return -1;
        }
    }

    private static String fmt(long ms) {
        long s = Math.max(0, ms) / 1000;
        return s >= 3600 ? String.format("%d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60) : String.format("%d:%02d", s / 60, s % 60);
    }

    @Override
    public void tick() {
        urlBox.tick();
        timeBox.tick();
        ScreenBlockEntity be = be();
        if (be != null) {
            playBtn.setMessage(new TextComponent(be.playing ? "Пауза" : "Играть"));
            loopBtn.setMessage(new TextComponent(be.loop ? "Повтор: вкл" : "Повтор: выкл"));
            seek.sync(be);
        }
    }

    @Override
    public void render(PoseStack ps, int mx, int my, float pt) {
        renderBackground(ps);
        drawCenteredString(ps, font, "Видеоэкран — ссылка (YouTube и др.)", width / 2, 14, 0xFFFFFF);
        ScreenBlockEntity be = be();
        if (be != null && !be.url.isEmpty()) {
            drawCenteredString(ps, font, be.playing ? "Идёт" : "Пауза", width / 2, 188, 0xAAAAAA);
        }
        super.render(ps, mx, my, pt);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private class SeekSlider extends AbstractSliderButton {
        boolean dragging;
        long dur;
        long pos;

        SeekSlider(int x, int y, int w, int h) {
            super(x, y, w, h, TextComponent.EMPTY, 0);
            updateMessage();
        }

        void sync(ScreenBlockEntity be) {
            dur = be.duration;
            pos = be.currentPos();
            active = dur > 0;
            if (!dragging) value = dur > 0 ? Mth.clamp(pos / (double) dur, 0, 1) : 0;
            updateMessage();
        }

        @Override
        protected void updateMessage() {
            if (dur > 0) setMessage(new TextComponent(fmt((long) (value * dur)) + " / " + fmt(dur)));
            else setMessage(new TextComponent(pos > 0 ? fmt(pos) + " / ?" : "Длительность загружается..."));
        }

        @Override
        protected void applyValue() {
        }

        @Override
        public void onClick(double mx, double my) {
            if (dur <= 0) return;
            dragging = true;
            super.onClick(mx, my);
        }

        @Override
        public void onRelease(double mx, double my) {
            super.onRelease(mx, my);
            if (dragging && dur > 0) send(ControlPacket.Action.SEEK_ABS, "", (long) (value * dur), 0);
            dragging = false;
        }
    }

    private class VolumeSlider extends AbstractSliderButton {
        VolumeSlider(int x, int y, int w, int h, double v) {
            super(x, y, w, h, TextComponent.EMPTY, v);
            updateMessage();
        }

        @Override
        protected void updateMessage() {
            setMessage(new TextComponent("Громкость: " + (int) Math.round(value * 100) + "%"));
        }

        @Override
        protected void applyValue() {
        }

        @Override
        public void onRelease(double mx, double my) {
            super.onRelease(mx, my);
            send(ControlPacket.Action.VOLUME, "", 0, (float) value);
        }
    }
}
