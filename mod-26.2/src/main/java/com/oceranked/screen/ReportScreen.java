/*
 * OCE Ranked, created by uumarlow.
 * Copyright (c) 2026 uumarlow. All rights reserved. See LICENSE.
 */
package com.oceranked.screen;

import com.oceranked.Ui;
import com.oceranked.net.MatchView;
import com.oceranked.track.MatchTracker;
import com.oceranked.widget.IconButton;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Items;

/**
 * Manual result, for when the fight can't be picked up automatically (custom duel plugins, a crash, a no-show).
 * The backend still compares this with the opponent's report: if they disagree, staff decide.
 */
public class ReportScreen extends OceScreen {
    private final Screen parent;
    private final MatchView match;

    public ReportScreen(Screen parent, MatchView match) {
        super(Component.literal("Report Result"));
        this.parent = parent;
        this.match = match;
    }

    @Override
    protected void init() {
        int cx = width / 2, y = height / 2 - 30;
        addRenderableWidget(new IconButton(cx - 154, y, 100, 20, Component.literal("I won"), Items.GOLDEN_SWORD, 1f, b -> send("win")));
        addRenderableWidget(new IconButton(cx - 50, y, 100, 20, Component.literal("I lost"), Items.SKELETON_SKULL, 1f, b -> send("loss")));
        addRenderableWidget(new IconButton(cx + 54, y, 100, 20, Component.literal("Didn't happen"), Items.BARRIER, 1f, b -> send("abort")));
        addRenderableWidget(com.oceranked.widget.FlatButton.of(Component.literal("Back"), b -> onClose()).dimensions(cx - 50, y + 64, 100, 20).build());
    }

    private void send(String outcome) {
        MatchTracker.manualReport(match, outcome);
        minecraft.gui.setScreen(inWorld() ? null : new RankedMenuScreen(null));
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor ctx, int mouseX, int mouseY, float delta) {
        extractBackground(ctx, mouseX, mouseY, delta); // sets up this screen's fade (the background itself is already drawn)
        super.extractRenderState(ctx, mouseX, mouseY, delta);
        int cx = width / 2, y = height / 2 - 30;
        Ui.popText(ctx, "Report result", cx, y - 44, 1.5f, Ui.WHITE);
        Ui.textCentered(ctx, "vs " + match.opponent.name() + " · only if the fight wasn't picked up automatically", cx, y - 26, Ui.GRAY);
        Ui.textCentered(ctx, "\"I lost\" before the fight counts as a forfeit.", cx, y + 28, Ui.GRAY);
        Ui.textCentered(ctx, "False reports are checked against your opponent's client and replay.", cx, y + 40, Ui.DARK_GRAY);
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
