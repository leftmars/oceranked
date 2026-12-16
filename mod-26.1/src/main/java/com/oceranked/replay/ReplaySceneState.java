package com.oceranked.replay;

import java.util.List;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.model.Model;
import net.minecraft.client.renderer.state.gui.pip.PictureInPictureRenderState;
import net.minecraft.resources.Identifier;

/** One frame of the replay viewer's 3D scene: the player models to draw, already placed in screen space. */
public record ReplaySceneState(List<Entry> models, int x0, int y0, int x1, int y1, ScreenRectangle scissorArea, ScreenRectangle bounds)
        implements PictureInPictureRenderState {

    /**
     * A player model (its parts already posed). x/y are GUI pixels from the scene's centre, z is depth,
     * s is pixels per block, pitch/yaw tilt the model towards the camera, overlay tints it when hurt.
     */
    public record Entry(Model.Simple model, Identifier texture, float x, float y, float z, float s, float pitch, float yaw, int overlay) {}

    public ReplaySceneState(List<Entry> models, int x0, int y0, int x1, int y1, ScreenRectangle scissor) {
        this(models, x0, y0, x1, y1, scissor, PictureInPictureRenderState.getBounds(x0, y0, x1, y1, scissor));
    }

    @Override
    public float scale() { return 1f; }
}
