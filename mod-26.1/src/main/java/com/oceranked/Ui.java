/*
 * OCE Ranked, created by uumarlow.
 * Copyright (c) 2026 uumarlow. All rights reserved. See LICENSE.
 */
package com.oceranked;

import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.PlayerFaceExtractor;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.entity.player.PlayerSkin;

/**
 * The mod's visual system. One dark surface palette, one accent colour, flat shapes with hairline borders and
 * shadowless text. Every screen draws through these helpers so the whole mod stays consistent.
 */
public final class Ui {
    private Ui() {}

    // ---------- palette ----------
    public static final int BG = 0xE60B0F14;          // full-screen dim behind menus in game
    public static final int SURFACE = 0xF2121820;     // panels
    public static final int SURFACE_2 = 0xFF19212B;   // controls, rows, read-outs
    public static final int SURFACE_3 = 0xFF222C38;   // hovered controls
    public static final int BORDER = 0xFF28323E;
    public static final int BORDER_HI = 0xFF3A4757;
    public static final int ACCENT = 0xFF3FB6D3;      // OCE blue
    public static final int ACCENT_DIM = 0x333FB6D3;

    // Text roles. The old names are kept so every screen picks up the new palette.
    public static final int WHITE = 0xFFE7ECF1;       // primary text
    public static final int GRAY = 0xFF8D98A5;        // secondary text
    public static final int DARK_GRAY = 0xFF58636F;   // muted / disabled
    public static final int YELLOW = 0xFFE7ECF1;      // was used for headings: now plain primary text
    public static final int GREEN = 0xFF4EBE86;       // wins, gains
    public static final int RED = 0xFFE0605A;         // losses, danger
    public static final int AQUA = ACCENT;
    public static final int GOLD = 0xFFD9A441;        // series, warnings
    public static final int HOVER = 0xFFFFFFFF;

    public static final Identifier LOGO = OceRankedClient.id("textures/gui/logo.png");
    private static final int LOGO_W = 936, LOGO_H = 160;

    // ---------- panels and shapes ----------

    /** A panel: solid dark surface with a hairline border. */
    public static void panel(GuiGraphicsExtractor ctx, int x, int y, int w, int h) {
        fill(ctx, x, y, x + w, y + h, SURFACE);
        outline(ctx, x, y, w, h, BORDER);
    }

    /** A recessed read-out or control background. */
    public static void inset(GuiGraphicsExtractor ctx, int x, int y, int w, int h) {
        fill(ctx, x, y, x + w, y + h, SURFACE_2);
        outline(ctx, x, y, w, h, BORDER);
    }

    public static void outline(GuiGraphicsExtractor ctx, int x, int y, int w, int h, int color) {
        fill(ctx, x, y, x + w, y + 1, color);
        fill(ctx, x, y + h - 1, x + w, y + h, color);
        fill(ctx, x, y + 1, x + 1, y + h - 1, color);
        fill(ctx, x + w - 1, y + 1, x + w, y + h - 1, color);
    }

    public static void divider(GuiGraphicsExtractor ctx, int x, int y, int w) {
        fill(ctx, x, y, x + w, y + 1, BORDER);
    }

    /** Small uppercase section label in the muted colour, e.g. "ALL MODES". */
    public static final int LABEL = 0xFF7D8A97;

    public static void label(GuiGraphicsExtractor ctx, String s, int x, int y) {
        text(ctx, s.toUpperCase(java.util.Locale.ROOT), x, y, LABEL);
    }

    public static void labelRight(GuiGraphicsExtractor ctx, String s, int rightX, int y) {
        textRight(ctx, s.toUpperCase(java.util.Locale.ROOT), rightX, y, LABEL);
    }

    /** Darkens the world behind an in-game menu. */
    public static void dim(GuiGraphicsExtractor ctx, int w, int h) {
        fill(ctx, 0, 0, w, h, 0xB80B0F14);
    }

    public static void logo(GuiGraphicsExtractor ctx, int centerX, int y, int width) {
        int height = logoHeight(width);
        blit(ctx, LOGO, centerX - width / 2, y, 0, 0,
                width, height, LOGO_W, LOGO_H, LOGO_W, LOGO_H);
    }

    public static int logoHeight(int width) {
        return width * LOGO_H / LOGO_W;
    }

    /** Thin progress bar. */
    public static void xpBar(GuiGraphicsExtractor ctx, int x, int y, int width, float progress) {
        bar(ctx, x, y, width, progress, ACCENT);
    }

