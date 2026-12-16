/*
 * OCE Ranked, created by uumarlow.
 * Copyright (c) 2026 uumarlow. All rights reserved. See LICENSE.
 */
package com.oceranked.screen;

import com.oceranked.Background;
import com.oceranked.Motion;
import com.oceranked.Ui;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;

/**
 * Base for OCERANKED screens: the background, the shared top bar, and the motion between screens.
 *
 * Moving between screens is a short crossfade: the screen you left keeps drawing underneath for a moment, fading and
 * drifting away, while the new one fades and slides in over the same, uninterrupted background. The new screen takes
 * input from its first frame, so nothing waits on an animation. Dialogs instead scale up over a dimmed copy of the
 * screen they came from, and shrink away back into it when closed.
 */
public abstract class OceScreen extends Screen {
    protected long openedAt = Motion.now();

    /** Plays the screen's opening animations again from the start. */
    public void restartAnimation() {
        openedAt = Motion.now();
    }

    protected OceScreen(Component title) {
        super(title);
    }

    protected float secondsOpen() {
        return (Motion.now() - openedAt) / 1000f;
    }

    /** 0..1 progress of an animation that starts at startSec and lasts durSec. */
    protected float anim(float startSec, float durSec) {
        return Ui.clamp01((secondsOpen() - startSec) / durSec);
    }

    // ------------------------------------------------------------------ transitions

    /** How a screen arrives and leaves. */
    protected enum Transition { PAGE, DIALOG, NONE }

    protected Transition transition() {
        return Transition.PAGE;
    }

    /** Whether this screen can be drawn underneath another during a transition (not for heavy 3D views). */
    protected boolean drawsAsLayer() {
        return true;
    }

    /** The screen this one returns to, when it has one (used to tell going forward from going back). */
    protected Screen backScreen() {
        return null;
    }

    // Between two hub screens the top bar is the same on both, so it stays perfectly still: the screen being left
    // doesn't draw it, and the one arriving draws it fully opaque.
    private static boolean chromeHidden, chromeSolid;
    private static float chromeSaved;

    /** Wrap the top bar's drawing: returns false if it shouldn't be drawn; call endChrome after when true. */
    public static boolean beginChrome() {
        if (chromeHidden) return false;
        chromeSaved = Ui.alpha;
        if (chromeSolid) Ui.alpha = 1f;
        return true;
    }

    public static void endChrome() {
        Ui.alpha = chromeSaved;
    }

    private boolean hubToHub() {
        return outgoing != null && !outgoingOnTop && hubScreen() && outgoing.hubScreen();
    }

    private static OceScreen lastDrawn;
    private static long lastDrawnAt;
    private long lastFrameAt;
    private long shownAt;
    /** The screen we came from, drawn underneath while we arrive (or behind a dialog, for as long as it's open). */
    private OceScreen outgoing;
    private boolean outgoingOnTop;
    private int direction = 1;
    private OceScreen backdrop;
    // While drawn as a layer of another screen.
    private boolean asLayer;
    private float layerAlpha = 1f;
    private boolean layerDim;
    private boolean startPending;
    private int startOffset;

    /** Called on every init: works out whether we've just been opened (as opposed to resized) and from where. */
    private void onShown() {
        long now = Motion.now();
        if (now - lastFrameAt < 150) return; // a resize or rebuild of the screen already showing
        // The clock starts on our first frame, not now: the first frame after opening can be slow, and the
        // animation shouldn't be over before it's been seen.
        startPending = true;
        startOffset = 0;
        outgoing = null;
        outgoingOnTop = false;
        backdrop = null;
        OceScreen prev = lastDrawn;
        if (prev == null || prev == this || now - lastDrawnAt > 150 || !prev.drawsAsLayer() || !drawsAsLayer()) return;
        if (prev.transition() == Transition.DIALOG && prev.backdrop == this) {
            // A dialog closing back onto us: we're already in place underneath; it shrinks away on top.
            outgoing = prev;
            outgoingOnTop = true;
            startOffset = Motion.BASE;
            return;
        }
        if (transition() == Transition.DIALOG) {
            backdrop = prev.backdrop != null && prev.transition() == Transition.DIALOG ? prev.backdrop : prev;
            return;
        }
        outgoing = prev;
        // Back = slide in from the left, forward = from the right.
        direction = prev.backScreen() == this ? -1 : 1;
    }

