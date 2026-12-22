/*
 * OCE Ranked, created by uumarlow.
 * Copyright (c) 2026 uumarlow. All rights reserved. See LICENSE.
 */
package com.oceranked.track;

import com.google.gson.JsonObject;
import com.oceranked.Config;
import com.oceranked.OceRankedClient;
import com.oceranked.Ui;
import com.oceranked.net.Live;
import com.oceranked.net.MatchView;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.ingame.AnvilScreen;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.LoreComponent;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.Slot;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.text.ClickEvent;
import net.minecraft.text.Text;
import net.minecraft.util.Util;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Starts the ranked duel for both players once they're on the match server.
 *
 * One player (always the same one, picked from the two uuids) runs /duel, then works through the server's duel menus
 * like a player would: clicks the kit named after the ranked mode, sets "first to" to the match's round count, and
 * presses the send button. It finds everything by the items' names, so it works on mcpvp, Vinity, Oceanias and PvPHQ
 * without hard-coded slot numbers. The other player's mod accepts, but only a request from their ranked opponent with
 * the right round count.
 *
 * Anything unexpected (a menu it can't read, no match for the kit) makes it stop and leave the menu to the player.
 */
public final class AutoDuel {
    private AutoDuel() {}

    /** Kit names each mode can have on the servers (compared without spaces, colours or case). */
    private static final Map<String, List<String>> KIT_NAMES = Map.ofEntries(
            Map.entry("sword", List.of("sword", "swordpvp", "sword1v1")),
            Map.entry("axe", List.of("axe", "axeshield", "shield", "axepvp")),
            Map.entry("mace", List.of("mace", "macepvp")),
            Map.entry("crystal", List.of("crystal", "cpvp", "crystalpvp", "vanilla", "endcrystal")),
            Map.entry("uhc", List.of("uhc", "builduhc")),
            Map.entry("smp", List.of("smp", "nethsmp", "netheritesmp", "smpkit")),
            Map.entry("nethpot", List.of("nethpot", "netheritepot", "nethop", "nethpots", "netheriteop")),
            Map.entry("diapot", List.of("diapot", "diamondpot", "nodebuff", "diapots")),
            Map.entry("cart", List.of("cart", "minecart", "cartpvp")),
            Map.entry("spear", List.of("spear")),
            Map.entry("dsmp", List.of("diasmp", "diamondsmp", "dsmp")),
            Map.entry("bed", List.of("bed", "bedpvp", "beds", "bedfight")),
            Map.entry("creeper", List.of("creeper", "creeperpvp", "creepers")),
            Map.entry("hole", List.of("hole", "holepvp", "holes")));

    /** Icon items a mode's kit usually has, for menus whose names we can't read. */
    private static final Map<String, List<String>> KIT_ICONS = Map.ofEntries(
            Map.entry("sword", List.of("diamond_sword")), Map.entry("axe", List.of("diamond_axe", "netherite_axe")),
            Map.entry("mace", List.of("mace")), Map.entry("crystal", List.of("end_crystal")),
            Map.entry("uhc", List.of("lava_bucket")), Map.entry("smp", List.of("ender_pearl")),
            Map.entry("cart", List.of("tnt_minecart")), Map.entry("bed", List.of("red_bed")),
            Map.entry("creeper", List.of("creeper_spawn_egg")), Map.entry("hole", List.of("netherite_pickaxe")), Map.entry("spear", List.of("diamond_spear", "netherite_spear")));

    private static final Pattern NUMBER = Pattern.compile("(\\d+)");
    private static final Pattern FIRST_TO = Pattern.compile("(?i)(?:first\\s*-?\\s*to|\\bft)\\D{0,4}(\\d+)");

    private enum Phase { IDLE, WAITING, SENT_COMMAND, IN_MENUS, DONE, GAVE_UP }

    private static String matchId = "";
    private static Phase phase = Phase.IDLE;
    private static long phaseAt, onServerSince, lastClickAt;
    private static int attempts, roundClicks;
    private static boolean kitChosen, roundsSet;
    private static double sentX, sentZ;
    private static Object sentWorld;
    private static boolean acceptedOnce;
    /** True while this class is sending its own /duel, so the tracker doesn't treat a request as the fight starting. */
    private static boolean sendingRequest;
    /** When the accepter started waiting for a request (it takes over sending if none comes). */
    private static long waitingForRequestSince;
    private static boolean tookOver;
    /** Recent server lines, so a request split over several lines still reads as one. */
    private static final java.util.ArrayDeque<Object[]> recentLines = new java.util.ArrayDeque<>();

    public static boolean sendingRequest() { return sendingRequest; }

    // ---------------------------------------------------------------- state

    private static void reset(String id) {
        matchId = id;
        phase = Phase.IDLE;
        attempts = roundClicks = 0;
        kitChosen = acceptedOnce = roundsSet = false;
        pendingAcceptAt = 0;
        onServerSince = 0;
        tookOver = false;
        waitingForRequestSince = 0;
        recentLines.clear();
    }

    private static void go(Phase p) {
        phase = p;
        phaseAt = Util.getMeasuringTimeMs();
    }

    private static long since(long t) {
        return Util.getMeasuringTimeMs() - t;
    }

    /** The player whose uuid sorts first sends the duel; the other accepts. */
    private static boolean iSend(MatchView m) {
        if (tookOver) return true;
        String forced = System.getenv("OCERANKED_DUEL_ROLE"); // test runs only
        if (forced != null && !forced.isBlank()) return forced.equals("send");
        return dashless(m.self.uuid()).compareTo(dashless(m.opponent.uuid())) < 0;
    }

    private static String dashless(String u) {
        return u == null ? "" : u.replace("-", "").toLowerCase(Locale.ROOT);
    }

    private static boolean opponentOnServer(MatchView m) {
        return opponentInTab(m) || opponentReported(m);
    }

    /** The opponent is in the tab list, so they're on the same server (or the same lobby network) as us right now. */
    private static boolean opponentInTab(MatchView m) {
        var h = MinecraftClient.getInstance().getNetworkHandler();
        return h != null && (h.getPlayerListEntry(m.opponent.name()) != null || tabEntry(m) != null);
    }

    private static net.minecraft.client.network.PlayerListEntry tabEntry(MatchView m) {
        var h = MinecraftClient.getInstance().getNetworkHandler();
        if (h == null || m.opponent.uuid() == null) return null;
        try {
            String u = dashless(m.opponent.uuid());
            java.util.UUID id = java.util.UUID.fromString(u.replaceFirst("(\\w{8})(\\w{4})(\\w{4})(\\w{4})(\\w{12})", "$1-$2-$3-$4-$5"));
            return h.getPlayerListEntry(id);
        } catch (Exception e) { return null; }
    }

    /**
     * Every name the opponent goes by on this server, lower case: their account name, plus a nickname the server shows
     * for their account in the tab list (players with /nick show up as "PrimeJugo", not their real name).
     */
    public static List<String> opponentNames(MatchView m) {
        List<String> out = new ArrayList<>();
        out.add(m.opponent.name().toLowerCase(Locale.ROOT));
        var e = tabEntry(m);
        if (e != null) {
            String n = e.getProfile().name();
            if (n != null && !n.isBlank() && !out.contains(n.toLowerCase(Locale.ROOT))) out.add(n.toLowerCase(Locale.ROOT));
            if (e.getDisplayName() != null) {
                // "[VIP] PrimeJugo" -> the last word that looks like a name
                String[] words = plain(e.getDisplayName().getString()).split("[^a-z0-9_]+");
                for (int i = words.length - 1; i >= 0; i--) {
                    if (words[i].length() >= 3 && words[i].length() <= 16) { if (!out.contains(words[i])) out.add(words[i]); break; }
                }
            }
        }
        return out;
    }

    /** The name to type in commands: the one the server knows them by. */
    private static String opponentCommandName(MatchView m) {
        var e = tabEntry(m);
        String n = e != null ? e.getProfile().name() : null;
        return n != null && !n.isBlank() ? n : m.opponent.name();
    }

    /** Lower case with the servers' small-caps letters turned back into plain ones ("ꜰᴛ3" -> "ft3"). */
    public static String plain(String s) {
        String n = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFKC);
        StringBuilder b = new StringBuilder(n.length());
        for (int i = 0; i < n.length(); i++) {
            char c = n.charAt(i);
            int k = SMALL_CAPS.indexOf(c);
            b.append(k >= 0 ? (char) ('a' + k) : c == '\u0455' ? 's' : c);
        }
        return b.toString().toLowerCase(Locale.ROOT);
    }

    /** The server has a /duel command (some lobbies don't: that's how we know we're not in the practice area yet). */
    private static boolean duelCommandHere() {
        var h = MinecraftClient.getInstance().getNetworkHandler();
        if (h == null) return false;
        var root = h.getCommandDispatcher().getRoot();
        return root.getChild("duel") != null || root.getChild("duels") != null;
    }

    private static boolean opponentReported(MatchView m) {
        JsonObject raw = m.raw;
        if (raw == null || !raw.has("present") || !raw.get("present").isJsonObject()) return false;
        JsonObject p = raw.getAsJsonObject("present");
        String o = dashless(m.opponent.uuid());
        for (String k : p.keySet()) if (dashless(k).equals(o)) return true;
        return false;
    }

    // ---------------------------------------------------------------- tick

    public static void tick(MinecraftClient mc) {
        MatchView m = MatchTracker.match();
        if (!Config.get().autoDuel || m == null || mc.player == null || mc.getNetworkHandler() == null) return;
        if (!m.id.equals(matchId)) reset(m.id);
        tickAccept(mc);
        DuelLog.upload(false);
        if (!MatchTracker.armedForDuel() || !MatchTracker.onMatchServer()) {
            if (MatchTracker.armedForDuel() && onServerSince != 0) DuelLog.line(m.id, "left the match server");
            onServerSince = 0;
            if (phase == Phase.IN_MENUS || phase == Phase.SENT_COMMAND) go(Phase.WAITING);
            return;
        }
        // The fight has started: nothing left to do.
        if (MatchTracker.duelUnderway() && phase != Phase.IN_MENUS) {
            if (phase != Phase.DONE) { DuelLog.line(m.id, "duel started"); DuelLog.upload(true); }
            phase = Phase.DONE; return;
        }
        // Sent, then teleported somewhere else: the duel was accepted and we're in the arena.
        if (phase == Phase.WAITING && attempts > 0 && sentWorld != null
                && (mc.world != sentWorld || Math.abs(mc.player.getX() - sentX) + Math.abs(mc.player.getZ() - sentZ) > 60)) {
            phase = Phase.DONE;
            return;
        }
        if (onServerSince == 0) onServerSince = Util.getMeasuringTimeMs();
        if (phase == Phase.DONE || phase == Phase.GAVE_UP) return;
        boolean hub = m.server != null && m.server.hub();
        if (!iSend(m)) {
            // The accepter: if no request turns up for a while (the other mod has auto-duel off, or an old version),
            // send it ourselves. Whoever gets a request first accepts it, so two crossed requests still end in one duel.
            boolean ready = opponentOnServer(m) && (!hub || duelCommandHere() || since(onServerSince) > 20_000);
            if (!ready) { waitingForRequestSince = 0; return; }
            if (waitingForRequestSince == 0) waitingForRequestSince = Util.getMeasuringTimeMs();
            if (acceptedOnce || since(waitingForRequestSince) < 40_000) return;
            tookOver = true;
            DuelLog.line(m.id, "no request from " + m.opponent.name() + " after 40 s, sending one instead");
        }

        switch (phase) {
            case IDLE, WAITING -> {
                // Wait for the world to load and for the opponent to be on the server. On networks with a lobby, also wait
                // until we're both somewhere /duel works (the lobby usually doesn't have it); if the server hides its
                // commands, try anyway after 20 s. A request lasts about a minute on these servers; resend after 30 s.
                long wait = attempts == 0 ? 2500 : 30_000;
                if (since(onServerSince) < 2500 || !opponentOnServer(m)) return;
                if (hub && !duelCommandHere() && since(onServerSince) < 20_000) return;
                if (phase == Phase.WAITING && since(phaseAt) < wait) return;
                if (attempts >= 6) { giveUp(m, "Couldn't start the duel."); return; }
                attempts++;
                kitChosen = roundsSet = false;
                roundClicks = 0;
                sentX = mc.player.getX();
                sentZ = mc.player.getZ();
                sentWorld = mc.world;
                // Servers with their own duel command (no menus): fill it in and send it as it is.
                String template = m.server != null ? m.server.duel() : null;
                String cmd = template != null && !template.isBlank() ? fill(template, m) : "duel " + opponentCommandName(m);
                DuelLog.line(m.id, "send /" + cmd + " (attempt " + attempts + ")");
                sendingRequest = true;
                try {
                    mc.getNetworkHandler().sendChatCommand(cmd);
                } finally {
                    sendingRequest = false;
                }
                go(template != null && !template.isBlank() ? Phase.WAITING : Phase.SENT_COMMAND);
            }
            case SENT_COMMAND -> {
                if (mc.currentScreen instanceof HandledScreen<?>) { go(Phase.IN_MENUS); return; }
                // Some servers send the request straight away without a menu.
                if (since(phaseAt) > 5000) go(Phase.WAITING);
            }
            case IN_MENUS -> menus(mc, m);
            default -> { }
        }
    }

    /** Fills a server's command template: {opponent}, {firstTo}, {mode}. Anything that isn't a duel command is refused. */
    private static String fill(String template, MatchView m) {
        String t = template.startsWith("/") ? template.substring(1) : template;
        String out = t.replace("{opponent}", opponentCommandName(m)).replace("{firstTo}", String.valueOf(m.firstTo)).replace("{mode}", m.mode).trim();
        if (!safeDuelCommand(out)) {
            DuelLog.line(m.id, "refused a server command that isn't a duel command: /" + out);
            return "duel " + opponentCommandName(m);
        }
        return out;
    }

    /** Commands auto duel may ever run: one of the usual duel commands, with plain arguments (no chained commands). */
    private static final java.util.Set<String> DUEL_COMMANDS = java.util.Set.of(
            "duel", "duels", "1v1", "fight", "challenge", "acceptduel", "duelaccept", "accept", "daccept");

    static boolean safeDuelCommand(String cmd) {
        String c = (cmd.startsWith("/") ? cmd.substring(1) : cmd).trim();
        if (c.isEmpty() || c.length() > 100 || !c.matches("[A-Za-z0-9_ .:-]+")) return false;
        String first = c.split(" ", 2)[0].toLowerCase(Locale.ROOT);
        int colon = first.indexOf(':');           // "duels:duel" style namespaced commands
        if (colon >= 0) first = first.substring(colon + 1);
        return DUEL_COMMANDS.contains(first);
    }

    /** What to type to start this duel by hand, e.g. "/duel Steve 3 mctiers_sword". */
    public static String manualCommand(MatchView m) {
        String template = m.server != null ? m.server.duel() : null;
        return "/" + (template != null && !template.isBlank() ? fill(template, m) : "duel " + opponentCommandName(m));
    }

    private static void giveUp(MatchView m, String why) {
        go(Phase.GAVE_UP);
        String cmd = manualCommand(m);
        Ui.toast("Start the duel yourself", why + " Type " + cmd);
        // The toast goes away; the command stays in chat (only you see it).
        MinecraftClient mc = MinecraftClient.getInstance();
        mc.inGameHud.getChatHud().addMessage(net.minecraft.text.Text.literal("[OCE Ranked] " + why + " To start it by hand, type " + cmd + " (first to " + m.firstTo + ")."));
        DuelLog.line(matchId, "gave up: " + why);
        DuelLog.upload(true);
    }

    // ---------------------------------------------------------------- menus

    private static void menus(MinecraftClient mc, MatchView m) {
        Screen s = mc.currentScreen;
        if (since(phaseAt) > 25_000) { giveUp(m, "The duel menu didn't go as expected. Finish it yourself, or close it."); return; }
        // Menu closed after we pressed send: the request is out.
        if (s == null) {
            go(Phase.WAITING);
            return;
        }
        // Wait between clicks so the server can update the menu.
        if (since(lastClickAt) < 350) return;

        if (s instanceof AnvilScreen anvil) {
            // "First to how many rounds" text box.
            for (var child : anvil.children()) {
                if (child instanceof TextFieldWidget field) {
                    if (!field.getText().equals(String.valueOf(m.firstTo))) {
                        field.setText(String.valueOf(m.firstTo));
                        lastClickAt = Util.getMeasuringTimeMs();
                        return;
                    }
                }
            }
            click(mc, anvil.getScreenHandler(), 2);
            roundsSet = true;
            return;
        }
        if (!(s instanceof HandledScreen<?> hs)) return;
        ScreenHandler h = hs.getScreenHandler();
        List<Slot> slots = topSlots(h, mc);
        String title = clean(s.getTitle().getString());
        if (h.syncId != lastLoggedSync) {
            lastLoggedSync = h.syncId;
            StringBuilder items = new StringBuilder();
            for (Slot sl : slots) items.append(sl.id).append('=').append(name(sl.getStack())).append(" | ");
            DuelLog.line(m.id, "menu '" + s.getTitle().getString() + "' (want " + m.mode + ", first to " + m.firstTo + "): " + items);
        }

        // 1) A page of numbers for the round count ("Duel » First To").
        if (title.contains("firstto") || title.contains("rounds")) {
            for (Slot sl : slots) {
                String n = name(sl.getStack());
                if (n.isEmpty() || n.toLowerCase(Locale.ROOT).contains("custom")) continue;
                Matcher mm = NUMBER.matcher(n);
                if (mm.find() && Integer.parseInt(mm.group(1)) == m.firstTo && !mm.find()) { click(mc, h, sl.id); roundsSet = true; return; }
            }
        }

        // 2) The round count on the duel settings page.
        for (Slot sl : roundsSet ? List.<Slot>of() : slots) {
            ItemStack st = sl.getStack();
            String n = name(st), all = n + "\n" + lore(st);
            String low = all.toLowerCase(Locale.ROOT);
            if (!(low.contains("first to") || low.contains("first-to") || clean(n).startsWith("rounds"))) continue;
            if (low.contains("send") || low.contains("confirm")) continue;
            int current = roundsValue(all);
            if (current == m.firstTo) { roundsSet = true; break; }
            if (current < 0 && !clean(n).startsWith("rounds")) break;
            if (roundClicks++ > 20) { giveUp(m, "Couldn't set the number of rounds. Set it to " + m.firstTo + " yourself."); return; }
            click(mc, h, sl.id);
            return;
        }

        // 3) The kit.
        if (!kitChosen) {
            Slot kit = findKit(slots, m.mode);
            if (kit != null) { kitChosen = true; click(mc, h, kit.id); return; }
        }

        // 4) Send, but only once we know the right kit is selected: either we clicked it, or the page says so
        //    (title "Sword 1v1", or a "Kit: Sword" item). Otherwise open the kit picker first.
        Slot send = null;
        for (Slot sl : slots) {
            String n = clean(name(sl.getStack()));
            if (n.contains("sendduel") || n.contains("confirmrequest") || n.equals("sendrequest") || n.contains("sendthisduel") || n.equals("send") || n.equals("confirm") || n.contains("sendchallenge")) { send = sl; break; }
        }
        if (send != null && !kitChosen && !pageShowsKit(title, slots, m.mode)) {
            for (Slot sl : slots) {
                String n = clean(name(sl.getStack()));
                if (sl == send) continue;
                if (n.contains("kit") || n.contains("gamemode") || n.contains("mode") || n.contains("ladder") || n.contains("change")) {
                    DuelLog.line(m.id, "kit not selected yet, opening '" + name(sl.getStack()) + "'");
                    click(mc, h, sl.id); return;
                }
            }
            giveUp(m, "Couldn't select the " + com.oceranked.ModeInfo.of(m.mode).name() + " kit. Pick it yourself, then send.");
            return;
        }
        if (send != null) {
            click(mc, h, send.id);
            go(Phase.WAITING);
            return;
        }

        // 5) Kit not on this page: next page.
        if (!kitChosen) {
            for (Slot sl : slots) {
                String n = clean(name(sl.getStack()));
                if (n.contains("nextpage") || n.equals("next") || n.contains("morekits") || n.contains("page2")) { click(mc, h, sl.id); return; }
            }
            if (since(phaseAt) > 6000) giveUp(m, "Couldn't find the " + com.oceranked.ModeInfo.of(m.mode).name() + " kit. Pick it yourself.");
        }
    }

    /** The page already names our kit as the selected one ("Sword 1v1 (Region: AU)", "Kit: Sword"). */
    private static boolean pageShowsKit(String title, List<Slot> slots, String mode) {
        List<String> names = KIT_NAMES.getOrDefault(mode, List.of(mode));
        for (String want : names) if (title.startsWith(want) && !title.startsWith(want + "s")) return true;
        for (Slot sl : slots) {
            String n = clean(name(sl.getStack()));
            for (String want : names) if (n.equals("kit" + want) || n.equals("gamemode" + want) || n.equals("mode" + want) || n.equals("ladder" + want)) return true;
        }
        return false;
    }

    private static Slot findKit(List<Slot> slots, String mode) {
        Slot s = findKitByName(slots, mode);
        if (s != null) return s;
        // "Select the sword gamemode" in the lore
        List<String> names = KIT_NAMES.getOrDefault(mode, List.of(mode));
        for (Slot sl : slots) {
            String l = clean(lore(sl.getStack()));
            for (String want : names) if (l.contains("select" + want) || l.contains("selectthe" + want) || l.contains("play" + want)) return sl;
        }
        // Last resort: the mode's usual icon, if exactly one item in the menu has it.
        Slot only = null;
        for (String id : KIT_ICONS.getOrDefault(mode, List.of())) for (Slot sl : slots) {
            String n = clean(name(sl.getStack()));
            if (n.contains("send") || n.contains("confirm")) continue;
            if (net.minecraft.registry.Registries.ITEM.getId(sl.getStack().getItem()).getPath().equals(id)) {
                if (only != null) return null;
                only = sl;
            }
        }
        return only;
    }

    private static Slot findKitByName(List<Slot> slots, String mode) {
        List<String> names = KIT_NAMES.getOrDefault(mode, List.of(mode));
        // Exact names first ("Sword"), then names that start with it ("Sword 1v1").
        for (String want : names) for (Slot sl : slots) if (clean(name(sl.getStack())).equals(want)) return sl;
        for (String want : names) for (Slot sl : slots) {
            String n = clean(name(sl.getStack()));
            if (n.startsWith(want) && !n.contains("ffa") && !n.contains("send")) return sl;
        }
        return null;
    }

    /** "First to: 3", "Rounds (1)", "Current: 2"... the first number right after one of those words. */
    private static final Pattern ROUNDS_VALUE = Pattern.compile("(?i)(?:first\\s*-?\\s*to|rounds|current(?:ly)?)[^0-9\\n]{0,12}(\\d+)");

    private static int roundsValue(String text) {
        Matcher r = ROUNDS_VALUE.matcher(text);
        return r.find() ? Integer.parseInt(r.group(1)) : -1;
    }

    private static List<Slot> topSlots(ScreenHandler h, MinecraftClient mc) {
        List<Slot> out = new ArrayList<>();
        for (Slot s : h.slots) if (s.inventory != mc.player.getInventory() && !s.getStack().isEmpty()) out.add(s);
        return out;
    }

    private static void click(MinecraftClient mc, ScreenHandler h, int slotId) {
        if (mc.interactionManager == null) return;
        Slot sl = slotId >= 0 && slotId < h.slots.size() ? h.slots.get(slotId) : null;
        DuelLog.line(matchId, "click " + slotId + (sl != null ? " '" + name(sl.getStack()) + "'" : ""));
        mc.interactionManager.clickSlot(h.syncId, slotId, 0, SlotActionType.PICKUP, mc.player);
        lastClickAt = Util.getMeasuringTimeMs();
    }

    private static String name(ItemStack st) {
        return st.isEmpty() ? "" : st.getName().getString();
    }

    private static String lore(ItemStack st) {
        LoreComponent l = st.get(DataComponentTypes.LORE);
        if (l == null) return "";
        StringBuilder sb = new StringBuilder();
        for (Text t : l.lines()) sb.append(t.getString()).append('\n');
        return sb.toString();
    }

    /** Lower case, letters and digits only. */
    private static String clean(String s) {
        return plain(s).replaceAll("[^a-z0-9]", "");
    }

    /** Small-caps letters servers use for "fancy" text, a to z ('x' has none, so a plain x stands in). */
    private static final String SMALL_CAPS = "\u1D00\u0299\u1D04\u1D05\u1D07\uA730\u0262\u029C\u026A\u1D0A\u1D0B\u029F\u1D0D\u0274\u1D0F\u1D18\uA7AF\u0280\uA731\u1D1B\u1D1C\u1D20\u1D21x\u028F\u1D22";

    // ---------------------------------------------------------------- accepting

    /** A server message arrived: if it's our ranked opponent's duel request with the right round count, accept it. */
    public static void onGameMessage(Text message) {
        MatchView m = MatchTracker.match();
        MinecraftClient mc = MinecraftClient.getInstance();
        if (m != null && Config.get().autoDuel && MatchTracker.armedForDuel()) {
            String raw = message.getString(), lowRaw = raw.toLowerCase(Locale.ROOT);
            if (lowRaw.contains("duel") || lowRaw.contains(m.opponent.name().toLowerCase(Locale.ROOT)) || acceptCommand(message).isPresent())
                DuelLog.line(m.id, "server: " + raw.replace('\n', ' ') + acceptCommand(message).map(c -> "  [button " + c + "]").orElse(""));
        }
        if (!Config.get().autoDuel || m == null || mc.getNetworkHandler() == null || !MatchTracker.armedForDuel() || !MatchTracker.onMatchServer()) return;
        if (acceptedOnce || MatchTracker.duelUnderway()) return;
        // The [Accept] button often comes as its own line right after the request.
        if (pendingAcceptAt > 0) {
            Optional<String> button = acceptCommand(message);
            if (button.isPresent()) { runAccept(mc, button.get()); return; }
        }
        // Servers often split a request over a few lines ("Duel request" / "from Name" / "Kit: Sword, first to 3"):
        // read the last couple of seconds of lines together.
        long now = Util.getMeasuringTimeMs();
        recentLines.addLast(new Object[]{now, message.getString()});
        while (recentLines.size() > 6 || (!recentLines.isEmpty() && now - (long) recentLines.peekFirst()[0] > 2500)) recentLines.pollFirst();
        StringBuilder joined = new StringBuilder();
        for (Object[] l : recentLines) joined.append((String) l[1]).append('\n');
        String text = plain(joined.toString());
        String low = text;
        String line = plain(message.getString());
        boolean hasButton = acceptCommand(message).isPresent();
        String opp = null;
        for (String n : opponentNames(m)) if (low.matches("(?s).*\\b" + Pattern.quote(n) + "\\b.*")) { opp = n; break; }
        if (!low.contains("duel") && !low.contains("challeng") && !hasButton) return;
        // Ignore our own request's echo ("Duel request sent to Name") and the server's follow-ups.
        if (line.contains("you sent") || line.contains("you have sent") || line.contains("you challenged")
                || line.contains("accepted") || line.contains("expired") || line.contains("declined") || line.contains("denied")
                || line.contains("cancelled") || line.contains("canceled") || line.contains("isn't online") || line.contains("not online")) return;
        if (opp != null && line.matches("(?s).*\\b(to|for)\\s+" + Pattern.quote(opp) + "\\b.*") && !line.matches("(?s).*\\byou\\b.*")) return;
        // A request for another kit (the opponent's own casual duel, say) isn't ours.
        if (namesOtherMode(low, m.mode)) {
            if (opp != null) DuelLog.line(m.id, "ignored: that request is for a different kit");
            recentLines.clear();
            return;
        }
        boolean incoming;
        if (opp != null) {
            String q = Pattern.quote(opp);
            // Only a request coming *from* the opponent: "Name sent you...", "Name has challenged you", "from Name", or an [Accept] button.
            incoming = hasButton || low.contains("sent you") || low.contains("challenged you") || low.contains("invited you")
                    || low.matches("(?s).*\\bfrom\\s+" + q + "\\b.*")
                    || low.matches("(?s).*" + q + "\\W{0,3}\\s*(has |is )?(sent|wants|requested|challeng|invit|would like).*");
            // Servers with their own plain accept command ("/duel accept" takes the latest request): any request line naming
            // the opponent will do, whatever wording the server uses.
            if (m.server != null && m.server.accept() != null && !m.server.accept().isBlank()) incoming = true;
        } else {
            // A name we don't know (a nickname the tab list doesn't show): still ours if it's a request *to us* with an
            // [Accept] button for exactly this match's kit and round count, while we're the one waiting for it.
            Matcher ft = FIRST_TO.matcher(text);
            incoming = hasButton && !iSend(m) && namesMode(low, m.mode) && ft.find() && Integer.parseInt(ft.group(1)) == m.firstTo
                    && (low.contains("sent you") || low.contains("challenged you") || low.contains("invited you") || low.contains("you to"));
            if (incoming) DuelLog.line(m.id, "request from a name we didn't know, but it's this match's kit and rounds: accepting");
        }
        if (!incoming) return;
        Matcher f = FIRST_TO.matcher(text);
        if (f.find() && Integer.parseInt(f.group(1)) != m.firstTo) {
            Ui.toast("Duel not accepted", "That request is first to " + f.group(1) + ". This match is first to " + m.firstTo + ".");
            DuelLog.line(m.id, "refused: request is first to " + f.group(1) + ", match is first to " + m.firstTo);
            recentLines.clear();
            return;
        }
        // Use the server's own [Accept] button command if there is one; otherwise /duel accept (see tickAccept).
        Optional<String> button = acceptCommand(message);
        if (button.isPresent()) runAccept(mc, button.get());
        else if (pendingAcceptAt == 0) pendingAcceptAt = now;
    }

    private static boolean namesMode(String low, String mode) {
        String c = low.replaceAll("[^a-z0-9]", "");
        for (String n : KIT_NAMES.getOrDefault(mode, List.of(mode))) if (c.contains(n)) return true;
        return false;
    }

    /** The text names another gamemode's kit and not ours. */
    private static boolean namesOtherMode(String low, String mode) {
        if (namesMode(low, mode)) return false;
        String c = low.replaceAll("[^a-z0-9]", "");
        for (var e : KIT_NAMES.entrySet()) {
            if (e.getKey().equals(mode)) continue;
            for (String n : e.getValue()) if (n.length() >= 4 && c.contains(n) && !n.equals("shield") && !n.equals("vanilla")) return true;
        }
        return false;
    }

    private static long pendingAcceptAt;
    private static int lastLoggedSync = -1;

    private static void runAccept(MinecraftClient mc, String cmd) {
        if (!safeDuelCommand(cmd)) { DuelLog.line(matchId, "refused to run /" + cmd + ": not a duel command"); return; }
        acceptedOnce = true;
        pendingAcceptAt = 0;
        recentLines.clear();
        DuelLog.line(matchId, "accept with /" + (cmd.startsWith("/") ? cmd.substring(1) : cmd));
        DuelLog.upload(true);
        mc.execute(() -> {
            if (mc.getNetworkHandler() != null) mc.getNetworkHandler().sendChatCommand(cmd.startsWith("/") ? cmd.substring(1) : cmd);
        });
    }

    /** No [Accept] button turned up just after the request: use the plain command. */
    private static void tickAccept(MinecraftClient mc) {
        if (pendingAcceptAt > 0 && since(pendingAcceptAt) > 1200) {
            MatchView m = MatchTracker.match();
            String template = m != null && m.server != null ? m.server.accept() : null;
            runAccept(mc, template != null && !template.isBlank() ? fill(template, m) : "duel accept " + (m != null ? opponentCommandName(m) : ""));
        }
    }

    private static Optional<String> acceptCommand(Text message) {
        String[] found = {null};
        message.visit((style, s) -> {
            // A button whose command says accept, or a clickable "[✓ Accept]" whatever its command is.
            if (style.getClickEvent() instanceof ClickEvent.RunCommand rc && safeDuelCommand(rc.command())
                    && (rc.command().toLowerCase(Locale.ROOT).contains("accept") || s.toLowerCase(Locale.ROOT).contains("accept"))) {
                found[0] = rc.command();
                return Optional.of(Boolean.TRUE);
            }
            return Optional.empty();
        }, net.minecraft.text.Style.EMPTY);
        return Optional.ofNullable(found[0]);
    }

    /** Request expired or was declined: let the sender try again sooner. */
    public static void onDuelFailed(String text) {
        String low = text.toLowerCase(Locale.ROOT);
        if (low.contains("not online") || low.contains("isn't online") || low.contains("offline") || low.contains("not found")
                || low.contains("expired") || low.contains("declined") || low.contains("in a party") || low.contains("unknown command")
                || low.contains("no pending") || low.contains("don't have any") || low.contains("no duel request") || low.contains("already in a")) {
            // Try again in a few seconds rather than waiting out the full resend delay.
            if (phase == Phase.WAITING || phase == Phase.SENT_COMMAND) { phase = Phase.WAITING; phaseAt = Util.getMeasuringTimeMs() - 25_000; }
            if (acceptedOnce && !MatchTracker.duelUnderway()) acceptedOnce = false;
        }
    }
}