    public static void bar(GuiGraphicsExtractor ctx, int x, int y, int width, float progress, int color) {
        fill(ctx, x, y, x + width, y + 3, SURFACE_3);
        fill(ctx, x, y, x + Math.round(width * clamp01(progress)), y + 3, color);
    }

    /** Small tier tag, e.g. HT3. Returns its width. */
    public static int tierBadge(GuiGraphicsExtractor ctx, String tier, int x, int y) {
        if (tier == null) return 0;
        int c = tierBadgeColor(tier);
        int w = widthBold(tier) + 6;
        fill(ctx, x, y, x + w, y + 11, withAlpha(c, 0.22f));
        outline(ctx, x, y, w, 11, withAlpha(c, 0.55f));
        drawText(ctx, font(), tb(tier), x + 3, y + 2, tierTextColor(tier), false);
        return w;
    }

    /** A rank badge for a mode still in placement games: same size as LT5, dim, with a dash. */
    public static int unrankedBadge(GuiGraphicsExtractor ctx, int x, int y) {
        int w = widthBold("LT5") + 6;
        outline(ctx, x, y, w, 11, withAlpha(GRAY, 0.35f));
        drawText(ctx, font(), tb("–"), x + (w - widthBold("–")) / 2, y + 2, DARK_GRAY, false);
        return w;
    }

    /** The rank badge for a rating: its tier, or the unranked badge during placements. */
    public static int rankBadge(GuiGraphicsExtractor ctx, com.oceranked.TrSystem.State r, int x, int y) {
        return r.placed ? tierBadge(ctx, r.rankName(), x, y) : unrankedBadge(ctx, x, y);
    }

    /** Tier colours: 1 gold, 2 violet, 3 blue, 4 green, 5 slate. */
    public static int tierBadgeColor(String rank) {
        return switch (TrSystem.tierOf(rank)) {
            case 1 -> 0xFFD9A441;
            case 2 -> 0xFFA77BE0;
            case 3 -> 0xFF4FA8E0;
            case 4 -> 0xFF4EBE86;
            default -> 0xFF8D98A5;
        };
    }

    public static int tierTextColor(String rank) {
        return switch (TrSystem.tierOf(rank)) {
            case 1 -> 0xFFF0C46A;
            case 2 -> 0xFFC4A2F0;
            case 3 -> 0xFF8CC8F0;
            case 4 -> 0xFF86DCAE;
            default -> 0xFFB4BEC8;
        };
    }

    /** Series boxes: wins, losses, then empty boxes up to total. Returns the width drawn. */
    public static int seriesPips(GuiGraphicsExtractor ctx, int x, int y, int total, int wins, int losses) {
        for (int i = 0; i < total; i++) {
            int bx = x + i * 9;
            int fill = i < wins ? GREEN : i < wins + losses ? RED : SURFACE_3;
            fill(ctx, bx, y + 1, bx + 7, y + 8, fill);
        }
        return total * 9 - 2;
    }

    public static int seriesPips(GuiGraphicsExtractor ctx, int x, int y, TrSystem.State s) {
        return switch (s.series) {
            case PROMOTION -> seriesPips(ctx, x, y, TrSystem.PROMOTION_WINS, s.seriesWins, 0);
            case DEMOTION -> seriesPips(ctx, x, y, 3, s.seriesWins, s.seriesLosses);
            default -> 0;
        };
    }

    /** TR bar: accent normally, gold when a series is unlocked, red during a demotion series. */
    public static void trBar(GuiGraphicsExtractor ctx, int x, int y, int width, float progress, TrSystem.Series series) {
        if (series == TrSystem.Series.DEMOTION) { bar(ctx, x, y, width, 1f, withAlpha(RED, 0.6f)); return; }
        if (series != TrSystem.Series.NONE) { bar(ctx, x, y, width, 1f, GOLD); return; }
        bar(ctx, x, y, width, progress, ACCENT);
    }

    public static int tierBadgeWidth(String tier) {
        return tier == null ? 0 : widthBold(tier) + 6;
    }

    /** Recent results as small squares, newest first. */
    public static void formGuide(GuiGraphicsExtractor ctx, String results, int x, int y) {
        for (int i = 0; i < results.length(); i++) {
            int bx = x + i * 10;
            fill(ctx, bx + 1, y + 1, bx + 8, y + 8, results.charAt(i) == 'W' ? GREEN : RED);
        }
    }

