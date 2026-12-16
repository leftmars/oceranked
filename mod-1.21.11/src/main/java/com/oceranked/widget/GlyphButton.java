/*
 * OCE Ranked, created by uumarlow.
 * Copyright (c) 2026 uumarlow. All rights reserved. See LICENSE.
 */
package com.oceranked.widget;

import com.oceranked.OceRankedClient;
import com.oceranked.Ui;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.tooltip.Tooltip;
import net.minecraft.util.Identifier;

/** A square icon button (settings, profile, close...). No frame until hovered. */
public class GlyphButton extends FlatButton {
    private final Identifier icon;

    public GlyphButton(int x, int y, int size, String icon, String tooltip, PressAction onPress) {
        super(x, y, size, size, net.minecraft.text.Text.literal(tooltip), onPress);
        this.icon = OceRankedClient.id("textures/gui/icons/" + icon + ".png");
        setTooltip(Tooltip.of(net.minecraft.text.Text.literal(tooltip)));
    }

    @Override
    protected void drawContent(DrawContext ctx, int mouseX, int mouseY, float delta) {
        if (!com.oceranked.screen.OceScreen.beginChrome()) return;
        try {
            drawGlyph(ctx);
        } finally {
            com.oceranked.screen.OceScreen.endChrome();
        }
    }

    private void drawGlyph(DrawContext ctx) {
        float k = hoverAmount();
        int x = getX(), y = getY(), w = getWidth(), h = getHeight();
        if (k > 0.01f) {
            com.oceranked.Ui.fill(ctx, x, y, x + w, y + h, Ui.withAlpha(0xE6121820, k));
            Ui.outline(ctx, x, y, w, h, Ui.withAlpha(Ui.BORDER_HI, k));
        }
        int s = Math.min(16, w - 4);
        int color = Ui.lerpColor(Ui.GRAY, Ui.WHITE, k);
        com.oceranked.Ui.blit(ctx, icon, x + (w - s) / 2, y + (h - s) / 2, 0, 0, s, s, 16, 16, 16, 16, color);
    }

    @Override
    protected boolean flashOnPress() {
        return false;
    }
}
