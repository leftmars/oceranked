/*
 * OCE Ranked, created by uumarlow.
 * Copyright (c) 2026 uumarlow. All rights reserved. See LICENSE.
 */
package com.oceranked.screen;

import com.oceranked.Config;
import com.oceranked.ModeInfo;
import com.oceranked.TrSystem;
import com.oceranked.Ui;
import com.oceranked.net.Live;
import com.oceranked.widget.FlatButton;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;

import java.util.ArrayList;
import java.util.List;

/** You: TR trend for a mode on the left, who you are in the middle, every mode's rank on the right. */
public class ProfileScreen extends OceScreen {
    private final Screen parent;
    private int modeIndex = ModeInfo.indexOf(Config.get().mode);
    private int top, bottom, lx, lw, cx, cw, rx, rw;
    private final List<int[]> recentRows = new ArrayList<>(); // y, index into Live.recent
    private int recentTop, recentBottom, recentRowH = 18, recentScroll;
    private int modeRowsTop, modeRowH = 18, modeRowsBottom, modeScroll, modeMaxScroll;

    public ProfileScreen(Screen parent) {
        super(Component.literal("Profile"));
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

    private final com.oceranked.widget.ListHighlight modeList = new com.oceranked.widget.ListHighlight();
    private final com.oceranked.widget.ListHighlight recentList = new com.oceranked.widget.ListHighlight();
    private final com.oceranked.Motion.Trigger switched = new com.oceranked.Motion.Trigger();

    @Override
    protected void init() {
        addChrome(false, this::onClose);
        top = CHROME_H + 10;
        bottom = height - 14;
        int gap = 10, side = 12;
        int avail = width - 2 * side - 2 * gap;
        boolean three = width >= 520;
        if (three) {
            lw = Math.round(avail * 0.34f);
            cw = Math.round(avail * 0.28f);
            rw = avail - lw - cw;
            lx = side;
            cx = lx + lw + gap;
            rx = cx + cw + gap;
        } else {
            lw = 0;
            cw = Math.round((width - 2 * side - gap) * 0.45f);
            rw = width - 2 * side - gap - cw;
            cx = side;
            rx = cx + cw + gap;
        }
        String name = Live.name.isEmpty() ? com.oceranked.DemoData.playerName() : Live.name;
        int by = top + 104;
        addRenderableWidget(FlatButton.of(Component.literal("Match history"),
                b -> Util.getPlatform().openUri(Config.api() + "/#player/" + name)).dimensions(cx + 10, by, cw - 20, 18).build());
        addRenderableWidget(FlatButton.of(Component.literal("Find a player"),
                b -> Util.getPlatform().openUri(Config.api() + "/")).dimensions(cx + 10, by + 22, cw - 20, 18).build());
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(parent);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent click, boolean doubled) {
        if (super.mouseClicked(click, doubled)) return true;
        if (click.button() != 0) return false;
        if (click.x() >= rx && click.x() < rx + rw) {
            int i = (int) ((click.y() - modeRowsTop + modeScroll) / modeRowH);
            if (click.y() >= modeRowsTop && click.y() < modeRowsBottom && i >= 0 && i < ModeInfo.ALL.size()) {
                if (i != modeIndex) switched.fire(i > modeIndex ? 1 : -1);
                modeIndex = i;
                Ui.sound(net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK, 1.6f);
                return true;
            }
        }
        for (int[] row : recentRows) {
            if (click.x() >= cx && click.x() < cx + cw && click.y() >= row[0] && click.y() < row[0] + recentRowH) {
                Live.openResult(Live.recent.get(row[1]).id());
                return true;
            }
        }
        return false;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor ctx, int mouseX, int mouseY, float delta) {
        extractBackground(ctx, mouseX, mouseY, delta);
        renderChrome(ctx);
        // The three panels settle in one after another.
        for (int p = 0; p < 3; p++) {
            float in = com.oceranked.Motion.outQuint(anim(p * 0.04f, 0.32f));
            int dy = Math.round((1 - in) * 8);
            Ui.pushAlpha(in);
            if (p == 0 && lw > 0) drawHistory(ctx, lx, top + dy, lw, bottom - top);
            else if (p == 1) drawIdentity(ctx, cx, top + dy, cw, bottom - top, mouseX, mouseY);
            else if (p == 2) drawModes(ctx, rx, top + dy, rw, bottom - top, mouseX, mouseY);
            Ui.popAlpha();
        }
        for (var child : children()) if (child instanceof net.minecraft.client.gui.components.Renderable d) d.extractRenderState(ctx, mouseX, mouseY, delta);
    }

    // ------------------------------------------------------------------ left: TR trend and record

    private void drawHistory(GuiGraphicsExtractor ctx, int x, int y, int w, int h) {
        ModeInfo m = ModeInfo.ALL.get(modeIndex);
        Live.Rating r = Live.rating(m.id());
        Ui.panel(ctx, x, y, w, h);
        float sw = com.oceranked.Motion.outCubic(switched.progress(com.oceranked.Motion.BASE));
        Ui.pushAlpha(sw);
        ctx.pose().pushMatrix();
        ctx.pose().translate(switched.direction() * 8f * (1f - sw), 0);
        drawHistoryContent(ctx, x, y, w, h);
        ctx.pose().popMatrix();
        Ui.popAlpha();
    }

    private void drawHistoryContent(GuiGraphicsExtractor ctx, int x, int y, int w, int h) {
        ModeInfo m = ModeInfo.ALL.get(modeIndex);
        Live.Rating r = Live.rating(m.id());
        Ui.label(ctx, "TR trend", x + 10, y + 10);
        Ui.labelRight(ctx, m.name(), x + w - 10, y + 10);
        // Work backwards from the current TR through recent results in this mode.
        List<Integer> pts = new ArrayList<>();
        int tr = r.tr;
        pts.add(tr);
        for (Live.Recent rc : Live.recent) {
            if (!rc.mode().equals(m.id()) || !rc.note().isEmpty()) continue;
            tr -= rc.delta();
            pts.add(0, Math.max(0, Math.min(100, tr)));
        }
        int gx = x + 10, gy = y + 26, gw = w - 20, gh = Math.min(110, h / 2);
        com.oceranked.Ui.fill(ctx, gx, gy, gx + gw, gy + gh, Ui.SURFACE_2);
        for (int k = 1; k < 4; k++) com.oceranked.Ui.fill(ctx, gx, gy + gh * k / 4, gx + gw, gy + gh * k / 4 + 1, 0x14FFFFFF);
        Ui.text(ctx, "100", gx + 3, gy + 3, Ui.DARK_GRAY);
        Ui.text(ctx, "0", gx + 3, gy + gh - 10, Ui.DARK_GRAY);
        if (pts.size() < 2) {
            Ui.textCentered(ctx, "Play " + m.name() + " to see your trend", gx + gw / 2, gy + gh / 2 - 3, Ui.GRAY);
        } else {
            int n = pts.size();
            int px = -1, py = -1;
            // The line draws itself in from the left when the screen opens or the mode changes.
            float draw = com.oceranked.Motion.outCubic(Math.min(anim(0.08f, 0.6f), switched.progress(600)));
            ctx.enableScissor(gx, gy, gx + 6 + Math.round((gw - 6) * draw) + 2, gy + gh);
            for (int k = 0; k < n; k++) {
                int qx = gx + 6 + Math.round((gw - 12) * k / (float) (n - 1));
                int qy = gy + gh - 4 - Math.round((gh - 8) * pts.get(k) / 100f);
                if (px >= 0) line(ctx, px, py, qx, qy, Ui.ACCENT);
                com.oceranked.Ui.fill(ctx, qx - 1, qy - 1, qx + 2, qy + 2, Ui.WHITE);
                px = qx;
                py = qy;
            }
            ctx.disableScissor();
        }
        // Record underneath.
        int sy = gy + gh + 14;
        int games = r.wins + r.losses;
        String[][] cells = {{String.valueOf(r.wins), "Wins"}, {String.valueOf(r.losses), "Losses"},
                {games == 0 ? "-" : Math.round(100f * r.wins / games) + "%", "Win rate"}, {r.tier(), "Rank"}};
        int cwid = gw / 4;
        for (int k = 0; k < 4; k++) {
            Ui.textBold(ctx, cells[k][0], gx + k * cwid, sy, k == 3 ? Ui.tierTextColor(r.tier()) : Ui.WHITE);
            Ui.text(ctx, cells[k][1], gx + k * cwid, sy + 11, Ui.DARK_GRAY);
        }
        int fy = sy + 30;
        Ui.label(ctx, "Form", gx, fy);
        String form = new StringBuilder(r.form == null ? "" : r.form).reverse().toString();
        if (form.isEmpty()) Ui.textRight(ctx, "No games yet", gx + gw, fy, Ui.DARK_GRAY);
        else Ui.formGuide(ctx, form, gx + gw - form.length() * 10 + 1, fy - 1);
        Ui.text(ctx, r.statusLine(), gx, fy + 16, r.series == TrSystem.Series.NONE ? Ui.GRAY : Ui.GOLD);
    }

    private static void line(GuiGraphicsExtractor ctx, int x0, int y0, int x1, int y1, int color) {
        int steps = Math.max(Math.abs(x1 - x0), Math.abs(y1 - y0));
        for (int s = 0; s <= steps; s++) {
            int x = x0 + Math.round((x1 - x0) * s / (float) Math.max(1, steps));
            int y = y0 + Math.round((y1 - y0) * s / (float) Math.max(1, steps));
            com.oceranked.Ui.fill(ctx, x, y, x + 1, y + 2, color);
        }
    }

    // ------------------------------------------------------------------ middle: you and recent matches

    private void drawIdentity(GuiGraphicsExtractor ctx, int x, int y, int w, int h, int mouseX, int mouseY) {
        Ui.panel(ctx, x, y, w, h);
        String name = Live.name.isEmpty() ? com.oceranked.DemoData.playerName() : Live.name;
        Ui.ownHead(ctx, x + w / 2 - 20, y + 12, 40);
        Ui.bigTextBold(ctx, name, x + w / 2f - Ui.widthBold(name) * 1.25f / 2f, y + 60, 1.25f, Ui.WHITE);
        Live.Rating best = null;
        int wins = 0, losses = 0;
        for (Live.Rating r : Live.RATINGS) {
            wins += r.wins;
            losses += r.losses;
            if (!r.placed) continue;
            if (best == null || r.rank > best.rank || (r.rank == best.rank && r.tr > best.tr)) best = r;
        }
        String line = (best != null ? "Best " + best.tier() + " " + best.mode.name() : "Unranked") + "   " + wins + "W " + losses + "L";
        Ui.textCentered(ctx, line, x + w / 2, y + 78, Ui.GRAY);

        drawBadges(ctx, x, y + 90, w);

        int ry = y + 152;
        Ui.label(ctx, "Recent matches", x + 10, ry);
        ry += 12;
        recentRows.clear();
        if (Live.recent.isEmpty()) Ui.text(ctx, "No matches yet.", x + 10, ry + 4, Ui.DARK_GRAY);
        // Your last 10: opponent, score and what it did to your rank. The wheel scrolls when they don't all fit.
        recentTop = ry;
        recentBottom = y + h - 4;
        int count = Math.min(10, Live.recent.size());
        recentRowH = Math.max(13, Math.min(18, (recentBottom - ry) / 10));
        int fits = Math.max(0, (recentBottom - ry) / recentRowH);
        recentScroll = Math.max(0, Math.min(recentScroll, count - fits));
        for (int i = recentScroll; i < Math.min(count, recentScroll + fits); i++) {
            Live.Recent rc = Live.recent.get(i);
            if (i == recentScroll) recentList.draw(ctx, x, w, ry, recentRowH, Math.min(count, fits), -1, mouseX, mouseY, recentBottom);
            int mid = ry + (recentRowH - 8) / 2;
            com.oceranked.Ui.fill(ctx, x + 10, mid + 1, x + 15, mid + 6, rc.win() ? Ui.GREEN : rc.draw() ? Ui.GRAY : Ui.RED);
            String d = !rc.note().isEmpty() ? rc.note() : (rc.delta() >= 0 ? "+" : "") + rc.delta();
            int end = x + w - 10 - Ui.width(d) - 8;
            String vs = "vs " + rc.opponent();
            // A promotion takes up most of the line: the name matters more than the score then.
            boolean score = rc.note().isEmpty() || x + 21 + Ui.width(vs) + 6 + Ui.width(rc.score()) <= end;
            if (score) Ui.textRight(ctx, rc.score(), end, mid, Ui.GRAY);
            Ui.text(ctx, com.oceranked.widget.SettingRow.fit(vs, end - (score ? Ui.width(rc.score()) + 6 : 0) - (x + 21)), x + 21, mid, Ui.WHITE);
            Ui.textRight(ctx, d, x + w - 10, mid, !rc.note().isEmpty() ? Ui.GOLD : rc.delta() >= 0 ? Ui.GREEN : Ui.RED);
            recentRows.add(new int[]{ry, i});
            ry += recentRowH;
        }
    }

    /** Where you finished in past seasons, newest first, as many as fit on one line. */
    private void drawBadges(GuiGraphicsExtractor ctx, int x, int y, int w) {
        List<String> shown = new ArrayList<>();
        int total = 0;
        for (String b : Live.badges) {
            int bw = Ui.width(b) + 8;
            if (total + bw + (shown.isEmpty() ? 0 : 4) > w - 16) break;
            total += bw + (shown.isEmpty() ? 0 : 4);
            shown.add(b);
        }
        int bx = x + (w - total) / 2;
        for (String b : shown) {
            int bw = Ui.width(b) + 8;
            Ui.fill(ctx, bx, y, bx + bw, y + 11, Ui.SURFACE_2);
            Ui.outline(ctx, bx, y, bw, 11, Ui.withAlpha(Ui.GOLD, 0.6f));
            Ui.text(ctx, b, bx + 4, y + 2, Ui.GOLD);
            bx += bw + 4;
        }
    }

    // ------------------------------------------------------------------ right: every mode

    private void drawModes(GuiGraphicsExtractor ctx, int x, int y, int w, int h, int mouseX, int mouseY) {
        Ui.panel(ctx, x, y, w, h);
        Ui.label(ctx, "Gamemodes", x + 10, y + 10);
        int ry = y + 24;
        modeRowsTop = ry;
        modeRowH = Math.max(16, Math.min(20, (h - 30) / ModeInfo.ALL.size()));
        // On small screens the list scrolls (mouse wheel) instead of running out of the panel.
        modeRowsBottom = y + h - 4;
        modeMaxScroll = Math.max(0, ModeInfo.ALL.size() * modeRowH - (modeRowsBottom - ry));
        modeScroll = Math.max(0, Math.min(modeScroll, modeMaxScroll));
        if (modeMaxScroll > 0) ctx.enableScissor(x, ry, x + w, modeRowsBottom);
        for (int i = 0; i < ModeInfo.ALL.size(); i++) {
            ModeInfo m = ModeInfo.ALL.get(i);
            Live.Rating r = Live.rating(m.id());
            int yy = ry + i * modeRowH - modeScroll;
            if (i == 0) modeList.draw(ctx, x, w, ry - modeScroll, modeRowH, ModeInfo.ALL.size(), modeIndex, mouseX, mouseY, y + h);
            Ui.modeIcon(ctx, m, x + 8, yy + (modeRowH - 16) / 2);
            int bw = Ui.rankBadge(ctx, r, x + 28, yy + (modeRowH - 11) / 2);
            // A bar the length of your TR, in the tier's colour, with the mode's name on it.
            int bx = x + 32 + bw, bwid = w - (bx - x) - 46;
            int by = yy + (modeRowH - 12) / 2;
            int tc = Ui.tierBadgeColor(r.tier());
            com.oceranked.Ui.fill(ctx, bx, by, bx + bwid, by + 12, Ui.withAlpha(tc, 0.12f));
            // Bars grow out to their length as the panel opens, one after another.
            float grow = com.oceranked.Motion.outQuint(anim(0.12f + i * 0.025f, 0.45f));
            com.oceranked.Ui.fill(ctx, bx, by, bx + Math.max(2, Math.round(bwid * Ui.clamp01(r.barFill()) * grow)), by + 12, Ui.withAlpha(tc, 0.45f));
            Ui.text(ctx, m.name(), bx + 4, by + 3, Ui.WHITE);
            Ui.textRight(ctx, r.wins + "-" + r.losses, x + w - 8, yy + (modeRowH - 7) / 2, Ui.GRAY);
        }
        if (modeMaxScroll > 0) {
            ctx.disableScissor();
            // a thin scroll indicator on the right edge
            int trackH = modeRowsBottom - ry, thumb = Math.max(12, trackH * trackH / (trackH + modeMaxScroll));
            int ty = ry + Math.round((trackH - thumb) * (modeScroll / (float) modeMaxScroll));
            com.oceranked.Ui.fill(ctx, x + w - 3, ty, x + w - 1, ty + thumb, Ui.withAlpha(Ui.WHITE, 0.25f));
        }
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double h, double v) {
        if (modeMaxScroll > 0 && mouseX >= rx && mouseX < rx + rw && mouseY >= modeRowsTop && mouseY < modeRowsBottom) {
            modeScroll = Math.max(0, Math.min(modeMaxScroll, modeScroll - (int) Math.round(v * modeRowH)));
            return true;
        }
        if (mouseX >= cx && mouseX < cx + cw && mouseY >= recentTop && mouseY < recentBottom) {
            recentScroll = Math.max(0, recentScroll - (int) Math.signum(v));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, h, v);
    }

    @Override
    protected Screen backScreen() {
        return parent;
    }
}
