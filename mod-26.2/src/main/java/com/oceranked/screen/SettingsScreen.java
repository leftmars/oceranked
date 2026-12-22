/*
 * OCE Ranked, created by uumarlow.
 * Copyright (c) 2026 uumarlow. All rights reserved. See LICENSE.
 */
package com.oceranked.screen;

import com.oceranked.Config;
import com.oceranked.Ui;
import com.oceranked.net.Live;
import com.oceranked.net.MatchView;
import com.oceranked.widget.FlatButton;
import com.oceranked.widget.SettingRow;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Gameplay toggles, the server pool, Discord linking and the backend address, as a two-column settings list. */
public class SettingsScreen extends OceScreen {
    private static final int LABEL_H = 14;

    private final Screen parent;
    private EditBox apiField;
    private String linkCode;
    private String apiBefore;

    private int panelX, panelY, panelW, panelH;
    private final List<int[]> labels = new ArrayList<>();       // x, y, index into labelText
    private final List<String> labelText = new ArrayList<>();
    private int fieldX, fieldY, fieldW;
    /** On small windows the list scrolls (mouse wheel) instead of running under the Done button. */
    private final List<net.minecraft.client.gui.components.AbstractWidget> scrolling = new ArrayList<>();
    private FlatButton done;
    private int scroll, maxScroll;

