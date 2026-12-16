/*
 * OCE Ranked, created by uumarlow.
 * Copyright (c) 2026 uumarlow. All rights reserved. See LICENSE.
 */
package com.oceranked.replay;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.render.pip.PictureInPictureRenderer;
import net.minecraft.client.renderer.MultiBufferSource;

/**
 * Draws both replay players into one texture with a shared depth buffer, so they overlap correctly
 * when they're close. Each model gets its own perspective scale (placed by the viewer screen).
 */
public final class ReplaySceneRenderer extends PictureInPictureRenderer<ReplaySceneState> {
    public ReplaySceneRenderer(MultiBufferSource.BufferSource vertexConsumers) {
        super(vertexConsumers);
    }

    @Override
    public Class<ReplaySceneState> getRenderStateClass() {
        return ReplaySceneState.class;
    }

    @Override
    protected String getTextureLabel() {
        return "oceranked replay scene";
    }

    @Override
    protected float getTranslateY(int height, int windowScaleFactor) {
        return height / 2f;
    }

    @Override
    protected void renderToTexture(ReplaySceneState state, PoseStack matrices) {
        Minecraft.getInstance().gameRenderer.getLighting().setupFor(Lighting.Entry.ENTITY_IN_UI);
        for (ReplaySceneState.Entry m : state.models()) {
            matrices.pushPose();
            matrices.translate(m.x(), m.y(), m.z());
            matrices.scale(m.s(), m.s(), m.s());
            matrices.mulPose(Axis.XP.rotationDegrees(m.pitch()));
            matrices.mulPose(Axis.YP.rotationDegrees(m.yaw()));
            matrices.translate(0f, -1.501f, 0f);
            m.model().renderToBuffer(matrices, bufferSource.getBuffer(m.model().renderType(m.texture())), 15728880, m.overlay());
            matrices.popPose();
        }
    }
}
