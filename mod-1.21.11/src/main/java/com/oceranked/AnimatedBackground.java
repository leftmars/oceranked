/*
 * OCE Ranked, created by uumarlow.
 * Copyright (c) 2026 uumarlow. All rights reserved. See LICENSE.
 */
package com.oceranked;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.util.Identifier;
import net.minecraft.util.Util;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * The default menu background: under the sea. Light shafts fall from the surface, caustics ripple near the top,
 * specks drift up through the water and ocean blocks (prismarine, bricks, dark prismarine, sea lanterns) float past
 * at three depths, tumbling in real 3D (each visible face is the game's own block texture, drawn as a parallelogram)
 * and fading into the water with distance.
 *
 * The light shafts, caustics and specks are generated at startup, so the mod ships no extra artwork for this.
 */
public final class AnimatedBackground {
    private AnimatedBackground() {}

    private static final String[] BLOCKS = {"prismarine", "prismarine_bricks", "dark_prismarine", "sea_lantern"};

    private static boolean ready, failed;
    private static final Identifier[] FACES = new Identifier[BLOCKS.length];
    private static final int[] FACE_W = new int[BLOCKS.length], FACE_H = new int[BLOCKS.length];
    private static Identifier RAY, CAUSTICS, SPECK;

    private record Block(int layer, int type, float x, float y, float size, float vy, float vx, float spinX, float spinY, float phase) {}

    private record Ray(float x, float angle, float width, float phase, float speed) {}

    private static final List<Block> SCENE = new ArrayList<>();
    private static final List<Ray> RAYS = new ArrayList<>();
    private static final float[][] SPECKS = new float[80][5];

    static {
        Random r = new Random(1597);
        // Far, mid (in focus) and near blocks.
        int[] counts = {12, 8, 4};
        for (int layer = 0; layer < 3; layer++) {
            for (int k = 0; k < counts[layer]; k++) {
                int type = r.nextInt(10) < 2 ? 3 : r.nextInt(3);
                float size = switch (layer) {
                    case 0 -> 7 + r.nextFloat() * 5;
                    case 1 -> 14 + r.nextFloat() * 8;
                    default -> 30 + r.nextFloat() * 14;
                };
                float vy = (layer == 0 ? 0.006f : layer == 1 ? 0.011f : 0.02f) * (0.7f + r.nextFloat() * 0.6f);
                float spin = layer == 2 ? 0.18f : 0.3f;
                SCENE.add(new Block(layer, type, r.nextFloat(), r.nextFloat(), size, vy, (r.nextFloat() - 0.5f) * 0.006f,
                        (r.nextFloat() - 0.5f) * spin, (r.nextFloat() - 0.5f) * spin + 0.05f, r.nextFloat() * 6.283f));
            }
        }
        for (int k = 0; k < 6; k++) {
            RAYS.add(new Ray(0.08f + k * 0.17f + r.nextFloat() * 0.06f, -0.28f + r.nextFloat() * 0.22f, 0.6f + r.nextFloat() * 0.9f,
                    r.nextFloat() * 6.283f, 0.25f + r.nextFloat() * 0.3f));
        }
        for (float[] s : SPECKS) {
            s[0] = r.nextFloat();
            s[1] = r.nextFloat();
            s[2] = 0.008f + r.nextFloat() * 0.02f; // rise speed
            s[3] = r.nextFloat() * 6.283f;        // wobble phase
            s[4] = 0.5f + r.nextFloat() * 1.5f;   // size
        }
    }

    // ------------------------------------------------------------------ drawing

    /** Draws the scene into a box (the whole screen, or the preview in Settings). */
    public static void render(DrawContext ctx, int x, int y, int w, int h) {
        if (!ready && !failed) build();
        // Water: lighter near the surface, deep blue-black below.
        int mid = y + Math.round(h * 0.42f);
        ctx.fillGradient(x, y, x + w, mid, 0xFF1B5672, 0xFF0D2B3D);
        ctx.fillGradient(x, mid, x + w, y + h, 0xFF0D2B3D, 0xFF060C13);
        if (failed) return;

        float t = (Util.getMeasuringTimeMs() % 3_600_000L) / 1000f;
        float u = h / 270f; // one "unit" at this size

        // Caustics shimmer just under the surface.
        int band = Math.round(h * 0.34f);
        int tile = Math.max(8, Math.round(96 * u));
        caustics(ctx, x, y, w, band, tile, t * 6f, 0x22FFFFFF);
        caustics(ctx, x, y, w, band, Math.round(tile * 1.37f), -t * 4f, 0x18FFFFFF);

        drawBlocks(ctx, x, y, w, h, u, t, 0);

        // Light shafts from the surface, slowly swaying and breathing.
        for (Ray r : RAYS) {
            float a = 0.07f + 0.06f * (float) Math.sin(t * r.speed() + r.phase());
            float sway = (float) Math.sin(t * 0.12f + r.phase()) * 0.03f;
            ctx.getMatrices().pushMatrix();
            ctx.getMatrices().translate(x + (r.x() + sway) * w, y - 6 * u);
            ctx.getMatrices().rotate(r.angle() + (float) Math.sin(t * 0.07f + r.phase()) * 0.03f);
            ctx.getMatrices().scale(r.width() * w / 900f, h * 1.15f / 256f);
            ctx.drawTexture(RenderPipelines.GUI_TEXTURED, RAY, -32, 0, 0, 0, 64, 256, 64, 256, 64, 256, Ui.withAlpha(0xFFBFE8FF, a));
            ctx.getMatrices().popMatrix();
        }

        // Specks drifting up.
        for (float[] s : SPECKS) {
            float py = (s[1] - t * s[2]) % 1f;
            if (py < 0) py += 1f;
            float px = s[0] + (float) Math.sin(t * 0.6f + s[3]) * 0.006f;
            int sz = Math.max(1, Math.round(s[4] * u * 1.2f));
            float alpha = 0.18f + 0.25f * (1 - py) * (0.6f + 0.4f * (float) Math.sin(t * 1.3f + s[3]));
            ctx.drawTexture(RenderPipelines.GUI_TEXTURED, SPECK, Math.round(x + px * w), Math.round(y + py * h), 0, 0, sz, sz, 16, 16, 16, 16,
                    Ui.withAlpha(0xFFD8F1FF, alpha));
        }

        drawBlocks(ctx, x, y, w, h, u, t, 1);
        drawBlocks(ctx, x, y, w, h, u, t, 2);

        // Depth haze toward the bottom and a light overall scrim, so the menus stay easy to read.
        ctx.fillGradient(x, y + h / 2, x + w, y + h, 0x00060C13, 0xB0060C13);
        ctx.fill(x, y, x + w, y + h, 0x260B0F14);
    }

    /** The caustics texture fades out downward, so each column is drawn once over the whole band. */
    private static void caustics(DrawContext ctx, int x, int y, int w, int band, int tile, float ox, int color) {
        int sx = Math.floorMod(Math.round(ox), tile);
        for (int tx = x - sx; tx < x + w; tx += tile) {
            ctx.drawTexture(RenderPipelines.GUI_TEXTURED, CAUSTICS, tx, y, 0, 0, tile, band, 128, 256, 128, 256, color);
        }
    }

    // Unit cube faces: normal, then the texture's u and v directions (v runs down the sides, so textures are upright).
    private static final float[][] CUBE_FACES = {
            {0, 0, 1, 1, 0, 0, 0, -1, 0}, {0, 0, -1, -1, 0, 0, 0, -1, 0},
            {1, 0, 0, 0, 0, -1, 0, -1, 0}, {-1, 0, 0, 0, 0, 1, 0, -1, 0},
            {0, 1, 0, 1, 0, 0, 0, 0, 1}, {0, -1, 0, 1, 0, 0, 0, 0, -1}};
    // (u x v = -normal for every face, so each one keeps the same winding on screen and none gets culled.)
    private static final float[] LIGHT = normalize(-0.35f, 0.85f, 0.4f);

    private static void drawBlocks(DrawContext ctx, int x, int y, int w, int h, float u, float t, int layer) {
        for (Block b : SCENE) {
            if (b.layer() != layer) continue;
            float half = b.size() * u / 2f;
            float span = 1f + 4 * half / h;
            float py = (b.y() - t * b.vy()) % span;
            if (py < 0) py += span;
            float cy = y + py * h - 2 * half;
            float px = (b.x() + t * b.vx() + (float) Math.sin(t * 0.09f + b.phase()) * 0.02f) % 1.1f;
            if (px < -0.05f) px += 1.1f;
            float cx = x + px * w - 0.05f * w;
            // Farther blocks take on the water's colour and fade.
            float fog = layer == 0 ? 0.55f : layer == 1 ? 0.22f : 0.0f;
            float alpha = layer == 0 ? 0.55f : layer == 1 ? 0.9f : 0.95f;
            float dark = layer == 2 ? 0.62f : 1f; // the closest ones are in shadow
            cube(ctx, b.type(), cx, cy, half, b.phase() + t * b.spinX(), b.phase() * 1.7f + t * b.spinY(), fog, alpha, dark);
        }
    }

    /** One cube in orthographic 3D: each face that points at the camera is drawn as a textured parallelogram. */
    private static void cube(DrawContext ctx, int type, float cx, float cy, float half, float rx, float ry, float fog, float alpha, float dark) {
        float cosX = (float) Math.cos(rx), sinX = (float) Math.sin(rx), cosY = (float) Math.cos(ry), sinY = (float) Math.sin(ry);
        boolean glow = type == 3;
        for (float[] f : CUBE_FACES) {
            float[] n = rot(f[0], f[1], f[2], cosX, sinX, cosY, sinY);
            if (n[2] <= 0.01f) continue;
            float[] a = rot(f[3], f[4], f[5], cosX, sinX, cosY, sinY);
            float[] b = rot(f[6], f[7], f[8], cosX, sinX, cosY, sinY);
            // Corner of the face, and its two edges, projected (screen y points down).
            float ox = (n[0] - a[0] - b[0]) * half, oy = -(n[1] - a[1] - b[1]) * half;
            float e1x = 2 * a[0] * half, e1y = -2 * a[1] * half, e2x = 2 * b[0] * half, e2y = -2 * b[1] * half;
            float lit = glow ? 0.9f + 0.1f * dot(n, LIGHT) : 0.5f + 0.5f * Math.max(0, dot(n, LIGHT));
            float k = lit * dark;
            int r = clamp((int) (lerp(0xE6 * k, 0x2A, fog))), g = clamp((int) (lerp(0xF2 * k, 0x6A, fog))), bl = clamp((int) (lerp(0xF5 * k, 0x86, fog)));
            int color = (Math.round(alpha * 255) << 24) | (r << 16) | (g << 8) | bl;
            ctx.getMatrices().pushMatrix();
            ctx.getMatrices().translate(cx + ox, cy + oy);
            ctx.getMatrices().mul(new org.joml.Matrix3x2f(e1x / 16f, e1y / 16f, e2x / 16f, e2y / 16f, 0, 0));
            ctx.drawTexture(RenderPipelines.GUI_TEXTURED, FACES[type], 0, 0, 0, 0, 16, 16, FACE_W[type], FACE_W[type], FACE_W[type], FACE_H[type], color);
            ctx.getMatrices().popMatrix();
        }
    }

    private static float[] rot(float x, float y, float z, float cosX, float sinX, float cosY, float sinY) {
        // Pitch around X, then yaw around Y.
        float y1 = y * cosX - z * sinX, z1 = y * sinX + z * cosX;
        return new float[]{x * cosY + z1 * sinY, y1, -x * sinY + z1 * cosY};
    }

    private static float dot(float[] a, float[] b) {
        return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
    }

    private static float[] normalize(float x, float y, float z) {
        float l = (float) Math.sqrt(x * x + y * y + z * z);
        return new float[]{x / l, y / l, z / l};
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }

    private static int clamp(int v) {
        return Math.max(0, Math.min(255, v));
    }

    // ------------------------------------------------------------------ textures

    private static void build() {
        try {
            for (int i = 0; i < BLOCKS.length; i++) {
                // Draw straight from the game's block texture (pixel-sharp); animated ones are strips, use the top frame.
                Identifier id = Identifier.ofVanilla("textures/block/" + BLOCKS[i] + ".png");
                try (InputStream in = MinecraftClient.getInstance().getResourceManager().open(id)) {
                    NativeImage img = NativeImage.read(in);
                    FACE_W[i] = img.getWidth();
                    FACE_H[i] = img.getHeight();
                    img.close();
                }
                FACES[i] = id;
            }
            RAY = reg("bg_ray", ray());
            CAUSTICS = reg("bg_caustics", caustics());
            SPECK = reg("bg_speck", speck());
            ready = true;
        } catch (Exception e) {
            OceRankedClient.LOG.warn("Animated background unavailable", e);
            failed = true;
        }
    }

    private static Identifier reg(String name, NativeImage img) {
        Identifier id = OceRankedClient.id(name);
        Background.registerSmooth(id, img);
        return id;
    }

    private static NativeImage ray() {
        NativeImage img = new NativeImage(64, 256, true);
        for (int y = 0; y < 256; y++) {
            float fall = (float) Math.pow(1 - y / 256f, 1.6) * Math.min(1f, y / 24f + 0.3f);
            float width = 10 + y * 0.06f;
            for (int x = 0; x < 64; x++) {
                float d = (x - 31.5f) / width;
                int a = Math.round(255 * fall * (float) Math.exp(-d * d));
                img.setColorArgb(x, y, (a << 24) | 0xFFFFFF);
            }
        }
        return img;
    }

    private static NativeImage caustics() {
        int s = 128;
        NativeImage img = new NativeImage(s, 256, true);
        double k = 2 * Math.PI / s;
        for (int y = 0; y < 256; y++) {
            double fade = Math.pow(1 - y / 256.0, 1.5);
            for (int x = 0; x < s; x++) {
                double v = Math.sin(x * k * 3 + Math.sin(y * k * 2) * 1.6) + Math.sin(y * k * 3 + Math.sin(x * k * 2) * 1.4)
                        + 0.6 * Math.sin((x + y) * k * 2 + Math.sin(x * k) * 2);
                double c = Math.max(0, 1 - Math.abs(v) * 0.9);
                int a = (int) Math.round(255 * Math.pow(c, 3) * fade);
                img.setColorArgb(x, y, (a << 24) | 0xFFFFFF);
            }
        }
        return img;
    }

    private static NativeImage speck() {
        NativeImage img = new NativeImage(16, 16, true);
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) {
                float d = (float) Math.hypot(x - 7.5, y - 7.5) / 8f;
                int a = Math.round(255 * Math.max(0, 1 - d * d));
                img.setColorArgb(x, y, (a << 24) | 0xFFFFFF);
            }
        }
        return img;
    }
}
