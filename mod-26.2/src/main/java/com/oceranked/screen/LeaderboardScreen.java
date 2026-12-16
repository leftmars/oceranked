/*
 * OCE Ranked, created by uumarlow.
 * Copyright (c) 2026 uumarlow. All rights reserved. See LICENSE.
 */
package com.oceranked.screen;

import com.oceranked.TrSystem;

import com.oceranked.Config;
import com.oceranked.ModeInfo;
import com.oceranked.Ui;
import com.oceranked.net.Live;
import com.oceranked.widget.FlatButton;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Util;

/** Top 10 per gamemode: modes down the left, the board in the middle, news on the right. */
public class LeaderboardScreen extends OceScreen {
    private final Screen parent;
    private int modeIndex = ModeInfo.indexOf(Config.get().mode);
    private int top, bottom, mx, mw, bx, bw, nx, nw, rowsTop;
    private static final int MODE_ROW = 18;
    private int modeScroll, modeMaxScroll;
    private final com.oceranked.widget.ListHighlight modeList = new com.oceranked.widget.ListHighlight();
    private final com.oceranked.Motion.Trigger switched = new com.oceranked.Motion.Trigger();
    private Live.Board shownBoard;
    private long rowsShownAt;

    public LeaderboardScreen(Screen parent) {
        super(Component.literal("Leaderboards"));
        this.parent = parent;
    }

    @Override
    protected boolean hubScreen() {
        return true;
    }

    @Override
    protected Screen hubParent() {
        return parent;
    }

    @Override
    protected void init() {
        addChrome(false, this::onClose);
        top = CHROME_H + 10;
        bottom = height - 14;
        int side = 12, gap = 10;
        mw = 112;
        mx = side;
        boolean news = width >= 560;
        nw = news ? Math.min(200, Math.round(width * 0.27f)) : 0;
        bx = mx + mw + gap;
        bw = width - side - bx - (news ? nw + gap : 0);
        nx = bx + bw + gap;
        addRenderableWidget(FlatButton.of(Component.literal("Website"), b -> Util.getPlatform().openUri(Config.api() + "/#" + mode().id()))
                .dimensions(bx + bw - 66, top + 6, 58, 16).build());
        Live.loadBoard(mode().id());
    }

