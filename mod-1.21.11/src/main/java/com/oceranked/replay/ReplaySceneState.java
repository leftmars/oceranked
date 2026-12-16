/*
 * OCE Ranked, created by uumarlow.
 * Copyright (c) 2026 uumarlow. All rights reserved. See LICENSE.
 */
package com.oceranked.replay;

import net.minecraft.client.gui.ScreenRect;
import net.minecraft.client.gui.render.state.special.SpecialGuiElementRenderState;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import net.minecraft.util.Identifier;

import java.util.List;

/** One frame of the replay viewer's 3D scene: the player models to draw, already placed in screen space. */
public record ReplaySceneState(List<Model> models, int x1, int y1, int x2, int y2, ScreenRect scissorArea, ScreenRect bounds)
        implements SpecialGuiElementRenderState {

    /**
     * A player model. x/y are GUI pixels from the scene's centre, z is depth (bigger = nearer),
     * s is pixels per block, pitch/yaw tilt the model towards the camera, overlay tints it when hurt.
     */
    public record Model(PlayerEntityModel model, Identifier texture, float x, float y, float z, float s, float pitch, float yaw, int overlay) {}

    public ReplaySceneState(List<Model> models, int x1, int y1, int x2, int y2, ScreenRect scissor) {
        this(models, x1, y1, x2, y2, scissor, SpecialGuiElementRenderState.createBounds(x1, y1, x2, y2, scissor));
    }

    @Override
    public float scale() { return 1f; }
}
