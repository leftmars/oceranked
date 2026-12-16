/*
 * OCE Ranked, created by uumarlow.
 * Copyright (c) 2026 uumarlow. All rights reserved. See LICENSE.
 */
package com.oceranked.screen;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.oceranked.Config;
import com.oceranked.ModeInfo;
import com.oceranked.Ui;
import com.oceranked.net.Api;
import com.oceranked.net.Live;
import com.oceranked.replay.Replay;
import com.oceranked.replay.ReplaySceneState;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;
import net.minecraft.world.entity.player.PlayerModelType;
import net.minecraft.world.entity.player.PlayerSkin;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * In-game replay viewer: both players as skinned 3D models on a floor grid, with hit lines showing reach,
 * an orbit or first-person camera, and a timeline. No terrain is recorded, so the fight floats on a grid.
 */
public final class ReplayViewerScreen extends OceScreen {
    private static final int[] SIDE_COLOR = {0xFF55FFFF, 0xFFFF7A55};
    private static final float[] SPEEDS = {0.25f, 0.5f, 1f, 2f, 4f};
    private static final String[] CAMERAS = {"Orbit", "POV", "POV"};
    private static final float FOV = 70f;

    private final Screen parent;
    private final String matchId;

    // Loaded data.
    private String status = "Loading replay…";
    private String modeName = "";
    private final List<String> recordings = new ArrayList<>(); // uuids of players who uploaded a recording
    private final Map<String, String> names = new HashMap<>();
    private final List<String> playerUuids = new ArrayList<>();
    private final Map<String, Replay> cache = new HashMap<>();
    private int rec;
    private Replay replay;
    /** uuids for side 0 (the recorder) and side 1. */
    private final String[] sideUuid = {"", ""};

    // Playback.
    private double t;
    private boolean playing = true;
    private int speedIndex = 2;
    private long lastMs = Util.getMillis();

    // Camera.
    private float camYaw = 30f, camPitch = 28f, dist = 9f;
    private double panX, panZ;
    private int camMode; // 0 orbit, 1 POV side 0, 2 POV side 1
    private double tx, ty, tz;
    private boolean snap = true;
    private int dragButton = -1;
    private boolean scrubbing;

    // Per-frame camera basis.
    private double cx, cy, cz, fx, fy, fz, rx, ry, rz, ux, uy, uz, focal;

    private final PlayerModel[][] models = new PlayerModel[2][2];

    private Button playButton, speedButton, cameraButton, recButton;

    public ReplayViewerScreen(Screen parent, String matchId) {
        super(Component.literal("Replay"));
        this.parent = parent;
        this.matchId = matchId;
        load();
    }

    // ---------------------------------------------------------------- loading

    private void load() {
        net.minecraft.client.Minecraft client = net.minecraft.client.Minecraft.getInstance();
        Live.IO.execute(() -> {
            try {
                JsonObject m = Api.get("/api/matches/" + matchId, false, 15);
                List<String> recs = new ArrayList<>();
                Map<String, String> nm = new HashMap<>();
                List<String> ids = new ArrayList<>();
                if (m.has("players")) for (JsonElement e : m.getAsJsonArray("players")) {
                    JsonObject p = e.getAsJsonObject();
                    ids.add(p.get("uuid").getAsString());
                    nm.put(p.get("uuid").getAsString(), p.get("name").getAsString());
                }
                JsonArray reps = m.has("replays") ? m.getAsJsonArray("replays") : new JsonArray();
                for (JsonElement e : reps) recs.add(e.getAsJsonObject().get("uuid").getAsString());
                String mode = m.has("modeName") ? m.get("modeName").getAsString() : m.has("mode") ? ModeInfo.of(m.get("mode").getAsString()).name() : "";
                client.execute(() -> {
                    recordings.clear();
                    recordings.addAll(recs);
                    names.putAll(nm);
                    playerUuids.clear();
                    playerUuids.addAll(ids);
                    modeName = mode;
                    if (recordings.isEmpty()) {
                        status = "Neither player uploaded a replay for this match.";
                        return;
                    }
                    // Prefer your own recording when there is one.
                    String me = client.getGameProfile().id().toString().replace("-", "");
                    for (int i = 0; i < recordings.size(); i++) if (recordings.get(i).replace("-", "").equalsIgnoreCase(me)) rec = i;
                    openRecording(rec);
                    if (this.minecraft != null) rebuildWidgets();
                });
            } catch (Api.ApiException e) {
                client.execute(() -> status = e.status == 404 ? "Match not found." : e.getMessage());
            }
        });
    }

    private void openRecording(int index) {
        rec = index;
        String uuid = recordings.get(index);
        sideUuid[0] = uuid;
        sideUuid[1] = playerUuids.stream().filter(u -> !u.equalsIgnoreCase(uuid)).findFirst().orElse("");
        Replay cached = cache.get(uuid);
        if (cached != null) { show(cached); return; }
        replay = null;
        status = "Downloading " + names.getOrDefault(uuid, "player") + "'s recording…";
        net.minecraft.client.Minecraft client = net.minecraft.client.Minecraft.getInstance();
        Live.IO.execute(() -> {
            try {
                byte[] bytes = Api.getBytes("/api/matches/" + matchId + "/replay/" + uuid, 30);
                Replay r = Replay.parse(bytes);
                client.execute(() -> {
                    cache.put(uuid, r);
                    if (recordings.get(rec).equals(uuid)) show(r);
                });
            } catch (Exception e) {
                client.execute(() -> status = "Couldn't open the replay: " + e.getMessage());
            }
        });
    }