    // ---------- heads ----------

    /** 8x8 example face texture drawn at any size, pixel-sharp. */
    public static void head(GuiGraphicsExtractor ctx, String head, int x, int y, int size) {
        Identifier tex = OceRankedClient.id("textures/gui/heads/" + head + ".png");
        fill(ctx, x - 1, y - 1, x + size + 1, y + size + 1, BORDER);
        blit(ctx, tex, x, y, 0, 0, size, size, 8, 8, 8, 8);
    }

    private static Supplier<PlayerSkin> ownSkin;

    /** Your real skin's face (with hat layer). Falls back to the default skin until it loads. */
    public static void ownHead(GuiGraphicsExtractor ctx, int x, int y, int size) {
        Minecraft mc = Minecraft.getInstance();
        if (ownSkin == null) ownSkin = mc.getSkinManager().createLookup(mc.getGameProfile(), false);
        fill(ctx, x - 1, y - 1, x + size + 1, y + size + 1, BORDER);
        if (!beginPop(ctx, x + size / 2f, y + size / 2f)) return;
        PlayerFaceExtractor.extractRenderState(ctx, ownSkin.get(), x, y, size);
        endPop(ctx);
    }

    private static final java.util.Map<String, Supplier<PlayerSkin>> SKINS = new java.util.concurrent.ConcurrentHashMap<>();

    /** Any player's skin by uuid (dashed or not). The default skin until the real one has loaded. */
    public static Supplier<PlayerSkin> skinOf(String uuid) {
        Minecraft mc = Minecraft.getInstance();
        java.util.UUID id;
        try {
            String u = uuid.replace("-", "");
            id = new java.util.UUID(Long.parseUnsignedLong(u.substring(0, 16), 16), Long.parseUnsignedLong(u.substring(16), 16));
        } catch (Exception e) {
            id = new java.util.UUID(0, 0);
        }
        final java.util.UUID fid = id;
        if (mc.getGameProfile().id().equals(fid)) {
            if (ownSkin == null) ownSkin = mc.getSkinManager().createLookup(mc.getGameProfile(), false);
            return ownSkin;
        }
        Supplier<PlayerSkin> skin = SKINS.computeIfAbsent(uuid, k -> {
            PlayerSkin fallback = net.minecraft.client.resources.DefaultPlayerSkin.get(fid);
            com.oceranked.net.Live.IO.execute(() -> {
                try {
                    var res = mc.services().sessionService().fetchProfile(fid, false);
                    if (res != null) {
                        mc.execute(() -> SKINS.put(k, mc.getSkinManager().createLookup(res.profile(), false)));
                    }
                } catch (Exception ignored) {
                    // Keep the default skin.
                }
            });
            return () -> fallback;
        });
        // Read through the map so a skin that finished loading is picked up.
        return () -> SKINS.getOrDefault(uuid, skin).get();
    }

    /** Any player's face by uuid (dashed or not). Shows the default skin until the real one has loaded. */
    public static void playerHead(GuiGraphicsExtractor ctx, String uuid, int x, int y, int size) {
        Supplier<PlayerSkin> skin = skinOf(uuid);
        fill(ctx, x - 1, y - 1, x + size + 1, y + size + 1, BORDER);
        if (!beginPop(ctx, x + size / 2f, y + size / 2f)) return;
        PlayerFaceExtractor.extractRenderState(ctx, skin.get(), x, y, size);
        endPop(ctx);
    }

    // ---------- items ----------

    private static final java.util.Map<net.minecraft.world.item.Item, Identifier> ITEM_TEXTURES = new java.util.HashMap<>();

    /**
     * A stack of the item, or null when stacks can't be made yet. On 26.x, item components are only bound once a
     * world's registries load, so the main menu can't create ItemStacks; it draws item textures instead.
     */
    @org.jetbrains.annotations.Nullable
    public static net.minecraft.world.item.ItemStack stack(net.minecraft.world.item.Item item) {
        try {
            return new net.minecraft.world.item.ItemStack(item);
        } catch (RuntimeException e) {
            return null;
        }
    }

    public static void item(GuiGraphicsExtractor ctx, net.minecraft.world.item.Item item, int x, int y) {
        item(ctx, null, item, x, y);
    }

