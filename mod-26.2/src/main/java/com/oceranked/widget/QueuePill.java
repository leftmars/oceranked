/*
 * OCE Ranked, created by uumarlow.
 * Copyright (c) 2026 uumarlow. All rights reserved. See LICENSE.
 */
package com.oceranked.widget;

import com.oceranked.ModeInfo;
import com.oceranked.Ui;
import com.oceranked.net.Live;
import com.oceranked.screen.MatchFoundScreen;
import com.oceranked.screen.PlayScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;

/** The status chip in the middle of the top bar: time in queue, or the match you're in. Click to jump to it. */
public class QueuePill extends FlatButton {
    private final int centerX;
    private final Screen owner;

    public QueuePill(int centerX, int y, Screen owner) {
        super(centerX, y, 10, 18, net.minecraft.network.chat.Component.literal(""), b -> { });
        this.centerX = centerX;
        this.owner = owner;
    }

    private String label() {
        if (Live.match != null && Live.match.open()) return "Match  ·  vs " + Live.match.opponent.name() + "  ·  Open";
        Live.Queue q = Live.queue;
        if (q == null) return "";
        int secs = (int) Math.max(0, (Live.now() - q.joinedAt()) / 1000);
        String what = q.modes().size() > 1 ? q.modes().size() + " gamemodes" : ModeInfo.of(q.mode()).name();
        return "In queue  ·  " + what + "  ·  " + String.format("%d:%02d", secs / 60, secs % 60);
    }

    @Override
    public void onPress(net.minecraft.client.input.InputWithModifiers input) {
        if (appear.get() < 0.5f) return;
        pressed();
        Minecraft mc = Minecraft.getInstance();
        if (Live.match != null && Live.match.open()) mc.gui.setScreen(new MatchFoundScreen(owner, Live.match));
        else if (Live.queue != null && !(owner instanceof PlayScreen)) mc.gui.setScreen(new PlayScreen(owner, false));
    }

    private final com.oceranked.Motion.Value appear = new com.oceranked.Motion.Value();
    private final com.oceranked.Motion.Value pillWidth = new com.oceranked.Motion.Value();
    private String shown = "";
    private boolean shownMatch;

    @Override
    protected void drawContent(GuiGraphicsExtractor ctx, int mouseX, int mouseY, float delta) {
        if (!com.oceranked.screen.OceScreen.beginChrome()) return;
        try {
            drawPill(ctx);
        } finally {
            com.oceranked.screen.OceScreen.endChrome();
        }
    }

    private void drawPill(GuiGraphicsExtractor ctx) {
        // Always "visible" so it can animate in and out; it only takes clicks while it's showing something.
        String s = label();
        boolean on = !s.isEmpty();
        if (on) {
            shown = s;
            shownMatch = Live.match != null && Live.match.open();
        }
        active = on;
        float a = appear.to(on ? 1f : 0f, on ? com.oceranked.Motion.SMOOTH : com.oceranked.Motion.SNAPPY);
        if (a < 0.01f) {
            setWidth(1);
            return;
        }
        float w = pillWidth.to(Ui.width(shown) + 26, com.oceranked.Motion.SNAPPY);
        int iw = Math.round(w);
        setWidth(iw);
        setX(centerX - iw / 2);
        float k = hoverAmount();
        boolean match = shownMatch;
        int x = getX(), h = getHeight();
        // Drops in from just above the bar.
        int y = getY() - Math.round((1f - com.oceranked.Motion.outCubic(a)) * 6);
        Ui.pushAlpha(a);
        Ui.fill(ctx, x, y, x + iw, y + h, Ui.lerpColor(0xF0121820, 0xF0182230, k));
        Ui.outline(ctx, x, y, iw, h, match ? Ui.withAlpha(Ui.GREEN, 0.7f) : Ui.lerpColor(Ui.BORDER, Ui.BORDER_HI, k));
        // A breathing dot: accent while searching, green when a match is waiting.
        float pulse = 0.55f + 0.45f * (float) Math.sin(net.minecraft.util.Util.getMillis() / 260.0);
        Ui.fill(ctx, x + 8, y + h / 2 - 2, x + 12, y + h / 2 + 2, Ui.withAlpha(match ? Ui.GREEN : Ui.ACCENT, pulse));
        ctx.enableScissor(x + 1, y, x + iw - 1, y + h);
        Ui.text(ctx, shown, x + 18, y + (h - 7) / 2, Ui.WHITE);
        ctx.disableScissor();
        Ui.popAlpha();
    }
}
