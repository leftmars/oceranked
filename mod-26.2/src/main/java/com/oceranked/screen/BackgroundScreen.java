/*
 * OCE Ranked, created by uumarlow.
 * Copyright (c) 2026 uumarlow. All rights reserved. See LICENSE.
 */
package com.oceranked.screen;

import com.oceranked.Background;
import com.oceranked.OceRankedClient;
import com.oceranked.Ui;
import com.oceranked.widget.FlatButton;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.util.tinyfd.TinyFileDialogs;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * Settings > Custom background. Pick an image (file dialog or drag and drop), see it behind a sketch of the menu,
 * then apply it, or remove your image to go back to the default.
 */
public class BackgroundScreen extends OceScreen {
    private final Screen parent;
    @Nullable private Background.Candidate candidate;
    private boolean loading;
    @Nullable private String error;
    @Nullable private String notice;

    private FlatButton applyButton, removeButton;
    private int px, py, pw, ph, infoY;

    public BackgroundScreen(Screen parent) {
        super(Component.literal("Custom background"));
        this.parent = parent;
        String test = System.getenv("OCERANKED_TEST_BG"); // test runs only
        if (test != null && !test.isBlank()) load(Path.of(test));
    }

    @Override
    protected void init() {
        // Preview: as large as fits, always 16:9 (what most screens are), centred under the title.
        int maxW = Math.min(width - 32, 420);
        int maxH = height - 32 - 24 - 60;
        pw = Math.min(maxW, Math.round(maxH * 16 / 9f));
        ph = Math.round(pw * 9 / 16f);
        px = (width - pw) / 2;
        py = 40;
        infoY = py + ph + 8;

        int by = Math.min(infoY + 26, height - 28);
        int bw = Math.min(100, (pw - 12) / 4);
        int x = px;
        addRenderableWidget(FlatButton.of(Component.literal("Choose image"), b -> choose()).dimensions(x, by, bw, 20).build());
        x += bw + 4;
        removeButton = addRenderableWidget(FlatButton.of(Component.literal("Use default"), b -> removeImage())
                .dimensions(x, by, bw, 20).style(FlatButton.Style.DANGER).build());
        int right = px + pw;
        addRenderableWidget(FlatButton.of(Component.literal("Back"), b -> onClose()).dimensions(right - bw, by, bw, 20).build());
        applyButton = addRenderableWidget(FlatButton.of(Component.literal("Apply"), b -> applyImage())
                .dimensions(right - 2 * bw - 4, by, bw, 20).style(FlatButton.Style.PRIMARY).build());
        updateButtons();
    }

    private void updateButtons() {
        if (applyButton == null) return;
        applyButton.active = candidate != null && !loading;
        removeButton.active = !loading && (candidate != null || Background.usingCustom());
    }

    // ------------------------------------------------------------------ actions