    private void show(Replay r) {
        double keep = replay == null ? 0 : t;
        replay = r;
        t = Math.min(keep, r.length() - 1);
        snap = true;
        status = null;
    }

    // ---------------------------------------------------------------- widgets

    @Override
    protected void init() {
        int y = height - 24;
        int w = 76, gap = 4;
        List<Button> row = new ArrayList<>();
        playButton = com.oceranked.widget.FlatButton.of(Component.literal("Pause"), b -> togglePlay()).dimensions(0, y, 56, 20).build();
        speedButton = com.oceranked.widget.FlatButton.of(Component.literal("1x"), b -> { speedIndex = (speedIndex + 1) % SPEEDS.length; }).dimensions(0, y, 40, 20).build();
        cameraButton = com.oceranked.widget.FlatButton.of(Component.literal("Camera"), b -> cycleCamera()).dimensions(0, y, 100, 20).build();
        row.add(playButton);
        row.add(speedButton);
        row.add(cameraButton);
        if (recordings.size() > 1) {
            recButton = com.oceranked.widget.FlatButton.of(Component.literal("Recording"), b -> openRecording((rec + 1) % recordings.size())).dimensions(0, y, 130, 20).build();
            row.add(recButton);
        } else recButton = null;
        row.add(com.oceranked.widget.FlatButton.of(Component.literal("Website"), b -> Util.getPlatform().openUri(Config.api() + "/#match/" + matchId)).dimensions(0, y, 60, 20).build());
        row.add(com.oceranked.widget.FlatButton.of(Component.literal("Back"), b -> onClose()).dimensions(0, y, 50, 20).build());
        int total = row.stream().mapToInt(Button::getWidth).sum() + gap * (row.size() - 1);
        // Small windows / big GUI scale: shrink every button to fit.
        if (total > width - 8) {
            double k = (width - 8 - gap * (row.size() - 1)) / (double) (total - gap * (row.size() - 1));
            for (Button b : row) b.setWidth(Math.max(24, (int) Math.floor(b.getWidth() * k)));
            total = row.stream().mapToInt(Button::getWidth).sum() + gap * (row.size() - 1);
        }
        int x = width / 2 - total / 2;
        for (Button b : row) {
            b.setX(x);
            x += b.getWidth() + gap;
            addRenderableWidget(b);
        }
    }

    private void togglePlay() {
        if (replay == null) return;
        if (!playing && t >= replay.length() - 1) t = 0;
        playing = !playing;
    }

    private void cycleCamera() {
        camMode = (camMode + 1) % 3;
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(parent);
    }

    // ---------------------------------------------------------------- input

    private int timelineY() { return height - 38; }
    private int timelineX0() { return 40; }
    private int timelineX1() { return width - 40; }

