/*
 * OCE Ranked, created by uumarlow.
 * Copyright (c) 2026 uumarlow. All rights reserved. See LICENSE.
 */
package com.oceranked.mixin;

import com.oceranked.OceRankedClient;
import com.oceranked.screen.RankedMenuScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Makes the OCERANKED menu the game's main menu, like MCSR Ranked. "Vanilla Menu" switches back. */
@Mixin(net.minecraft.client.gui.Gui.class)
public abstract class MinecraftClientMixin {
    @ModifyVariable(method = "setScreen", at = @At("HEAD"), argsOnly = true)
    private Screen oceranked$replaceTitleScreen(Screen screen) {
        if (OceRankedClient.showVanillaTitle) return screen;
        Minecraft self = Minecraft.getInstance();
        if (screen instanceof TitleScreen || (screen == null && self.level == null)) {
            return new RankedMenuScreen(null);
        }
        return screen;
    }
}
