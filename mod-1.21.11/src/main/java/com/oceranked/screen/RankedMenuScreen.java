/*
 * OCE Ranked, created by uumarlow.
 * Copyright (c) 2026 uumarlow. All rights reserved. See LICENSE.
 */
package com.oceranked.screen;

import com.oceranked.Config;
import com.oceranked.ModeInfo;
import com.oceranked.TrSystem;
import com.oceranked.OceRankedClient;
import com.oceranked.Ui;
import com.oceranked.net.Live;
import com.oceranked.widget.MenuLink;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.client.gui.screen.multiplayer.MultiplayerScreen;
import net.minecraft.client.gui.screen.multiplayer.MultiplayerWarningScreen;
import net.minecraft.client.gui.screen.option.OptionsScreen;
import net.minecraft.client.gui.screen.world.SelectWorldScreen;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * The OCE Ranked home: the menu replaces the title screen (and is the in-game ranked menu). The background is left
 * to speak; a typographic index sits on the left with "Play" as its heading, the hub's top bar above.
 */
public class RankedMenuScreen extends OceScreen {
    @Nullable private final Screen parent;
    private final boolean queueOnOpen;
    private boolean queueRequested;
    private boolean mainMenu;
    /** The left edge everything on the home screen lines up on (the settings icon's left edge). */
    private static final int COLUMN = 10;
    private int menuX, menuTop, menuBottom;
    private int linkIndex;
    private int shownStaffLevel = Live.staffLevel;

    public RankedMenuScreen(@Nullable Screen parent) {
        this(parent, false);
    }

    /** startSearching: "Queue Again" on the results screen goes straight to the queue. */
    public RankedMenuScreen(@Nullable Screen parent, boolean startSearching) {
        super(Text.literal("OCE Ranked"));
        this.parent = parent;
        this.queueOnOpen = startSearching;
    }

    @Override
    protected boolean hubScreen() {
        return true;
    }

    @Override
    protected void init() {
        mainMenu = !inWorld();
        addChrome(true, () -> {
            if (mainMenu) client.scheduleStop();
            else close();
        });

        linkIndex = 0;
        boolean compact = height < 260;
        // One column, lined up with the left edge of the top-left icons: links start 8 in from the accent bar.
        menuX = COLUMN - 8;
        int lineH = compact ? 13 : 15;
        int items = (mainMenu ? 8 : 6) + (Live.updateVersion != null ? 1 : 0);
        int blockH = 30 + 10 + items * lineH + 10;
        menuTop = Math.max(CHROME_H + 20, (height - blockH) / 2 - 6);
        int y = menuTop;

        ModeInfo m = ModeInfo.of(Config.get().mode);
        Live.Rating r = Live.rating(m.id());
        addDrawableChild(new MenuLink(menuX, y, 200, true, "PLAY", b -> client.setScreen(new PlayScreen(this, false)))
                .hint(m.name() + "  ·  " + (r.placed ? r.tier() : "Placing " + r.games + "/" + TrSystem.PLACEMENT_GAMES)));
        y += 30 + 10;
        y = link(y, lineH, "Profile", () -> client.setScreen(new ProfileScreen(this)));
        y = link(y, lineH, "Leaderboards", () -> client.setScreen(new LeaderboardScreen(this)));
        y = link(y, lineH, "Settings", () -> client.setScreen(new SettingsScreen(this)));
        shownUpdate = Live.updateVersion;
        if (Live.updateVersion != null) {
            String url = Live.updateUrl;
            y = link(y, lineH, "Update to " + Live.updateVersion, () -> net.minecraft.util.Util.getOperatingSystem().open(url));
        }
        y += 8;
        if (mainMenu) {
            y = link(y, lineH, "Singleplayer", () -> client.setScreen(new SelectWorldScreen(this)));
            y = link(y, lineH, "Multiplayer", () -> client.setScreen(client.options.skipMultiplayerWarning
                    ? new MultiplayerScreen(this) : new MultiplayerWarningScreen(this)));
            y = link(y, lineH, "Options", () -> client.setScreen(new OptionsScreen(this, client.options)));
            y = link(y, lineH, "Vanilla menu", () -> {
                OceRankedClient.showVanillaTitle = true;
                client.setScreen(new TitleScreen());
            });
        } else {
            y = link(y, lineH, "Options", () -> client.setScreen(new OptionsScreen(this, client.options)));
            y = link(y, lineH, "Back to game", this::close);
        }
        menuBottom = y;

        Live.refresh(m.id(), false);
        if (queueOnOpen && !queueRequested) {
            queueRequested = true;
            client.setScreen(new PlayScreen(this, true));
        }
    }

