/*
 * OCE Ranked, created by uumarlow.
 * Copyright (c) 2026 uumarlow. All rights reserved. See LICENSE.
 */
package com.oceranked.widget;

import com.oceranked.Ui;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;


/**
 * The mod's button: a flat surface with a hairline border, no stone texture, no text shadow.
 * Styles: normal, primary (filled accent), danger (red outline) and tab (selected when inactive).
 */
public class FlatButton extends Button {
    public enum Style { NORMAL, PRIMARY, DANGER, TAB }

    protected Style style = Style.NORMAL;
    protected float textScale = 1f;

    public FlatButton(int x, int y, int width, int height, net.minecraft.network.chat.Component message, OnPress onPress) {
        super(x, y, width, height, message, onPress, DEFAULT_NARRATION);
    }

    public FlatButton style(Style s) {
        this.style = s;
        return this;
    }

    public FlatButton textScale(float scale) {
        this.textScale = scale;
        return this;
    }

    public Style style() {
        return style;
    }

    private final com.oceranked.Motion.Trigger press = new com.oceranked.Motion.Trigger();
    private final com.oceranked.Motion.Value hover = new com.oceranked.Motion.Value(0f);
    private final com.oceranked.Motion.Value enabled = new com.oceranked.Motion.Value();
    private final com.oceranked.Motion.Value selected = new com.oceranked.Motion.Value();

    /** Plays the press feedback (a quick dip and flash), e.g. when activated some other way. */
    public void pressed() {
        press.fire();
    }

    @Override
    public void onPress(net.minecraft.client.input.InputWithModifiers input) {
        pressed();
        super.onPress(input);
    }

    /** How far into the press dip we are: rises fast, then eases back (0 = at rest). */
    protected float pressAmount() {
        float p = press.progress(240);
        if (p >= 1f) return 0f;
        return p < 0.25f ? com.oceranked.Motion.outCubic(p / 0.25f) : 1f - com.oceranked.Motion.outCubic((p - 0.25f) / 0.75f);
    }

    /** Every button draws through here: the press dip is applied around whatever the button draws. */
    @Override
    protected final void extractContents(GuiGraphicsExtractor ctx, int mouseX, int mouseY, float delta) {
        float d = pressAmount();
        if (d <= 0.001f) {
            drawContent(ctx, mouseX, mouseY, delta);
            return;
        }
        // A dip of a few pixels at most, so wide rows don't visibly shrink.
        float s = 1f - Math.min(0.04f, 5f / Math.max(getWidth(), getHeight())) * d;
        float cx = getX() + getWidth() / 2f, cy = getY() + getHeight() / 2f;
        ctx.pose().pushMatrix();
        ctx.pose().translate(cx, cy);
        ctx.pose().scale(s, s);
        ctx.pose().translate(-cx, -cy);
        drawContent(ctx, mouseX, mouseY, delta);
        if (flashOnPress()) Ui.fill(ctx, getX(), getY(), getX() + getWidth(), getY() + getHeight(), Ui.withAlpha(0xFFFFFFFF, 0.10f * d));
        ctx.pose().popMatrix();
    }

    /** Whether the press shows a brief light flash over the button (off for frameless buttons). */
    protected boolean flashOnPress() {
        return true;
    }

    protected void drawContent(GuiGraphicsExtractor ctx, int mouseX, int mouseY, float delta) {
        drawFrame(ctx);
        drawLabelCentered(ctx, 0);
    }

    protected boolean hot() {
        return active && (isHovered() || isFocused());
    }

    /** 0..1, eased toward 1 while hovered: quick to light up, a little slower to settle back. */
    protected float hoverAmount() {
        return hover.to(hot() ? 1f : 0f, hot() ? 30f : 16f);
    }

    /** 0..1, eased between disabled and enabled so buttons don't snap when they become available. */
    protected float enabledAmount() {
        return enabled.to(active ? 1f : 0f, com.oceranked.Motion.SMOOTH);
    }

