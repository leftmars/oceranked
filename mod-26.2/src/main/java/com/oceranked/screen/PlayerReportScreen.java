/*
 * OCE Ranked, created by uumarlow.
 * Copyright (c) 2026 uumarlow. All rights reserved. See LICENSE.
 */
package com.oceranked.screen;

import com.oceranked.Ui;
import com.oceranked.net.Live;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Report an opponent to staff, with a reason and optional details. Sent to the staff Discord channel. */
public class PlayerReportScreen extends OceScreen {
    private static final String[][] REASONS = {
            {"cheating", "Cheating / hacked client"}, {"reach", "Reach"}, {"autoclicker", "Autoclicker / triggerbot"},
            {"boosting", "Boosting / win trading"}, {"wrong_kit", "Wrong kit or gamemode"}, {"disconnect", "Disconnect abuse"},
            {"toxicity", "Toxicity"}, {"other", "Other"}};

    private final Screen parent;
    private final String player, matchId;
    private String reason;
    private EditBox details;
    private final List<Button> reasonButtons = new ArrayList<>();
    private Button send;
    private String status = "", error = "";
    private boolean sending;

    public PlayerReportScreen(Screen parent, String player, String matchId) {
        super(Component.literal("Report Player"));
        this.parent = parent;
        this.player = player;
        this.matchId = matchId;
    }

    @Override
    protected void init() {
        int cx = width / 2, y = Math.max(46, height / 2 - 70);
        reasonButtons.clear();
        for (int i = 0; i < REASONS.length; i++) {
            String[] r = REASONS[i];
            int x = i % 2 == 0 ? cx - 152 : cx + 2;
            Button b = addRenderableWidget(com.oceranked.widget.FlatButton.of(Component.literal(label(r)), w -> {
                reason = r[0];
                refresh();
            }).dimensions(x, y + (i / 2) * 22, 150, 20).build());
            reasonButtons.add(b);
        }
        y += 4 * 22 + 16;
        details = new EditBox(font, cx - 152, y, 304, 20, Component.literal("Details"));
        details.setMaxLength(500);
        details.setHint(Component.literal("What happened? (optional)"));
        addRenderableWidget(details);
        y += 30;
        send = addRenderableWidget(com.oceranked.widget.FlatButton.of(Component.literal("Send report"), b -> submit()).dimensions(cx - 152, y, 150, 20).build());
        addRenderableWidget(com.oceranked.widget.FlatButton.of(Component.literal("Cancel"), b -> onClose()).dimensions(cx + 2, y, 150, 20).build());
        refresh();
    }

    private String label(String[] r) {
        return (r[0].equals(reason) ? "> " : "") + r[1];
    }

    private void refresh() {
        for (int i = 0; i < REASONS.length; i++) reasonButtons.get(i).setMessage(Component.literal(label(REASONS[i])));
        if (send != null) send.active = reason != null && !sending;
    }

    private void submit() {
        if (reason == null || sending) return;
        sending = true;
        status = "Sending…";
        error = "";
        refresh();
        Live.reportPlayer(player, matchId, reason, details.getValue(), err -> {
            sending = false;
            if (err == null) {
                Ui.toast("Report sent", "Staff will review " + player + ".");
                onClose();
            } else {
                status = "";
                error = err;
                refresh();
            }
        });
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor ctx, int mouseX, int mouseY, float delta) {
        extractBackground(ctx, mouseX, mouseY, delta); // sets up this screen's fade (the background itself is already drawn)
        super.extractRenderState(ctx, mouseX, mouseY, delta);
        int cx = width / 2, y = Math.max(46, height / 2 - 70);
        Ui.popText(ctx, "Report " + player, cx, y - 30, 1.5f, Ui.WHITE);
        Ui.textCentered(ctx, "Pick a reason. Staff see the match, both players' stats and the replay.", cx, y - 14, Ui.GRAY);
        if (!error.isEmpty()) Ui.textCentered(ctx, error, cx, height - 22, Ui.RED);
        else if (!status.isEmpty()) Ui.textCentered(ctx, status, cx, height - 22, Ui.GRAY);
        else Ui.textCentered(ctx, "False reports waste staff time. Up to 5 reports a day.", cx, height - 22, Ui.DARK_GRAY);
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
