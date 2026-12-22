/*
 * OCE Ranked, created by uumarlow.
 * Copyright (c) 2026 uumarlow. All rights reserved. See LICENSE.
 */
package com.oceranked;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** config/oceranked.json. Edited in game from Settings. */
public final class Config {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("oceranked.json");
    private static Config instance;

    /** OCE Ranked backend address. Empty = the address this build was made with. */
    public String apiUrl = "";
    /** Login token from the backend (valid for 30 days) and the account it belongs to. */
    public String token = "";
    public String tokenUuid = "";
    /** A random id made once for this install, sent when signing in so one person can't play on many accounts. */
    public String installId = "";
    /** The four-page guide has been shown. */
    public boolean seenGuide = false;
    /** Server ids you are happy to play on; empty = any approved server. */
    public List<String> servers = new ArrayList<>();
    /** Show the small ranked match bar at the top of the screen during a match. */
    public boolean showHud = true;
    /** Start the ranked duel automatically on the match server (/duel, menus, accepting). */
    public boolean autoDuel = true;
    /** After a match on a server you joined from the queue, leave it and go back to the OCE Ranked menu. */
    public boolean leaveAfterMatch = true;
    /** Join the match server by itself once it's picked (a 3 second countdown), instead of pressing Join. */
    public boolean autoJoinServer = false;
    /** Gamemodes ticked on the Play screen: Ready queues all of them at once (empty = just the highlighted one). */
    public java.util.List<String> queueModes = new java.util.ArrayList<>();
    /** Use the image saved at config/oceranked/background.png instead of the default menu background. */
    public boolean customBackground = false;
    /** Last selected gamemode. */
    public String mode = "sword";

    public static Config get() {
        if (instance == null) {
            try {
                instance = Files.exists(FILE) ? GSON.fromJson(Files.readString(FILE), Config.class) : new Config();
            } catch (Exception e) {
                instance = new Config();
            }
            if (instance == null) instance = new Config();
            if (instance.servers == null) instance.servers = new ArrayList<>();
            if (instance.installId == null || instance.installId.isBlank()) {
                instance.installId = java.util.UUID.randomUUID().toString();
                save();
            }
        }
        return instance;
    }

    public static void save() {
        try {
            Files.createDirectories(FILE.getParent());
            Files.writeString(FILE, GSON.toJson(get()));
        } catch (Exception e) {
            OceRankedClient.LOG.warn("Could not save OCE Ranked config", e);
        }
    }

    /** The backend URL in use, without a trailing slash. */
    public static String api() {
        String u = get().apiUrl == null || get().apiUrl.isBlank() ? OceRankedClient.defaultApi() : get().apiUrl.trim();
        while (u.endsWith("/")) u = u.substring(0, u.length() - 1);
        return u;
    }
}
