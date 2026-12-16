/*
 * OCE Ranked, created by uumarlow.
 * Copyright (c) 2026 uumarlow. All rights reserved. See LICENSE.
 */
package com.oceranked.screen;

import com.oceranked.Ui;
import com.oceranked.net.Live;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.List;

/** Report an opponent to staff, with a reason and optional details. Sent to the staff Discord channel. */
public class PlayerReportScreen extends OceScreen {
    private static final String[][] REASONS = {
            {"cheating", "Cheating / hacked client"}, {"reach", "Reach"}, {"autoclicker", "Autoclicker / triggerbot"},
            {"boosting", "Boosting / win trading"}, {"wrong_kit", "Wrong kit or gamemode"}, {"disconnect", "Disconnect abuse"},
            {"toxicity", "Toxicity"}, {"other", "Other"}};

    private final Screen parent;
    private final String player, matchId;
    private String reason;
    private TextFieldWidget details;
    private final List<ButtonWidget> reasonButtons = new ArrayList<>();
    private ButtonWidget send;
    private String status = "", error = "";
    private boolean sending;

    public PlayerReportScreen(Screen parent, String player, String matchId) {
        super(Text.literal("Report Player"));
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
            ButtonWidget b = addDrawableChild(com.oceranked.widget.FlatButton.of(Text.literal(label(r)), w -> {
                reason = r[0];
                refresh();
            }).dimensions(x, y + (i / 2) * 22, 150, 20).build());
            reasonButtons.add(b);
        }
        y += 4 * 22 + 16;
        details = new TextFieldWidget(textRenderer, cx - 152, y, 304, 20, Text.literal("Details"));
        details.setMaxLength(500);
        details.setPlaceholder(Text.literal("What happened? (optional)"));
        addDrawableChild(details);
        y += 30;
        send = addDrawableChild(com.oceranked.widget.FlatButton.of(Text.literal("Send report"), b -> submit()).dimensions(cx - 152, y, 150, 20).build());
        addDrawableChild(com.oceranked.widget.FlatButton.of(Text.literal("Cancel"), b -> close()).dimensions(cx + 2, y, 150, 20).build());
        refresh();
    }

    private String label(String[] r) {
        return (r[0].equals(reason) ? "> " : "") + r[1];
    }

    private void refresh() {
        for (int i = 0; i < REASONS.length; i++) reasonButtons.get(i).setMessage(Text.literal(label(REASONS[i])));
        if (send != null) send.active = reason != null && !sending;
    }

    private void submit() {
        if (reason == null || sending) return;
        sending = true;
        status = "Sending…";
        error = "";
        refresh();
        Live.reportPlayer(player, matchId, reason, details.getText(), err -> {
            sending = false;
            if (err == null) {
                Ui.toast("Report sent", "Staff will review " + player + ".");
                close();
            } else {
                status = "";
                error = err;
                refresh();
            }
        });
    }

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        renderBackground(ctx, mouseX, mouseY, delta); // sets up this screen's fade (the background itself is already drawn)
        super.render(ctx, mouseX, mouseY, delta);
        int cx = width / 2, y = Math.max(46, height / 2 - 70);
        Ui.popText(ctx, "Report " + player, cx, y - 30, 1.5f, Ui.WHITE);
        Ui.textCentered(ctx, "Pick a reason. Staff see the match, both players' stats and the replay.", cx, y - 14, Ui.GRAY);
        if (!error.isEmpty()) Ui.textCentered(ctx, error, cx, height - 22, Ui.RED);
        else if (!status.isEmpty()) Ui.textCentered(ctx, status, cx, height - 22, Ui.GRAY);
        else Ui.textCentered(ctx, "False reports waste staff time. Up to 5 reports a day.", cx, height - 22, Ui.DARK_GRAY);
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
