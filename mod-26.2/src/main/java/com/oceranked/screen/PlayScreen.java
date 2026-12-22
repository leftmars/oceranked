/*
 * OCE Ranked, created by uumarlow.
 * Copyright (c) 2026 uumarlow. All rights reserved. See LICENSE.
 */
package com.oceranked.screen;

import com.oceranked.Background;
import com.oceranked.Config;
import com.oceranked.ModeInfo;
import com.oceranked.TrSystem;
import com.oceranked.Ui;
import com.oceranked.net.Live;
import com.oceranked.widget.FlatButton;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Util;

import java.util.ArrayList;
import java.util.List;

/**
 * Choosing a gamemode: one card per mode in a row that scrolls to keep your pick in the middle. Each card carries the
 * mode's kit icon over a slice of the sea chart, your rank and TR in that mode. "Ready" queues; the top bar's pill
 * keeps the timer while you look around the other screens.
 */
public class PlayScreen extends OceScreen {
    private final Screen parent;
    private final boolean startQueue;
    private static int selected = ModeInfo.indexOf(Config.get().mode);

    private int cardW, cardH, gap, cardsTop;
    private float scroll = Float.NaN;
    private long lastFrame;
    private final float[] lift = new float[ModeInfo.ALL.size()];
    private FlatButton ready, queueAll;

    public PlayScreen(Screen parent, boolean startQueue) {
        super(Component.literal("Play"));
        this.parent = parent;
        this.startQueue = startQueue;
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
        cardW = Math.max(70, Math.min(104, Math.round((height - CHROME_H) * 0.30f)));
        cardH = Math.round(cardW * 1.38f);
        gap = 8;
        int block = cardH + 16 + 24 + 14 + 10;
        cardsTop = CHROME_H + Math.max(10, (height - CHROME_H - block) / 2);
        int by = cardsTop + cardH + 16 + 14;
        ready = addRenderableWidget(FlatButton.of(Component.literal("Ready"), b -> toggleQueue(queueModes()))
                .dimensions(width / 2 - 70, by, 140, 24).style(FlatButton.Style.PRIMARY).build());
        ready.textScale(1.1f);
        // Queue all: every gamemode at once (first match in any of them).
        queueAll = addRenderableWidget(FlatButton.of(Component.literal("Queue all"), b -> queueAll())
                .dimensions(width / 2 + 76, by + 2, 76, 20).build());
        updateReady();
        Live.refresh(mode().id(), false);
        if (startQueue && Live.queue == null) {
            toggleQueue(queueModes());
        }
    }

    /** The ticked gamemodes in card order, or just the highlighted one when nothing is ticked. */
    private List<String> queueModes() {
        List<String> ticked = new ArrayList<>();
        for (ModeInfo m : ModeInfo.ALL) if (Config.get().queueModes.contains(m.id())) ticked.add(m.id());
        return ticked.isEmpty() ? List.of(mode().id()) : ticked;
    }

    private void queueAll() {
        if (Live.queue != null) return;
        List<String> list = Config.get().queueModes;
        list.clear();
        for (ModeInfo m : ModeInfo.ALL) list.add(m.id());
        Config.save();
        Ui.sound(SoundEvents.UI_BUTTON_CLICK, 1.9f);
        toggleQueue(queueModes());
    }

    private void toggleTick(int i) {
        if (Live.queue != null) {
            Ui.toast("You're in the queue", "Leave the queue to change which gamemodes you're queueing for.");
            return;
        }
        String id = ModeInfo.ALL.get(i).id();
        List<String> list = Config.get().queueModes;
        if (!list.remove(id)) list.add(id);
        Config.save();
        Ui.sound(SoundEvents.UI_BUTTON_CLICK, list.contains(id) ? 1.9f : 1.3f);
    }

    /** Join or leave the queue for several modes at once. Modes waiting on a high tier test are skipped. */
    public static void toggleQueue(List<String> modeIds) {
        toggleQueue(modeIds.get(0), modeIds);
    }

    private ModeInfo mode() {
        return ModeInfo.ALL.get(selected);
    }

    private void select(int i) {
        i = Math.floorMod(i, ModeInfo.ALL.size());
        if (i == selected) return;
        selected = i;
        Config.get().mode = mode().id();
        Config.save();
        Ui.sound(SoundEvents.UI_BUTTON_CLICK, 1.6f);
        Live.loadBoard(mode().id());
        updateReady();
    }

    /** Join or leave the queue for a mode (shared with "Queue Again"). */
    public static void toggleQueue(String modeId) {
        toggleQueue(modeId, List.of(modeId));
    }