    /** A gamemode's 16 px icon: its own picture when it has one, otherwise the item. */
    public static void modeIcon(GuiGraphicsExtractor ctx, com.oceranked.ModeInfo m, int x, int y) {
        Identifier small = m.smallIcon();
        if (small == null) { item(ctx, m.stack(), m.icon(), x, y); return; }
        if (!beginPop(ctx, x + 8, y + 8)) return;
        blit(ctx, small, x, y, 0, 0, 16, 16, 16, 16, 16, 16);
        endPop(ctx);
    }

    /** Draws the stack if there is one, otherwise the item's flat texture. */
    public static void item(GuiGraphicsExtractor ctx, @org.jetbrains.annotations.Nullable net.minecraft.world.item.ItemStack stack, net.minecraft.world.item.Item item, int x, int y) {
        if (stack == null && item != null) stack = stack(item);
        if (stack != null) {
            // Items can't be drawn see-through, so while things fade in they grow into place instead.
            if (!beginPop(ctx, x + 8, y + 8)) return;
            ctx.item(stack, x, y);
            endPop(ctx);
            return;
        }
        if (item == null) return;
        Identifier tex = ITEM_TEXTURES.computeIfAbsent(item, it -> {
            Identifier id = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(it);
            Identifier t = Identifier.fromNamespaceAndPath(id.getNamespace(), "textures/item/" + id.getPath() + ".png");
            return Minecraft.getInstance().getResourceManager().getResource(t).isPresent() ? t : null;
        });
        if (tex != null) blit(ctx, tex, x, y, 0, 0, 16, 16, 16, 16, 16, 16);
    }

    // ---------- text ----------

    public static Font font() {
        return Minecraft.getInstance().font;
    }

    // The interface uses Minecraft's own font. Bold is the game's bold style, kept for headings and key numbers.
    private static final net.minecraft.network.chat.Style REGULAR = net.minecraft.network.chat.Style.EMPTY;
    private static final net.minecraft.network.chat.Style BOLD = net.minecraft.network.chat.Style.EMPTY.withBold(true);

    /** A string in the interface font. */
    public static net.minecraft.network.chat.MutableComponent t(String s) {
        return Component.literal(s).setStyle(REGULAR);
    }

    public static net.minecraft.network.chat.MutableComponent tb(String s) {
        return Component.literal(s).setStyle(BOLD);
    }

    public static int width(String s) {
        return font().width(t(s));
    }

    public static int widthBold(String s) {
        return font().width(tb(s));
    }

    /** Semibold text, for headings and key numbers. */
    public static void textBold(GuiGraphicsExtractor ctx, String s, int x, int y, int color) {
        drawText(ctx, font(), tb(s), x, y, color, false);
    }

    public static void textBoldRight(GuiGraphicsExtractor ctx, String s, int rightX, int y, int color) {
        drawText(ctx, font(), tb(s), rightX - widthBold(s), y, color, false);
    }

    public static void textBoldCentered(GuiGraphicsExtractor ctx, String s, int centerX, int y, int color) {
        drawText(ctx, font(), tb(s), centerX - widthBold(s) / 2, y, color, false);
    }

    /** Scaled semibold text (titles, big numbers). x is the left edge. */
    public static void bigTextBold(GuiGraphicsExtractor ctx, String s, float x, float y, float scale, int color) {
        ctx.pose().pushMatrix();
        ctx.pose().translate(x, y);
        ctx.pose().scale(scale, scale);
        drawText(ctx, font(), tb(s), 0, 0, color, false);
        ctx.pose().popMatrix();
    }

    public static void text(GuiGraphicsExtractor ctx, String s, int x, int y, int color) {
        drawText(ctx, font(), t(s), x, y, color, false);
    }

    public static void textRight(GuiGraphicsExtractor ctx, String s, int rightX, int y, int color) {
        drawText(ctx, font(), t(s), rightX - width(s), y, color, false);
    }

    public static void textCentered(GuiGraphicsExtractor ctx, String s, int centerX, int y, int color) {
        drawText(ctx, font(), t(s), centerX - width(s) / 2, y, color, false);
    }

    /** Draws text pieces one after another, each in its own colour. Returns the end x. */
    public static int parts(GuiGraphicsExtractor ctx, int x, int y, Object... pieces) {
        for (int i = 0; i + 1 < pieces.length; i += 2) {
            String s = (String) pieces[i];
            drawText(ctx, font(), t(s), x, y, (Integer) pieces[i + 1], false);
            x += width(s);
        }
        return x;
    }

