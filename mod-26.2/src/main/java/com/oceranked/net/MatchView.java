/*
 * OCE Ranked, created by uumarlow.
 * Copyright (c) 2026 uumarlow. All rights reserved. See LICENSE.
 */
package com.oceranked.net;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.oceranked.TrSystem;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** A match as the backend describes it (GET /api/matches/:id or the "match" part of /api/me/state). */
public final class MatchView {
    public record Side(String uuid, String name, int rank, int tr, String series, int sw, int sl, int wins, int losses, String form, JsonObject raw) {
        public String rankName() { return TrSystem.RANKS.get(rank); }

        public TrSystem.State state() {
            TrSystem.State s = new TrSystem.State(rankName(), tr);
            JsonObject o = raw == null ? new JsonObject() : raw.deepCopy();
            o.addProperty("rankIndex", rank);
            o.addProperty("tr", tr);
            o.addProperty("series", series);
            o.addProperty("sw", sw);
            o.addProperty("sl", sl);
            s.readApi(o);
            return s;
        }

        /** What a win / loss would do, worked out by the server: kind is tr, strike, placement or test. */
        public String previewKind() {
            return raw != null && raw.has("preview") && raw.get("preview").isJsonObject() ? str(raw.getAsJsonObject("preview"), "kind") : null;
        }

        public int preview(boolean win) {
            if (raw == null || !raw.has("preview") || !raw.get("preview").isJsonObject()) return 0;
            return (int) num(raw.getAsJsonObject("preview"), win ? "win" : "loss");
        }
    }

    /** hub: joining lands in a lobby and the fight starts once a player runs /duel. */
    /**
     * duel / accept: the server's own commands when it doesn't use menus, e.g. "duel {opponent} {firstTo} pvptiers_{mode}"
     * and "duel accept" (null = open /duel's menus and use the [Accept] button). modes: gamemodes played there (empty = all).
     */
    public record Server(String id, String name, String address, boolean hub, String duel, String accept, List<String> modes) {
        public Server(String id, String name, String address) { this(id, name, address, false, null, null, List.of()); }
        public Server(String id, String name, String address, boolean hub) { this(id, name, address, hub, null, null, List.of()); }

        public boolean allows(String mode) { return modes == null || modes.isEmpty() || modes.contains(mode); }
    }

    public final JsonObject raw;
    public final String id, mode, status;
    public final int firstTo;
    public final Side self, opponent;
    public final List<Server> servers = new ArrayList<>();
    public final Map<String, String> votes = new HashMap<>();
    public final long voteDeadline, createdAt, startedAt, endedAt, duelAt;
    public final Server server;
    public final String winner, score, confidence;
    public final List<String> flags = new ArrayList<>();
    public final boolean youReported;
    /** Your ping to the chosen server in ms (0 = not measured), and why the match ended early in plain words ("" = it was played out). */
    public final int ping;
    public final String reason;
    /** "ranked", or "test" for a high tier test fight (no TR). */
    public final String kind;

    /** A high tier test fight for you. (Your opponent in someone else's test plays a normal ranked game.) */
    public boolean isTest() {
        if (!"test".equals(kind)) return false;
        String testFor = str(raw, "testFor");
        return testFor == null || self == null || testFor.equalsIgnoreCase(self.uuid());
    }

    public MatchView(JsonObject o, String myUuid) {
        raw = o;
        id = str(o, "id");
        mode = str(o, "mode");
        status = str(o, "status");
        firstTo = o.has("firstTo") && !o.get("firstTo").isJsonNull() ? o.get("firstTo").getAsInt() : 3;
        Side a = side(o.getAsJsonArray("players").get(0).getAsJsonObject());
        Side b = side(o.getAsJsonArray("players").get(1).getAsJsonObject());
        boolean aIsMe = a.uuid.equalsIgnoreCase(myUuid == null ? "" : myUuid);
        self = aIsMe ? a : b;
        opponent = aIsMe ? b : a;
        if (o.has("servers")) for (JsonElement e : o.getAsJsonArray("servers")) servers.add(server(e.getAsJsonObject()));
        if (o.has("votes") && o.get("votes").isJsonObject())
            for (var e : o.getAsJsonObject("votes").entrySet()) votes.put(e.getKey(), e.getValue().getAsString());
        voteDeadline = num(o, "voteDeadline");
        createdAt = num(o, "createdAt");
        startedAt = num(o, "startedAt");
        duelAt = num(o, "duelAt");
        endedAt = num(o, "endedAt");
        server = o.has("server") && o.get("server").isJsonObject() ? server(o.getAsJsonObject("server")) : null;
        winner = str(o, "winner");
        score = str(o, "score");
        confidence = str(o, "confidence");
        String k = str(o, "kind");
        kind = k == null ? "ranked" : k;
        if (o.has("flags") && o.get("flags").isJsonArray()) for (JsonElement e : o.getAsJsonArray("flags")) flags.add(e.getAsString());
        ping = (int) num(o, "ping");
        reason = str(o, "reason");
        youReported = o.has("youReported") && o.get("youReported").getAsBoolean();
    }

    public boolean open() { return status.equals("voting") || status.equals("ready") || status.equals("live"); }
    public boolean iWon() { return self.uuid.equalsIgnoreCase(winner); }

    /** My vote and the opponent's vote (server ids, or null). */
    public String myVote() { return votes.get(self.uuid); }
    public String theirVote() { return votes.get(opponent.uuid); }

    /** The report each client sent (by uuid), or null. */
    public JsonObject report(String uuid) {
        if (!raw.has("reports")) return null;
        for (JsonElement e : raw.getAsJsonArray("reports")) {
            JsonObject r = e.getAsJsonObject();
            if (uuid.equalsIgnoreCase(str(r, "uuid"))) return r;
        }
        return null;
    }

    /** TR outcome for one player: {before, after, delta, multiplier, event, note}, or null. */
    public JsonObject result(String uuid) {
        if (!raw.has("result") || !raw.get("result").isJsonObject()) return null;
        JsonObject res = raw.getAsJsonObject("result");
        return res.has(uuid) ? res.getAsJsonObject(uuid) : null;
    }

    private static Side side(JsonObject p) {
        int rank = TrSystem.RANKS.indexOf(str(p, "rank"));
        return new Side(str(p, "uuid"), str(p, "name"), Math.max(0, rank), (int) num(p, "tr"), str(p, "series"),
                (int) num(p, "sw"), (int) num(p, "sl"), (int) num(p, "wins"), (int) num(p, "losses"), str(p, "form"), p);
    }

    public static Server server(JsonObject s) {
        List<String> modes = new ArrayList<>();
        if (s.has("modes") && s.get("modes").isJsonArray()) for (JsonElement e : s.getAsJsonArray("modes")) modes.add(e.getAsString());
        return new Server(str(s, "id"), str(s, "name"), str(s, "address"), s.has("hub") && s.get("hub").getAsBoolean(), str(s, "duel"), str(s, "accept"), modes);
    }

    static String str(JsonObject o, String k) {
        return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString() : "";
    }

    static long num(JsonObject o, String k) {
        return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsLong() : 0;
    }
}
