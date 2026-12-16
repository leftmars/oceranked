/*
 * OCE Ranked, created by uumarlow.
 * Copyright (c) 2026 uumarlow. All rights reserved. See LICENSE.
 */
package com.oceranked.widget;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * A FlatButton that can carry an item icon. The icon is only drawn when asked for (showIcon), since most
 * buttons read better as plain labels; the label scale is kept for large call-to-action buttons.
 */
public class IconButton extends FlatButton {
    private ItemStack icon;
    private Item iconItem;
    private boolean showIcon;

    public IconButton(int x, int y, int width, int height, net.minecraft.network.chat.Component message, Item icon, float textScale, OnPress onPress) {
        this(x, y, width, height, message, (ItemStack) null, textScale, onPress);
        this.iconItem = icon;
    }

    public IconButton(int x, int y, int width, int height, net.minecraft.network.chat.Component message, ItemStack icon, float textScale, OnPress onPress) {
        super(x, y, width, height, message, onPress);
        this.icon = icon;
        this.iconItem = icon == null ? null : icon.getItem();
        this.textScale = textScale;
    }

    public IconButton showIcon(boolean show) {
        this.showIcon = show;
        return this;
    }

    public void setIcon(Item item) {
        this.icon = null;
        this.iconItem = item;
    }

    public void setIcon(ItemStack stack) {
        this.icon = stack;
        this.iconItem = stack == null ? null : stack.getItem();
    }

    @Override
    protected void drawContent(GuiGraphicsExtractor ctx, int mouseX, int mouseY, float delta) {
        drawFrame(ctx);
        boolean drawIt = showIcon && iconItem != null && getHeight() >= 18;
        if (drawIt) {
            String label = getMessage().getString();
            float tw = com.oceranked.Ui.width(label) * textScale;
            int x0 = Math.round(getX() + (getWidth() - tw - 20) / 2f);
            com.oceranked.Ui.item(ctx, icon, iconItem, x0, getY() + (getHeight() - 16) / 2);
            com.oceranked.Ui.bigText(ctx, label, x0 + 20, getY() + (getHeight() - 7 * textScale) / 2f, textScale, labelColor());
        } else {
            drawLabelCentered(ctx, 0);
        }
    }
}