    private void choose() {
        String picked;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            String[] patterns = {"*.png", "*.jpg", "*.jpeg", "*.gif", "*.bmp"};
            PointerBuffer filters = stack.mallocPointer(patterns.length);
            for (String p : patterns) filters.put(stack.UTF8(p));
            filters.flip();
            Path pictures = Path.of(System.getProperty("user.home"), "Pictures");
            String start = (Files.isDirectory(pictures) ? pictures : Path.of(System.getProperty("user.home"))).toString() + java.io.File.separator;
            picked = TinyFileDialogs.tinyfd_openFileDialog("Choose a background image", start, filters, "Images (PNG, JPG, GIF)", false);
        } catch (Throwable t) {
            OceRankedClient.LOG.warn("File dialog failed", t);
            error = "Couldn't open a file picker here. Drag an image onto this window instead.";
            return;
        }
        if (picked != null && !picked.isBlank()) load(Path.of(picked));
    }

    @Override
    public void onFilesDrop(List<Path> paths) {
        if (!paths.isEmpty()) load(paths.get(0));
    }

    private void load(Path file) {
        Background.discard(candidate);
        candidate = null;
        loading = true;
        error = notice = null;
        updateButtons();
        Background.prepare(file, (c, err) -> {
            loading = false;
            candidate = c;
            error = err;
            updateButtons();
        });
    }

    private void applyImage() {
        if (candidate == null) return;
        boolean ok = Background.apply(candidate);
        candidate = null;
        notice = ok ? "Background applied." : null;
        error = ok ? null : "Couldn't save that image.";
        updateButtons();
    }

    private void removeImage() {
        if (candidate != null) {
            Background.discard(candidate);
            candidate = null;
            if (!Background.usingCustom()) { updateButtons(); return; }
        }
        Background.remove();
        notice = "Back to the default background.";
        error = null;
        updateButtons();
    }

    @Override
    public void onClose() {
        Background.discard(candidate);
        candidate = null;
        minecraft.gui.setScreen(parent);
    }

    // ------------------------------------------------------------------ drawing

    private Object previewShown;
    private final com.oceranked.Motion.Trigger previewChanged = new com.oceranked.Motion.Trigger();

    @Override
    public void extractRenderState(GuiGraphicsExtractor ctx, int mouseX, int mouseY, float delta) {
        extractBackground(ctx, mouseX, mouseY, delta); // sets up this screen's fade (the background itself is already drawn)
        super.extractRenderState(ctx, mouseX, mouseY, delta);
        Ui.textBold(ctx, "Custom background", px, 14, Ui.WHITE);
        Ui.text(ctx, "PNG, JPG or GIF, any size. Shown at full quality, cropped to fit, never stretched.", px, 24, Ui.DARK_GRAY);

        // Preview frame.
        com.oceranked.Ui.fill(ctx, px - 1, py - 1, px + pw + 1, py + ph + 1, Ui.BORDER);
        Background.Image img = candidate != null ? candidate.image()
                : Background.usingCustom() ? Background.customImage() : null;
        if (img == null && candidate == null && !Background.usingCustom()) {
            ctx.enableScissor(px, py, px + pw, py + ph);
            com.oceranked.AnimatedBackground.render(ctx, px, py, pw, ph);
            ctx.disableScissor();
        } else if (img != null) {
            Background.cover(ctx, img, px, py, pw, ph);
            boolean custom = candidate != null || Background.usingCustom();
            com.oceranked.Ui.fill(ctx, px, py, px + pw, py + ph, custom ? 0x400B0F14 : 0x330B0F14);
        } else {
            com.oceranked.Ui.fill(ctx, px, py, px + pw, py + ph, 0xFF0B0F14);
        }
        // Pictures can't be drawn see-through, so a new preview (and the preview while the screen fades in)
        // comes up from dark instead of popping in.
        Object shown = candidate != null ? candidate : Background.usingCustom() ? (img != null ? "custom" : null) : "default";
        if (!java.util.Objects.equals(shown, previewShown)) {
            previewShown = shown;
            previewChanged.fire();
        }
        float vis = Math.min(Ui.alpha, com.oceranked.Motion.outCubic(previewChanged.progress(com.oceranked.Motion.BASE)));
        if (vis < 1f) ctx.fill(px, py, px + pw, py + ph, Ui.withAlpha(0xFF0B0F14, 1f - vis));
        drawMenuSketch(ctx, px, py, pw, ph);
        if (loading) {
            com.oceranked.Ui.fill(ctx, px, py, px + pw, py + ph, 0x990B0F14);
            Ui.loading(ctx, "Loading image", px + pw / 2, py + ph / 2);
        }
        String tag = candidate != null ? "Preview" : Background.usingCustom() ? "Your image" : "Default";
        int tw = Ui.width(tag) + 10;
        com.oceranked.Ui.fill(ctx, px + 6, py + ph - 19, px + 6 + tw, py + ph - 6, 0xE6121820);
        Ui.text(ctx, tag, px + 11, py + ph - 16, candidate != null ? Ui.ACCENT : Ui.GRAY);

        // What's selected, or what went wrong.
        String info;
        int color = Ui.GRAY;
        if (error != null) { info = error; color = Ui.RED; }
        else if (candidate != null) {
            info = candidate.name() + "  \u00b7  " + candidate.sourceWidth() + " x " + candidate.sourceHeight() + (candidate.animated() ? "  \u00b7  animated" : "") + "  \u00b7  Apply to use it";
        } else if (notice != null) { info = notice; color = Ui.GREEN; }
        else info = Background.usingCustom() ? "Using your image. Choose another or go back to the default."
                : "Choose an image, or drag one onto this window.";
        Ui.text(ctx, fit(info, pw), px, infoY, color);
    }

    /** A faint outline of the main menu on top of the preview, so you can judge readability. */
    private static void drawMenuSketch(GuiGraphicsExtractor ctx, int x, int y, int w, int h) {
        int bar = Math.max(6, h / 14);
        com.oceranked.Ui.fill(ctx, x, y, x + w, y + bar, 0xB30E131A);
        com.oceranked.Ui.fill(ctx, x + 6, y + bar / 2 - 1, x + 6 + w / 12, y + bar / 2 + 1, 0x803FB6D3);
        int top = y + bar + h / 20, bottom = y + h - h / 12;
        int gap = w / 50, cw = w * 30 / 100, side = (w - cw - 2 * gap - w / 10) / 2;
        int x0 = x + w / 20;
        for (int i = 0; i < 3; i++) {
            int colW = i == 1 ? cw : side;
            com.oceranked.Ui.fill(ctx, x0, top, x0 + colW, bottom, 0x99121820);
            Ui.outline(ctx, x0, top, colW, bottom - top, 0x8028323E);
            if (i == 1) com.oceranked.Ui.fill(ctx, x0 + 4, top + (bottom - top) / 5, x0 + colW - 4, top + (bottom - top) / 5 + Math.max(4, h / 18), 0xFF3FB6D3);
            for (int r = 0; r < 4; r++) {
                int ry = top + (bottom - top) * (r + 2) / 7;
                com.oceranked.Ui.fill(ctx, x0 + 4, ry, x0 + 4 + (colW - 8) * (r % 2 == 0 ? 3 : 2) / 4, ry + 2, 0x408D98A5);
            }
            x0 += colW + gap;
        }
    }

    private static String fit(String s, int width) {
        if (Ui.width(s) <= width) return s;
        while (s.length() > 1 && Ui.width(s + "...") > width) s = s.substring(0, s.length() - 1);
        return s + "...";
    }

    @Override
    protected Screen backScreen() {
        return parent;
    }
}