    protected void drawFrame(GuiGraphicsExtractor ctx) {
        int x = getX(), y = getY(), w = getWidth(), h = getHeight();
        float k = hoverAmount(), en = enabledAmount();
        switch (style) {
            case PRIMARY -> {
                int fill = Ui.lerpColor(Ui.SURFACE_3, Ui.lerpColor(Ui.ACCENT, 0xFF62C9E2, k), en);
                Ui.fill(ctx, x, y, x + w, y + h, fill);
            }
            case TAB -> {
                // Tabs are "selected" while inactive; the underline grows out from the middle.
                float sel = selected.to(active ? 0f : 1f, com.oceranked.Motion.SNAPPY);
                if (active && k > 0.01f) Ui.fill(ctx, x, y, x + w, y + h, Ui.withAlpha(Ui.SURFACE_2, k));
                if (sel > 0.01f) {
                    float half = (w - 12) / 2f * com.oceranked.Motion.outCubic(sel);
                    Ui.fill(ctx, Math.round(x + w / 2f - half), y + h - 2, Math.round(x + w / 2f + half), y + h, Ui.ACCENT);
                }
            }
            case DANGER -> {
                Ui.fill(ctx, x, y, x + w, y + h, Ui.lerpColor(Ui.SURFACE_2, 0xFF3A2224, k));
                Ui.outline(ctx, x, y, w, h, Ui.lerpColor(Ui.lerpColor(Ui.BORDER, 0xFF5A3434, en), Ui.RED, k));
            }
            default -> {
                Ui.fill(ctx, x, y, x + w, y + h, Ui.lerpColor(Ui.SURFACE_2, Ui.SURFACE_3, k));
                Ui.outline(ctx, x, y, w, h, Ui.lerpColor(Ui.BORDER, Ui.BORDER_HI, k));
            }
        }
    }

    protected int labelColor() {
        float en = enabled.get(), k = hover.get();
        return switch (style) {
            case PRIMARY -> Ui.lerpColor(Ui.DARK_GRAY, 0xFF0B1A20, en);
            case TAB -> !active ? Ui.WHITE : Ui.lerpColor(Ui.GRAY, Ui.WHITE, k);
            case DANGER -> Ui.lerpColor(Ui.DARK_GRAY, Ui.lerpColor(Ui.RED, 0xFFFFB4AE, k), en);
            default -> Ui.lerpColor(Ui.DARK_GRAY, Ui.WHITE, en);
        };
    }

    /** Draws the label centred, shifted right by `offset` (room for an icon). */
    protected void drawLabelCentered(GuiGraphicsExtractor ctx, int offset) {
        String label = getMessage().getString();
        float tw = Ui.width(label) * textScale;
        float x0 = getX() + offset + (getWidth() - offset - tw) / 2f;
        float y0 = getY() + (getHeight() - 7 * textScale) / 2f;
        Ui.bigText(ctx, label, x0, y0, textScale, labelColor());
    }

    // ------------------------------------------------------------ builder (same calls as ButtonWidget.builder)

    public static com.oceranked.widget.FlatButton.Builder of(net.minecraft.network.chat.Component message, OnPress onPress) {
        return new com.oceranked.widget.FlatButton.Builder(message, onPress);
    }

    public static final class Builder {
        private final net.minecraft.network.chat.Component message;
        private final OnPress onPress;
        private int x, y, w = 150, h = 20;
        private Tooltip tooltip;
        private Style style = Style.NORMAL;

        Builder(net.minecraft.network.chat.Component message, OnPress onPress) {
            this.message = message;
            this.onPress = onPress;
        }

        public com.oceranked.widget.FlatButton.Builder dimensions(int x, int y, int w, int h) {
            this.x = x; this.y = y; this.w = w; this.h = h;
            return this;
        }

        public com.oceranked.widget.FlatButton.Builder position(int x, int y) {
            this.x = x; this.y = y;
            return this;
        }

        public com.oceranked.widget.FlatButton.Builder size(int w, int h) {
            this.w = w; this.h = h;
            return this;
        }

        public com.oceranked.widget.FlatButton.Builder width(int w) {
            this.w = w;
            return this;
        }

        public com.oceranked.widget.FlatButton.Builder tooltip(Tooltip t) {
            this.tooltip = t;
            return this;
        }

        public com.oceranked.widget.FlatButton.Builder style(Style s) {
            this.style = s;
            return this;
        }

        public FlatButton build() {
            FlatButton b = new FlatButton(x, y, w, h, message, onPress).style(style);
            if (tooltip != null) b.setTooltip(tooltip);
            return b;
        }
    }
}
