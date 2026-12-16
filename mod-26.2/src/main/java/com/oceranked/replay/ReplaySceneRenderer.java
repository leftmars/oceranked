package com.oceranked.replay;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.render.pip.PictureInPictureRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.util.Unit;

/**
 * Draws both replay players into one texture with a shared depth buffer, so they overlap correctly
 * when they're close. Each model gets its own perspective scale (placed by the viewer screen).
 */
public final class ReplaySceneRenderer extends PictureInPictureRenderer<ReplaySceneState> {
    @Override
    public Class<ReplaySceneState> getRenderStateClass() {
        return ReplaySceneState.class;
    }

    @Override
    protected String getTextureLabel() {
        return "oceranked replay scene";
    }

    @Override
    protected float getTranslateY(int height, int guiScale) {
        return height / 2f;
    }

    @Override
    protected void renderToTexture(ReplaySceneState state, PoseStack pose, SubmitNodeCollector collector) {
        Minecraft.getInstance().gameRenderer.lighting().setupFor(Lighting.Entry.ENTITY_IN_UI);
        for (ReplaySceneState.Entry m : state.models()) {
            pose.pushPose();
            pose.translate(m.x(), m.y(), m.z());
            pose.scale(m.s(), m.s(), m.s());
            pose.mulPose(Axis.XP.rotationDegrees(m.pitch()));
            pose.mulPose(Axis.YP.rotationDegrees(m.yaw()));
            pose.translate(0f, -1.501f, 0f);
            collector.submitModel(m.model(), Unit.INSTANCE, pose, m.texture(), 15728880, m.overlay(), 0, null);
            pose.popPose();
        }
    }
}
