/*
 * OCE Ranked, created by uumarlow.
 * Copyright (c) 2026 uumarlow. All rights reserved. See LICENSE.
 */
package com.oceranked.mixin;

import com.oceranked.track.MatchTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Lets the match tracker see totem pops and deaths. TAIL only runs on the game thread. */
@Mixin(ClientPacketListener.class)
public abstract class ClientPlayNetworkHandlerMixin {
    @Inject(method = "handleEntityEvent", at = @At("TAIL"))
    private void oceranked$entityStatus(ClientboundEntityEventPacket packet, CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null) MatchTracker.onEntityStatus(packet.getEntity(mc.level), packet.getEventId());
    }

    @Inject(method = "setTitleText", at = @At("TAIL"))
    private void oceranked$title(ClientboundSetTitleTextPacket packet, CallbackInfo ci) {
        if (packet.text() != null) MatchTracker.onTitle(packet.text().getString());
    }

    @Inject(method = "setSubtitleText", at = @At("TAIL"))
    private void oceranked$subtitle(ClientboundSetSubtitleTextPacket packet, CallbackInfo ci) {
        if (packet.text() != null) MatchTracker.onTitle(packet.text().getString());
    }
}