    public static int partsWidth(Object... pieces) {
        int w = 0;
        for (int i = 0; i < pieces.length; i += 2) w += width((String) pieces[i]);
        return w;
    }

    /** Scaled text, like vanilla's big "You Died!" heading. x is the left edge. */
    public static void bigText(GuiGraphicsExtractor ctx, String s, float x, float y, float scale, int color) {
        ctx.pose().pushMatrix();
        ctx.pose().translate(x, y);
        ctx.pose().scale(scale, scale);
        drawText(ctx, font(), t(s), 0, 0, color, false);
        ctx.pose().popMatrix();
    }

    public static void bigTextCentered(GuiGraphicsExtractor ctx, String s, float centerX, float y, float scale, int color) {
        bigText(ctx, s, centerX - width(s) * scale / 2f, y, scale, color);
    }

    /** Text scaled around its own centre (for pop-in effects). */
    public static void popText(GuiGraphicsExtractor ctx, String s, float centerX, float centerY, float scale, int color) {
        float w = width(s) * scale, h = 8 * scale;
        bigText(ctx, s, centerX - w / 2f, centerY - h / 2f, scale, color);
    }

    /** Mixes two ARGB colours; t = 0 gives a, 1 gives b. */
    public static int lerpColor(int a, int b, float t) {
        t = clamp01(t);
        int r = 0;
        for (int shift = 0; shift <= 24; shift += 8) {
            int ca = (a >>> shift) & 0xFF, cb = (b >>> shift) & 0xFF;
            r |= (Math.round(ca + (cb - ca) * t) & 0xFF) << shift;
        }
        return r;
    }

    public static int withAlpha(int color, float alpha) {
        int a = Math.round(clamp01(alpha) * ((color >>> 24) & 0xFF));
        return (a << 24) | (color & 0xFFFFFF);
    }

    // ---------- animation ----------

    public static float clamp01(float v) {
        return v < 0 ? 0 : v > 1 ? 1 : v;
    }

    public static float easeOut(float t) {
        return Motion.outCubic(t);
    }

    /** Overshoots a little then settles, for "pop" animations. */
    public static float easeOutBack(float t) {
        return Motion.outBack(t);
    }

    // ---------- sound and toasts ----------

