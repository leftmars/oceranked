/*
 * OCE Ranked, created by uumarlow.
 * Copyright (c) 2026 uumarlow. All rights reserved. See LICENSE.
 */
package com.oceranked.mixin;

import com.oceranked.track.MatchTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.network.protocol.common.ClientboundDisconnectPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Sees why a server kicked us, so a ban on the match server can move the match elsewhere. */
@Mixin(ClientCommonPacketListenerImpl.class)
public abstract class PlayDisconnectMixin {
    @Inject(method = "handleDisconnect", at = @At("HEAD"))
    private void oceranked$playKick(ClientboundDisconnectPacket packet, CallbackInfo ci) {
        String reason = packet.reason() == null ? "" : packet.reason().getString();
        Minecraft.getInstance().execute(() -> MatchTracker.onKicked(reason));
    }
}