    private int link(int y, int lineH, String label, Runnable action) {
        addDrawableChild(new MenuLink(menuX, y, 160, false, label, b -> action.run()).delay(opening() ? 40 + (linkIndex++) * com.oceranked.Motion.STAGGER : 0));
        return y + lineH;
    }

    private String shownUpdate;

    @Override
    public void tick() {
        if (!java.util.Objects.equals(Live.updateVersion, shownUpdate)) { clearAndInit(); return; }
        if (Live.staffLevel != shownStaffLevel) {
            shownStaffLevel = Live.staffLevel;
            clearAndInit();
        }
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return !mainMenu;
    }

    @Override
    public void close() {
        client.setScreen(parent);
    }

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        renderBackground(ctx, mouseX, mouseY, delta);
        // A faint column behind the index keeps it readable on busy custom backgrounds.
        // A soft shade behind the index (fading out to the right) keeps it readable on any background.
        int shadeW = Math.min(width, menuX + 280);
        for (int i = 0; i < 28; i++) {
            int x0 = shadeW * i / 28, x1 = shadeW * (i + 1) / 28;
            float a = 0.42f * (1f - (float) i / 28) * (1f - (float) i / 28);
            com.oceranked.Ui.fill(ctx, x0, 0, x1, height, Ui.withAlpha(0xFF060C13, a));
        }
        renderChrome(ctx);

        // Small print above the heading.
        float in = com.oceranked.Motion.outQuint(anim(0f, 0.3f));
        Ui.label(ctx, "OCE Ranked", COLUMN, menuTop - 14 + Math.round((1 - in) * 4));
        for (var child : children()) if (child instanceof net.minecraft.client.gui.Drawable d) d.render(ctx, mouseX, mouseY, delta);

        // Footer: who's around, and the latest news on the right.
        int fy = height - 14;
        String online = Live.online() ? Live.online + " online  ·  " + Live.liveMatches + " in game" : Live.message;
        com.oceranked.Ui.fill(ctx, COLUMN, fy + 2, COLUMN + 4, fy + 6, Live.online() ? Ui.GREEN : Ui.RED);
        Ui.text(ctx, online, COLUMN + 8, fy, Ui.GRAY);
        Ui.textRight(ctx, "OCE Ranked " + OceRankedClient.version(), width - 8, fy, Ui.DARK_GRAY);
        drawNews(ctx);
    }

    private void drawNews(DrawContext ctx) {
        if (Live.news.isEmpty() || width < 420) return;
        Live.News n = Live.news.get(0);
        int w = Math.min(200, width / 3), x = width - w - 12;
        List<OrderedText> lines = Ui.font().wrapLines(Ui.t(n.body()), w - 16);
        int shown = Math.min(3, lines.size());
        int h = 32 + shown * 10 + 6;
        int y = height - 24 - h;
        float in = com.oceranked.Motion.outQuint(anim(0.12f, 0.36f));
        y += Math.round((1 - in) * 6);
        Ui.pushAlpha(in);
        Ui.panel(ctx, x, y, w, h);
        Ui.label(ctx, "News", x + 8, y + 8);
        Ui.textBold(ctx, n.title(), x + 8, y + 20, Ui.WHITE);
        int yy = y + 33;
        for (int i = 0; i < shown; i++) {
            com.oceranked.Ui.drawText(ctx, Ui.font(), lines.get(i), x + 8, yy, Ui.GRAY, false);
            yy += 10;
        }
        Ui.popAlpha();
    }

    @Override
    protected Screen backScreen() {
        return parent;
    }
}