    public SettingsScreen(Screen parent) {
        super(Component.literal("OCE Ranked Settings"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        Config cfg = Config.get();
        if (apiBefore == null) apiBefore = cfg.apiUrl;
        labels.clear();
        labelText.clear();
        // First, so it wins the click over a row that scrolled underneath it.
        done = FlatButton.of(Component.literal("Done"), b -> onClose()).dimensions(width / 2 - 50, 0, 100, 20).style(FlatButton.Style.PRIMARY).build();
        addRenderableWidget(done);

        boolean twoCols = width >= 400;
        panelW = Math.min(twoCols ? 460 : 260, width - 16);
        panelX = (width - panelW) / 2;
        panelY = 32;
        int rowH = height < 300 ? 22 : 26;
        int colW = twoCols ? (panelW - 24) / 2 : panelW - 16;
        int leftX = panelX + 8, rightX = twoCols ? leftX + colW + 8 : leftX;

        // Left column: gameplay and account.
        int y = panelY + 8;
        y = label("Gameplay", leftX, y);
        addRenderableWidget(new SettingRow(leftX, y, colW, rowH, "Auto duel", "Sends and accepts duels for you",
                () -> cfg.autoDuel, b -> { cfg.autoDuel = !cfg.autoDuel; Config.save(); }));
        y += rowH;
        addRenderableWidget(new SettingRow(leftX, y, colW, rowH, "Match bar", "Live score at the top",
                () -> cfg.showHud, b -> { cfg.showHud = !cfg.showHud; Config.save(); }));
        y += rowH + 6;
        y = label("Appearance", leftX, y);
        addRenderableWidget(new SettingRow(leftX, y, colW, rowH, "Custom background",
                com.oceranked.Background.usingCustom() ? "Using your own image" : "Use your own image in the menus",
                () -> com.oceranked.Background.usingCustom() ? "Change" : "Choose",
                b -> minecraft.gui.setScreen(new BackgroundScreen(this))));
        y += rowH + 6;
        y = label("Account", leftX, y);
        addRenderableWidget(new SettingRow(leftX, y, colW, rowH, "Discord",
                Live.linked ? "Linked" : "Tier role and queueing",
                () -> linkCode == null ? (Live.linked ? "Relink" : "Link") : "error".equals(linkCode) ? "Not signed in" : "/link " + linkCode,
                b -> { linkCode = "..."; Live.requestLinkCode(code -> linkCode = code == null ? "error" : code); }));
        y += rowH;
        addRenderableWidget(new SettingRow(leftX, y, colW, rowH, "How it works", "Queueing, auto duel, TR and Discord",
                () -> "Open", b -> minecraft.gui.setScreen(new WalkthroughScreen(this))));
        int leftBottom = y + rowH;

        // Right column: servers and connection.
        y = twoCols ? panelY + 8 : leftBottom + 6;
        y = label("Servers", rightX, y);
        List<MatchView.Server> servers = Live.servers;
        for (MatchView.Server s : servers) {
            boolean banned = Live.blockedServers.contains(s.id());
            SettingRow row;
            if (banned) {
                row = new SettingRow(rightX, y, colW, rowH, s.name(), "Click if you were unbanned", () -> "Banned", b ->
                        minecraft.gui.setScreen(new com.oceranked.screen.ConfirmDialog(yes -> {
                            if (yes) Live.setBlocked(s.id(), false);
                            minecraft.gui.setScreen(this);
                        }, Component.literal("Unbanned on " + s.name() + "?"), Component.literal("You'll be matched there again."))));
                row.trailingColor(Ui.RED);
            } else {
                row = new SettingRow(rightX, y, colW, rowH, s.name(), s.address(),
                        () -> cfg.servers.isEmpty() || cfg.servers.contains(s.id()), b -> {
                    // Nothing ticked means "any server": the first untick turns that into an explicit list.
                    if (cfg.servers.isEmpty()) for (MatchView.Server o : Live.servers) cfg.servers.add(o.id());
                    if (!cfg.servers.remove(s.id())) cfg.servers.add(s.id());
                    if (cfg.servers.size() == Live.servers.size()) cfg.servers.clear();
                    Config.save();
                });
            }
            addRenderableWidget(row);
            y += rowH;
        }
        if (servers.isEmpty()) y += rowH;
        y += 6;
        y = label("Matches", rightX, y);
        addRenderableWidget(new SettingRow(rightX, y, colW, rowH, "Join automatically", "When the server is picked",
                () -> cfg.autoJoinServer, b -> { cfg.autoJoinServer = !cfg.autoJoinServer; Config.save(); }));
        y += rowH;
        addRenderableWidget(new SettingRow(rightX, y, colW, rowH, "Leave after the match", "If you joined from the queue",
                () -> cfg.leaveAfterMatch, b -> { cfg.leaveAfterMatch = !cfg.leaveAfterMatch; Config.save(); }));
        y += rowH + 6;
        y = label("Connection", rightX, y);
        fieldX = rightX;
        fieldY = y;
        fieldW = colW;
        apiField = new EditBox(font, fieldX + 6, fieldY + 6, fieldW - 12, 12, Component.literal("Server address"));
        apiField.setBordered(false);
        apiField.setTextShadow(false);
        apiField.setTextColor(Ui.WHITE);
        apiField.setMaxLength(200);
        apiField.setValue(cfg.apiUrl == null || cfg.apiUrl.isBlank() ? Config.api() : cfg.apiUrl);
        addRenderableWidget(apiField);
        int rightBottom = y + 20;

        int content = Math.max(leftBottom, rightBottom) + 8 - panelY;
        panelH = Math.min(content, height - 32 - panelY);
        maxScroll = content - panelH;
        done.setY(panelY + panelH + 8);
        scrolling.clear();
        for (var child : children()) if (child != done && child instanceof net.minecraft.client.gui.components.AbstractWidget w) scrolling.add(w);
        int keep = scroll;
        scroll = 0;
        scrollTo(keep);
    }

    private void scrollTo(int to) {
        to = Math.max(0, Math.min(maxScroll, to));
        int by = scroll - to;
        scroll = to;
        fieldY += by;
        for (int[] l : labels) l[1] += by;
        for (var w : scrolling) {
            w.setY(w.getY() + by);
            int mid = w.getY() + w.getHeight() / 2;
            w.visible = mid > panelY && mid < panelY + panelH;
        }
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double h, double v) {
        if (maxScroll == 0) return super.mouseScrolled(mouseX, mouseY, h, v);
        scrollTo(scroll - (int) Math.round(v * 22));
        return true;
    }

    private int label(String text, int x, int y) {
        labelText.add(text);
        labels.add(new int[]{x, y, labelText.size() - 1});
        return y + LABEL_H;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor ctx, int mouseX, int mouseY, float delta) {
        extractBackground(ctx, mouseX, mouseY, delta);
        Ui.textBold(ctx, "Settings", panelX, 16, Ui.WHITE);
        Ui.textRight(ctx, "OCE Ranked " + com.oceranked.OceRankedClient.version(), panelX + panelW, 16, Ui.DARK_GRAY);
        Ui.panel(ctx, panelX, panelY, panelW, panelH);
        if (maxScroll > 0) ctx.enableScissor(panelX, panelY + 1, panelX + panelW, panelY + panelH - 1);
        for (int[] l : labels) Ui.label(ctx, labelText.get(l[2]), l[0] + 6, l[1] + 3);
        Ui.inset(ctx, fieldX, fieldY, fieldW, 22);
        if (apiField.isFocused()) Ui.outline(ctx, fieldX, fieldY, fieldW, 22, Ui.ACCENT);
        for (var w : scrolling) w.extractRenderState(ctx, mouseX, mouseY, delta);
        if (Live.servers.isEmpty() && !labels.isEmpty()) {
            int[] servers = labels.get(labelText.indexOf("Servers"));
            Ui.text(ctx, "Connect to see the servers.", servers[0] + 6, servers[1] + LABEL_H + 8, Ui.DARK_GRAY);
        }
        if (maxScroll > 0) {
            ctx.disableScissor();
            int thumb = Math.max(12, panelH * panelH / (panelH + maxScroll)), ty = panelY + Math.round((panelH - thumb) * (scroll / (float) maxScroll));
            Ui.fill(ctx, panelX + panelW - 3, ty, panelX + panelW - 1, ty + thumb, Ui.BORDER_HI);
        }
        done.extractRenderState(ctx, mouseX, mouseY, delta);
    }

    @Override
    public void onClose() {
        Config cfg = Config.get();
        String typed = apiField.getValue().trim();
        cfg.apiUrl = typed.equals(Config.api()) && (apiBefore == null || apiBefore.isBlank()) ? "" : typed;
        boolean changed = !cfg.apiUrl.equals(apiBefore == null ? "" : apiBefore);
        if (changed) {
            cfg.token = "";
            cfg.tokenUuid = "";
        }
        Config.save();
        if (changed) Live.reconnect();
        minecraft.gui.setScreen(parent);
    }

    @Override
    protected Screen backScreen() {
        return parent;
    }
}
