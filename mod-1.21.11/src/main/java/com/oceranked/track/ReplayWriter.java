/*
 * OCE Ranked, created by uumarlow.
 * Copyright (c) 2026 uumarlow. All rights reserved. See LICENSE.
 */
package com.oceranked.track;

import net.minecraft.entity.player.PlayerEntity;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.zip.GZIPOutputStream;

/**
 * Lightweight replay: both players' position, look, health and a few flags every tick, plus fight events.
 * Format (big-endian, gzip): "OCRP", u8 version, u8 tickRate, i64 startMillis, UTF self, UTF opponent, UTF mode, UTF server,
 * then frames: u8 0x46, i32 tick, 2 x (f32 x,y,z,yaw,pitch,health, u8 flags), u8 eventCount, events.
 * The website's replay viewer reads the same format.
 */
public final class ReplayWriter {
    public static final int HIT = 1, CRIT = 2, TOTEM = 3, ITEM = 4, ROUND = 5, SHIELD_DISABLED = 6, PEARL = 7, EAT = 8, DEATH = 9;
    /** Stop recording past ~15 minutes so uploads stay small. */
    private static final int MAX_TICKS = 20 * 60 * 15;

    private final ByteArrayOutputStream bytes = new ByteArrayOutputStream(64 * 1024);
    private final DataOutputStream out = new DataOutputStream(bytes);
    private final ByteArrayOutputStream events = new ByteArrayOutputStream();
    private final DataOutputStream ev = new DataOutputStream(events);
    private int eventCount, tick;
    private boolean full;

    public ReplayWriter(String self, String opponent, String mode, String server) {
        try {
            out.writeBytes("OCRP");
            out.writeByte(1);
            out.writeByte(20);
            out.writeLong(System.currentTimeMillis());
            out.writeUTF(self);
            out.writeUTF(opponent);
            out.writeUTF(mode);
            out.writeUTF(server);
        } catch (IOException ignored) {
            // ByteArrayOutputStream never throws.
        }
    }

    public void event(int type, int side) {
        if (full || eventCount >= 255) return;
        try {
            ev.writeByte(type);
            ev.writeByte(side);
            eventCount++;
        } catch (IOException ignored) {
        }
    }

    public void hit(int attackerSide, float distance, float damage) {
        if (full || eventCount >= 255) return;
        try {
            ev.writeByte(HIT);
            ev.writeByte(attackerSide);
            ev.writeFloat(distance);
            ev.writeFloat(damage);
            eventCount++;
        } catch (IOException ignored) {
        }
    }

    public void itemEvent(int type, int side, String itemId) {
        if (full || eventCount >= 255) return;
        try {
            ev.writeByte(type);
            ev.writeByte(side);
            ev.writeUTF(itemId);
            eventCount++;
        } catch (IOException ignored) {
        }
    }

    public void round(int winnerSide, int selfScore, int oppScore) {
        if (full || eventCount >= 255) return;
        try {
            ev.writeByte(ROUND);
            ev.writeByte(winnerSide);
            ev.writeByte(selfScore);
            ev.writeByte(oppScore);
            eventCount++;
        } catch (IOException ignored) {
        }
    }

    /** Writes one frame with any events queued since the last one. opponent may be null (not loaded). */
    public void frame(PlayerEntity self, PlayerEntity opponent, boolean selfHurt, boolean oppHurt, boolean selfSwing, boolean oppSwing) {
        if (full) return;
        if (tick >= MAX_TICKS) { full = true; return; }
        try {
            out.writeByte(0x46);
            out.writeInt(tick++);
            player(self, selfHurt, selfSwing);
            if (opponent != null) player(opponent, oppHurt, oppSwing);
            else {
                for (int i = 0; i < 6; i++) out.writeFloat(0);
                out.writeByte(0);
            }
            out.writeByte(eventCount);
            events.writeTo(out);
            events.reset();
            eventCount = 0;
        } catch (IOException ignored) {
        }
    }

    private void player(PlayerEntity p, boolean hurt, boolean swing) throws IOException {
        out.writeFloat((float) p.getX());
        out.writeFloat((float) p.getY());
        out.writeFloat((float) p.getZ());
        out.writeFloat(p.getYaw());
        out.writeFloat(p.getPitch());
        out.writeFloat(p.getHealth());
        int f = 128;
        if (p.isSprinting()) f |= 1;
        if (p.isSneaking()) f |= 2;
        if (swing) f |= 4;
        if (hurt) f |= 8;
        if (p.isOnGround()) f |= 16;
        if (p.isUsingItem()) f |= 32;
        if (p.isBlocking()) f |= 64;
        out.writeByte(f);
    }

    public int ticks() { return tick; }

    /** The finished recording, gzip-compressed. */
    public byte[] finish() {
        try {
            ByteArrayOutputStream gz = new ByteArrayOutputStream(bytes.size() / 3 + 64);
            try (GZIPOutputStream g = new GZIPOutputStream(gz)) {
                bytes.writeTo(g);
            }
            return gz.toByteArray();
        } catch (IOException e) {
            return new byte[0];
        }
    }
}
