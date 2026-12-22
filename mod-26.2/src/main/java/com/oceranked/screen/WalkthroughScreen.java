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
import com.oceranked.net.Notice;
import com.oceranked.widget.FlatButton;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/** How OCE Ranked works, in four short pages. Opens once by itself; Settings has it after that. */
public class WalkthroughScreen extends OceScreen {
    private record Page(String title, String... points) {}

    private static final List<Page> PAGES = List.of(
            new Page("Finding a match",
                    "Press PLAY and tick the gamemodes you want. You can tick as many as you like.",
                    "Ready looks for a match in the ones you ticked. Queue all looks in every gamemode at once.",
                    "When a match is found, vote for a server and press Join. You both have a few minutes to get there."),
            new Page("Auto duel",
                    "Once you're both on the server, the mod sends the duel and accepts it for you, with the right kit and rounds.",
                    "It only ever types duel commands. If it can't start the duel, it tells you what to type.",
                    "Would you rather do it yourself? Turn Auto duel off in Settings."),
            new Page("TR and strike score",
                    "Your first " + TrSystem.PLACEMENT_GAMES + " games in a gamemode decide your starting rank.",
                    "After that, wins give you TR and losses take it away. At 100 TR you play for the next rank.",
                    "From LT2 up you have a strike score instead. A clear win moves it more than a close one, and 30 opens your next high tier test."),
            new Page("Link your Discord",
                    "Linking gives you your tier role and lets the bot message you when you rank up or a test opens.",
                    "Press Get code, then type the command you see above in the Discord server.",
                    "You can do this later: it's in Settings too."));

    private final Screen parent;
    private int page;
    private String linkCode;
    private List<List<FormattedCharSequence>> lines = List.of();
    private int boxX, boxY, boxW, boxH;