    private static void toggleQueue(String modeId, List<String> modeIds) {
        Minecraft mc = Minecraft.getInstance();
        if (!Live.online()) {
            if (Live.problem != null) NoticeDialog.show(Live.problem);
            else Ui.toast("Signing in", "Give it a few seconds, then press Ready again.");
            return;
        }
        if (Live.match != null && Live.match.open()) {
            mc.gui.setScreen(new MatchFoundScreen(mc.gui.screen(), Live.match));
            return;
        }
        if (Live.queue != null) {
            Live.leaveQueue();
            return;
        }
        List<String> ok = new ArrayList<>(modeIds);
        for (String id : ok) if (Live.tests.containsKey(id)) {
            Live.Test t = Live.tests.get(id);
            Ui.toast("High tier test · " + ModeInfo.of(id).name(), "Phase " + t.phase() + "/" + t.phases() + " for " + t.target() + ": you'll only meet opponents for this phase.");
            break;
        }
        Live.joinQueue(ok, err -> Ui.toast("Couldn't join the queue", err));
        Live.queue = new Live.Queue(ok.get(0), List.copyOf(ok), System.currentTimeMillis(), 1);
    }

    private void updateReady() {
        if (ready == null) return;
        boolean inMatch = Live.match != null && Live.match.open();
        boolean queued = Live.queue != null;
        int many = queueModes().size();
        ready.setMessage(Component.literal(inMatch ? "Open match" : queued ? "Leave queue" : many > 1 ? "Ready  ·  " + many + " gamemodes" : switch (Live.rating(queueModes().get(0)).series) {
            case PROMOTION -> "Ready  ·  Promotion";
            case DEMOTION -> "Ready  ·  Demotion";
            case QUALIFICATION, HT1_CHALLENGE -> "Ready  ·  High tier test";
            default -> "Ready";
        }));
        ready.style(queued && !inMatch ? FlatButton.Style.DANGER : FlatButton.Style.PRIMARY);
        if (queueAll != null) queueAll.visible = !queued && !inMatch && many < ModeInfo.ALL.size();
    }

    @Override
    public void tick() {
        updateReady();
        Live.statusTick();
    }

    // ------------------------------------------------------------------ input

    private int cardX(int i) {
        return Math.round(scroll + i * (cardW + gap));
    }

