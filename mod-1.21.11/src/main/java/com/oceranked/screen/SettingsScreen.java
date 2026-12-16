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
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.List;

/** Gameplay toggles, the server pool, Discord linking and the backend address, as a two-column settings list. */
public class SettingsScreen extends OceScreen {
    private static final int LABEL_H = 14;

    private final Screen parent;
    private TextFieldWidget apiField;
    private String linkCode;
    private String apiBefore;

    private int panelX, panelY, panelW, panelH;
    private final List<int[]> labels = new ArrayList<>();       // x, y, index into labelText
    private final List<String> labelText = new ArrayList<>();
    private int fieldX, fieldY, fieldW;

    public SettingsScreen(Screen parent) {
        super(Text.literal("OCE Ranked Settings"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        Config cfg = Config.get();
        if (apiBefore == null) apiBefore = cfg.apiUrl;
        labels.clear();
        labelText.clear();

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
        addDrawableChild(new SettingRow(leftX, y, colW, rowH, "Auto duel", "Sends and accepts duels for you",
                () -> cfg.autoDuel, b -> { cfg.autoDuel = !cfg.autoDuel; Config.save(); }));
        y += rowH;
        addDrawableChild(new SettingRow(leftX, y, colW, rowH, "Match bar", "Live score at the top",
                () -> cfg.showHud, b -> { cfg.showHud = !cfg.showHud; Config.save(); }));
        y += rowH;
        addDrawableChild(new SettingRow(leftX, y, colW, rowH, "Record replays", "For the replay viewer",
                () -> cfg.recordReplays, b -> { cfg.recordReplays = !cfg.recordReplays; Config.save(); }));
        y += rowH + 6;
        y = label("Appearance", leftX, y);
        addDrawableChild(new SettingRow(leftX, y, colW, rowH, "Custom background",
                com.oceranked.Background.usingCustom() ? "Using your own image" : "Use your own image in the menus",
                () -> com.oceranked.Background.usingCustom() ? "Change" : "Choose",
                b -> client.setScreen(new BackgroundScreen(this))));
        y += rowH + 6;
        y = label("Account", leftX, y);
        addDrawableChild(new SettingRow(leftX, y, colW, rowH, "Discord",
                Live.linked ? "Linked" : "Tier role and queueing",
                () -> linkCode == null ? (Live.linked ? "Relink" : "Link") : "error".equals(linkCode) ? "Not signed in" : "/link " + linkCode,
                b -> { linkCode = "..."; Live.requestLinkCode(code -> linkCode = code == null ? "error" : code); }));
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
                        client.setScreen(new com.oceranked.screen.ConfirmDialog(yes -> {
                            if (yes) Live.setBlocked(s.id(), false);
                            client.setScreen(this);
                        }, Text.literal("Unbanned on " + s.name() + "?"), Text.literal("You'll be matched there again."))));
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
            addDrawableChild(row);
            y += rowH;
        }
        if (servers.isEmpty()) y += rowH;
        y += 6;
        y = label("Matches", rightX, y);
        addDrawableChild(new SettingRow(rightX, y, colW, rowH, "Join automatically", "When the server is picked",
                () -> cfg.autoJoinServer, b -> { cfg.autoJoinServer = !cfg.autoJoinServer; Config.save(); }));
        y += rowH;
        addDrawableChild(new SettingRow(rightX, y, colW, rowH, "Leave after the match", "If you joined from the queue",
                () -> cfg.leaveAfterMatch, b -> { cfg.leaveAfterMatch = !cfg.leaveAfterMatch; Config.save(); }));
        y += rowH + 6;
        y = label("Connection", rightX, y);
        fieldX = rightX;
        fieldY = y;
        fieldW = colW;
        apiField = new TextFieldWidget(textRenderer, fieldX + 6, fieldY + 6, fieldW - 12, 12, Text.literal("Server address"));
        apiField.setDrawsBackground(false);
        apiField.setTextShadow(false);
        apiField.setEditableColor(Ui.WHITE);
        apiField.setMaxLength(200);
        apiField.setText(cfg.apiUrl == null || cfg.apiUrl.isBlank() ? Config.api() : cfg.apiUrl);
        addDrawableChild(apiField);
        int rightBottom = y + 20;

        panelH = Math.max(leftBottom, rightBottom) + 8 - panelY;
        int doneY = Math.min(panelY + panelH + 8, height - 24);
        addDrawableChild(FlatButton.of(Text.literal("Done"), b -> close()).dimensions(width / 2 - 50, doneY, 100, 20)
                .style(FlatButton.Style.PRIMARY).build());
    }

    private int label(String text, int x, int y) {
        labelText.add(text);
        labels.add(new int[]{x, y, labelText.size() - 1});
        return y + LABEL_H;
    }

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        renderBackground(ctx, mouseX, mouseY, delta);
        Ui.textBold(ctx, "Settings", panelX, 16, Ui.WHITE);
        Ui.textRight(ctx, "OCE Ranked " + com.oceranked.OceRankedClient.version(), panelX + panelW, 16, Ui.DARK_GRAY);
        Ui.panel(ctx, panelX, panelY, panelW, panelH);
        for (int[] l : labels) Ui.label(ctx, labelText.get(l[2]), l[0] + 6, l[1] + 3);
        Ui.inset(ctx, fieldX, fieldY, fieldW, 22);
        if (apiField.isFocused()) Ui.outline(ctx, fieldX, fieldY, fieldW, 22, Ui.ACCENT);
        for (var child : children()) if (child instanceof net.minecraft.client.gui.Drawable d) d.render(ctx, mouseX, mouseY, delta);
        if (Live.servers.isEmpty() && !labels.isEmpty()) {
            int[] servers = labels.get(labelText.indexOf("Servers"));
            Ui.text(ctx, "Connect to see the servers.", servers[0] + 6, servers[1] + LABEL_H + 8, Ui.DARK_GRAY);
        }
    }

    @Override
    public void close() {
        Config cfg = Config.get();
        String typed = apiField.getText().trim();
        cfg.apiUrl = typed.equals(Config.api()) && (apiBefore == null || apiBefore.isBlank()) ? "" : typed;
        boolean changed = !cfg.apiUrl.equals(apiBefore == null ? "" : apiBefore);
        if (changed) {
            cfg.token = "";
            cfg.tokenUuid = "";
        }
        Config.save();
        if (changed) Live.reconnect();
        client.setScreen(parent);
    }

    @Override
    protected Screen backScreen() {
        return parent;
    }
}
