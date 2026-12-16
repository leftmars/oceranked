/*
 * OCE Ranked, created by uumarlow.
 * Copyright (c) 2026 uumarlow. All rights reserved. See LICENSE.
 */
package com.oceranked.track;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.oceranked.OceRankedClient;
import com.oceranked.net.Api;
import com.oceranked.net.Live;
import net.minecraft.util.Util;

import java.util.ArrayDeque;

/**
 * What auto-duel saw and did during a match (menus, the server's duel messages, commands it ran), uploaded to the
 * backend so staff can see why a duel didn't start without asking the player for their log file.
 */
public final class DuelLog {
    private DuelLog() {}

    private static final int MAX = 250;
    private static final ArrayDeque<String> lines = new ArrayDeque<>();
    private static String matchId = "";
    private static long start, lastUpload;
    private static boolean dirty;

    public static synchronized void line(String matchIdNow, String text) {
        if (matchIdNow == null || matchIdNow.isEmpty()) return;
        if (!matchIdNow.equals(matchId)) { lines.clear(); matchId = matchIdNow; start = Util.getMeasuringTimeMs(); }
        String t = String.format("%6.1fs %s", (Util.getMeasuringTimeMs() - start) / 1000.0, text.length() > 400 ? text.substring(0, 400) + "…" : text);
        lines.addLast(t);
        while (lines.size() > MAX) lines.pollFirst();
        dirty = true;
        OceRankedClient.LOG.info("Duel log: {}", text);
    }

    /** Upload if anything new was logged (at most every few seconds unless forced). */
    public static synchronized void upload(boolean force) {
        if (!dirty || matchId.isEmpty() || Live.uuid.isEmpty()) return;
        if (!force && Util.getMeasuringTimeMs() - lastUpload < 8000) return;
        dirty = false;
        lastUpload = Util.getMeasuringTimeMs();
        JsonObject b = new JsonObject();
        JsonArray arr = new JsonArray();
        for (String l : lines) arr.add(l);
        b.add("lines", arr);
        b.addProperty("version", OceRankedClient.version());
        String id = matchId;
        Live.IO.execute(() -> {
            try { Api.post("/api/matches/" + id + "/duel-log", b, true); }
            catch (Api.ApiException e) { OceRankedClient.LOG.debug("Duel log upload failed: {}", e.getMessage()); }
        });
    }
}
