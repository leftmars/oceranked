/*
 * OCE Ranked, created by uumarlow.
 * Copyright (c) 2026 uumarlow. All rights reserved. See LICENSE.
 */
package com.oceranked.mixin;

import com.oceranked.track.MatchTracker;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientCommonNetworkHandler;
import net.minecraft.network.packet.s2c.common.DisconnectS2CPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Sees why a server kicked us, so a ban on the match server can move the match elsewhere. */
@Mixin(ClientCommonNetworkHandler.class)
public abstract class PlayDisconnectMixin {
    @Inject(method = "onDisconnect", at = @At("HEAD"))
    private void oceranked$playKick(DisconnectS2CPacket packet, CallbackInfo ci) {
        String reason = packet.reason() == null ? "" : packet.reason().getString();
        MinecraftClient.getInstance().execute(() -> MatchTracker.onKicked(reason));
    }
}
