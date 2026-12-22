/*
 * OCE Ranked, created by uumarlow.
 * Copyright (c) 2026 uumarlow. All rights reserved. See LICENSE.
 */
package com.oceranked.net;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.oceranked.Config;
import com.oceranked.OceRankedClient;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/** Plain blocking HTTP calls to the OCE Ranked backend. Always call these off the render thread (see Live.IO). */
public final class Api {
    private Api() {}

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(8))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    public static final class ApiException extends Exception {
        public final int status;
        public final String code;

        ApiException(int status, String code, String message) {
            super(message);
            this.status = status;
            this.code = code;
        }

        /** True when the backend could not be reached at all. */
        public boolean offline() { return status == 0; }
    }

    private static HttpRequest.Builder base(String path, int timeoutSec, boolean auth) {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(Config.api() + path))
                .timeout(Duration.ofSeconds(timeoutSec))
                .header("User-Agent", "OCERanked-Mod/" + OceRankedClient.version());
        String token = Config.get().token;
        if (auth && token != null && !token.isEmpty()) b.header("Authorization", "Bearer " + token);
        return b;
    }

    public static JsonObject get(String path, boolean auth, int timeoutSec) throws ApiException {
        return send(base(path, timeoutSec, auth).GET().build());
    }

    public static JsonObject post(String path, JsonElement body, boolean auth) throws ApiException {
        return send(base(path, 15, auth).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body == null ? "{}" : body.toString())).build());
    }

    public static JsonObject delete(String path) throws ApiException {
        return send(base(path, 15, true).DELETE().build());
    }

    private static JsonObject send(HttpRequest req) throws ApiException {
        HttpResponse<String> res;
        try {
            res = HTTP.send(req, HttpResponse.BodyHandlers.ofString());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ApiException(0, "interrupted", "Interrupted");
        } catch (Exception e) {
            throw new ApiException(0, "offline", "Can't reach OCE Ranked. Check your internet, then try again.");
        }
        JsonObject json;
        try {
            JsonElement el = JsonParser.parseString(res.body() == null || res.body().isEmpty() ? "{}" : res.body());
            json = el.isJsonObject() ? el.getAsJsonObject() : new JsonObject();
        } catch (Exception e) {
            json = new JsonObject();
        }
        if (res.statusCode() >= 400) {
            String code = json.has("error") ? json.get("error").getAsString() : "http_" + res.statusCode();
            // Sign-in failures say why: report the specific reason.
            if (code.equals("not_verified") && json.has("reason")) code = "not_verified:" + json.get("reason").getAsString();
            if (code.equals("banned") && json.has("reason")) {
                // Say what the ban is for and when it ends.
                String until = json.has("until") && !json.get("until").isJsonNull()
                        ? " until " + java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy").format(
                                java.time.Instant.ofEpochMilli(json.get("until").getAsLong()).atZone(java.time.ZoneId.systemDefault()))
                        : " permanently";
                throw new ApiException(res.statusCode(), code, "Banned from OCE Ranked for " + json.get("reason").getAsString() + until + ".");
            }
            if (code.equals("queue_cooldown") && json.has("seconds")) {
                long min = Math.max(1, Math.round(json.get("seconds").getAsLong() / 60.0));
                throw new ApiException(res.statusCode(), code, "You left a match early, so you can queue again in " + min + (min == 1 ? " minute." : " minutes."));
            }
            // Maintenance, whitelist and other messages staff wrote on the website: show them as they are.
            if (json.has("message") && json.get("message").isJsonPrimitive() && !json.get("message").getAsString().isBlank())
                throw new ApiException(res.statusCode(), code, json.get("message").getAsString());
            throw new ApiException(res.statusCode(), code, describe(code));
        }
        return json;
    }

    /** Friendly text for the backend's error codes. */
    public static String describe(String code) {
        return switch (code) {
            case "no_token", "token_expired" -> "Signing in again…";
            case "not_verified", "not_verified:bad_signature", "not_verified:bad_certificate" ->
                    "Couldn't confirm your Minecraft account. Restart the game and try again.";
            case "not_verified:no_key" -> "Your account has no Minecraft chat key, which OCE Ranked uses to confirm it's you. "
                    + "Sign in with your Microsoft account in the official launcher (or Prism/Modrinth), and check Xbox privacy allows multiplayer chat.";
            case "not_verified:key_for_other_account" -> "Your game is still using another account's key (account switcher?). Restart the game on this account.";
            case "not_verified:key_expired" -> "Your account's chat key expired. Restart the game to refresh it.";
            case "banned" -> "This account is banned from OCE Ranked.";
            case "in_match" -> "You're already in a match. Open it from the bar at the top.";
            case "maintenance" -> "OCE Ranked is down for maintenance. Check the Discord.";
            case "not_whitelisted" -> "OCE Ranked is whitelist only right now.";
            case "qualification_pending", "test_pending", "ht1_challenge_pending" ->
                    "Your high tier test is open in this mode: queue it and your matches are test fights.";
            case "queue_cooldown" -> "You left a match early, so you can't queue for a few minutes.";
            case "no_servers" -> "None of the servers you ticked can be used. Tick another one in Settings.";
            case "update_required" -> "This version is too old to play ranked. Update from the ranked menu.";
            case "bad_mode" -> "That gamemode is not available.";
            case "match_closed" -> "That match is already over.";
            case "too_large", "bad_size" -> "The upload was too large.";
            default -> "Something went wrong on our side (" + code + "). Try again, and tell staff in the Discord if it keeps happening.";
        };
    }
}
