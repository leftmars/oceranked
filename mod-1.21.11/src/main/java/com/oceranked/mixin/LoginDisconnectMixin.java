/*
 * OCE Ranked, created by uumarlow.
 * Copyright (c) 2026 uumarlow. All rights reserved. See LICENSE.
 */
package com.oceranked.mixin;

import com.oceranked.track.MatchTracker;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientLoginNetworkHandler;
import net.minecraft.network.packet.s2c.login.LoginDisconnectS2CPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Sees why a server refused us at login, so a ban on the match server can move the match elsewhere. */
@Mixin(ClientLoginNetworkHandler.class)
public abstract class LoginDisconnectMixin {
    @Inject(method = "onDisconnect", at = @At("HEAD"))
    private void oceranked$loginKick(LoginDisconnectS2CPacket packet, CallbackInfo ci) {
        String reason = packet.reason() == null ? "" : packet.reason().getString();
        MinecraftClient.getInstance().execute(() -> MatchTracker.onKicked(reason));
    }
}
