/*
 * OCE Ranked, created by uumarlow.
 * Copyright (c) 2026 uumarlow. All rights reserved. See LICENSE.
 */
package com.oceranked;

import java.util.List;

/**
 * TR Ranked rules. Every gamemode has 12 ranks (LT5 .. HT1). Up to HT3 each rank has its own 0-100 TR; Tier 2 and
 * Tier 1 (LT2 and up) use a strike score. The server works out every change; the mod only shows it.
 */
public final class TrSystem {
    private TrSystem() {}

    public static final List<String> RANKS = List.of(
            "LT5", "HT5",
            "LT4", "MT4", "HT4",
            "LT3", "MT3", "HT3",
            "LT2", "HT2",
            "LT1", "HT1");
    public static final int LT2 = 8, HT1 = 11;
    public static final int PLACEMENT_GAMES = 5;

    /** Old local estimate, only used when the server sends no preview. */
    public static final int[] WIN = {15, 14, 12, 11, 10, 9, 8, 7, 6, 4, 3, 1};
    public static final int[] LOSS = {5, 6, 8, 9, 10, 11, 12, 13, 14, 16, 17, 19};

    /** Opponent adjustment: +/-15% per rank of difference, capped between x0.5 and x2. */
    public static final float OPPONENT_STEP = 0.15f, MIN_MULTIPLIER = 0.5f, MAX_MULTIPLIER = 2f;

    public static final int PROMOTION_WINS = 3;          // consecutive wins needed
    public static final int PROMOTION_FAIL_PENALTY = 20; // TR lost when a promotion series fails
    public static final int DEMOTION_SURVIVE_TR = 20;    // TR restored when you survive
    public static final int DEMOTED_START_TR = 20;       // TR you start with after a demotion
    public static final int QUALIFICATION_FAIL_PENALTY = 25;

    public enum Series { NONE, PROMOTION, DEMOTION, QUALIFICATION, HT1_CHALLENGE }

    public enum Event {
        TR_CHANGE, PROMO_STARTED, PROMO_WIN, PROMOTED, PROMO_FAILED,
        DEMO_STARTED, DEMO_PROGRESS, DEMO_SURVIVED, DEMOTED, QUALIFY_READY, CHALLENGE_READY,
        PLACEMENT, PLACED, STRIKE, TEST_FIGHT
    }

    /** A rank + TR + series state for one gamemode. */
    public static class State {
        public int rank;
        public int tr;
        public Series series = Series.NONE;
        public int seriesWins, seriesLosses;
        /** Tier 2+ strike score (-1 when this rank uses TR). */
        public int strike = -1;
        public boolean placed = true;
        public int games;
        /** Placement games to play in total: 5 for a new gamemode, fewer after a season reset. */
        public int placementGames = PLACEMENT_GAMES;

        public State(String rank, int tr) {
            this.rank = RANKS.indexOf(rank);
            this.tr = tr;
        }

        public String rankName() { return RANKS.get(rank); }

        /** Reads the backend's rating JSON: {rankIndex, tr, series: none|promo|demo|qual, sw, sl}. */
        public void readApi(com.google.gson.JsonObject o) {
            rank = Math.max(0, Math.min(RANKS.size() - 1, o.get("rankIndex").getAsInt()));
            tr = o.get("tr").getAsInt();
            seriesWins = o.has("sw") ? o.get("sw").getAsInt() : 0;
            seriesLosses = o.has("sl") ? o.get("sl").getAsInt() : 0;
            series = switch (o.has("series") ? o.get("series").getAsString() : "none") {
                case "promo" -> Series.PROMOTION;
                case "demo" -> Series.DEMOTION;
                case "qual" -> Series.QUALIFICATION;
                default -> Series.NONE;
            };
            strike = o.has("strike") && !o.get("strike").isJsonNull() ? o.get("strike").getAsInt() : (rank >= LT2 ? (rank == HT1 ? 0 : 20) : -1);
            placed = !o.has("placed") || o.get("placed").isJsonNull() || (o.get("placed").isJsonPrimitive() && (o.get("placed").getAsJsonPrimitive().isBoolean()
                    ? o.get("placed").getAsBoolean() : o.get("placed").getAsInt() != 0));
            placementGames = o.has("placementGames") && !o.get("placementGames").isJsonNull() ? Math.max(1, o.get("placementGames").getAsInt()) : PLACEMENT_GAMES;
            games = o.has("games") && !o.get("games").isJsonNull() ? o.get("games").getAsInt() : 0;
        }

        public boolean high() { return rank >= LT2; }

        /** How full a progress bar should be: TR, strike score (out of 40) or placement games. */
        public float barFill() {
            if (!placed) return games / (float) placementGames;
            if (high()) return rank == HT1 ? 1f : Math.max(0f, Math.min(1f, strike / 40f));
            return tr / 100f;
        }

        public int tierNumber() { return tierOf(rank); }

        public State copy() {
            State s = new State(rankName(), tr);
            s.series = series;
            s.seriesWins = seriesWins;
            s.seriesLosses = seriesLosses;
            s.strike = strike;
            s.placed = placed;
            s.games = games;
            s.placementGames = placementGames;
            return s;
        }

        /** Short tag for small spaces, e.g. "76 TR" or "PROMO 1/3". */
        public String shortStatus() {
            if (!placed) return "PLACING " + games + "/" + placementGames;
            if (high()) return rank == HT1 ? "TITLE" : "STRIKE " + strike;
            return switch (series) {
                case NONE -> tr + " TR";
                case PROMOTION -> "PROMO " + seriesWins + "/" + PROMOTION_WINS;
                case DEMOTION -> "DEMO " + seriesWins + "-" + seriesLosses;
                case QUALIFICATION, HT1_CHALLENGE -> "TEST READY";
            };
        }

