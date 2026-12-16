/*
 * OCE Ranked, created by uumarlow.
 * Copyright (c) 2026 uumarlow. All rights reserved. See LICENSE.
 */
package com.oceranked.mixin;

import com.oceranked.track.MatchTracker;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.network.packet.s2c.play.EntityStatusS2CPacket;
import net.minecraft.network.packet.s2c.play.SubtitleS2CPacket;
import net.minecraft.network.packet.s2c.play.TitleS2CPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Lets the match tracker see totem pops and deaths. TAIL only runs on the game thread. */
@Mixin(ClientPlayNetworkHandler.class)
public abstract class ClientPlayNetworkHandlerMixin {
    @Inject(method = "onEntityStatus", at = @At("TAIL"))
    private void oceranked$entityStatus(EntityStatusS2CPacket packet, CallbackInfo ci) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.world != null) MatchTracker.onEntityStatus(packet.getEntity(mc.world), packet.getStatus());
    }

    @Inject(method = "onTitle", at = @At("TAIL"))
    private void oceranked$title(TitleS2CPacket packet, CallbackInfo ci) {
        if (packet.text() != null) MatchTracker.onTitle(packet.text().getString());
    }

    @Inject(method = "onSubtitle", at = @At("TAIL"))
    private void oceranked$subtitle(SubtitleS2CPacket packet, CallbackInfo ci) {
        if (packet.text() != null) MatchTracker.onTitle(packet.text().getString());
    }
}