    private ModeInfo mode() {
        return ModeInfo.ALL.get(modeIndex);
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(parent);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double h, double v) {
        if (modeMaxScroll > 0 && mouseX >= mx && mouseX < mx + mw && mouseY >= rowsTop && mouseY < bottom) {
            modeScroll = Math.max(0, Math.min(modeMaxScroll, modeScroll - (int) Math.round(v * MODE_ROW)));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, h, v);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent click, boolean doubled) {
        if (super.mouseClicked(click, doubled)) return true;
        if (click.button() == 0 && click.x() >= mx && click.x() < mx + mw && click.y() >= rowsTop && click.y() < bottom - 4) {
            int i = (int) ((click.y() - rowsTop + modeScroll) / MODE_ROW);
            if (i >= 0 && i < ModeInfo.ALL.size() && i != modeIndex) {
                switched.fire(i > modeIndex ? 1 : -1);
                modeIndex = i;
                Live.loadBoard(mode().id());
                Ui.sound(net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK, 1.6f);
                return true;
            }
        }
        return false;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor ctx, int mouseX, int mouseY, float delta) {
        extractBackground(ctx, mouseX, mouseY, delta);
        renderChrome(ctx);
        int h = bottom - top;
        // The three panels rise into place one after another as the screen opens.
        float[] rise = new float[3];
        for (int p = 0; p < 3; p++) rise[p] = (1f - com.oceranked.Motion.outQuint(anim(p * 0.04f, 0.32f))) * 8f;
        ctx.pose().pushMatrix();
        ctx.pose().translate(0, rise[0]);

        // Modes.
        Ui.panel(ctx, mx, top, mw, h);
        Ui.label(ctx, "Gamemode", mx + 8, top + 10);
        rowsTop = top + 24;
        // Scrolls with the mouse wheel when there are more gamemodes than fit.
        int listBottom = bottom - 4;
        modeMaxScroll = Math.max(0, ModeInfo.ALL.size() * MODE_ROW - (listBottom - rowsTop));
        modeScroll = Math.max(0, Math.min(modeScroll, modeMaxScroll));
        if (modeMaxScroll > 0) ctx.enableScissor(mx, rowsTop, mx + mw, listBottom);
        modeList.draw(ctx, mx, mw, rowsTop - modeScroll, MODE_ROW, ModeInfo.ALL.size(), modeIndex, mouseX, mouseY, bottom);
        for (int i = 0; i < ModeInfo.ALL.size(); i++) {
            ModeInfo m = ModeInfo.ALL.get(i);
            int y = rowsTop + i * MODE_ROW - modeScroll;
            boolean sel = i == modeIndex;
            Ui.modeIcon(ctx, m, mx + 8, y + 1);
            Ui.text(ctx, m.name(), mx + 28, y + 5, sel ? Ui.WHITE : Ui.GRAY);
        }
        if (modeMaxScroll > 0) {
            ctx.disableScissor();
            int trackH = listBottom - rowsTop, thumb = Math.max(12, trackH * trackH / (trackH + modeMaxScroll));
            int ty = rowsTop + Math.round((trackH - thumb) * (modeScroll / (float) modeMaxScroll));
            com.oceranked.Ui.fill(ctx, mx + mw - 3, ty, mx + mw - 1, ty + thumb, Ui.withAlpha(Ui.WHITE, 0.25f));
        }

        ctx.pose().popMatrix();

        // Board.
        ctx.pose().pushMatrix();
        ctx.pose().translate(0, rise[1]);
        Ui.panel(ctx, bx, top, bw, h);
        // Switching mode slides the board's contents across; rows fade in one after another when they arrive.
        float sw = com.oceranked.Motion.outCubic(switched.progress(com.oceranked.Motion.BASE));
        ctx.pose().pushMatrix();
        ctx.pose().translate(switched.direction() * 8f * (1f - sw), 0);
        Ui.pushAlpha(sw);
        Ui.textBold(ctx, mode().name(), bx + 10, top + 10, Ui.WHITE);
        Ui.label(ctx, "Top 10  ·  Oceania", bx + 14 + Ui.widthBold(mode().name()), top + 10);
        Ui.divider(ctx, bx + 1, top + 27, bw - 2);
        Live.Board board = Live.BOARDS.get(mode().id());
        int y = top + 34, rowH = Math.max(16, Math.min(20, (h - 64) / 10));
        if (board != shownBoard) {
            shownBoard = board;
            rowsShownAt = com.oceranked.Motion.now();
        }
        if (board == null) {
            // Placeholder rows while the board loads.
            for (int i = 0; i < 10 && y + rowH <= bottom - 24; i++, y += rowH) {
                Ui.skeleton(ctx, bx + 12, y + (rowH - 6) / 2, 8, 6);
                Ui.skeleton(ctx, bx + 32, y + (rowH - 10) / 2, 10, 10);
                Ui.skeleton(ctx, bx + 48, y + (rowH - 6) / 2, 50 + (i * 37) % 40, 6);
                Ui.skeleton(ctx, bx + bw - 60, y + (rowH - 6) / 2, 48, 6);
            }
        } else if (board.top().isEmpty()) Ui.text(ctx, "Nobody ranked yet.", bx + 12, y + 4, Ui.DARK_GRAY);
        int pos = 1;
        for (Live.Leader l : board == null ? java.util.List.<Live.Leader>of() : board.top()) {
            if (y + rowH > bottom - 24) break;
            float rv = com.oceranked.Motion.outCubic(com.oceranked.Motion.progress(rowsShownAt + (pos - 1) * com.oceranked.Motion.STAGGER, com.oceranked.Motion.BASE));
            Ui.pushAlpha(rv);
            ctx.pose().pushMatrix();
            ctx.pose().translate(0, (1f - rv) * 4f);
            boolean me = l.uuid().equalsIgnoreCase(Live.uuid);
            if (me) com.oceranked.Ui.fill(ctx, bx + 1, y, bx + bw - 1, y + rowH, Ui.SURFACE_3);
            Ui.textBold(ctx, String.valueOf(pos), bx + 12, y + (rowH - 7) / 2, pos <= 3 ? Ui.WHITE : Ui.DARK_GRAY);
            Ui.playerHead(ctx, l.uuid(), bx + 32, y + (rowH - 10) / 2, 10);
            Ui.text(ctx, l.name(), bx + 48, y + (rowH - 7) / 2, me ? Ui.ACCENT : Ui.WHITE);
            int ri = TrSystem.RANKS.indexOf(l.rank());
            String tr = ri == TrSystem.HT1 ? "HT1" : ri >= TrSystem.LT2 ? "Strike " + (l.strike() >= 0 ? l.strike() : 20) : l.tr() + " TR";
            Ui.textRight(ctx, tr, bx + bw - 12, y + (rowH - 7) / 2, Ui.GRAY);
            Ui.tierBadge(ctx, l.rank(), bx + bw - 16 - Ui.width(tr) - Ui.tierBadgeWidth(l.rank()), y + (rowH - 11) / 2);
            ctx.pose().popMatrix();
            Ui.popAlpha();
            y += rowH;
            pos++;
        }
        // You, pinned to the bottom.
        Live.Rating r = Live.rating(mode().id());
        int py = bottom - 22;
        com.oceranked.Ui.fill(ctx, bx + 1, py, bx + bw - 1, bottom - 1, Ui.SURFACE_2);
        com.oceranked.Ui.fill(ctx, bx + 1, py, bx + bw - 1, py + 1, Ui.BORDER);
        int yourPos = board == null ? 0 : board.yourPosition();
        Ui.textBold(ctx, yourPos > 0 ? String.valueOf(yourPos) : "-", bx + 12, py + 7, Ui.GRAY);
        Ui.ownHead(ctx, bx + 32, py + 6, 10);
        Ui.text(ctx, "You", bx + 48, py + 7, Ui.WHITE);
        String tr = r.shortStatus().equals("TITLE") ? "HT1" : r.placed ? (r.high() ? "Strike " + r.strike : r.tr + " TR") : "Placement " + r.games + "/" + TrSystem.PLACEMENT_GAMES;
        Ui.textRight(ctx, tr, bx + bw - 12, py + 7, Ui.GRAY);
        Ui.rankBadge(ctx, r, bx + bw - 16 - Ui.width(tr) - Ui.tierBadgeWidth("LT5"), py + 5);
        Ui.popAlpha();
        ctx.pose().popMatrix();

        ctx.pose().popMatrix();

        // News.
        ctx.pose().pushMatrix();
        ctx.pose().translate(0, rise[2]);
        if (nw > 0) {
            Ui.panel(ctx, nx, top, nw, h);
            Ui.label(ctx, "News", nx + 10, top + 10);
            int ny = top + 26;
            if (Live.news.isEmpty()) Ui.text(ctx, "No news yet.", nx + 10, ny, Ui.DARK_GRAY);
            for (Live.News n : Live.news) {
                if (ny + 20 > bottom - 6) break;
                Ui.textBold(ctx, n.title(), nx + 10, ny, Ui.WHITE);
                ny += 12;
                for (FormattedCharSequence line : Ui.font().split(Ui.t(n.body()), nw - 20)) {
                    if (ny + 10 > bottom - 6) break;
                    com.oceranked.Ui.drawText(ctx, Ui.font(), line, nx + 10, ny, Ui.GRAY, false);
                    ny += 10;
                }
                ny += 8;
            }
        }
        ctx.pose().popMatrix();
        for (var child : children()) if (child instanceof net.minecraft.client.gui.components.Renderable d) d.extractRenderState(ctx, mouseX, mouseY, delta);
    }

    @Override
    protected Screen backScreen() {
        return parent;
    }
}