    /** True during init() when the screen is being opened (not resized or rebuilt while showing). */
    protected boolean opening() {
        return Motion.now() - lastFrameAt >= 150;
    }

    /** 0..1 how far this screen has arrived. */
    protected float enterProgress() {
        return Motion.progress(shownAt, Motion.BASE);
    }

    private void drawLayer(GuiGraphicsExtractor ctx, float alpha, float dx, float scale, boolean dim, float delta) {
        asLayer = true;
        layerAlpha = alpha;
        layerDim = dim;
        ctx.pose().pushMatrix();
        if (scale != 1f) {
            ctx.pose().translate(width / 2f, height / 2f);
            ctx.pose().scale(scale, scale);
            ctx.pose().translate(-width / 2f, -height / 2f);
        }
        ctx.pose().translate(dx, 0);
        try {
            extractRenderState(ctx, -10000, -10000, delta);
        } finally {
            ctx.pose().popMatrix();
            asLayer = false;
            Ui.resetAlpha();
        }
    }

    /** Draws the dimmed screen behind a dialog. */
    private void drawBackdrop(GuiGraphicsExtractor ctx, float dim, float delta) {
        if (backdrop == null) return;
        backdrop.drawLayer(ctx, 1f, 0, 1f, true, delta);
        Ui.fill(ctx, 0, 0, width, height, Ui.withAlpha(0xFF070A0E, 0.62f * dim));
    }

    /** Draws the screen behind (if any) and sets up this screen's fade and movement; ends in afterRender. */
    private void beginContent(GuiGraphicsExtractor ctx, float delta) {
        if (asLayer) {
            Ui.resetAlpha();
            Ui.pushAlpha(layerAlpha);
            syncFields();
            return;
        }
        Ui.resetAlpha();
        float t = enterProgress();
        if (transition() == Transition.DIALOG) {
            float k = Motion.outCubic(t);
            drawBackdrop(ctx, k, delta);
            if (t < 1f) applyMotion(ctx, 0, 0.96f + 0.04f * Motion.outQuint(t));
            Ui.pushAlpha(k);
            syncFields();
            return;
        }
        if (outgoing != null && !outgoingOnTop) {
            float o = Motion.progress(shownAt, Motion.BASE * 2 / 3);
            if (o >= 1f) outgoing = null;
            else {
                float oa = 1f - Motion.outCubic(o), odx = -direction * 6f * Motion.outCubic(o);
                // A dialog we're replacing takes the screen it was over with it.
                if (outgoing.transition() == Transition.DIALOG && outgoing.backdrop != null) {
                    outgoing.backdrop.drawLayer(ctx, oa, odx, 1f, true, delta);
                    Ui.fill(ctx, 0, 0, width, height, Ui.withAlpha(0xFF070A0E, 0.62f * oa));
                }
                // Its dim only matters if we don't have one of our own.
                boolean hub = hubToHub();
                chromeHidden = hub;
                outgoing.drawLayer(ctx, oa, hub ? 0 : odx, 1f, hubScreen() || inWorld(), delta);
                chromeHidden = false;
            }
        }
        chromeSolid = hubToHub() && t < 1f;
        // Between hub screens only the contents move (each animates its own panels); elsewhere the page slides.
        if (transition() == Transition.PAGE && t < 1f && !hubToHub()) {
            applyMotion(ctx, direction * 10f * (1f - Motion.outQuint(t)), 1f);
        }
        if (transition() != Transition.NONE) Ui.pushAlpha(Motion.outCubic(t));
        syncFields();
    }

    // The arriving screen's movement is applied as a plain transform and undone at the end of the frame (rather than
    // pushed and popped across two callbacks), so nothing can unbalance the matrix stack.
    private GuiGraphicsExtractor motionCtx;
    private float motionDx, motionScale = 1f;

