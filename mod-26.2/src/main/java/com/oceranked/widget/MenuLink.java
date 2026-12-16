/*
 * OCE Ranked, created by uumarlow.
 * Copyright (c) 2026 uumarlow. All rights reserved. See LICENSE.
 */
package com.oceranked.widget;

import com.oceranked.Ui;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * A text-only menu entry, like a printed index: muted until hovered, then it brightens, steps right and shows the
 * accent bar. The large variant is the menu's heading ("Play").
 */
public class MenuLink extends FlatButton {
    private final boolean large;
    private String hint = "";

    public MenuLink(int x, int y, int width, boolean large, String label, OnPress onPress) {
        super(x, y, width, large ? 30 : 13, net.minecraft.network.chat.Component.literal(label), onPress);
        this.large = large;
    }

    private long revealAt = -1;
    private int delay;

    /** Delays this link's entrance (ms after it's first drawn), so a column of links can arrive one after another. */
    public MenuLink delay(int ms) {
        delay = ms;
        return this;
    }

    public MenuLink hint(String hint) {
        this.hint = hint == null ? "" : hint;
        return this;
    }

    @Override
    protected void drawContent(GuiGraphicsExtractor ctx, int mouseX, int mouseY, float delta) {
        if (revealAt < 0) revealAt = com.oceranked.Motion.now() + delay;
        float in = com.oceranked.Motion.outQuint(com.oceranked.Motion.progress(revealAt, com.oceranked.Motion.BASE));
        if (in >= 1f) {
            drawLink(ctx);
            return;
        }
        Ui.pushAlpha(in);
        ctx.pose().pushMatrix();
        ctx.pose().translate(-8f * (1f - in), 0);
        drawLink(ctx);
        ctx.pose().popMatrix();
        Ui.popAlpha();
    }

    private void drawLink(GuiGraphicsExtractor ctx) {
        float k = hoverAmount();
        int x = getX(), y = getY();
        String s = getMessage().getString();
        if (large) {
            // Accent bar is always there for the heading; it grows on hover.
            int barH = Math.round(18 + 8 * k);
            com.oceranked.Ui.fill(ctx, x, y + (getHeight() - barH) / 2, x + 2, y + (getHeight() + barH) / 2, Ui.ACCENT);
            Ui.bigTextBold(ctx, s, x + 8 + 3 * k, y + 4, 3f, Ui.lerpColor(0xFFDCE3EA, Ui.WHITE, k));
            if (!hint.isEmpty()) {
                int hx = Math.round(x + 14 + Ui.widthBold(s) * 3 + 3 * k);
                Ui.text(ctx, hint, hx, y + 17, Ui.withAlpha(Ui.GRAY, 0.6f + 0.4f * k));
            }
            return;
        }
        int color = !active ? Ui.DARK_GRAY : Ui.lerpColor(0xFFA7B1BC, Ui.WHITE, k);
        if (k > 0.01f) com.oceranked.Ui.fill(ctx, x, y + 2, x + 2, y + getHeight() - 2, Ui.withAlpha(Ui.ACCENT, k));
        Ui.text(ctx, s, Math.round(x + 8 + 4 * k), y + 3, color);
        if (!hint.isEmpty() && k > 0.01f) Ui.text(ctx, hint, Math.round(x + 8 + 4 * k) + Ui.width(s) + 8, y + 3, Ui.withAlpha(Ui.DARK_GRAY, k));
    }

    @Override
    protected boolean flashOnPress() {
        return false;
    }
}
