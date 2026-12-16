/*
 * OCE Ranked, created by uumarlow.
 * Copyright (c) 2026 uumarlow. All rights reserved. See LICENSE.
 */
package com.oceranked.replay;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.GZIPInputStream;

/**
 * A parsed OCRP recording (see track/ReplayWriter) plus the per-tick animation data the viewer needs:
 * body yaw, walk cycle, swing and hurt timing, held item and the score.
 */
public final class Replay {
    public static final int HIT = 1, CRIT = 2, TOTEM = 3, ITEM = 4, ROUND = 5, SHIELD = 6, PEARL = 7, EAT = 8, DEATH = 9;

    public static final class P {
        public float x, y, z, yaw, pitch, hp;
        public int flags;
        // Derived.
        public float bodyYaw, limbPhase, limbAmp;
        public int lastSwing = -1000, lastHurt = -1000;
        public String item = "";

        public boolean present() { return (flags & 128) != 0; }
        public boolean sprint() { return (flags & 1) != 0; }
        public boolean sneak() { return (flags & 2) != 0; }
        public boolean ground() { return (flags & 16) != 0; }
        public boolean using() { return (flags & 32) != 0; }
        public boolean blocking() { return (flags & 64) != 0; }
    }

    public static final class Ev {
        public int type, side, a, b;
        public float distance, damage;
        public String item = "";
        public int tick;
    }

    public static final class Frame {
        public int tick;
        public final P[] p = {new P(), new P()};
        public final List<Ev> events = new ArrayList<>(0);
        public int score0, score1;
    }

    public String self = "", opponent = "", mode = "", server = "";
    public long start;
    public int rate = 20;
    public final List<Frame> frames = new ArrayList<>();
    /** Every event in order, for the timeline and the feed. */
    public final List<Ev> events = new ArrayList<>();
    /** Floor height for the grid: the most common standing height. */
    public float groundY;

    public static Replay parse(byte[] gz) throws IOException {
        Replay r = new Replay();
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new GZIPInputStream(new ByteArrayInputStream(gz)), 1 << 16))) {
            byte[] magic = new byte[4];
            in.readFully(magic);
            if (magic[0] != 'O' || magic[1] != 'C' || magic[2] != 'R' || magic[3] != 'P') throw new IOException("Not an OCE Ranked replay");
            in.readUnsignedByte();
            r.rate = Math.max(1, in.readUnsignedByte());
            r.start = in.readLong();
            r.self = in.readUTF();
            r.opponent = in.readUTF();
            r.mode = in.readUTF();
            r.server = in.readUTF();
            while (true) {
                int marker;
                try {
                    marker = in.readUnsignedByte();
                } catch (EOFException e) {
                    break;
                }
                if (marker != 0x46) break;
                Frame f = new Frame();
                f.tick = in.readInt();
                for (int s = 0; s < 2; s++) {
                    P p = f.p[s];
                    p.x = in.readFloat(); p.y = in.readFloat(); p.z = in.readFloat();
                    p.yaw = in.readFloat(); p.pitch = in.readFloat(); p.hp = in.readFloat();
                    p.flags = in.readUnsignedByte();
                }
                int n = in.readUnsignedByte();
                for (int i = 0; i < n; i++) {
                    Ev e = new Ev();
                    e.tick = f.tick;
                    e.type = in.readUnsignedByte();
                    switch (e.type) {
                        case HIT -> { e.side = in.readUnsignedByte(); e.distance = in.readFloat(); e.damage = in.readFloat(); }
                        case ITEM, EAT -> { e.side = in.readUnsignedByte(); e.item = in.readUTF(); }
                        case ROUND -> { e.side = in.readUnsignedByte(); e.a = in.readUnsignedByte(); e.b = in.readUnsignedByte(); }
                        default -> e.side = in.readUnsignedByte();
                    }
                    f.events.add(e);
                    r.events.add(e);
                }
                r.frames.add(f);
            }
        } catch (EOFException e) {
            // A recording cut off mid-frame: keep what we have.
        }
        if (r.frames.isEmpty()) throw new IOException("The replay is empty");
        r.derive();
        return r;
    }

    private void derive() {
        int s0 = 0, s1 = 0;
        List<Float> standing = new ArrayList<>();
        for (int i = 0; i < frames.size(); i++) {
            Frame f = frames.get(i);
            Frame prev = i > 0 ? frames.get(i - 1) : null;
            for (Ev e : f.events) if (e.type == ROUND) { s0 = e.a; s1 = e.b; }
            f.score0 = s0;
            f.score1 = s1;
            for (int s = 0; s < 2; s++) {
                P p = f.p[s];
                P q = prev == null ? null : prev.p[s];
                if (!p.present()) {
                    if (q != null) { p.x = q.x; p.y = q.y; p.z = q.z; p.yaw = q.yaw; p.pitch = q.pitch; p.hp = q.hp; p.bodyYaw = q.bodyYaw; }
                    if (q != null) { p.lastSwing = q.lastSwing; p.lastHurt = q.lastHurt; p.item = q.item; }
                    continue;
                }
                if (p.ground() && !p.sneak()) standing.add(p.y);
                boolean jump = q == null || !q.present() || Math.abs(p.x - q.x) + Math.abs(p.z - q.z) > 8;
                p.lastSwing = q == null ? -1000 : q.lastSwing;
                p.lastHurt = q == null ? -1000 : q.lastHurt;
                p.item = q == null ? "" : q.item;
                if ((p.flags & 4) != 0 && (q == null || i - q.lastSwing > 3)) p.lastSwing = i;
                if ((p.flags & 8) != 0 && (q == null || i - q.lastHurt > 8)) p.lastHurt = i;
                for (Ev e : f.events) if (e.side == s && e.type == ITEM) p.item = e.item;
                // Body follows movement direction, and the head when standing still, like the game does.
                float dx = jump ? 0 : p.x - q.x, dz = jump ? 0 : p.z - q.z;
                float speed = (float) Math.sqrt(dx * dx + dz * dz);
                float body = q == null || jump ? p.yaw : q.bodyYaw;
                if (speed > 0.05f) {
                    float moveYaw = (float) Math.toDegrees(Math.atan2(dz, dx)) - 90f;
                    float diff = wrap(moveYaw - body);
                    // Walking backwards: keep facing forwards.
                    if (Math.abs(diff) > 95) moveYaw += 180;
                    body += wrap(moveYaw - body) * 0.3f;
                }
                float off = wrap(p.yaw - body);
                if (off > 50) body = p.yaw - 50;
                if (off < -50) body = p.yaw + 50;
                if (speed <= 0.05f) body += wrap(p.yaw - body) * 0.08f;
                p.bodyYaw = body;
                float amp = Math.min(1f, speed * 4f);
                float prevAmp = q == null || jump ? 0 : q.limbAmp;
                p.limbAmp = prevAmp + (amp - prevAmp) * 0.4f;
                p.limbPhase = (q == null || jump ? 0 : q.limbPhase) + p.limbAmp;
            }
        }
        if (!standing.isEmpty()) {
            standing.sort(Float::compare);
            groundY = standing.get(standing.size() / 2);
        } else {
            groundY = frames.get(0).p[0].y;
        }
    }

    public int length() { return frames.size(); }

    public static float wrap(float deg) {
        deg %= 360f;
        if (deg >= 180f) deg -= 360f;
        if (deg < -180f) deg += 360f;
        return deg;
    }

    public static float lerpAngle(float a, float b, float t) {
        return a + wrap(b - a) * t;
    }
}