    private float targetScroll() {
        int total = ModeInfo.ALL.size() * (cardW + gap) - gap;
        if (total <= width - 32) return (width - total) / 2f;
        return width / 2f - (selected * (cardW + gap) + cardW / 2f);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent click, boolean doubled) {
        if (super.mouseClicked(click, doubled)) return true;
        if (click.button() != 0 && click.button() != 1) return false;
        for (int i = 0; i < ModeInfo.ALL.size(); i++) {
            int x = cardX(i), y = cardsTop + Math.round(lift[i]);
            // The tick box in the top-right corner (or a right-click anywhere on the card) adds the mode to a multi-queue.
            boolean box = click.x() >= x + cardW - 18 && click.x() < x + cardW && click.y() >= y && click.y() < y + 18;
            if (click.x() >= x && click.x() < x + cardW && click.y() >= y && click.y() < y + cardH && (box || click.button() == 1)) {
                toggleTick(i);
                return true;
            }
            if (click.button() != 0) continue;
            if (click.x() >= x && click.x() < x + cardW && click.y() >= y && click.y() < y + cardH) {
                if (i == selected && doubled) toggleQueue(mode().id());
                select(i);
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double h, double v) {
        if (v != 0) select(selected + (v < 0 ? 1 : -1));
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent input) {
        int k = input.key();
        if (k == 262 || k == 68) { select(selected + 1); return true; }   // right, D
        if (k == 263 || k == 65) { select(selected - 1); return true; }   // left, A
        if (k == 257 || k == 335) { toggleQueue(queueModes()); return true; } // enter
        if (k == 32) { toggleTick(selected); return true; }                     // space: tick for multi-queue
        return super.keyPressed(input);
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(parent);
    }

    // ------------------------------------------------------------------ drawing

    @Override
    public void extractRenderState(GuiGraphicsExtractor ctx, int mouseX, int mouseY, float delta) {
        long now = Util.getMillis();
        float dt = lastFrame == 0 ? 1f : Math.min(0.1f, (now - lastFrame) / 1000f);
        lastFrame = now;
        float target = targetScroll();
        if (Float.isNaN(scroll)) scroll = target;
        scroll += (target - scroll) * Math.min(1f, dt * 12f);

        extractBackground(ctx, mouseX, mouseY, delta);
        renderChrome(ctx);

        Ui.label(ctx, "Choose a gamemode", 10, CHROME_H + 10);
        Ui.labelRight(ctx, (selected + 1) + " / " + ModeInfo.ALL.size(), width - 12, CHROME_H + 10);

        Background.Image art = Background.defaultImage();
        for (int i = 0; i < ModeInfo.ALL.size(); i++) {
            int x = cardX(i);
            if (x + cardW < 0 || x > width) continue;
            boolean sel = i == selected;
            boolean hover = mouseX >= x && mouseX < x + cardW && mouseY >= cardsTop + lift[i] && mouseY < cardsTop + lift[i] + cardH;
            float want = sel ? -8 : hover ? -3 : 0;
            lift[i] += (want - lift[i]) * Math.min(1f, dt * 14f);
            // Cards surface one after another when the screen opens.
            float in = Ui.easeOut(anim(0.03f * i, 0.45f));
            int y = cardsTop + Math.round(lift[i] + (1 - in) * 24);
            drawCard(ctx, ModeInfo.ALL.get(i), i, x, y, sel, hover, in, art);
        }

        // Under the cards: what this mode is worth.
        ModeInfo m = mode();
        int iy = cardsTop + cardH + 16;
        int inQueue = Live.queues.getOrDefault(m.id(), 0);
        // No fixed TR here: what a match is worth depends on who you're matched against, shown when the match is found.
        List<String> qm = Live.queue != null ? Live.queue.modes() : queueModes();
        String wait = Live.waits.getOrDefault(m.id(), "");
        Live.Test test = Live.tests.get(m.id());
        Object[] parts = qm.size() > 1
                ? new Object[]{"Multi-queue  ", Ui.WHITE, qm.size() + " gamemodes   ·   " + qm.stream().mapToInt(id -> Live.queues.getOrDefault(id, 0)).sum() + " queuing", Ui.GRAY}
                : test != null
                ? new Object[]{m.name(), Ui.WHITE, "   High tier test for " + test.target() + "   ·   Phase " + test.phase() + "/" + test.phases(), Ui.GOLD}
                : new Object[]{m.name(), Ui.WHITE, "   First to " + m.firstTo() + "   ·   " + inQueue + " queuing" + (wait.isEmpty() ? "" : "   ·   " + wait), Ui.GRAY};
        Ui.parts(ctx, width / 2 - Ui.partsWidth(parts) / 2, iy, parts);

        for (var child : children()) if (child instanceof net.minecraft.client.gui.components.Renderable d) d.extractRenderState(ctx, mouseX, mouseY, delta);
        if (Live.queue != null) {
            int secs = (int) Math.max(0, (Live.now() - Live.queue.joinedAt()) / 1000);
            Ui.textCentered(ctx, String.format("Searching for an opponent  ·  %d:%02d", secs / 60, secs % 60), width / 2,
                    ready.getY() + ready.getHeight() + 8, Ui.GRAY);
        } else {
            Ui.textCentered(ctx, "Space or right-click to queue several  ·  Enter to queue", width / 2, ready.getY() + ready.getHeight() + 8, Ui.DARK_GRAY);
        }
    }

    private void drawCard(GuiGraphicsExtractor ctx, ModeInfo m, int i, int x, int y, boolean sel, boolean hover, float in, Background.Image art) {
        Live.Rating r = Live.rating(m.id());
        int artH = Math.min(Math.round(cardH * 0.62f), cardH - 40); // room for the name, rank and bar on small cards
        int a = Math.round(in * 255);
        if (a <= 3) return;
        com.oceranked.Ui.fill(ctx, x, y, x + cardW, y + cardH, Ui.withAlpha(0xF5121820, in));
        // Art: a slice of the sea chart under the mode's hue, with the kit's item large on top.
        ctx.enableScissor(x + 1, y + 1, x + cardW - 1, y + artH);
        if (art != null) Background.cover(ctx, art, x - (i * 53) % 220 - 40, y - 30, cardW + 260, artH + 90);
        com.oceranked.Ui.fill(ctx, x, y, x + cardW, y + artH, Ui.withAlpha((m.hue() & 0xFFFFFF) | 0x2E000000, in));
        ctx.disableScissor();
        com.oceranked.Ui.fill(ctx, x, y + artH, x + cardW, y + artH + 1, Ui.withAlpha(Ui.BORDER, in));
        int icon = 48;
        int ix = x + (cardW - icon) / 2, iy = y + Math.max(2, (artH - 12 - icon) / 2 + 2);
        // A sharp 48 px picture; items drawn by the game and stretched 3x come out blurry.
        net.minecraft.resources.Identifier big = m.bigIcon();
        if (big != null) {
            Ui.blit(ctx, big, ix, iy, 0, 0, icon, icon, icon, icon, icon, icon, Ui.withAlpha(0xFFFFFFFF, in));
        } else {
            ctx.pose().pushMatrix();
            ctx.pose().translate(ix, iy);
            ctx.pose().scale(3f, 3f);
            Ui.item(ctx, m.stack(), m.icon(), 0, 0);
            ctx.pose().popMatrix();
        }
        Ui.label(ctx, String.format("%02d", i + 1), x + 6, y + 6);
        // How busy this gamemode is right now.
        int queuing = Live.queues.getOrDefault(m.id(), 0);
        Ui.fill(ctx, x + 1, y + artH - 12, x + cardW - 1, y + artH, Ui.withAlpha(0xA60B0F14, in));
        Ui.textCentered(ctx, queuing + " queuing", x + cardW / 2, y + artH - 10, Ui.withAlpha(queuing > 0 ? Ui.GREEN : Ui.GRAY, in));

        // Name, rank, TR.
        int ty = y + artH + 7;
        Ui.textBold(ctx, m.name(), x + 7, ty, sel ? Ui.WHITE : 0xFFC9D1DA);
        int bw = r.placed ? Ui.tierBadge(ctx, r.tier(), x + 7, ty + 13) : -4; // no rank yet during placements
        String status = r.cardStatus();
        // Keep it inside the card: drop the "STR " prefix when space is tight.
        if (status.startsWith("STR ") && x + 7 + bw + 4 + Ui.width(status) > x + cardW - 5) status = status.substring(4);
        Ui.text(ctx, status, x + 7 + bw + 4, ty + 15, Ui.GRAY);
        int barY = y + cardH - 7;
        com.oceranked.Ui.fill(ctx, x + 7, barY, x + cardW - 7, barY + 2, Ui.SURFACE_3);
        com.oceranked.Ui.fill(ctx, x + 7, barY, x + 7 + Math.round((cardW - 14) * Ui.clamp01(r.barFill())), barY + 2,
                r.series == TrSystem.Series.NONE ? Ui.tierBadgeColor(r.tier()) : Ui.GOLD);

        int border = sel ? Ui.ACCENT : hover ? Ui.BORDER_HI : Ui.BORDER;
        Ui.outline(ctx, x, y, cardW, cardH, Ui.withAlpha(border, in));
        if (sel) com.oceranked.Ui.fill(ctx, x, y, x + cardW, y + 2, Ui.ACCENT);
        // Tick box for multi-queue.
        boolean ticked = Config.get().queueModes.contains(m.id());
        // Empty boxes only on the card you're on or pointing at, or once a multi-queue is being built.
        boolean showBox = ticked || sel || hover || !Config.get().queueModes.isEmpty();
        int bx = x + cardW - 14, by = y + 5;
        if (showBox) {
        com.oceranked.Ui.fill(ctx, bx, by, bx + 9, by + 9, Ui.withAlpha(ticked ? Ui.ACCENT : 0x990B0F14, in));
        Ui.outline(ctx, bx, by, 9, 9, Ui.withAlpha(ticked ? Ui.ACCENT : Ui.BORDER_HI, in * (ticked ? 1f : 0.8f)));
        if (ticked) {
            int c = Ui.withAlpha(0xFF0B0F14, in);
            com.oceranked.Ui.fill(ctx, bx + 2, by + 4, bx + 3, by + 6, c);
            com.oceranked.Ui.fill(ctx, bx + 3, by + 5, bx + 4, by + 7, c);
            com.oceranked.Ui.fill(ctx, bx + 4, by + 4, bx + 5, by + 6, c);
            com.oceranked.Ui.fill(ctx, bx + 5, by + 3, bx + 6, by + 5, c);
            com.oceranked.Ui.fill(ctx, bx + 6, by + 2, bx + 7, by + 4, c);
        }
        }
        if (Live.queue != null && Live.queue.has(m.id())) {
            float pulse = 0.4f + 0.4f * (float) Math.sin(Util.getMillis() / 260.0);
            Ui.outline(ctx, x - 2, y - 2, cardW + 4, cardH + 4, Ui.withAlpha(Ui.ACCENT, pulse));
        }
        if (!sel) com.oceranked.Ui.fill(ctx, x, y, x + cardW, y + cardH, Ui.withAlpha(0x260B0F14, in));
    }

    @Override
    protected Screen backScreen() {
        return parent;
    }
}