    private void applyMotion(GuiGraphicsExtractor ctx, float dx, float scale) {
        undoMotion(ctx);
        var m = ctx.pose();
        if (scale != 1f) {
            m.translate(width / 2f, height / 2f);
            m.scale(scale, scale);
            m.translate(-width / 2f, -height / 2f);
        }
        if (dx != 0f) m.translate(dx, 0);
        motionCtx = ctx;
        motionDx = dx;
        motionScale = scale;
    }

    private void undoMotion(GuiGraphicsExtractor ctx) {
        if (motionCtx != ctx) {
            motionCtx = null;
            return;
        }
        var m = ctx.pose();
        if (motionDx != 0f) m.translate(-motionDx, 0);
        if (motionScale != 1f) {
            m.translate(width / 2f, height / 2f);
            m.scale(1f / motionScale, 1f / motionScale);
            m.translate(-width / 2f, -height / 2f);
        }
        motionCtx = null;
    }

    /** Vanilla text fields can't fade, so they appear once the screen is most of the way in. */
    private void syncFields() {
        boolean show = Ui.alpha > 0.45f;
        for (var child : children()) if (child instanceof net.minecraft.client.gui.components.EditBox tf) tf.visible = show;
    }

    /** End of our frame: undo the movement, draw a closing dialog on top, remember we were on screen. */
    private void endContent(GuiGraphicsExtractor ctx, float delta) {
        if (endedCtx == ctx) return;
        endedCtx = ctx;
        chromeSolid = chromeHidden = false;
        undoMotion(ctx);
        Ui.resetAlpha();
        if (outgoing != null && outgoingOnTop) {
            float o = Motion.progress(shownAt + Motion.BASE, Motion.BASE * 2 / 3);
            if (o >= 1f) outgoing = null;
            else {
                float k = 1f - Motion.outCubic(o);
                Ui.fill(ctx, 0, 0, width, height, Ui.withAlpha(0xFF070A0E, 0.62f * k));
                outgoing.drawLayer(ctx, k, 0, 0.97f + 0.03f * k, false, delta);
            }
        }
        long now = Motion.now();
        lastFrameAt = now;
        lastDrawn = this;
        lastDrawnAt = now;
    }

    protected boolean inWorld() {
        return minecraft != null && minecraft.level != null;
    }

    // The game makes a new DrawContext every frame, so it tells the first call of a frame from the second.
    private GuiGraphicsExtractor backgroundCtx, endedCtx;

    /**
     * The game calls this once per frame before render(), and our screens call it again at the top of render(). The
     * first call draws the background; the second sets up this screen's fade and movement (and draws the screen
     * we're leaving). So the background is only drawn once a frame.
     */
    @Override
    public void extractBackground(GuiGraphicsExtractor ctx, int mouseX, int mouseY, float delta) {
        if (asLayer) {
            // Drawn underneath another screen: that screen already drew the background; only our own dim fades.
            beginContent(ctx, delta);
            if (layerDim && !hubScreen() && !inWorld()) Ui.fill(ctx, 0, 0, width, height, 0x700B0F14);
            return;
        }
        if (backgroundCtx == ctx) {
            beginContent(ctx, delta);
            return;
        }
        backgroundCtx = ctx;
        if (startPending) {
            startPending = false;
            shownAt = Motion.now() - startOffset;
            restartAnimation();
        }
        boolean dialog = transition() == Transition.DIALOG;
        if (inWorld()) {
            super.extractBackground(ctx, mouseX, mouseY, delta);
            ctx.fill(0, 0, width, height, 0x900B0F14);
        }
        else {
            Background.render(ctx, width, height);
            // Sub-screens sit a step further back so their panels read clearly (fading in with the screen).
            if (!hubScreen() && (!dialog || backdrop == null)) {
                float k = outgoing != null && !outgoingOnTop && outgoing.hubScreen() ? Motion.outCubic(enterProgress()) : 1f;
                ctx.fill(0, 0, width, height, Ui.withAlpha(0x700B0F14, k));
            }
        }
    }

    /** The main hub screens (home, play, profile, leaderboards) show the background as it is. */
    protected boolean hubScreen() {
        return false;
    }

    // ------------------------------------------------------------------ shared top bar

    protected static final int CHROME_H = 32;
    protected com.oceranked.widget.QueuePill pill;
    private int chromeRight;

