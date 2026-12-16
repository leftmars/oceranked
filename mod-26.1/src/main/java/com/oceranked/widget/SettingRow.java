/*
 * OCE Ranked, created by uumarlow.
 * Copyright (c) 2026 uumarlow. All rights reserved. See LICENSE.
 */
package com.oceranked.widget;

import com.oceranked.Ui;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * One row of a settings list: title and a short description on the left, and either an on/off switch or a
 * short status text on the right. The whole row is the click target.
 */
public class SettingRow extends FlatButton {
    private final String description;
    private final BooleanSupplier state;
    private final Supplier<String> trailing;
    private int trailingColor = Ui.ACCENT;
    private final com.oceranked.Motion.Value knob = new com.oceranked.Motion.Value();

    /** A row with a switch. */
    public SettingRow(int x, int y, int w, int h, String title, String description, BooleanSupplier state, OnPress onPress) {
        super(x, y, w, h, net.minecraft.network.chat.Component.literal(title), onPress);
        this.description = description;
        this.state = state;
        this.trailing = null;
    }

    /** A row with text on the right instead of a switch (e.g. "Link", "Banned"). */
    public SettingRow(int x, int y, int w, int h, String title, String description, Supplier<String> trailing, OnPress onPress) {
        super(x, y, w, h, net.minecraft.network.chat.Component.literal(title), onPress);
        this.description = description;
        this.state = null;
        this.trailing = trailing;
    }

    public SettingRow trailingColor(int color) {
        this.trailingColor = color;
        return this;
    }

    @Override
    protected void drawContent(GuiGraphicsExtractor ctx, int mouseX, int mouseY, float delta) {
        int x = getX(), y = getY(), w = getWidth(), h = getHeight();
        float k = hoverAmount();
        if (k > 0.01f) com.oceranked.Ui.fill(ctx, x, y, x + w, y + h, Ui.withAlpha(Ui.SURFACE_2, k));
        boolean twoLines = description != null && !description.isEmpty() && h >= 22;
        int ty = twoLines ? y + h / 2 - 9 : y + (h - 7) / 2;
        int right = x + w - 6;

        int rightW;
        if (state != null) {
            rightW = 18;
            boolean on = state.getAsBoolean();
            float knob = this.knob.to(on ? 1f : 0f, com.oceranked.Motion.SNAPPY);
            int sx = right - 18, sy = y + (h - 10) / 2;
            com.oceranked.Ui.fill(ctx, sx, sy, sx + 18, sy + 10, Ui.lerpColor(Ui.SURFACE_3, Ui.ACCENT, knob));
            if (knob < 0.99f) Ui.outline(ctx, sx, sy, 18, 10, Ui.withAlpha(Ui.BORDER_HI, 1 - knob));
            int kx = Math.round(sx + 2 + 8 * knob);
            com.oceranked.Ui.fill(ctx, kx, sy + 2, kx + 6, sy + 8, Ui.lerpColor(Ui.GRAY, 0xFF0B1A20, knob));
        } else {
            String t = trailing == null ? "" : trailing.get();
            rightW = Ui.width(t);
            Ui.textRight(ctx, t, right, y + (h - 7) / 2, active ? trailingColor : Ui.DARK_GRAY);
        }

        int maxText = w - 12 - rightW - 8;
        Ui.text(ctx, fit(getMessage().getString(), maxText), x + 6, ty, active ? Ui.WHITE : Ui.GRAY);
        if (twoLines) Ui.text(ctx, fit(description, maxText), x + 6, ty + 11, Ui.DARK_GRAY);
    }

    private static String fit(String s, int width) {
        if (Ui.width(s) <= width) return s;
        while (s.length() > 1 && Ui.width(s + "...") > width) s = s.substring(0, s.length() - 1);
        return s + "...";
    }
}
