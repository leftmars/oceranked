/*
 * OCE Ranked, created by uumarlow.
 * Copyright (c) 2026 uumarlow. All rights reserved. See LICENSE.
 */
package com.oceranked;

import net.minecraft.util.Util;

/**
 * One place for every animation's timing and easing, so the whole mod moves the same way.
 *
 * Durations are short on purpose: things react on the very next frame and settle quickly. Enter animations ease out
 * (fast start, gentle stop); exits ease in and are quicker than entrances, so leaving never holds you up.
 */
public final class Motion {
    private Motion() {}

    /** Hover, press and focus feedback. */
    public static final int FAST = 110;
    /** Opening, closing and switching screens, tabs and sections. */
    public static final int BASE = 220;
    /** Bigger reveals (lists filling in, bars growing). */
    public static final int SLOW = 360;
    /** Delay between items revealed one after another. */
    public static final int STAGGER = 22;

    /** Smoothing speeds (per second) for values that follow a target: higher is snappier. */
    public static final float SNAPPY = 26f;
    public static final float SMOOTH = 16f;

    // Test runs only: OCERANKED_SLOWMO=5 plays every animation five times slower, to check them frame by frame.
    private static final float SLOWMO = parseSlowmo();
    private static final long T0 = Util.getMeasuringTimeMs();

    private static float parseSlowmo() {
        try {
            String v = System.getenv("OCERANKED_SLOWMO");
            return v == null || v.isBlank() ? 1f : Math.max(1f, Float.parseFloat(v));
        } catch (NumberFormatException e) {
            return 1f;
        }
    }

    public static long now() {
        long t = Util.getMeasuringTimeMs();
        return SLOWMO == 1f ? t : T0 + (long) ((t - T0) / SLOWMO);
    }

    /** 0..1 progress of an animation that started at {@code start} (ms) and lasts {@code durMs}. */
    public static float progress(long start, int durMs) {
        if (durMs <= 0) return 1f;
        return clamp01((now() - start) / (float) durMs);
    }

    public static float clamp01(float v) {
        return v < 0 ? 0 : v > 1 ? 1 : v;
    }

    // ------------------------------------------------------------------ easing curves

    public static float outCubic(float t) {
        t = clamp01(t);
        float u = 1 - t;
        return 1 - u * u * u;
    }

    /** The default for things arriving: quick to get most of the way, then a long soft landing. */
    public static float outQuint(float t) {
        t = clamp01(t);
        float u = 1 - t;
        return 1 - u * u * u * u * u;
    }

    /** For things leaving: starts gently, then gets out of the way. */
    public static float inCubic(float t) {
        t = clamp01(t);
        return t * t * t;
    }

    public static float inOutCubic(float t) {
        t = clamp01(t);
        return t < 0.5f ? 4 * t * t * t : 1 - (float) Math.pow(-2 * t + 2, 3) / 2;
    }

    /** A small overshoot (about 4%) for pops: lively without bouncing around. */
    public static float outBack(float t) {
        t = clamp01(t);
        float c1 = 1.1f, c3 = c1 + 1, u = t - 1;
        return 1 + c3 * u * u * u + c1 * u * u;
    }

    /** Moves {@code current} toward {@code target}, independent of frame rate. */
    public static float approach(float current, float target, float speed, float dtSeconds) {
        return current + (target - current) * (1f - (float) Math.exp(-speed * dtSeconds));
    }

    /** A number that glides toward wherever it's told to go (hover amounts, highlight positions, bar widths). */
    public static final class Value {
        private float value;
        private long last;
        private boolean set;

        public Value() {}

        public Value(float initial) {
            value = initial;
            set = true;
        }

        /** Steps toward target and returns the new value. The first call jumps straight there. */
        public float to(float target, float speed) {
            long t = now();
            if (!set) {
                value = target;
                set = true;
            } else {
                float dt = Math.min(0.1f, (t - last) / 1000f);
                value = approach(value, target, speed, dt);
                if (Math.abs(target - value) < 0.002f * Math.max(1f, Math.abs(target))) value = target;
            }
            last = t;
            return value;
        }

        public float get() {
            return value;
        }

        public void snap(float v) {
            value = v;
            set = true;
            last = now();
        }

        public boolean isSet() {
            return set;
        }
    }

    /** Remembers when something happened, for one-shot animations (a press, a switch, data arriving). */
    public static final class Trigger {
        private long at = Long.MIN_VALUE / 2;
        private int direction;

        public void fire() {
            at = now();
        }

        public void fire(int direction) {
            at = now();
            this.direction = direction;
        }

        public int direction() {
            return direction;
        }

        /** 0..1 since the last fire, over durMs (1 if never fired). */
        public float progress(int durMs) {
            return Motion.progress(at, durMs);
        }

        public boolean running(int durMs) {
            return now() - at < durMs;
        }
    }
}