    /** Where the chrome's icons lead back to: sibling screens open with the same parent. */
    protected net.minecraft.client.gui.screens.Screen hubParent() {
        return this;
    }

    /**
     * The hub's top bar: settings, leaderboards, profile (and staff) on the left, the queue / match pill in the middle,
     * you and a close button on the right. home = the menu itself (close quits, or returns to the game).
     */
    protected void addChrome(boolean home, Runnable onClose) {
        int y = 6, x = 8;
        net.minecraft.client.gui.screens.Screen back = hubParent();
        addRenderableWidget(new com.oceranked.widget.GlyphButton(x, y, 20, "settings", "Settings", b -> minecraft.gui.setScreen(new SettingsScreen(this))));
        x += 22;
        if (!(this instanceof LeaderboardScreen))
            addRenderableWidget(new com.oceranked.widget.GlyphButton(x, y, 20, "leaderboard", "Leaderboards", b -> minecraft.gui.setScreen(new LeaderboardScreen(back))));
        else addRenderableWidget(new com.oceranked.widget.GlyphButton(x, y, 20, "leaderboard", "Leaderboards", b -> { })).active = false;
        x += 22;
        if (!(this instanceof ProfileScreen))
            addRenderableWidget(new com.oceranked.widget.GlyphButton(x, y, 20, "profile", "Profile", b -> minecraft.gui.setScreen(new ProfileScreen(back))));
        else addRenderableWidget(new com.oceranked.widget.GlyphButton(x, y, 20, "profile", "Profile", b -> { })).active = false;
        x += 22;
        if (com.oceranked.net.Live.staffLevel > 0) {
            addRenderableWidget(new com.oceranked.widget.GlyphButton(x, y, 20, "staff", "Staff", b -> minecraft.gui.setScreen(new StaffScreen(this))));
        }
        String closeTip = home ? (inWorld() ? "Back to game" : "Quit game") : "Back";
        addRenderableWidget(new com.oceranked.widget.GlyphButton(width - 28, y, 20, home ? "close" : "back", closeTip, b -> onClose.run()));
        chromeRight = width - 32;
        pill = addRenderableWidget(new com.oceranked.widget.QueuePill(width / 2, 7, this));
    }

    /** Draws the parts of the top bar that aren't buttons: you (head, name, best rank). */
    protected void renderChrome(GuiGraphicsExtractor ctx) {
        if (!beginChrome()) return;
        try {
            drawChromeIdentity(ctx);
        } finally {
            endChrome();
        }
    }

    private void drawChromeIdentity(GuiGraphicsExtractor ctx) {
        com.oceranked.net.Live.Rating best = null;
        for (com.oceranked.net.Live.Rating r : com.oceranked.net.Live.RATINGS)
            if (r.placed && (best == null || r.rank > best.rank || (r.rank == best.rank && r.tr > best.tr))) best = r;
        String name = com.oceranked.net.Live.name.isEmpty() ? com.oceranked.DemoData.playerName() : com.oceranked.net.Live.name;
        // Your best placed rank; a dash until a gamemode has finished its placement games.
        int bw = Ui.tierBadgeWidth(best == null ? "LT5" : best.tier());
        int x = chromeRight - 8 - bw;
        if (best != null) Ui.tierBadge(ctx, best.tier(), x, 10);
        else Ui.unrankedBadge(ctx, x, 10);
        x -= 6 + Ui.width(name);
        Ui.text(ctx, name, x, 12, Ui.WHITE);
        x -= 18;
        Ui.ownHead(ctx, x, 9, 14);
        com.oceranked.Ui.fill(ctx, x - 10, 9, x - 9, 23, Ui.BORDER);
    }

    /**
     * Called after every init: notes whether we've just been opened, and hooks the end of our frame. Fabric starts each
     * init with fresh screen events, so the hook is added every time (endContent ignores a second call in a frame).
     */
    public void hookTransition() {
        onShown();
        net.fabricmc.fabric.api.client.screen.v1.ScreenEvents.afterExtract(this).register((screen, ctx, mx, my, delta) -> endContent(ctx, delta));
    }
}
