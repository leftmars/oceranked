/*
 * OCE Ranked, created by uumarlow.
 * Copyright (c) 2026 uumarlow. All rights reserved. See LICENSE.
 */
package com.oceranked.screen;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.oceranked.Ui;
import com.oceranked.net.Live;
import com.oceranked.widget.FlatButton;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * Ban (or unban) a player from the in-game staff panel: pick what for and how long, add a note. Same reasons and
 * lengths as the website and Discord; the backend posts it in #punishments.
 */
public class BanDialog extends OceScreen {
    private static final String[][] REASONS = {
            {"closet_cheating", "Closet cheating"}, {"blatant_cheating", "Blatant cheating"}, {"boosting", "Boosting"}, {"alting", "Alting"},
            {"wrong_region", "Testing from a different region"}, {"dodging", "Dodging / leaving"}, {"toxicity", "Toxicity"}, {"other", "Other"}};
    private static final int[] LENGTHS = {1, 3, 7, 14, 30, 90, 0};

    private final Screen parent;
    private final String uuid, name;
    private final boolean unban;
    private final Consumer<String> done;
    private String reason;
    private int days = 30;
    private final List<FlatButton> reasonButtons = new ArrayList<>(), lengthButtons = new ArrayList<>();
    private EditBox note;
    private FlatButton confirm;
    private String error = "";
    private boolean saving;
    private int boxX, boxY, boxW, boxH;

    public BanDialog(Screen parent, String uuid, String name, boolean banned, Consumer<String> done) {
        super(Component.literal(banned ? "Unban" : "Ban"));
        this.parent = parent;
        this.uuid = uuid;
        this.name = name;
        this.unban = banned;
        this.done = done;
    }

    @Override
    protected Transition transition() {
        return Transition.DIALOG;
    }

    @Override
    protected Screen backScreen() {
        return parent;
    }

    @Override
    protected void init() {
        boxW = Math.min(340, width - 24);
        boxH = unban ? 96 : 248;
        boxX = (width - boxW) / 2;
        boxY = Math.max(8, (height - boxH) / 2);
        reasonButtons.clear();
        lengthButtons.clear();
        int x = boxX + 12, y = boxY + 54, inner = boxW - 24;
        if (!unban) {
            int bw = (inner - 4) / 2;
            for (int i = 0; i < REASONS.length; i++) {
                final String id = REASONS[i][0];
                FlatButton b = FlatButton.of(Component.literal(REASONS[i][1]), btn -> { reason = id; refresh(); })
                        .dimensions(x + (i % 2) * (bw + 4), y + (i / 2) * 20, bw, 18).build();
                reasonButtons.add(addRenderableWidget(b));
            }
            y = boxY + 152;
            int lw = (inner - 6 * 3) / 7;
            for (int i = 0; i < LENGTHS.length; i++) {
                final int d = LENGTHS[i];
                FlatButton b = FlatButton.of(Component.literal(d == 0 ? "Perm" : d + "d"), btn -> { days = d; refresh(); })
                        .dimensions(x + i * (lw + 3), y, lw, 18).build();
                lengthButtons.add(addRenderableWidget(b));
            }
            y = boxY + 190;
            note = new EditBox(font, x + 1, y + 1, inner - 2, 16, Component.literal("Note"));
            note.setMaxLength(300);
            note.setHint(Component.literal("Note (optional): shown in #punishments"));
            addRenderableWidget(note);
        }
        int by = boxY + boxH - 30, bw = (inner - 6) / 2;
        addRenderableWidget(FlatButton.of(Component.literal("Cancel"), b -> onClose()).dimensions(x, by, bw, 20).build());
        confirm = addRenderableWidget(FlatButton.of(Component.literal(unban ? "Unban " + name : "Ban " + name), b -> submit())
                .dimensions(x + bw + 6, by, bw, 20).style(unban ? FlatButton.Style.PRIMARY : FlatButton.Style.DANGER).build());
        refresh();
    }

    /** Chosen options show as selected (inactive) tab-style buttons. */
    private void refresh() {
        // The chosen reason and length are filled in; the others are outlined.
        for (int i = 0; i < reasonButtons.size(); i++)
            reasonButtons.get(i).style(REASONS[i][0].equals(reason) ? FlatButton.Style.PRIMARY : FlatButton.Style.NORMAL);
        for (int i = 0; i < lengthButtons.size(); i++)
            lengthButtons.get(i).style(LENGTHS[i] == days ? FlatButton.Style.PRIMARY : FlatButton.Style.NORMAL);
        if (confirm != null) confirm.active = !saving && (unban || reason != null);
    }

    private void submit() {
        JsonObject b = new JsonObject();
        b.addProperty("banned", !unban);
        if (!unban) {
            b.addProperty("reason", reason);
            b.addProperty("days", days);
            b.addProperty("note", note.getValue().trim());
        }
        saving = true;
        error = "";
        refresh();
        Live.staff("/players/" + uuid + "/ban", b, ok -> {
            minecraft.gui.setScreen(parent);
            done.accept(unban ? name + " unbanned." : name + " banned for " + label(reason) + (days > 0 ? " (" + days + " days)." : " (permanent)."));
        }, err -> { saving = false; error = err; refresh(); });
    }

    private static String label(String id) {
        for (String[] r : REASONS) if (r[0].equals(id)) return r[1].toLowerCase();
        return id;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor ctx, int mouseX, int mouseY, float delta) {
        extractBackground(ctx, mouseX, mouseY, delta);
        Ui.panel(ctx, boxX, boxY, boxW, boxH);
        Ui.fill(ctx, boxX, boxY, boxX + boxW, boxY + 2, unban ? Ui.ACCENT : Ui.RED);
        Ui.textBold(ctx, unban ? "Unban " + name + "?" : "Ban " + name + " from ranked", boxX + 12, boxY + 12, Ui.WHITE);
        if (unban) {
            Ui.text(ctx, "They can sign in and queue again straight away.", boxX + 12, boxY + 28, Ui.GRAY);
            Ui.text(ctx, "It's posted in #punishments.", boxX + 12, boxY + 40, Ui.GRAY);
        } else {
            Ui.text(ctx, "Signs them out of the mod and posts it in #punishments.", boxX + 12, boxY + 26, Ui.DARK_GRAY);
            Ui.label(ctx, "Reason", boxX + 12, boxY + 42);
            Ui.label(ctx, "Length", boxX + 12, boxY + 140);
            Ui.label(ctx, "Note", boxX + 12, boxY + 178);
        }
        if (!error.isEmpty()) Ui.textCentered(ctx, error, boxX + boxW / 2, boxY + boxH - 42, Ui.RED);
        for (var child : children()) if (child instanceof net.minecraft.client.gui.components.Renderable d) d.extractRenderState(ctx, mouseX, mouseY, delta);
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(parent);
    }
}