    public WalkthroughScreen(Screen parent) {
        super(Component.literal("How OCE Ranked works"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        boxW = Math.min(330, width - 24);
        // Every page is as tall as the longest one, so the buttons stay put.
        int tallest = 0;
        for (Page p : PAGES) tallest = Math.max(tallest, textHeight(wrap(p)));
        lines = wrap(PAGES.get(page));
        boxH = 34 + 40 + 8 + tallest + 4 + 20 + 10;
        boxX = (width - boxW) / 2;
        boxY = Math.max(4, (height - boxH) / 2);
        boolean last = page == PAGES.size() - 1;
        int by = boxY + boxH - 30, right = boxX + boxW - 12;
        addRenderableWidget(FlatButton.of(Component.literal(last ? "Done" : "Next"), b -> { if (last) onClose(); else go(page + 1); })
                .dimensions(right - 70, by, 70, 20).style(FlatButton.Style.PRIMARY).build());
        if (page > 0) addRenderableWidget(FlatButton.of(Component.literal("Back"), b -> go(page - 1)).dimensions(right - 126, by, 50, 20).build());
        if (!last) addRenderableWidget(FlatButton.of(Component.literal("Skip"), b -> onClose()).dimensions(boxX + 12, by, 50, 20).build());
        else addRenderableWidget(FlatButton.of(Component.literal(gotCode() || Live.linked ? "Open Discord" : "Get code"), b -> discord())
                .dimensions(boxX + 12, by, 84, 20).build());
    }

    private List<List<FormattedCharSequence>> wrap(Page p) {
        List<List<FormattedCharSequence>> out = new ArrayList<>();
        for (String s : p.points()) out.add(Ui.font().split(Ui.t(s), boxW - 36));
        return out;
    }

    private static int textHeight(List<List<FormattedCharSequence>> points) {
        int h = 0;
        for (List<FormattedCharSequence> p : points) h += p.size() * 10 + 5;
        return h;
    }

    private void go(int to) {
        if (to < 0 || to >= PAGES.size()) return;
        page = to;
        rebuildWidgets();
    }

    private boolean gotCode() {
        return linkCode != null && linkCode.length() > 3;
    }

    private void discord() {
        if (gotCode() || Live.linked) {
            net.minecraft.util.Util.getPlatform().openUri(Notice.DISCORD);
            return;
        }
        linkCode = "...";
        Live.requestLinkCode(code -> {
            linkCode = code == null ? "" : code;
            if (page == PAGES.size() - 1) rebuildWidgets();
        });
    }

    @Override
    public boolean keyPressed(KeyEvent input) {
        if (input.key() == 262) { go(page + 1); return true; }   // right
        if (input.key() == 263) { go(page - 1); return true; }   // left
        return super.keyPressed(input);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor ctx, int mouseX, int mouseY, float delta) {
        extractBackground(ctx, mouseX, mouseY, delta);
        Ui.panel(ctx, boxX, boxY, boxW, boxH);
        Ui.bigTextBold(ctx, PAGES.get(page).title(), boxX + 12, boxY + 12, 1.25f, Ui.WHITE);
        Ui.labelRight(ctx, (page + 1) + " of " + PAGES.size(), boxX + boxW - 12, boxY + 14);

        int px = boxX + 12, py = boxY + 34, pw = boxW - 24;
        Ui.inset(ctx, px, py, pw, 36);
        switch (page) {
            case 0 -> drawModes(ctx, px, py, pw);
            case 1 -> drawDuel(ctx, px, py, pw);
            case 2 -> drawScores(ctx, px, py, pw);
            default -> Ui.textBoldCentered(ctx, gotCode() ? "/link " + linkCode : Live.linked ? "Your Discord is linked"
                    : "...".equals(linkCode) ? "Getting your code…" : "".equals(linkCode) ? "No code yet: you need to be signed in" : "/link your-code", px + pw / 2, py + 14,
                    gotCode() || Live.linked ? Ui.GREEN : Ui.GRAY);
        }

        int y = py + 44;
        for (List<FormattedCharSequence> point : lines) {
            Ui.fill(ctx, px + 1, y + 2, px + 4, y + 5, Ui.ACCENT);
            for (FormattedCharSequence l : point) {
                Ui.drawText(ctx, Ui.font(), l, px + 10, y, 0xFFC9D1DA, false);
                y += 10;
            }
            y += 5;
        }
        for (var child : children()) if (child instanceof net.minecraft.client.gui.components.Renderable d) d.extractRenderState(ctx, mouseX, mouseY, delta);
    }

    /** Gamemode icons with some of them ticked, like the cards on the Play screen. */
    private void drawModes(GuiGraphicsExtractor ctx, int x, int y, int w) {
        int n = Math.min(ModeInfo.ALL.size(), (w - 12) / 34);
        int left = x + (w - n * 34) / 2;
        for (int i = 0; i < n; i++) {
            int ix = left + i * 34 + 5;
            boolean ticked = i % 3 == 0;
            Ui.outline(ctx, ix, y + 6, 24, 24, ticked ? Ui.ACCENT : Ui.BORDER_HI);
            Ui.modeIcon(ctx, ModeInfo.ALL.get(i), ix + 4, y + 10);
            if (ticked) Ui.fill(ctx, ix + 18, y + 8, ix + 22, y + 12, Ui.ACCENT);
        }
    }

    private void drawDuel(GuiGraphicsExtractor ctx, int x, int y, int w) {
        Ui.parts(ctx, x + 10, y + 7, "/duel Opponent", Ui.WHITE);
        Ui.parts(ctx, x + 10, y + 21, "Duel accepted. ", Ui.GREEN, "Good luck!", Ui.GRAY);
        Ui.textRight(ctx, Config.get().autoDuel ? "Auto duel is on" : "Auto duel is off", x + w - 10, y + 7, Ui.DARK_GRAY);
    }

    private void drawScores(GuiGraphicsExtractor ctx, int x, int y, int w) {
        int half = w / 2;
        int bw = Ui.tierBadge(ctx, "HT4", x + 10, y + 6);
        Ui.text(ctx, "76 TR", x + 14 + bw, y + 8, Ui.WHITE);
        Ui.trBar(ctx, x + 10, y + 24, half - 20, 0.76f, TrSystem.Series.NONE);
        bw = Ui.tierBadge(ctx, "LT2", x + half + 10, y + 6);
        Ui.text(ctx, "Strike 24", x + half + 14 + bw, y + 8, Ui.WHITE);
        Ui.trBar(ctx, x + half + 10, y + 24, half - 20, 0.6f, TrSystem.Series.NONE);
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