    @Override
    public boolean mouseClicked(MouseButtonEvent click, boolean doubled) {
        if (super.mouseClicked(click, doubled)) return true;
        if (replay == null) return false;
        if (click.button() == 0 && Math.abs(click.y() - (timelineY() + 2)) <= 6 && click.x() >= timelineX0() - 4 && click.x() <= timelineX1() + 4) {
            scrubbing = true;
            seekTo(click.x());
            return true;
        }
        if (click.y() > 24 && click.y() < height - 46) {
            dragButton = click.button();
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent click, double dx, double dy) {
        if (scrubbing) { seekTo(click.x()); return true; }
        if (dragButton == 0 && camMode == 0) {
            camYaw += (float) dx * 0.6f;
            camPitch = Math.max(-10f, Math.min(89f, camPitch + (float) dy * 0.5f));
            return true;
        }
        if (dragButton == 1 && camMode == 0) {
            // Pan along the ground, relative to where the camera faces.
            double k = dist / 220.0;
            double yr = Math.toRadians(camYaw);
            double rightX = -Math.cos(yr), rightZ = -Math.sin(yr);
            double fwdX = -Math.sin(yr), fwdZ = Math.cos(yr);
            panX += (-dx * rightX + dy * fwdX) * k;
            panZ += (-dx * rightZ + dy * fwdZ) * k;
            return true;
        }
        return super.mouseDragged(click, dx, dy);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent click) {
        scrubbing = false;
        dragButton = -1;
        return super.mouseReleased(click);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double h, double v) {
        dist = (float) Math.max(2.5, Math.min(48, dist * Math.pow(0.88, v)));
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent input) {
        if (replay != null) {
            switch (input.key()) {
                case GLFW.GLFW_KEY_SPACE -> { togglePlay(); return true; }
                case GLFW.GLFW_KEY_LEFT -> { seekTicks(-100); return true; }
                case GLFW.GLFW_KEY_RIGHT -> { seekTicks(100); return true; }
                case GLFW.GLFW_KEY_COMMA -> { playing = false; seekTicks(-1); return true; }
                case GLFW.GLFW_KEY_PERIOD -> { playing = false; seekTicks(1); return true; }
                case GLFW.GLFW_KEY_C -> { cycleCamera(); return true; }
                case GLFW.GLFW_KEY_F -> { panX = panZ = 0; snap = true; return true; }
                case GLFW.GLFW_KEY_R -> { if (recordings.size() > 1) openRecording((rec + 1) % recordings.size()); return true; }
                default -> { }
            }
        }
        return super.keyPressed(input);
    }

    private void seekTo(double mouseX) {
        double f = (mouseX - timelineX0()) / (double) (timelineX1() - timelineX0());
        t = Math.max(0, Math.min(replay.length() - 1, f * (replay.length() - 1)));
        snap = true;
    }

    private void seekTicks(int ticks) {
        t = Math.max(0, Math.min(replay.length() - 1, Math.floor(t) + ticks));
        snap = Math.abs(ticks) > 1;
    }

    // ---------------------------------------------------------------- rendering

    @Override
    public void extractBackground(GuiGraphicsExtractor ctx, int mouseX, int mouseY, float delta) {
        com.oceranked.Ui.fillGradient(ctx, 0, 0, width, height, 0xFF101826, 0xFF05080D);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor ctx, int mouseX, int mouseY, float delta) {
        long now = Util.getMillis();
        float dt = Math.min(0.1f, (now - lastMs) / 1000f);
        lastMs = now;

        if (replay != null) {
            if (playing) {
                t += dt * replay.rate * SPEEDS[speedIndex];
                if (t >= replay.length() - 1) { t = replay.length() - 1; playing = false; }
            }
            drawScene(ctx, dt);
        }

        if (playButton != null) {
            playButton.setMessage(Component.literal(playing ? "Pause" : replay != null && t >= replay.length() - 1 ? "Replay" : "Play"));
            speedButton.setMessage(Component.literal(speedLabel()));
            cameraButton.setMessage(Component.literal("Camera: " + (camMode == 0 ? "Orbit" : CAMERAS[camMode] + " " + shortName(camMode - 1))));
            if (recButton != null && !recordings.isEmpty()) recButton.setMessage(Component.literal((recButton.getWidth() > 100 ? "Recording: " : "") + names.getOrDefault(recordings.get(rec), "?")));
            if (cameraButton.getWidth() < 90) cameraButton.setMessage(Component.literal(camMode == 0 ? "Orbit" : "POV " + shortName(camMode - 1)));
            playButton.active = speedButton.active = cameraButton.active = replay != null;
        }
        super.extractRenderState(ctx, mouseX, mouseY, delta);
        drawHud(ctx, mouseX, mouseY);
    }

    private String speedLabel() {
        float s = SPEEDS[speedIndex];
        return (s == (int) s ? String.valueOf((int) s) : String.valueOf(s)) + "x";
    }

    private String shortName(int side) {
        String n = sideName(side);
        return n.length() > 10 ? n.substring(0, 10) : n;
    }

    private String sideName(int side) {
        if (replay == null) return "?";
        String n = names.get(sideUuid[side]);
        if (n != null) return n;
        return side == 0 ? replay.self : replay.opponent;
    }

    /** Interpolated player state at the current time. */
    private record Pose(boolean present, double x, double y, double z, float yaw, float pitch, float body, float hp,
                        float limbPhase, float limbAmp, float swing, boolean hurt, boolean sneak, boolean blocking, boolean using, String item) {
        double eyeY() { return y + (sneak ? 1.27 : 1.62); }
    }

    private Pose pose(int side, double time) {
        int n = replay.length();
        int i = (int) Math.max(0, Math.min(n - 1, Math.floor(time)));
        int j = Math.min(n - 1, i + 1);
        float a = (float) (time - i);
        Replay.P p = replay.frames.get(i).p[side], q = replay.frames.get(j).p[side];
        if (!q.present()) { q = p; }
        boolean teleport = Math.abs(p.x - q.x) + Math.abs(p.z - q.z) > 8;
        if (teleport) q = p;
        float swing = (float) ((time - p.lastSwing) / 6.0);
        return new Pose(p.present(), lerp(p.x, q.x, a), lerp(p.y, q.y, a), lerp(p.z, q.z, a),
                Replay.lerpAngle(p.yaw, q.yaw, a), p.pitch + (q.pitch - p.pitch) * a, Replay.lerpAngle(p.bodyYaw, q.bodyYaw, a), p.hp,
                p.limbPhase + (q.limbPhase - p.limbPhase) * a, p.limbAmp + (q.limbAmp - p.limbAmp) * a,
                swing >= 0 && swing < 1 ? swing : -1, time - p.lastHurt < 9, p.sneak(), p.blocking(), p.using() && !p.blocking(), p.item);
    }

    private static double lerp(double a, double b, float t) { return a + (b - a) * t; }

    private void drawScene(GuiGraphicsExtractor ctx, float dt) {
        Pose[] pose = {pose(0, t), pose(1, t)};

        // Camera target: between the players, smoothed so it doesn't shake.
        double gx = 0, gy = 0, gz = 0;
        int count = 0;
        for (Pose p : pose) if (p.present()) { gx += p.x(); gy += p.y(); gz += p.z(); count++; }
        if (count == 0) { gx = tx; gy = ty; gz = tz; count = 1; } else { gx /= count; gy /= count; gz /= count; }
        gy += 1.0;
        if (snap) { tx = gx; ty = gy; tz = gz; snap = false; }
        double k = Math.min(1, dt * 5);
        tx += (gx - tx) * k; ty += (gy - ty) * k; tz += (gz - tz) * k;

        if (camMode == 0) {
            setBasis(camYaw, camPitch);
            cx = tx + panX - fx * dist; cy = ty - fy * dist; cz = tz + panZ - fz * dist;
        } else {
            Pose p = pose[camMode - 1];
            setBasis(p.yaw(), p.pitch());
            cx = p.x(); cy = p.eyeY(); cz = p.z();
        }
        focal = (height / 2.0) / Math.tan(Math.toRadians(FOV / 2));

        // Floor grid around the camera target, snapped to whole blocks so it stays put in the world.
        double floor = replay.groundY;
        int gcx = (int) Math.floor(camMode == 0 ? tx + panX : cx), gcz = (int) Math.floor(camMode == 0 ? tz + panZ : cz);
        int R = 18;
        for (int i = -R; i <= R; i++) {
            int major = Math.floorMod(gcx + i, 8) == 0 ? 1 : 0;
            gridLine(gcx + i, floor, gcz - R, gcx + i, floor, gcz + R, major);
            int majorZ = Math.floorMod(gcz + i, 8) == 0 ? 1 : 0;
            gridLine(gcx - R, floor, gcz + i, gcx + R, floor, gcz + i, majorZ);
        }
        pendingLines.forEach(l -> line2(ctx, l[0], l[1], l[2], l[3], (int) l[4]));
        pendingLines.clear();

        // Shadows.
        for (int s = 0; s < 2; s++) {
            Pose p = pose[s];
            if (!p.present() || (camMode == s + 1)) continue;
            double above = Math.max(0, p.y() - floor);
            int col = Ui.withAlpha(SIDE_COLOR[s], (float) Math.max(0.15, 0.7 - above * 0.15));
            ring(ctx, p.x(), floor + 0.01, p.z(), 0.45, col);
        }

        // Player models.
        List<ReplaySceneState.Entry> list = new ArrayList<>();
        for (int s = 0; s < 2; s++) {
            Pose p = pose[s];
            if (!p.present() || camMode == s + 1) continue;
            double[] c = toCamera(p.x(), p.y(), p.z());
            if (c[2] < 0.4) continue;
            PlayerSkin skin = skin(s);
            boolean slim = skin.model() == PlayerModelType.SLIM;
            PlayerModel model = model(s, slim);
            animate(model, p);
            float sx = (float) (c[0] * focal / c[2]), sy = (float) (-c[1] * focal / c[2]);
            float scale = (float) (focal / c[2]);
            // Look at the model from the direction it really is in, not just the camera's centre line.
            double vx = p.x() - cx, vy = p.y() + 0.9 - cy, vz = p.z() - cz;
            float viewYaw = (float) Math.toDegrees(Math.atan2(-vx, vz));
            float viewPitch = (float) Math.toDegrees(Math.atan2(-vy, Math.sqrt(vx * vx + vz * vz)));
            int overlay = OverlayTexture.pack(OverlayTexture.u(0f), OverlayTexture.v(p.hurt()));
            list.add(new ReplaySceneState.Entry(simple(s, slim), skin.body().texturePath(), sx, sy, (float) -c[2], scale,
                    viewPitch, p.body() - viewYaw + 180f, overlay));
        }
        if (!list.isEmpty()) {
            // Depth: nearer models in front. Scale distances into the texture's depth range.
            double zMin = list.stream().mapToDouble(m -> -m.z()).min().orElse(1);
            float maxScale = (float) list.stream().mapToDouble(ReplaySceneState.Entry::s).max().orElse(1);
            int gs = Math.max(1, minecraft.getWindow().getGuiScale());
            float room = Math.max(10f, 900f / gs - maxScale);
            List<ReplaySceneState.Entry> placed = new ArrayList<>();
            for (ReplaySceneState.Entry m : list) {
                float depth = (float) (-((-m.z()) - zMin) * (focal / zMin));
                depth = Math.max(-room, Math.min(room, depth));
                placed.add(new ReplaySceneState.Entry(m.model(), m.texture(), m.x(), m.y(), depth, m.s(), m.pitch(), m.yaw(), m.overlay()));
            }
            ctx.guiRenderState.addPicturesInPictureState(new ReplaySceneState(placed, 0, 0, width, height, null));
        }

        // Hit lines with reach, damage numbers and markers.
        drawHits(ctx);

        // Name tags with health.
        for (int s = 0; s < 2; s++) {
            Pose p = pose[s];
            if (!p.present() || camMode == s + 1) continue;
            double[] sp = project(p.x(), p.y() + (p.sneak() ? 1.75 : 2.05), p.z());
            if (sp == null) continue;
            int x = (int) sp[0], y = (int) sp[1];
            String n = sideName(s);
            int w = Ui.width(n);
            com.oceranked.Ui.fill(ctx, x - w / 2 - 3, y - 20, x + w / 2 + 3, y - 9, 0x90000000);
            Ui.textCentered(ctx, n, x, y - 18, SIDE_COLOR[s]);
            int bw = 34;
            com.oceranked.Ui.fill(ctx, x - bw / 2 - 1, y - 7, x + bw / 2 + 1, y - 3, 0xC0000000);
            float hp = Math.max(0, Math.min(1, p.hp() / 20f));
            int hc = hp > 0.5f ? 0xFF55DD55 : hp > 0.25f ? 0xFFFFCC33 : 0xFFFF4444;
            com.oceranked.Ui.fill(ctx, x - bw / 2, y - 6, x - bw / 2 + Math.round(bw * hp), y - 4, hc);
            ItemStack held = stackOf(p.item());
            if (!held.isEmpty()) {
                ctx.pose().pushMatrix();
                ctx.pose().translate(x + w / 2f + 5, y - 22);
                ctx.pose().scale(0.75f, 0.75f);
                ctx.item(held, 0, 0);
                ctx.pose().popMatrix();
            }
        }
    }

    private void setBasis(float yawDeg, float pitchDeg) {
        double y = Math.toRadians(yawDeg), p = Math.toRadians(pitchDeg);
        fx = -Math.sin(y) * Math.cos(p);
        fy = -Math.sin(p);
        fz = Math.cos(y) * Math.cos(p);
        // right = forward x up, up = right x forward
        double l = Math.sqrt(fz * fz + fx * fx);
        if (l < 1e-6) l = 1e-6;
        rx = -fz / l; ry = 0; rz = fx / l;
        ux = ry * fz - rz * fy;
        uy = rz * fx - rx * fz;
        uz = rx * fy - ry * fx;
    }

    private double[] toCamera(double x, double y, double z) {
        double dx = x - cx, dy = y - cy, dz = z - cz;
        return new double[]{dx * rx + dy * ry + dz * rz, dx * ux + dy * uy + dz * uz, dx * fx + dy * fy + dz * fz};
    }

    private double[] project(double x, double y, double z) {
        double[] c = toCamera(x, y, z);
        if (c[2] < 0.1) return null;
        return new double[]{width / 2.0 + c[0] * focal / c[2], height / 2.0 - c[1] * focal / c[2], c[2]};
    }

    private final List<double[]> pendingLines = new ArrayList<>();

    private void gridLine(double x1, double y1, double z1, double x2, double y2, double z2, int major) {
        // Draw in short pieces so each fades with its distance from the target.
        int pieces = 6;
        for (int i = 0; i < pieces; i++) {
            double a = i / (double) pieces, b = (i + 1) / (double) pieces;
            double ax = x1 + (x2 - x1) * a, az = z1 + (z2 - z1) * a, bx = x1 + (x2 - x1) * b, bz = z1 + (z2 - z1) * b;
            double mx = (ax + bx) / 2 - (camMode == 0 ? tx + panX : cx), mz = (az + bz) / 2 - (camMode == 0 ? tz + panZ : cz);
            double fade = Math.max(0, 1 - Math.sqrt(mx * mx + mz * mz) / 18.0);
            if (fade <= 0.02) continue;
            int col = Ui.withAlpha(major == 1 ? 0xFF4FA3C7 : 0xFF2A4B66, (float) (fade * (major == 1 ? 0.75 : 0.55)));
            double[] seg = clip(ax, y1, az, bx, y2, bz);
            if (seg != null) pendingLines.add(new double[]{seg[0], seg[1], seg[2], seg[3], col});
        }
    }

    /** Projects a 3D segment, cutting it at the near plane. Returns screen x1,y1,x2,y2 or null. */
    private double[] clip(double x1, double y1, double z1, double x2, double y2, double z2) {
        double[] a = toCamera(x1, y1, z1), b = toCamera(x2, y2, z2);
        double near = 0.15;
        if (a[2] < near && b[2] < near) return null;
        if (a[2] < near || b[2] < near) {
            double f = (near - a[2]) / (b[2] - a[2]);
            double[] c = {a[0] + (b[0] - a[0]) * f, a[1] + (b[1] - a[1]) * f, near};
            if (a[2] < near) a = c; else b = c;
        }
        double w2 = width / 2.0, h2 = height / 2.0;
        return new double[]{w2 + a[0] * focal / a[2], h2 - a[1] * focal / a[2], w2 + b[0] * focal / b[2], h2 - b[1] * focal / b[2]};
    }

    private void line3(GuiGraphicsExtractor ctx, double x1, double y1, double z1, double x2, double y2, double z2, int color) {
        double[] s = clip(x1, y1, z1, x2, y2, z2);
        if (s != null) line2(ctx, s[0], s[1], s[2], s[3], color);
    }

    private static void line2(GuiGraphicsExtractor ctx, double x1, double y1, double x2, double y2, int color) {
        double dx = x2 - x1, dy = y2 - y1;
        double len = Math.sqrt(dx * dx + dy * dy);
        if (len < 0.5 || len > 6000) return;
        ctx.pose().pushMatrix();
        ctx.pose().translate((float) x1, (float) y1);
        ctx.pose().rotate((float) Math.atan2(dy, dx));
        com.oceranked.Ui.fill(ctx, 0, 0, (int) Math.ceil(len), 1, color);
        ctx.pose().popMatrix();
    }

    private void ring(GuiGraphicsExtractor ctx, double x, double y, double z, double r, int color) {
        int n = 20;
        for (int i = 0; i < n; i++) {
            double a = i * Math.PI * 2 / n, b = (i + 1) * Math.PI * 2 / n;
            line3(ctx, x + Math.cos(a) * r, y, z + Math.sin(a) * r, x + Math.cos(b) * r, y, z + Math.sin(b) * r, color);
        }
    }

    private void drawHits(GuiGraphicsExtractor ctx) {
        double now = t;
        for (Replay.Ev e : replay.events) {
            if (e.tick > now) break;
            double age = now - e.tick;
            if (age > 30) continue;
            if (e.type == Replay.HIT) {
                int a = e.side, v = 1 - a;
                Pose pa = pose(a, e.tick), pv = pose(v, e.tick);
                if (!pa.present() || !pv.present()) continue;
                float fade = (float) Math.max(0, 1 - age / 30.0);
                int col = reachColor(e.distance);
                // From the attacker's eyes to the victim's body, where they were at the moment of the hit.
                line3(ctx, pa.x(), pa.eyeY(), pa.z(), pv.x(), pv.y() + 1.0, pv.z(), Ui.withAlpha(col, fade));
                line3(ctx, pa.x(), pa.eyeY() + 0.02, pa.z(), pv.x(), pv.y() + 1.02, pv.z(), Ui.withAlpha(col, fade * 0.6f));
                double[] mid = project((pa.x() + pv.x()) / 2, (pa.eyeY() + pv.y() + 1.0) / 2, (pa.z() + pv.z()) / 2);
                if (mid != null && e.distance > 0) {
                    String label = String.format("%.2f", e.distance);
                    int w = Ui.width(label);
                    com.oceranked.Ui.fill(ctx, (int) mid[0] - w / 2 - 2, (int) mid[1] - 11, (int) mid[0] + w / 2 + 2, (int) mid[1] - 1, Ui.withAlpha(0xFF000000, fade * 0.6f));
                    Ui.textCentered(ctx, label, (int) mid[0], (int) mid[1] - 10, Ui.withAlpha(col, Math.max(0.1f, fade)));
                }
                // Damage number rising above the victim.
                if (age < 24 && e.damage > 0) {
                    Pose cur = pose(v, now);
                    double[] p = project(cur.x(), cur.y() + 2.3 + age * 0.03, cur.z());
                    if (p != null) Ui.textCentered(ctx, String.format("-%.1f", e.damage / 2f) + "❤", (int) p[0], (int) p[1], Ui.withAlpha(0xFFFF5555, (float) (1 - age / 24.0)));
                }
            } else if (age < 30 && (e.type == Replay.CRIT || e.type == Replay.TOTEM || e.type == Replay.SHIELD || e.type == Replay.DEATH || e.type == Replay.PEARL || e.type == Replay.EAT)) {
                // CRIT/TOTEM/... are about the player on that side (for CRIT: the attacker).
                Pose cur = pose(e.side, now);
                if (!cur.present()) continue;
                double[] p = project(cur.x(), cur.y() + 2.6 + age * 0.02, cur.z());
                if (p == null) continue;
                String txt = switch (e.type) {
                    case Replay.CRIT -> "CRIT";
                    case Replay.TOTEM -> "TOTEM POPPED";
                    case Replay.SHIELD -> "SHIELD DISABLED";
                    case Replay.DEATH -> "DIED";
                    case Replay.PEARL -> "PEARL";
                    default -> "EATING";
                };
                int col = switch (e.type) {
                    case Replay.CRIT -> 0xFFFFDD55;
                    case Replay.TOTEM -> 0xFFFFAA00;
                    case Replay.DEATH -> 0xFFFF5555;
                    case Replay.PEARL -> 0xFFB070FF;
                    default -> 0xFFDDDDDD;
                };
                Ui.textCentered(ctx, txt, (int) p[0], (int) p[1] - (e.type == Replay.CRIT ? 0 : 10), Ui.withAlpha(col, (float) (1 - age / 30.0)));
            }
        }
    }

    private static int reachColor(float d) {
        if (d > 3.2f) return 0xFFFF5050;
        if (d > 3.0f) return 0xFFFFB040;
        return 0xFF60FF80;
    }

    private void drawHud(GuiGraphicsExtractor ctx, int mouseX, int mouseY) {
        // Top bar.
        com.oceranked.Ui.fill(ctx, 0, 0, width, 22, 0xB0000000);
        if (replay == null) {
            if (status != null && status.endsWith("…")) Ui.loading(ctx, status.substring(0, status.length() - 1), width / 2, height / 2);
            else Ui.textCentered(ctx, status == null ? "" : status, width / 2, height / 2 - 4, Ui.GRAY);
            Ui.text(ctx, "Replay", 6, 7, Ui.WHITE);
            return;
        }
        Replay.Frame f = replay.frames.get((int) Math.min(replay.length() - 1, Math.floor(t)));
        int x = 6;
        x = Ui.parts(ctx, x, 7, "Replay", Ui.WHITE, " · " + (modeName.isEmpty() ? replay.mode : modeName) + "   ", Ui.GRAY);
        x = Ui.parts(ctx, x, 7, sideName(0), SIDE_COLOR[0], "  " + f.score0 + " - " + f.score1 + "  ", Ui.WHITE, sideName(1), SIDE_COLOR[1]);
        String rec = "Recorded by " + sideName(0) + (replay.server.isEmpty() ? "" : " on " + replay.server);
        Ui.textRight(ctx, rec, width - 6, 7, Ui.DARK_GRAY);
        if (status != null) Ui.textCentered(ctx, status, width / 2, 30, Ui.GRAY);

        // Event feed.
        List<String> feed = new ArrayList<>();
        List<Integer> feedColors = new ArrayList<>();
        for (int i = replay.events.size() - 1; i >= 0 && feed.size() < 6; i--) {
            Replay.Ev e = replay.events.get(i);
            if (e.tick > t) continue;
            if (t - e.tick > 20 * 20) break;
            String line = describe(e);
            if (line == null) continue;
            feed.add(clock(e.tick) + "  " + line);
            feedColors.add(e.type == Replay.HIT ? SIDE_COLOR[e.side] : e.type == Replay.ROUND ? Ui.GOLD : Ui.GRAY);
        }
        int fy = 28;
        for (int i = 0; i < feed.size(); i++) {
            String s = feed.get(i);
            int w = Ui.width(s);
            com.oceranked.Ui.fill(ctx, width - w - 10, fy - 2, width - 4, fy + 9, 0x70000000);
            Ui.textRight(ctx, s, width - 7, fy, Ui.withAlpha(feedColors.get(i), 1f - i * 0.12f));
            fy += 12;
        }

        // Round banner.
        for (Replay.Ev e : replay.events) {
            if (e.type != Replay.ROUND || e.tick > t || t - e.tick > 50) continue;
            float a = (float) Math.min(1, (50 - (t - e.tick)) / 15.0);
            String who = e.side == 0 ? sideName(0) : e.side == 1 ? sideName(1) : "Nobody";
            Ui.bigTextCentered(ctx, who + " wins the round", width / 2f, 40, 1.6f, Ui.withAlpha(e.side <= 1 ? SIDE_COLOR[Math.min(1, e.side)] : Ui.WHITE, a));
            Ui.textCentered(ctx, e.a + " - " + e.b, width / 2, 60, Ui.withAlpha(Ui.WHITE, a));
        }

        // Help.
        String help = camMode == 0 ? "Drag: rotate · Right-drag: move · Scroll: zoom · Space: play · ←/→: 5s · ,/.: frame · C: camera · F: re-centre"
                : "First-person view · C: camera · Space: play · ←/→: 5s · ,/.: frame";
        if (Ui.width(help) < width - 12) Ui.textCentered(ctx, help, width / 2, timelineY() - 16, 0xFF5C6B7E);

        // Timeline.
        int ty0 = timelineY(), x0 = timelineX0(), x1 = timelineX1();
        int n = Math.max(1, replay.length() - 1);
        com.oceranked.Ui.fill(ctx, x0 - 1, ty0 - 1, x1 + 1, ty0 + 5, 0xC0000000);
        int px = x0 + (int) Math.round((x1 - x0) * (t / n));
        com.oceranked.Ui.fill(ctx, x0, ty0, px, ty0 + 4, 0xFF3F8FCF);
        for (Replay.Ev e : replay.events) {
            int ex = x0 + (int) Math.round((x1 - x0) * (e.tick / (double) n));
            switch (e.type) {
                case Replay.HIT -> com.oceranked.Ui.fill(ctx, ex, e.side == 0 ? ty0 - 3 : ty0 + 4, ex + 1, e.side == 0 ? ty0 : ty0 + 7, Ui.withAlpha(SIDE_COLOR[e.side], 0.8f));
                case Replay.ROUND -> com.oceranked.Ui.fill(ctx, ex - 1, ty0 - 5, ex + 1, ty0 + 9, Ui.GOLD);
                case Replay.DEATH, Replay.TOTEM -> com.oceranked.Ui.fill(ctx, ex - 1, ty0 - 4, ex + 1, ty0 + 8, e.type == Replay.DEATH ? Ui.RED : 0xFFFFAA00);
                default -> { }
            }
        }
        com.oceranked.Ui.fill(ctx, px - 1, ty0 - 4, px + 2, ty0 + 8, Ui.WHITE);
        Ui.textRight(ctx, clock((int) t), x0 - 4, ty0 - 2, Ui.GRAY);
        Ui.text(ctx, clock(replay.length() - 1), x1 + 4, ty0 - 2, Ui.GRAY);
        if (Math.abs(mouseY - (ty0 + 2)) <= 6 && mouseX >= x0 && mouseX <= x1) {
            int hoverTick = (int) Math.round((mouseX - x0) / (double) (x1 - x0) * n);
            ctx.setTooltipForNextFrame(Ui.font(), Component.literal(clock(hoverTick)), mouseX, mouseY - 4);
        }
    }

    private String describe(Replay.Ev e) {
        return switch (e.type) {
            case Replay.HIT -> sideName(e.side) + " hit " + sideName(1 - e.side) + (e.distance > 0 ? String.format(" · %.2f blocks", e.distance) : "");
            case Replay.CRIT -> sideName(e.side) + " landed a crit";
            case Replay.TOTEM -> sideName(e.side) + " popped a totem";
            case Replay.SHIELD -> sideName(e.side) + "'s shield was disabled";
            case Replay.PEARL -> sideName(e.side) + " threw a pearl";
            case Replay.EAT -> sideName(e.side) + " used " + itemName(e.item);
            case Replay.DEATH -> sideName(e.side) + " died";
            case Replay.ROUND -> "Round to " + (e.side <= 1 ? sideName(e.side) : "nobody") + " (" + e.a + "-" + e.b + ")";
            default -> null;
        };
    }

    private static String itemName(String id) {
        ItemStack s = stackOf(id);
        return s.isEmpty() ? id : s.getHoverName().getString();
    }

    private static final Map<String, ItemStack> STACKS = new HashMap<>();

    private static ItemStack stackOf(String id) {
        if (id == null || id.isEmpty()) return ItemStack.EMPTY;
        ItemStack cached = STACKS.get(id);
        if (cached != null) return cached;
        Identifier ident = Identifier.tryParse(id);
        if (ident == null || !BuiltInRegistries.ITEM.containsKey(ident)) return ItemStack.EMPTY;
        ItemStack s = com.oceranked.Ui.stack(BuiltInRegistries.ITEM.getValue(ident));
        if (s == null) return ItemStack.EMPTY; // can't make stacks yet (26.x main menu): try again later
        STACKS.put(id, s);
        return s;
    }

    private String clock(int tick) {
        int sec = tick / Math.max(1, replay == null ? 20 : replay.rate);
        return (sec / 60) + ":" + String.format("%02d", sec % 60);
    }

    // ---------------------------------------------------------------- models

    private PlayerSkin skin(int side) {
        Supplier<PlayerSkin> s = Ui.skinOf(sideUuid[side].isEmpty() ? "00000000000000000000000000000000" : sideUuid[side]);
        return s.get();
    }

    // Yarn has two fields called PLAYER_SLIM (the layer and its armour), so name the layer directly.
    private static final net.minecraft.client.model.geom.ModelLayerLocation SLIM_LAYER =
            new net.minecraft.client.model.geom.ModelLayerLocation(Identifier.withDefaultNamespace("player_slim"), "main");

    /** The same posed parts, wrapped so the renderer doesn't re-run the vanilla animation over our pose. */
    private final net.minecraft.client.model.Model.Simple[][] simples = new net.minecraft.client.model.Model.Simple[2][2];

    private net.minecraft.client.model.Model.Simple simple(int side, boolean slim) {
        int k = slim ? 1 : 0;
        if (simples[side][k] == null) {
            PlayerModel pm = model(side, slim);
            simples[side][k] = new net.minecraft.client.model.Model.Simple(pm.root(), pm::renderType);
        }
        return simples[side][k];
    }

    private PlayerModel model(int side, boolean slim) {
        int k = slim ? 1 : 0;
        if (models[side][k] == null) {
            models[side][k] = new PlayerModel(minecraft.getEntityModels().bakeLayer(slim ? SLIM_LAYER : ModelLayers.PLAYER), slim);
        }
        return models[side][k];
    }

    /** Poses the model like the game would: walking, looking, swinging, blocking, sneaking. */
    private static void animate(PlayerModel m, Pose p) {
        m.resetPose();
        float headYaw = Math.max(-75, Math.min(75, Replay.wrap(p.yaw() - p.body())));
        m.head.yRot = (float) Math.toRadians(headYaw);
        m.head.xRot = (float) Math.toRadians(p.pitch());
        float ph = p.limbPhase(), amp = Math.min(1f, p.limbAmp());
        float c = (float) Math.cos(ph * 0.6662f), cOpp = (float) Math.cos(ph * 0.6662f + Math.PI);
        m.rightLeg.xRot = c * 1.4f * amp;
        m.leftLeg.xRot = cOpp * 1.4f * amp;
        m.rightArm.xRot = cOpp * amp;
        m.leftArm.xRot = c * amp;
        m.rightArm.zRot = 0.05f;
        m.leftArm.zRot = -0.05f;
        if (p.blocking()) {
            m.leftArm.xRot = m.leftArm.xRot * 0.5f - 0.9424779f;
            m.leftArm.yRot = 0.5235988f;
        }
        if (p.using()) {
            m.rightArm.xRot = -1.1f;
            m.rightArm.yRot = -0.35f;
        }
        if (p.swing() >= 0) {
            float sp = p.swing();
            float bodyYaw = (float) Math.sin(Math.sqrt(sp) * Math.PI * 2) * 0.2f;
            m.body.yRot = bodyYaw;
            m.rightArm.yRot += bodyYaw;
            m.leftArm.yRot += bodyYaw;
            m.leftArm.xRot += bodyYaw;
            float f = 1 - sp;
            f = 1 - f * f * f * f;
            float g = (float) Math.sin(f * Math.PI);
            float h = (float) Math.sin(sp * Math.PI) * -(m.head.xRot - 0.7f) * 0.75f;
            m.rightArm.xRot -= g * 1.2f + h;
            m.rightArm.yRot += bodyYaw * 2f;
            m.rightArm.zRot += (float) Math.sin(sp * Math.PI) * -0.4f;
        }
        if (p.sneak()) {
            m.body.xRot = 0.5f;
            m.rightArm.xRot += 0.4f;
            m.leftArm.xRot += 0.4f;
            m.rightLeg.z += 4f;
            m.leftLeg.z += 4f;
            m.rightLeg.y += 0.2f;
            m.leftLeg.y += 0.2f;
            m.head.y += 4.2f;
            m.body.y += 3.2f;
            m.leftArm.y += 3.2f;
            m.rightArm.y += 3.2f;
        }
    }

    @Override
    protected Screen backScreen() {
        return parent;
    }

    @Override
    protected Transition transition() {
        return Transition.NONE;
    }

    @Override
    protected boolean drawsAsLayer() {
        return false; // a live 3D view: never drawn twice in a frame
    }
}
