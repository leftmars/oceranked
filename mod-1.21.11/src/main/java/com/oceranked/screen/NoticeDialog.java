/*
 * OCE Ranked, created by uumarlow.
 * Copyright (c) 2026 uumarlow. All rights reserved. See LICENSE.
 */
package com.oceranked.screen;

import com.oceranked.Ui;
import com.oceranked.net.Live;
import com.oceranked.net.Notice;
import com.oceranked.widget.FlatButton;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;

import java.util.List;

/** Tells you why you can't play right now, what to do, and has the button for it. */
public class NoticeDialog extends OceScreen {
    private final Screen parent;
    private final Notice notice;
    private List<OrderedText> lines = List.of();
    private int boxX, boxY, boxW, boxH;

    public NoticeDialog(Screen parent, Notice notice) {
        super(Text.literal(notice.title()));
        this.parent = parent instanceof NoticeDialog d ? d.parent : parent;
        this.notice = notice;
    }

    public static void show(Notice notice) {
        MinecraftClient mc = MinecraftClient.getInstance();
        mc.setScreen(new NoticeDialog(mc.currentScreen, notice));
    }

    /** Does what the notice's button says. */
    public static void act(Notice notice) {
        if (notice.retry()) Live.reconnect();
        else if (notice.url() != null) net.minecraft.util.Util.getOperatingSystem().open(notice.url());
    }

    @Override
    protected void init() {
        boxW = Math.min(300, width - 32);
        lines = Ui.font().wrapLines(Ui.t(notice.body()), boxW - 24);
        boxH = 16 + 12 + lines.size() * 11 + 16 + 20 + 12;
        boxX = (width - boxW) / 2;
        boxY = (height - boxH) / 2;
        boolean two = notice.button() != null;
        int bw = two ? (boxW - 24 - 6) / 2 : boxW - 24, by = boxY + boxH - 12 - 20;
        addDrawableChild(FlatButton.of(Text.literal("Close"), b -> close()).dimensions(boxX + 12, by, bw, 20).build());
        if (two) addDrawableChild(FlatButton.of(Text.literal(notice.button()), b -> {
            close();
            act(notice);
        }).dimensions(boxX + 12 + bw + 6, by, bw, 20).style(FlatButton.Style.PRIMARY).build());
    }

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        renderBackground(ctx, mouseX, mouseY, delta);
        Ui.panel(ctx, boxX, boxY, boxW, boxH);
        Ui.textBold(ctx, notice.title(), boxX + 12, boxY + 14, Ui.WHITE);
        int y = boxY + 30;
        for (OrderedText l : lines) {
            Ui.drawText(ctx, Ui.font(), l, boxX + 12, y, Ui.GRAY, false);
            y += 11;
        }
        for (var child : children()) if (child instanceof net.minecraft.client.gui.Drawable d) d.render(ctx, mouseX, mouseY, delta);
    }

    @Override
    public void close() {
        client.setScreen(parent);
    }

    @Override
    protected Screen backScreen() {
        return parent;
    }

    @Override
    protected Transition transition() {
        return Transition.DIALOG;
    }
}
