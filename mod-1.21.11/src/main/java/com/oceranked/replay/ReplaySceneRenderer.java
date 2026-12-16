/*
 * OCE Ranked, created by uumarlow.
 * Copyright (c) 2026 uumarlow. All rights reserved. See LICENSE.
 */
package com.oceranked.replay;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.render.SpecialGuiElementRenderer;
import net.minecraft.client.render.DiffuseLighting;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.RotationAxis;

/**
 * Draws both replay players into one texture with a shared depth buffer, so they overlap correctly
 * when they're close. Each model gets its own perspective scale (placed by the viewer screen).
 */
public final class ReplaySceneRenderer extends SpecialGuiElementRenderer<ReplaySceneState> {
    public ReplaySceneRenderer(VertexConsumerProvider.Immediate vertexConsumers) {
        super(vertexConsumers);
    }

    @Override
    public Class<ReplaySceneState> getElementClass() {
        return ReplaySceneState.class;
    }

    @Override
    protected String getName() {
        return "oceranked replay scene";
    }

    @Override
    protected float getYOffset(int height, int windowScaleFactor) {
        return height / 2f;
    }

    @Override
    protected void render(ReplaySceneState state, MatrixStack matrices) {
        MinecraftClient.getInstance().gameRenderer.getDiffuseLighting().setShaderLights(DiffuseLighting.Type.ENTITY_IN_UI);
        for (ReplaySceneState.Model m : state.models()) {
            matrices.push();
            matrices.translate(m.x(), m.y(), m.z());
            matrices.scale(m.s(), m.s(), m.s());
            matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(m.pitch()));
            matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(m.yaw()));
            matrices.translate(0f, -1.501f, 0f);
            m.model().render(matrices, vertexConsumers.getBuffer(m.model().getLayer(m.texture())), 15728880, m.overlay());
            matrices.pop();
        }
    }
}
