/*
 * OCE Ranked, created by uumarlow.
 * Copyright (c) 2026 uumarlow. All rights reserved. See LICENSE.
 */
package com.oceranked.screen;

import com.oceranked.Ui;
import com.oceranked.net.Live;
import com.oceranked.net.Notice;
import com.oceranked.widget.FlatButton;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.network.chat.Component;

import java.util.List;

/** Tells you why you can't play right now, what to do, and has the button for it. */
public class NoticeDialog extends OceScreen {
    private final Screen parent;
    private final Notice notice;
    private List<FormattedCharSequence> lines = List.of();
    private int boxX, boxY, boxW, boxH;

    public NoticeDialog(Screen parent, Notice notice) {
        super(Component.literal(notice.title()));
        this.parent = parent instanceof NoticeDialog d ? d.parent : parent;
        this.notice = notice;
    }

    public static void show(Notice notice) {
        Minecraft mc = Minecraft.getInstance();
        mc.gui.setScreen(new NoticeDialog(mc.gui.screen(), notice));
    }

    /** Does what the notice's button says. */
    public static void act(Notice notice) {
        if (notice.retry()) Live.reconnect();
        else if (notice.url() != null) net.minecraft.util.Util.getPlatform().openUri(notice.url());
    }

    @Override
    protected void init() {
        boxW = Math.min(300, width - 32);
        lines = Ui.font().split(Ui.t(notice.body()), boxW - 24);
        boxH = 16 + 12 + lines.size() * 11 + 16 + 20 + 12;
        boxX = (width - boxW) / 2;
        boxY = (height - boxH) / 2;
        boolean two = notice.button() != null;
        int bw = two ? (boxW - 24 - 6) / 2 : boxW - 24, by = boxY + boxH - 12 - 20;
        addRenderableWidget(FlatButton.of(Component.literal("Close"), b -> onClose()).dimensions(boxX + 12, by, bw, 20).build());
        if (two) addRenderableWidget(FlatButton.of(Component.literal(notice.button()), b -> {
            onClose();
            act(notice);
        }).dimensions(boxX + 12 + bw + 6, by, bw, 20).style(FlatButton.Style.PRIMARY).build());
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor ctx, int mouseX, int mouseY, float delta) {
        extractBackground(ctx, mouseX, mouseY, delta);
        Ui.panel(ctx, boxX, boxY, boxW, boxH);
        Ui.textBold(ctx, notice.title(), boxX + 12, boxY + 14, Ui.WHITE);
        int y = boxY + 30;
        for (FormattedCharSequence l : lines) {
            Ui.drawText(ctx, Ui.font(), l, boxX + 12, y, Ui.GRAY, false);
            y += 11;
        }
        for (var child : children()) if (child instanceof net.minecraft.client.gui.components.Renderable d) d.extractRenderState(ctx, mouseX, mouseY, delta);
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(parent);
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
