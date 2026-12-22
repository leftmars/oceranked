/*
 * OCE Ranked, created by uumarlow.
 * Copyright (c) 2026 uumarlow. All rights reserved. See LICENSE.
 */
package com.oceranked.net;

import com.oceranked.OceRankedClient;

/**
 * Something that stops you playing (or that you should know first): what happened, what to do about it, and a button
 * that does it. Shown on the main ranked menu and in a dialog when you press Ready.
 */
public record Notice(Kind kind, String title, String body, String button, String url) {
    public enum Kind { BANNED, UPDATE_NEEDED, OFFLINE, SIGN_IN, MAINTENANCE, WHITELIST, UPDATE, INFO }

    public static final String DISCORD = "https://discord.gg/UFDEqXdVVG";
    /** The channel with the ticket buttons (Ban appeal is one of them). */
    public static final String SUPPORT = "https://discord.com/channels/1580389296156709017/1582473510960238722";

    /** The button tries to connect again instead of opening a page. */
    public boolean retry() { return kind == Kind.OFFLINE || kind == Kind.SIGN_IN; }

    /** The notice for a failed request, or null when a short message is enough. */
    static Notice of(Api.ApiException e) {
        if (e.offline()) return new Notice(Kind.OFFLINE, "Can't reach OCE Ranked",
                "Check your internet, then try again. If your internet is fine, OCE Ranked may be down for a moment: the Discord has the latest.", "Try again", null);
        return switch (e.code) {
            case "banned" -> new Notice(Kind.BANNED, "You're banned from OCE Ranked", e.getMessage()
                    + " To appeal, open a Ban appeal ticket in #request-support on the Discord (" + DISCORD.substring(8) + ").", "Appeal", SUPPORT);
            case "update_required" -> updateNeeded();
            case "maintenance" -> maintenance(e.getMessage());
            case "not_whitelisted" -> whitelist(e.getMessage());
            default -> null;
        };
    }

    static Notice signIn(String why) {
        return new Notice(Kind.SIGN_IN, "Couldn't sign you in", why, "Try again", null);
    }

    static Notice maintenance(String staffMessage) {
        return new Notice(Kind.MAINTENANCE, "Down for maintenance", staffMessage, "Open Discord", DISCORD);
    }

    static Notice whitelist(String staffMessage) {
        return new Notice(Kind.WHITELIST, "Whitelist only right now", staffMessage, "Open Discord", DISCORD);
    }

    static Notice updateNeeded() {
        return new Notice(Kind.UPDATE_NEEDED, "Update needed", "OCE Ranked " + OceRankedClient.version() + " is too old to play ranked. Download "
                + (Live.updateVersion == null ? "the new version" : Live.updateVersion)
                + ", put it in your mods folder in place of the old one, then restart the game.", "Update", updateUrl());
    }

    static Notice update() {
        return new Notice(Kind.UPDATE, "OCE Ranked " + Live.updateVersion + " is out", "You have " + OceRankedClient.version()
                + ". Download the new one, swap it in your mods folder and restart the game.", "Update", updateUrl());
    }

    private static String updateUrl() {
        return Live.updateUrl == null ? com.oceranked.Config.api() + "/#download" : Live.updateUrl;
    }
}
