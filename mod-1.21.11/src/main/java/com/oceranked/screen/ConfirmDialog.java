/*
 * OCE Ranked, created by uumarlow.
 * Copyright (c) 2026 uumarlow. All rights reserved. See LICENSE.
 */
package com.oceranked.screen;

import com.oceranked.Ui;
import com.oceranked.widget.FlatButton;
import it.unimi.dsi.fastutil.booleans.BooleanConsumer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;

import java.util.List;

/** A yes/no question in the mod's style (used instead of vanilla's ConfirmScreen). */
public class ConfirmDialog extends OceScreen {
    private final BooleanConsumer callback;
    private final String question, body;
    private List<OrderedText> lines = List.of();
    private int boxX, boxY, boxW, boxH;

    public ConfirmDialog(BooleanConsumer callback, Text title, Text message) {
        super(title);
        this.callback = callback;
        this.question = title.getString();
        this.body = message.getString();
    }

    @Override
    protected void init() {
        boxW = Math.min(300, width - 32);
        lines = Ui.font().wrapLines(Ui.t(body), boxW - 24);
        boxH = 16 + 12 + lines.size() * 11 + 16 + 20 + 12;
        boxX = (width - boxW) / 2;
        boxY = (height - boxH) / 2;
        int bw = (boxW - 24 - 6) / 2, by = boxY + boxH - 12 - 20;
        boolean danger = question.toLowerCase().contains("forfeit");
        addDrawableChild(FlatButton.of(Text.literal("Cancel"), b -> callback.accept(false)).dimensions(boxX + 12, by, bw, 20).build());
        addDrawableChild(FlatButton.of(Text.literal("Confirm"), b -> callback.accept(true)).dimensions(boxX + 12 + bw + 6, by, bw, 20)
                .style(danger ? FlatButton.Style.DANGER : FlatButton.Style.PRIMARY).build());
    }

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        renderBackground(ctx, mouseX, mouseY, delta);
        Ui.panel(ctx, boxX, boxY, boxW, boxH);
        Ui.textBold(ctx, question, boxX + 12, boxY + 14, Ui.WHITE);
        int y = boxY + 30;
        for (OrderedText l : lines) {
            com.oceranked.Ui.drawText(ctx, Ui.font(), l, boxX + 12, y, Ui.GRAY, false);
            y += 11;
        }
        for (var child : children()) if (child instanceof net.minecraft.client.gui.Drawable d) d.render(ctx, mouseX, mouseY, delta);
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return true;
    }

    @Override
    public void close() {
        callback.accept(false);
    }

    @Override
    protected Transition transition() {
        return Transition.DIALOG;
    }
}