    public static void sound(SoundEvent event, float pitch) {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(event, pitch));
    }

    public static void sound(Holder<SoundEvent> event, float pitch) {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(event, pitch));
    }

    public static void toast(String title, String body) {
        // multiline() wraps long messages; add() would run them off the screen.
        Minecraft mc = Minecraft.getInstance();
        mc.getToastManager().addToast(SystemToast.multiline(mc, SystemToast.SystemToastId.PERIODIC_NOTIFICATION, Component.literal(title), Component.literal(body)));
    }

    public static void comingSoon(String feature) {
        toast("OCE Ranked", feature + " is coming soon.");
    }

    // ---------- fading ----------
    //
    // Everything the mod draws goes through these, so a whole screen (or one part of it) can fade as a unit: the
    // current opacity multiplies into every colour. Screens set it while they open, close or switch sections.

    /** Opacity applied to everything drawn through Ui right now (0..1). */
    public static float alpha = 1f;
    private static final float[] ALPHA_STACK = new float[16];
    private static int alphaDepth;

    /** Multiplies the current opacity by k until the matching popAlpha. */
    public static void pushAlpha(float k) {
        if (alphaDepth < ALPHA_STACK.length) ALPHA_STACK[alphaDepth++] = alpha;
        alpha *= clamp01(k);
    }

    public static void popAlpha() {
        if (alphaDepth > 0) alpha = ALPHA_STACK[--alphaDepth];
    }

    /** Back to fully opaque (start of a frame, HUD). */
    public static void resetAlpha() {
        alpha = 1f;
        alphaDepth = 0;
    }

    /** The colour with the current opacity applied. */
    public static int fade(int color) {
        if (alpha >= 0.999f) return color;
        int a = Math.round(((color >>> 24) & 0xFF) * alpha);
        return (a << 24) | (color & 0xFFFFFF);
    }

    public static void fill(GuiGraphicsExtractor ctx, int x1, int y1, int x2, int y2, int color) {
        int c = fade(color);
        if ((c >>> 24) == 0) return;
        ctx.fill(x1, y1, x2, y2, c);
    }

    public static void fillGradient(GuiGraphicsExtractor ctx, int x1, int y1, int x2, int y2, int top, int bottom) {
        if (alpha < 0.004f) return;
        ctx.fillGradient(x1, y1, x2, y2, fade(top), fade(bottom));
    }

    // Text with almost no alpha would be drawn fully opaque by the game, so very faint text is skipped instead.
    private static boolean textVisible(int c) {
        return (c >>> 24) >= 8;
    }

    public static void drawText(GuiGraphicsExtractor ctx, Font font, net.minecraft.network.chat.Component text, int x, int y, int color, boolean shadow) {
        int c = fade(color);
        if (textVisible(c)) ctx.text(font, text, x, y, c, shadow);
    }

    public static void drawText(GuiGraphicsExtractor ctx, Font font, net.minecraft.util.FormattedCharSequence text, int x, int y, int color, boolean shadow) {
        int c = fade(color);
        if (textVisible(c)) ctx.text(font, text, x, y, c, shadow);
    }

    public static void drawText(GuiGraphicsExtractor ctx, Font font, String text, int x, int y, int color, boolean shadow) {
        int c = fade(color);
        if (textVisible(c)) ctx.text(font, text, x, y, c, shadow);
    }

    public static void blit(GuiGraphicsExtractor ctx, Identifier tex, int x, int y, float u, float v, int w, int h, int rw, int rh, int tw, int th) {
        blit(ctx, tex, x, y, u, v, w, h, rw, rh, tw, th, 0xFFFFFFFF);
    }

    public static void blit(GuiGraphicsExtractor ctx, Identifier tex, int x, int y, float u, float v, int w, int h, int rw, int rh, int tw, int th, int color) {
        int c = fade(color);
        if ((c >>> 24) == 0) return;
        ctx.blit(RenderPipelines.GUI_TEXTURED, tex, x, y, u, v, w, h, rw, rh, tw, th, c);
    }

    /**
     * Items and skins can't be drawn see-through, so while the opacity is below 1 they scale into place around
     * (cx, cy) instead. Returns false when they shouldn't be drawn yet; call endPop after drawing when it returns true.
     */
    public static boolean beginPop(GuiGraphicsExtractor ctx, float cx, float cy) {
        if (alpha < 0.3f) return false;
        float s = 0.7f + 0.3f * Motion.outBack((alpha - 0.3f) / 0.7f);
        ctx.pose().pushMatrix();
        ctx.pose().translate(cx, cy);
        ctx.pose().scale(s, s);
        ctx.pose().translate(-cx, -cy);
        return true;
    }

    public static void endPop(GuiGraphicsExtractor ctx) {
        ctx.pose().popMatrix();
    }

    // ---------- loading ----------

    /** A small spinner: eight dots chasing round, brightest at the head. */
    public static void spinner(GuiGraphicsExtractor ctx, int cx, int cy, int color) {
        double t = Motion.now() / 1000.0;
        int head = (int) (t * 12) % 8;
        for (int i = 0; i < 8; i++) {
            double a = i * Math.PI / 4 - Math.PI / 2;
            int x = (int) Math.round(cx + Math.cos(a) * 5), y = (int) Math.round(cy + Math.sin(a) * 5);
            int age = (head - i + 8) % 8;
            fill(ctx, x - 1, y - 1, x + 1, y + 1, withAlpha(color, 1f - age / 8f * 0.85f));
        }
    }

    /** A spinner with a line of text next to it, centred on cx. */
    public static void loading(GuiGraphicsExtractor ctx, String text, int cx, int cy) {
        int w = 14 + width(text);
        int x = cx - w / 2;
        spinner(ctx, x + 5, cy, GRAY);
        text(ctx, text, x + 14, cy - 3, GRAY);
    }

    /** A placeholder bar with a soft highlight sweeping across, for content that's on its way. */
    public static void skeleton(GuiGraphicsExtractor ctx, int x, int y, int w, int h) {
        fill(ctx, x, y, x + w, y + h, SURFACE_3);
        float t = (Motion.now() % 1400L) / 1400f;
        int band = Math.max(12, w / 3);
        int bx = x - band + Math.round((w + band) * Motion.inOutCubic(t));
        for (int i = 0; i < band; i += 2) {
            int sx = bx + i;
            if (sx < x || sx + 2 > x + w) continue;
            float k = 1f - Math.abs(i - band / 2f) / (band / 2f);
            fill(ctx, sx, y, sx + 2, y + h, withAlpha(0xFF2C3846, k));
        }
    }
}