        /** The shortest form, for the gamemode cards next to the rank badge. */
        public String cardStatus() {
            if (placed && high()) return rank == HT1 ? "TITLE" : "STR " + strike;
            if (placed && (series == Series.QUALIFICATION || series == Series.HT1_CHALLENGE)) return "TEST";
            return shortStatus();
        }

        /** One line under the TR bar. */
        public String statusLine() {
            if (!placed) return "Placement games " + games + "/" + placementGames;
            if (high()) return rank == HT1 ? "You hold the HT1 title" : "Strike " + strike + " · 30 opens your next test";
            return switch (series) {
                case NONE -> (100 - tr) + " TR to " + (rank + 1 >= 7 ? "your test" : "promotion");
                case PROMOTION -> "Promotion series: " + seriesWins + "/" + PROMOTION_WINS + " wins";
                case DEMOTION -> "Demotion series: " + seriesWins + "W " + seriesLosses + "L";
                case QUALIFICATION, HT1_CHALLENGE -> "Test open · queue to play your test";
            };
        }

        /** Can this player queue normal ranked right now? (Qualifications are booked, not queued.) */
        public boolean canQueue() {
            return true; // a mode with an open high tier test is queued too: its matches are the test fights
        }
    }

    public record Outcome(State before, State after, int trDelta, float multiplier, Event event) {}

    public static int tierOf(int rankIndex) {
        if (rankIndex <= 1) return 5;
        if (rankIndex <= 4) return 4;
        if (rankIndex <= 7) return 3;
        if (rankIndex <= 9) return 2;
        return 1;
    }

    public static int tierOf(String rank) {
        return tierOf(RANKS.indexOf(rank));
    }

    public static float multiplier(int myRank, int opponentRank, boolean won) {
        int diff = opponentRank - myRank;
        float m = won ? 1 + OPPONENT_STEP * diff : 1 - OPPONENT_STEP * diff;
        return Math.max(MIN_MULTIPLIER, Math.min(MAX_MULTIPLIER, m));
    }

    public static int gain(int myRank, int opponentRank) {
        return Math.max(1, Math.round(WIN[myRank] * multiplier(myRank, opponentRank, true)));
    }

    public static int loss(int myRank, int opponentRank) {
        return Math.max(1, Math.round(LOSS[myRank] * multiplier(myRank, opponentRank, false)));
    }

    /** What happens when you hit 100 TR at this rank. */
    public static Series seriesAt100(int rank) {
        int next = rank + 1;
        if (next >= RANKS.size()) return Series.NONE;
        if (next >= 7) return Series.QUALIFICATION; // HT3 and above are reached through the high tier test
        return Series.PROMOTION;
    }

    /** Applies a ranked result to the state (changes it) and describes what happened. */
    public static Outcome apply(State s, int opponentRank, boolean won) {
        State before = s.copy();
        float mult = 1f;
        Event event;
        switch (s.series) {
            case PROMOTION -> {
                if (won) {
                    s.seriesWins++;
                    if (s.seriesWins >= PROMOTION_WINS) {
                        s.rank++;
                        s.tr = 0;
                        clearSeries(s);
                        event = Event.PROMOTED;
                    } else {
                        event = Event.PROMO_WIN;
                    }
                } else {
                    s.tr = 100 - PROMOTION_FAIL_PENALTY;
                    clearSeries(s);
                    event = Event.PROMO_FAILED;
                }
            }
            case DEMOTION -> {
                if (won) s.seriesWins++;
                else s.seriesLosses++;
                if (s.seriesWins >= 2) {
                    s.tr = DEMOTION_SURVIVE_TR;
                    clearSeries(s);
                    event = Event.DEMO_SURVIVED;
                } else if (s.seriesLosses >= 2) {
                    s.rank--;
                    s.tr = DEMOTED_START_TR;
                    clearSeries(s);
                    event = Event.DEMOTED;
                } else {
                    event = Event.DEMO_PROGRESS;
                }
            }
            default -> {
                mult = multiplier(s.rank, opponentRank, won);
                int delta = won ? gain(s.rank, opponentRank) : -loss(s.rank, opponentRank);
                s.tr = Math.max(0, Math.min(100, s.tr + delta));
                event = Event.TR_CHANGE;
                if (won && s.tr >= 100) {
                    Series next = seriesAt100(s.rank);
                    if (next != Series.NONE) {
                        s.series = next;
                        s.seriesWins = s.seriesLosses = 0;
                        event = next == Series.PROMOTION ? Event.PROMO_STARTED
                                : next == Series.QUALIFICATION ? Event.QUALIFY_READY : Event.CHALLENGE_READY;
                    }
                } else if (!won && s.tr <= 0 && s.rank > 0) {
                    s.series = Series.DEMOTION;
                    s.seriesWins = s.seriesLosses = 0;
                    event = Event.DEMO_STARTED;
                }
            }
        }
        return new Outcome(before, s.copy(), s.tr - before.tr, mult, event);
    }

    /** Same as apply, without changing the state (for "win +8 / lose -11" previews). */
    public static Outcome preview(State s, int opponentRank, boolean won) {
        return apply(s.copy(), opponentRank, won);
    }

    private static void clearSeries(State s) {
        s.series = Series.NONE;
        s.seriesWins = s.seriesLosses = 0;
    }
}
