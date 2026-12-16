/*
 * OCE Ranked, created by uumarlow.
 * Copyright (c) 2026 uumarlow. All rights reserved. See LICENSE.
 */
package com.oceranked.widget;

import com.oceranked.Motion;
import com.oceranked.Ui;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * The selection and hover backgrounds for a list of rows. The selected row's highlight glides to a new row instead of
 * jumping, and hover backgrounds fade in and out per row.
 */
public final class ListHighlight {
    private final Motion.Value selY = new Motion.Value();
    private Motion.Value[] hover = new Motion.Value[0];

    /** Draws the backgrounds for rows [0, count) starting at top; call before drawing the rows' contents. */
    public void draw(GuiGraphicsExtractor ctx, int x, int w, int top, int rowH, int count, int selected, int mouseX, int mouseY, int bottom) {
        if (hover.length != count) {
            hover = new Motion.Value[count];
            for (int i = 0; i < count; i++) hover[i] = new Motion.Value(0f);
        }
        for (int i = 0; i < count; i++) {
            int y = top + i * rowH;
            if (y + rowH > bottom) break;
            boolean hov = i != selected && mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + rowH;
            float k = hover[i].to(hov ? 1f : 0f, hov ? 30f : 14f);
            if (k > 0.01f) Ui.fill(ctx, x + 1, y, x + w - 1, y + rowH, Ui.withAlpha(Ui.SURFACE_2, k));
        }
        if (selected < 0) return;
        float sy = selY.to(top + selected * rowH, Motion.SNAPPY);
        int y0 = Math.round(sy);
        Ui.fill(ctx, x + 1, y0, x + w - 1, y0 + rowH, Ui.SURFACE_3);
        Ui.fill(ctx, x + 1, y0, x + 3, y0 + rowH, Ui.ACCENT);
    }
}
