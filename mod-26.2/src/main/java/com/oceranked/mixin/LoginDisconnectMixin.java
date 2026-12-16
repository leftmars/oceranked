/*
 * OCE Ranked, created by uumarlow.
 * Copyright (c) 2026 uumarlow. All rights reserved. See LICENSE.
 */
package com.oceranked.mixin;

import com.oceranked.track.MatchTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientHandshakePacketListenerImpl;
import net.minecraft.network.protocol.login.ClientboundLoginDisconnectPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Sees why a server refused us at login, so a ban on the match server can move the match elsewhere. */
@Mixin(ClientHandshakePacketListenerImpl.class)
public abstract class LoginDisconnectMixin {
    @Inject(method = "handleDisconnect", at = @At("HEAD"))
    private void oceranked$loginKick(ClientboundLoginDisconnectPacket packet, CallbackInfo ci) {
        String reason = packet.reason() == null ? "" : packet.reason().getString();
        Minecraft.getInstance().execute(() -> MatchTracker.onKicked(reason));
    }
}
