/*
 * OCE Ranked, created by uumarlow.
 * Copyright (c) 2026 uumarlow. All rights reserved. See LICENSE.
 */
package com.oceranked.track;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.item.AxeItem;
import java.util.LinkedHashSet;
import java.util.Set;
import com.oceranked.Config;
import com.oceranked.ModeInfo;
import com.oceranked.OceRankedClient;
import com.oceranked.Ui;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.world.GameMode;
import com.oceranked.net.Live;
import com.oceranked.net.MatchView;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.network.ServerInfo;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.projectile.ProjectileEntity;
import net.minecraft.entity.projectile.WindChargeEntity;
import net.minecraft.entity.projectile.thrown.ThrownItemEntity;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Watches a ranked match from this client: finds the opponent, counts rounds, records stats, gear and a replay,
 * then reports the result. Both players' clients do this independently; the backend compares the two reports.
 */
public final class MatchTracker {
    private MatchTracker() {}

    private static final int ROUND_GAP_TICKS = 100;

    /** Per-player numbers. "self" is filled from this client's own actions; "opp" from what we can see of them. */
    static final class Side {
        int hits, clicks, crits, wtaps, combo, longestCombo, totems, gapples, pearls, potions, windCharges, crystals, xpBottles, blocks, shieldsLost;
        float damage, reachSum, maxReach;
        int reachCount;
        final ArrayDeque<Integer> clickTicks = new ArrayDeque<>();
        int maxCps, activeSeconds;
        int lastClickSecond = -1;
        float lastHealth = -1;
        boolean wasUsing;
        Item usingItem;
        int useTicks;
        boolean dead;
        int lastSwingTick = -100;
        boolean wasSwinging;
        int lastHurtTime, lastSwingProgress;
        boolean hurtNow, swingNow;

        void click(int tick, int count) {
            for (int i = 0; i < count; i++) clickTicks.addLast(tick);
            clicks += count;
            while (!clickTicks.isEmpty() && clickTicks.peekFirst() <= tick - 20) clickTicks.pollFirst();
            maxCps = Math.max(maxCps, clickTicks.size());
            int sec = tick / 20;
            if (count > 0 && sec != lastClickSecond) { activeSeconds++; lastClickSecond = sec; }
        }

        float avgCps() { return activeSeconds == 0 ? 0 : (float) clicks / activeSeconds; }
    }

    record PendingHit(int tick, float dist, boolean crit, boolean wtap, float cooldown, int reaction, boolean sprint, boolean slam, float limit) {}

    private static MatchView match;
    private static boolean armed, presentSent, fightSent, finished;
    /** On hub servers (e.g. Vinity) nothing is tracked in the lobby: tracking starts when /duel is run. */
    private static boolean waitingForDuel;
    /** Which server the tracker was armed for (the match can move if someone can't join). */
    private static String armedServer = "", cantJoinSentFor = "";
    // Hub servers: where we were last tick while waiting, to spot the teleport into a duel arena.
    private static double waitX, waitY, waitZ;
    private static boolean waitHasPos;
    private static net.minecraft.client.world.ClientWorld waitWorld;
    private static int waitTicks, arenaCheckUntil = -1;
    // Duel servers that don't really kill players: the loser turns spectator or just vanishes.
    private static int lastCombatTick = -1000, lastRoundTickForTitle = -1000;
    private static boolean oppWasHere, oppVanishedDead;
    private static double oppLastDist = 999;
    private static ReplayWriter replay;
    private static Side self, opp;
    private static int tick, selfScore, oppScore, lastRoundTick = -1000, roundStartTick;
    private static final List<int[]> rounds = new ArrayList<>(); // {winnerSide, ms}
    private static PendingHit pending;
    private static int lastNotSprintingTick;
    private static int hitsOnMe;
    private static float observedMaxReach;
    private static boolean shieldCooling;
    private static int selfCrystalCount = -1, selfBlockCount = -1;
    private static String serverLabel = "";
    /** Last gear seen while each player was alive (deaths drop or reset gear on most servers). */
    private static JsonArray lastSelfGear, lastOppGear;

    // ---- evidence for staff (hit timings, reaction ticks, clicks, stuns, kit)
    private static long fightStartMs;
    private static final List<JsonObject> hitLog = new ArrayList<>();
    private static final List<Long> clickLog = new ArrayList<>();
    private static int nearClicks, nearSwings;
    /** Health of both players at the moment the last round ended (servers often heal you straight after). */
    private static float endHpSelf = -1, endHpOpp = -1;
    private static final List<long[]> stunLog = new ArrayList<>();   // {ms, gap ticks}
    private static int slams;
    private static int crossTick = -1000, lastAttackTick = -1000, stunTick = -1000, lastClickTick = -1000;
    private static boolean crossOn, idleAtEntry;
    private static JsonObject kitSnapshot;
    private static final Set<String> oppItems = new LinkedHashSet<>();
    private static final List<JsonObject> hitsOnMeLog = new ArrayList<>();
    private static int lastHeartbeatTick = -1000;

    public static boolean active() {
        return armed && !finished && !waitingForDuel;
    }

    public static boolean waitingForDuel() {
        return armed && !finished && waitingForDuel;
    }

    /** A command the player sent (typed, or clicked in chat). On hub servers, /duel starts the tracking. */
    public static void onCommand(String command) {
        // Auto-duel's own request isn't the duel starting: it might be refused (still in the lobby, opponent busy...).
        // The fight is picked up when it's accepted (chat message, teleport next to the opponent, or the other client).
        if (!waitingForDuel() || !onChosenServer() || AutoDuel.sendingRequest()) return;
        String first = command.trim().toLowerCase(Locale.ROOT).split("\\s+", 2)[0];
        if (first.startsWith("/")) first = first.substring(1);
        if (first.contains(":")) first = first.substring(first.indexOf(':') + 1);
        if (first.contains("duel") || first.equals("accept")) startDuel(true);
    }

    private static void startDuel(boolean tellBackend) {
        if (!waitingForDuel) return;
        waitingForDuel = false;
        // Let the other client know too, so only one of you needs to run /duel.
        if (tellBackend && match != null) Live.heartbeat(match.id, false, true, false, true);
        presentSent = false;
        crossTick = lastAttackTick = stunTick = lastClickTick = -1000;
        // Silent: the server behaves like any other from the player's point of view.
    }

    /** Matched and not finished (waiting in a lobby counts). */
    public static boolean armedForDuel() {
        return armed && !finished;
    }

    public static boolean onMatchServer() {
        return onChosenServer();
    }

    /** The two players have started fighting. */
    public static boolean duelUnderway() {
        return fightSent;
    }

    public static MatchView match() {
        return match;
    }

    public static int selfScore() { return selfScore; }
    public static int oppScore() { return oppScore; }

    // ---------------------------------------------------------------- lifecycle

    /** Called whenever the backend sends a newer view of the open match. */
    public static void onMatchUpdate(MatchView m) {
        if (match == null || !match.id.equals(m.id)) reset(m);
        // Moved to another server (someone couldn't join): start over for the new server.
        if (armed && !finished && m.server != null && !m.server.id().equals(armedServer)) {
            Ui.toast("Match moved to " + m.server.name(), "Someone couldn't join the old server. Join this one to play.");
            reset(m);
        }
        match = m;
        if ((m.status.equals("ready") || m.status.equals("live")) && !armed && !finished) arm();
        if (armed && !presentSent && onChosenServer()) sendPresent(false);
        if (waitingForDuel() && m.duelAt > 0) startDuel(false);
    }

    /** The backend closed the match (decided, cancelled or disputed). */
    public static void onMatchClosed(String id) {
        if (match != null && match.id.equals(id)) {
            armed = false;
            finished = true;
        }
    }

    private static void reset(MatchView m) {
        match = m;
        armed = presentSent = fightSent = finished = waitingForDuel = false;
        waitHasPos = false;
        waitWorld = null;
        waitTicks = 0;
        arenaCheckUntil = -1;
        lastCombatTick = lastRoundTickForTitle = -1000;
        oppWasHere = oppVanishedDead = false;
        oppLastDist = 999;
        replay = null;
        self = new Side();
        opp = new Side();
        tick = selfScore = oppScore = 0;
        lastRoundTick = -1000;
        roundStartTick = 0;
        rounds.clear();
        pending = null;
        hitsOnMe = 0;
        observedMaxReach = 0;
        selfCrystalCount = selfBlockCount = -1;
        lastSelfGear = lastOppGear = null;
        fightStartMs = 0;
        hitLog.clear();
        clickLog.clear();
        nearClicks = nearSwings = slams = 0;
        endHpSelf = endHpOpp = -1;
        stunLog.clear();
        crossTick = lastAttackTick = stunTick = lastClickTick = -1000;
        crossOn = idleAtEntry = false;
        kitSnapshot = null;
        oppItems.clear();
        hitsOnMeLog.clear();
        lastHeartbeatTick = -1000;
    }

    private static void arm() {
        armed = true;
        armedServer = match.server != null ? match.server.id() : "";
        waitingForDuel = match.server != null && match.server.hub();
        String server = match.server != null ? match.server.name() : "";
        serverLabel = match.server != null ? match.server.address() : "";
        if (Config.get().recordReplays)
            replay = new ReplayWriter(Live.name.isEmpty() ? MinecraftClient.getInstance().getSession().getUsername() : Live.name,
                    match.opponent.name(), match.mode, server);
    }

    /** True when the game is connected to the server the match is on. */
    private static boolean onChosenServer() {
        MinecraftClient mc = MinecraftClient.getInstance();
        ServerInfo entry = mc.getCurrentServerEntry();
        if (entry == null || match == null || match.server == null || match.server.address().isBlank()) return false;
        return host(entry.address).equals(host(match.server.address()));
    }

    /** Last two labels of the host, so "au.mcpvp.club" and "mcpvp.club" count as the same server. */
    private static String host(String address) {
        String a = address.trim().toLowerCase(Locale.ROOT);
        int colon = a.lastIndexOf(':');
        if (colon > 0 && a.indexOf(':') == colon) a = a.substring(0, colon);
        if (a.endsWith(".")) a = a.substring(0, a.length() - 1);
        String[] parts = a.split("\\.");
        return parts.length <= 2 ? a : parts[parts.length - 2] + "." + parts[parts.length - 1];
    }

    private static void sendPresent(boolean fight) {
        if (fight) fightSent = true;
        presentSent = true;
        lastHeartbeatTick = tick;
        Live.heartbeat(match.id, fight, true, false);
    }

    public static void onJoinServer() {
        if (armed && !finished && onChosenServer()) sendPresent(fightSent);
    }

    /** Leaving the server during a match starts the 60-second reconnect window on the backend. */
    public static void onLeaveServer() {
        if (armed && !finished && match != null) Live.heartbeat(match.id, false, false, true);
    }

    // ---------------------------------------------------------------- input hooks

    /** Attack key presses this tick (from Fabric's ClientPreAttackCallback). */
    public static void onClicks(int count) {
        if (!active() || count <= 0) return;
        self.click(tick, count);
        lastClickTick = tick;
        PlayerEntity o = opponent();
        MinecraftClient mc = MinecraftClient.getInstance();
        if (o != null && mc.player != null && mc.player.distanceTo(o) < 8) {
            nearClicks += count;
            long t = System.currentTimeMillis();
            for (int i = 0; i < count && clickLog.size() < 2500; i++) clickLog.add(t);
        }
    }

    /** This client attacked an entity. */
    public static void onAttack(PlayerEntity me, Entity target) {
        if (!active()) return;
        PlayerEntity o = opponent();
        if (o == null || target != o) return;
        float dist = reach(me.getEyePos(), o.getBoundingBox());
        boolean crit = me.getAttackCooldownProgress(0.5f) > 0.9f && me.fallDistance > 0 && !me.isOnGround() && !me.isClimbing()
                && !me.isTouchingWater() && !me.hasStatusEffect(StatusEffects.BLINDNESS) && !me.hasVehicle() && !me.isSprinting();
        boolean wtap = me.isSprinting() && tick - lastNotSprintingTick <= 8 && tick - lastNotSprintingTick > 0;
        // Reaction: ticks from the crosshair reaching the opponent to this attack (-1 if it was already on them before the last attack).
        int reaction = crossOn && idleAtEntry && crossTick > lastAttackTick ? tick - crossTick : -1;
        lastAttackTick = tick;
        ItemStack held = me.getMainHandStack();
        if (held.getItem() instanceof AxeItem && o.isBlocking()) stunTick = tick; // shield about to be disabled
        boolean slam = held.isOf(Items.MACE) && me.fallDistance > 1.5;
        pending = new PendingHit(tick, dist, crit, wtap, me.getAttackCooldownProgress(0.5f), reaction, me.isSprinting(), slam, reachLimit(held));
    }

    /** Entity status packets: totems (35) and deaths (3). */
    public static void onEntityStatus(Entity e, byte status) {
        if (!active() || e == null) return;
        MinecraftClient mc = MinecraftClient.getInstance();
        boolean isSelf = e == mc.player;
        boolean isOpp = e == opponent();
        if (!isSelf && !isOpp) return;
        if (status == 35) {
            (isSelf ? self : opp).totems++;
            if (replay != null) replay.event(ReplayWriter.TOTEM, isSelf ? 0 : 1);
        } else if (status == 3 && isOpp) {
            roundEnd(0, "death");
        }
    }

    /** A projectile appeared: count pearls, potions, wind charges and XP bottles thrown by either player. */
    public static void onEntityLoad(Entity e) {
        if (!active() || !(e instanceof ProjectileEntity p)) return;
        Entity owner = p.getOwner();
        MinecraftClient mc = MinecraftClient.getInstance();
        Side s = owner == mc.player ? self : owner != null && owner == opponent() ? opp : null;
        if (s == null) return;
        int side = s == self ? 0 : 1;
        if (e instanceof WindChargeEntity) { s.windCharges++; return; }
        if (e instanceof ThrownItemEntity t) {
            Item item = t.getStack().getItem();
            if (item == Items.ENDER_PEARL) { s.pearls++; if (replay != null) replay.event(ReplayWriter.PEARL, side); }
            else if (item == Items.SPLASH_POTION || item == Items.LINGERING_POTION) { s.potions++; if (replay != null) replay.itemEvent(ReplayWriter.ITEM, side, "minecraft:splash_potion"); }
            else if (item == Items.EXPERIENCE_BOTTLE) s.xpBottles++;
        }
    }

    /** Server messages like "Kelpwalker won the duel!" count as a round result when no death was seen. */
    public static void onGameMessage(String text) {
        // Hub servers: the other player sent the /duel; a server message about the duel with our opponent starts it.
        if (waitingForDuel() && match != null && onChosenServer()) {
            String m = AutoDuel.plain(text);
            if (m.contains("duel") && AutoDuel.opponentNames(match).stream().anyMatch(m::contains)
                    && (m.contains("accept") || m.contains("start") || m.contains("begin") || m.contains("fight"))) startDuel(true);
            return;
        }
        if (!active() || match == null) return;
        if (deathMessage(text)) return;
        String t = AutoDuel.plain(text);
        if (!(t.contains(" won") || t.contains(" wins") || t.contains("winner"))) return;
        String me = nameIn(t, myNames()), them = nameIn(t, AutoDuel.opponentNames(match));
        if (me == null) me = "\u0000"; if (them == null) them = "\u0000";
        boolean meWon = t.contains(me), themWon = t.contains(them);
        if (meWon == themWon) return;
        roundEnd(meWon ? 0 : 1, "message");
    }

    // ---------------------------------------------------------------- per tick

    // ---------------------------------------------------------------- leaving after the match

    /** The match whose server the player joined from the Match Found screen (so we may take them back out). */
    private static String joinedFor = "";
    private static long leaveAt;
    private static boolean manualFinish;

    public static void joinedFromQueue(String matchId) { joinedFor = matchId; }

    private static void scheduleLeave() {
        if (match == null || manualFinish || !Config.get().leaveAfterMatch || !match.id.equals(joinedFor)) return;
        leaveAt = net.minecraft.util.Util.getMeasuringTimeMs() + 4000;   // let the server's win screen play first
    }

    private static void tickLeave(MinecraftClient mc) {
        if (leaveAt == 0 || net.minecraft.util.Util.getMeasuringTimeMs() < leaveAt) return;
        leaveAt = 0;
        joinedFor = "";
        if (mc.world == null) return;
        net.minecraft.client.gui.screen.Screen showing = mc.currentScreen;
        OceRankedClient.LOG.info("Match over: leaving the server and going back to the menu");
        mc.disconnectWithProgressScreen();
        // Keep the results up if they're already showing; the menu sits underneath them.
        com.oceranked.screen.ResultsScreen pending = Live.takePendingResult();
        if (showing instanceof com.oceranked.screen.ResultsScreen rs) mc.setScreen(rs);
        else if (pending != null) mc.setScreen(pending);
        else mc.setScreen(new com.oceranked.screen.RankedMenuScreen(null));
    }

    public static void tick(MinecraftClient mc) {
        tickLeave(mc);
        if (waitingForDuel() && mc.player != null) {
            // In the hub: only keep telling the backend we're here, so the reconnect timer doesn't run out.
            tick++;
            if (tick - lastHeartbeatTick >= 200 && onChosenServer()) sendPresent(false);
            // Being teleported far (or to another world) and then finding the opponent next to us means the duel began,
            // even if the /duel was accepted from a menu we can't see.
            PlayerEntity me0 = mc.player;
            if (onChosenServer()) {
                waitTicks++;
                boolean moved = waitHasPos && (mc.world != waitWorld
                        || Math.abs(me0.getX() - waitX) + Math.abs(me0.getZ() - waitZ) > 100 || Math.abs(me0.getY() - waitY) > 60);
                if (moved && waitTicks > 100) arenaCheckUntil = tick + 200;
                waitX = me0.getX(); waitY = me0.getY(); waitZ = me0.getZ(); waitHasPos = true; waitWorld = mc.world;
                PlayerEntity o0 = opponent();
                if (tick <= arenaCheckUntil && o0 != null && o0.squaredDistanceTo(me0) < 64 * 64) startDuel(true);
            } else {
                waitTicks = 0;
                waitHasPos = false;
            }
            return;
        }
        if (!active() || mc.player == null || mc.world == null) return;
        tick++;
        PlayerEntity me = mc.player;
        PlayerEntity o = opponent();
        if (o != null && !presentSent) sendPresent(false);
        if (!me.isSprinting()) lastNotSprintingTick = tick;
        boolean on = o != null && mc.targetedEntity == o;
        if (on && !crossOn) {
            crossTick = tick;
            // Only a "clean" reaction sample if the player wasn't already clicking when the crosshair arrived.
            idleAtEntry = tick - lastClickTick >= 5;
        }
        crossOn = on;
        // Heartbeat every 10 s while on the match server (the backend's 60 s reconnect window depends on it).
        if (tick - lastHeartbeatTick >= 200 && (onChosenServer() || o != null)) sendPresent(fightSent);
        // What the opponent is seen holding or wearing (for gamemode verification).
        if (o != null && tick % 20 == 0 && oppItems.size() < 60) {
            for (EquipmentSlot slot : SLOTS) {
                ItemStack st = o.getEquippedStack(slot);
                if (!st.isEmpty()) oppItems.add(Registries.ITEM.getId(st.getItem()).toString());
            }
        }
        // The world ticks before this runs, so a fresh hit shows up as hurtTime going UP (10 -> 9 after the tick),
        // never as hurtTime == maxHurtTime. Same idea for swings.
        flinch(me, self);
        if (o != null) flinch(o, opp);

        // Health changes (damage dealt and taken).
        float myHealth = me.getHealth();
        if (self.lastHealth >= 0 && myHealth < self.lastHealth && !self.dead) opp.damage += self.lastHealth - myHealth;
        self.lastHealth = myHealth;
        float theirDrop = 0;
        if (o != null) {
            float h = o.getHealth();
            if (opp.lastHealth >= 0 && h < opp.lastHealth && !opp.dead) { theirDrop = opp.lastHealth - h; self.damage += theirDrop; }
            opp.lastHealth = h;
        }

        // Our hit landed when the opponent starts flinching right after our attack.
        if (o != null && opp.hurtNow) {
            if (pending != null && tick - pending.tick() <= 8) {
                self.hits++;
                self.combo++;
                self.longestCombo = Math.max(self.longestCombo, self.combo);
                opp.combo = 0;
                self.reachSum += pending.dist();
                self.reachCount++;
                self.maxReach = Math.max(self.maxReach, pending.dist());
                if (pending.crit()) { self.crits++; if (replay != null) replay.event(ReplayWriter.CRIT, 0); }
                if (pending.wtap()) self.wtaps++;
                if (replay != null) replay.hit(0, pending.dist(), theirDrop);
                if (pending.slam()) slams++;
                if (stunTick > 0 && tick - stunTick <= 20 && me.getMainHandStack().isOf(Items.MACE) && stunLog.size() < 200) {
                    stunLog.add(new long[]{System.currentTimeMillis(), tick - stunTick});
                    stunTick = -1000;
                }
                if (hitLog.size() < 600) {
                    JsonObject h = new JsonObject();
                    h.addProperty("t", System.currentTimeMillis());
                    h.addProperty("d", round2(pending.dist()));
                    h.addProperty("crit", pending.crit());
                    h.addProperty("cd", round2(pending.cooldown()));
                    h.addProperty("rt", pending.reaction());
                    h.addProperty("sp", pending.sprint());
                    h.addProperty("r", rounds.size());
                    h.addProperty("lim", round2(pending.limit()));
                    hitLog.add(h);
                }
                pending = null;
                fightStarted();
            }
        }
        if (pending != null && tick - pending.tick() > 8) pending = null;

        // Our own swings near the opponent: a second count of attacks, for clients whose attack key events don't come through.
        if (self.swingNow && o != null && me.distanceTo(o) < 8) nearSwings++;

        // Opponent swings (seen) and hits on us.
        if (o != null) {
            if (opp.swingNow) {
                opp.click(tick, 1);
                opp.lastSwingTick = tick;
            }
            if (self.hurtNow && tick - opp.lastSwingTick <= 6) {
                float d = reach(o.getEyePos(), me.getBoundingBox());
                if (d < 6.5f) {
                    hitsOnMe++;
                    opp.hits++;
                    opp.combo++;
                    opp.longestCombo = Math.max(opp.longestCombo, opp.combo);
                    self.combo = 0;
                    opp.reachSum += d;
                    opp.reachCount++;
                    observedMaxReach = Math.max(observedMaxReach, d);
                    if (replay != null) replay.hit(1, d, 0);
                    if (hitsOnMeLog.size() < 600) {
                        JsonObject h = new JsonObject();
                        h.addProperty("t", System.currentTimeMillis());
                        h.addProperty("d", round2(d));
                        hitsOnMeLog.add(h);
                    }
                    fightStarted();
                }
            }
        }

        // Eating (both players): a golden apple used for 1.5 s or more counts as eaten.
        eating(me, self, 0);
        if (o != null) eating(o, opp, 1);

        // Our shield being disabled (axe hit).
        boolean cooling = false;
        for (ItemStack st : List.of(me.getMainHandStack(), me.getOffHandStack()))
            if (st.isOf(Items.SHIELD) && me.getItemCooldownManager().isCoolingDown(st)) cooling = true;
        if (cooling && !shieldCooling) { self.shieldsLost++; if (replay != null) replay.event(ReplayWriter.SHIELD_DISABLED, 0); }
        shieldCooling = cooling;

        // Crystals and blocks placed (counted from our own inventory going down outside menus).
        if (mc.currentScreen == null) {
            int crystals = count(me, Items.END_CRYSTAL), blocks = countBlocks(me);
            if (selfCrystalCount >= 0 && crystals < selfCrystalCount) self.crystals += selfCrystalCount - crystals;
            if (selfBlockCount >= 0 && blocks < selfBlockCount) self.blocks += selfBlockCount - blocks;
            selfCrystalCount = crystals;
            selfBlockCount = blocks;
        } else {
            selfCrystalCount = selfBlockCount = -1;
        }

        // Remember gear while alive, for the report.
        if (tick % 10 == 0) {
            if (!self.dead && me.getHealth() > 0) lastSelfGear = gear(me);
            if (o != null && !opp.dead && o.getHealth() > 0) lastOppGear = gear(o);
        }

        // Deaths end rounds. Duel servers often don't really kill you: the loser is made a spectator
        // (or given flight) or, from the other side, just vanishes. Count those as deaths too.
        if (self.hurtNow || opp.hurtNow || tick - lastAttackTick < 2) lastCombatTick = tick;
        boolean recentFight = tick - lastCombatTick < 200;
        boolean meSpectating = mc.interactionManager != null && mc.interactionManager.getCurrentGameMode() == GameMode.SPECTATOR;
        boolean meFlying = me.getAbilities().allowFlying && !me.isCreative() && !meSpectating;
        boolean meDead = me.isDead() || me.getHealth() <= 0 || meSpectating || (meFlying && recentFight);
        if (meDead && !self.dead) roundEnd(1, meSpectating ? "spectator" : meFlying ? "flight" : "death");
        self.dead = meDead;
        PlayerListEntry tab = mc.getNetworkHandler() == null ? null : mc.getNetworkHandler().getPlayerListEntry(opponentUuid());
        boolean oppSpectating = (tab != null && tab.getGameMode() == GameMode.SPECTATOR) || (o != null && o.isSpectator());
        if (o != null) {
            oppWasHere = true;
            oppVanishedDead = false;
            oppLastDist = Math.sqrt(o.squaredDistanceTo(me));
        } else if (oppWasHere) {
            // Gone from right next to us mid-fight, but still online: they were "killed" and hidden.
            oppWasHere = false;
            if (oppLastDist < 48 && recentFight && tab != null) oppVanishedDead = true;
        }
        boolean oDead = (o != null && (o.isDead() || o.getHealth() <= 0)) || oppSpectating || oppVanishedDead;
        if (oDead && !opp.dead) roundEnd(0, oppSpectating ? "opponent spectator" : oppVanishedDead ? "opponent vanished" : "death");
        opp.dead = oDead;

        if (replay != null && (o != null || fightSent)) replay.frame(me, o, self.hurtNow, opp.hurtNow, self.swingNow, opp.swingNow);
    }

    /** Works out whether this player just started flinching (took a hit) or swinging this tick. */
    private static void flinch(PlayerEntity p, Side s) {
        int hurt = p.hurtTime;
        s.hurtNow = hurt > s.lastHurtTime && hurt > 0;
        s.lastHurtTime = hurt;
        int swing = p.handSwinging ? p.handSwingTicks + 1 : 0;
        s.swingNow = p.handSwinging && (!s.wasSwinging || swing < s.lastSwingProgress);
        s.wasSwinging = p.handSwinging;
        s.lastSwingProgress = swing;
    }

    private static void eating(PlayerEntity p, Side s, int side) {
        boolean using = p.isUsingItem();
        if (using) {
            Item item = p.getActiveItem().getItem();
            if (!s.wasUsing || item != s.usingItem) { s.usingItem = item; s.useTicks = 0; }
            s.useTicks++;
        } else if (s.wasUsing) {
            if ((s.usingItem == Items.GOLDEN_APPLE || s.usingItem == Items.ENCHANTED_GOLDEN_APPLE) && s.useTicks >= 30) {
                s.gapples++;
                if (replay != null) replay.itemEvent(ReplayWriter.EAT, side, Registries.ITEM.getId(s.usingItem).toString());
            }
            s.usingItem = null;
        }
        s.wasUsing = using;
    }

    private static void fightStarted() {
        if (!fightSent) {
            sendPresent(true);
            roundStartTick = tick;
            fightStartMs = System.currentTimeMillis();
            kitSnapshot = kit(MinecraftClient.getInstance().player);
        }
    }

    /** Everything this player carries when the fight starts (checked against the gamemode's kit rules). */
    private static JsonObject kit(PlayerEntity p) {
        JsonObject k = new JsonObject();
        if (p == null) return k;
        JsonObject items = new JsonObject();
        for (int i = 0; i < p.getInventory().size(); i++) {
            ItemStack st = p.getInventory().getStack(i);
            if (st.isEmpty()) continue;
            String id = Registries.ITEM.getId(st.getItem()).toString();
            items.addProperty(id, (items.has(id) ? items.get(id).getAsInt() : 0) + st.getCount());
        }
        k.add("items", items);
        JsonArray armor = new JsonArray(), hands = new JsonArray();
        for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
            ItemStack st = p.getEquippedStack(slot);
            if (!st.isEmpty()) armor.add(Registries.ITEM.getId(st.getItem()).toString());
        }
        for (ItemStack st : List.of(p.getMainHandStack(), p.getOffHandStack())) if (!st.isEmpty()) hands.add(Registries.ITEM.getId(st.getItem()).toString());
        k.add("armor", armor);
        k.add("hands", hands);
        return k;
    }

    /** winnerSide: 0 = this player, 1 = the opponent. */
    private static void roundEnd(int winnerSide, String how) {
        if (finished || tick - lastRoundTick < ROUND_GAP_TICKS) return;
        lastRoundTick = tick;
        MinecraftClient rmc = MinecraftClient.getInstance();
        PlayerEntity ro = opponent();
        // The loser is at 0; the winner keeps whatever they had right now.
        endHpSelf = winnerSide == 1 ? 0 : rmc.player != null ? rmc.player.getHealth() : -1;
        endHpOpp = winnerSide == 0 ? 0 : ro != null ? ro.getHealth() : -1;
        lastRoundTickForTitle = tick;
        if (winnerSide == 0) selfScore++;
        else oppScore++;
        rounds.add(new int[]{winnerSide, Math.max(0, (tick - roundStartTick) * 50)});
        roundStartTick = tick;
        self.combo = opp.combo = 0;
        if (replay != null) {
            replay.event(ReplayWriter.DEATH, 1 - winnerSide);
            replay.round(winnerSide, selfScore, oppScore);
        }
        Ui.toast("Round " + rounds.size() + (winnerSide == 0 ? " won" : " lost"),
                "You " + selfScore + " - " + oppScore + " " + match.opponent.name());
        OceRankedClient.LOG.info("OCE Ranked round {} -> {} ({})", rounds.size(), winnerSide == 0 ? "you" : "opponent", how);
        if (selfScore >= match.firstTo || oppScore >= match.firstTo) finish(selfScore > oppScore ? "win" : "loss");
    }

    // ---------------------------------------------------------------- reporting

    /** Manual result from the Report screen ("win", "loss", "draw" or "abort"). */
    public static void manualReport(MatchView m, String outcome) {
        if (match == null || !match.id.equals(m.id)) reset(m);
        if (!armed) arm();
        waitingForDuel = false;
        manualFinish = true;   // reported by hand: stay where you are
        // Saying "I lost" yourself is a forfeit: the match ends right away.
        finish(outcome, outcome.equals("loss"));
    }

    /** Give up the match: the opponent wins straight away. */
    public static void forfeit(MatchView m) {
        manualReport(m, "loss");
    }

    /** Kicked or refused by a server. If it's the match server and it looks like a ban, move the match elsewhere. */
    public static void onKicked(String reason) {
        if (match == null || finished || fightSent || reason == null || cantJoinSentFor.equals(match.id + ":" + armedServer)) return;
        if (!(armed || waitingForDuel) || !onChosenServer()) return;
        String r = reason.toLowerCase(Locale.ROOT);
        if (!(r.contains("banned") || r.contains("blacklist") || r.matches("(?s).*\\bban\\b.*") || r.contains("suspended"))) return;
        cantJoinSentFor = match.id + ":" + armedServer;
        String why = "banned: " + reason.replaceAll("\\s+", " ").trim();
        Live.cantJoin(match.id, why.length() > 100 ? why.substring(0, 100) : why);
    }

    private static void finish(String outcome) {
        finish(outcome, false);
    }

    private static void finish(String outcome, boolean forfeit) {
        if (finished) return;
        finished = true;
        armed = false;
        JsonObject body = buildReport(outcome);
        if (forfeit) body.addProperty("forfeit", true);
        byte[] data = replay != null && replay.ticks() > 20 ? replay.finish() : null;
        if (data != null && data.length > 1_450_000) data = null;
        Live.report(match.id, body, data);
        scheduleLeave();
        manualFinish = false;
    }

    private static JsonObject buildReport(String outcome) {
        MinecraftClient mc = MinecraftClient.getInstance();
        PlayerEntity o = opponent();
        JsonObject b = new JsonObject();
        b.addProperty("outcome", outcome);
        int a = selfScore, c = oppScore;
        if (rounds.isEmpty() && outcome.equals("win")) a = match.firstTo;
        if (rounds.isEmpty() && outcome.equals("loss")) c = match.firstTo;
        b.addProperty("score", a + "-" + c);
        b.addProperty("server", serverLabel);
        b.addProperty("version", OceRankedClient.version());
        JsonArray rs = new JsonArray();
        for (int[] r : rounds) {
            JsonObject ro = new JsonObject();
            ro.addProperty("winner", r[0] == 0 ? "self" : "opponent");
            ro.addProperty("ms", r[1]);
            rs.add(ro);
        }
        b.add("rounds", rs);

        JsonObject st = new JsonObject();
        st.addProperty("hits", self.hits);
        st.addProperty("swings", self.clicks);
        st.addProperty("crits", self.crits);
        st.addProperty("damageDealt", round1(self.damage));
        st.addProperty("damageTaken", round1(opp.damage));
        st.addProperty("longestCombo", self.longestCombo);
        st.addProperty("wtaps", self.wtaps);
        st.addProperty("avgCps", round1(self.avgCps()));
        st.addProperty("maxCps", self.maxCps);
        st.addProperty("avgReach", self.reachCount == 0 ? 0 : round2(self.reachSum / self.reachCount));
        st.addProperty("maxReach", round2(self.maxReach));
        st.addProperty("totemsPopped", self.totems);
        st.addProperty("gapples", self.gapples);
        st.addProperty("pearls", self.pearls);
        st.addProperty("potions", self.potions);
        st.addProperty("windCharges", self.windCharges);
        st.addProperty("crystals", self.crystals);
        st.addProperty("xpBottles", self.xpBottles);
        st.addProperty("blocksPlaced", self.blocks);
        st.addProperty("shieldsLost", self.shieldsLost);
        st.addProperty("misses", Math.max(0, Math.max(nearClicks, nearSwings) - self.hits));
        st.addProperty("stuns", stunLog.size());
        st.addProperty("slams", slams);
        b.add("stats", st);

        // Staff-only evidence: raw timings so the backend can run TBot, hit-timing and stun checks itself.
        long base = fightStartMs > 0 ? fightStartMs : (hitLog.isEmpty() ? System.currentTimeMillis() : hitLog.get(0).get("t").getAsLong());
        JsonObject ev = new JsonObject();
        ev.addProperty("fightStart", base);
        JsonArray hits = new JsonArray();
        for (JsonObject h : hitLog) { JsonObject hc = h.deepCopy(); hc.addProperty("t", h.get("t").getAsLong() - base); hits.add(hc); }
        ev.add("hits", hits);
        JsonArray clicks = new JsonArray();
        for (long t : clickLog) clicks.add(t - base);
        ev.add("clicks", clicks);
        ev.addProperty("misses", Math.max(0, Math.max(nearClicks, nearSwings) - self.hits));
        JsonArray stuns = new JsonArray();
        for (long[] x : stunLog) { JsonObject o2 = new JsonObject(); o2.addProperty("t", x[0] - base); o2.addProperty("gap", x[1]); stuns.add(o2); }
        ev.add("stuns", stuns);
        ev.addProperty("slams", slams);
        ev.add("kit", kitSnapshot != null ? kitSnapshot : kit(mc.player));
        JsonArray seenItems = new JsonArray();
        oppItems.forEach(seenItems::add);
        ev.add("opponentItems", seenItems);
        JsonObject server = new JsonObject();
        if (mc.getCurrentServerEntry() != null) server.addProperty("address", mc.getCurrentServerEntry().address);
        if (mc.getNetworkHandler() != null && mc.getNetworkHandler().getBrand() != null) server.addProperty("brand", mc.getNetworkHandler().getBrand());
        ev.add("server", server);
        JsonArray onMe = new JsonArray();
        for (JsonObject h : hitsOnMeLog) { JsonObject hc = h.deepCopy(); hc.addProperty("t", h.get("t").getAsLong() - base); onMe.add(hc); }
        ev.add("hitsOnMe", onMe);
        b.add("evidence", ev);
        try {
            b.add("integrity", IntegrityScanner.scan());
        } catch (Throwable t) {
            OceRankedClient.LOG.warn("Integrity scan failed", t);
        }

        JsonObject ob = new JsonObject();
        ob.addProperty("hitsOnMe", hitsOnMe);
        ob.addProperty("maxReach", round2(observedMaxReach));
        ob.addProperty("maxCps", opp.maxCps);
        ob.addProperty("avgCps", round1(opp.avgCps()));
        ob.addProperty("totemsPopped", opp.totems);
        ob.addProperty("gapples", opp.gapples);
        ob.addProperty("pearls", opp.pearls);
        ob.addProperty("potions", opp.potions);
        b.add("observed", ob);

        JsonObject gear = new JsonObject();
        JsonArray mine = mc.player != null && mc.player.getHealth() > 0 ? gear(mc.player) : null;
        if (mine == null || (mine.isEmpty() && lastSelfGear != null)) mine = lastSelfGear;
        if (mine != null) gear.add("self", mine);
        JsonArray theirs = o != null && o.getHealth() > 0 ? gear(o) : null;
        if (theirs == null || (theirs.isEmpty() && lastOppGear != null)) theirs = lastOppGear;
        if (theirs != null) gear.add("opponent", theirs);
        b.add("gear", gear);

        JsonObject health = new JsonObject();
        // At the moment the final round ended, not after the server has healed or respawned anyone.
        float hs = endHpSelf >= 0 ? endHpSelf : mc.player != null ? mc.player.getHealth() : -1;
        float ho = endHpOpp >= 0 ? endHpOpp : o != null ? o.getHealth() : -1;
        if (hs >= 0) health.addProperty("self", round1(Math.max(0, hs)));
        if (ho >= 0) health.addProperty("opponent", round1(Math.max(0, ho)));
        b.add("health", health);
        return b;
    }

    private static final EquipmentSlot[] SLOTS = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET,
            EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND};
    private static final String[] SLOT_NAMES = {"head", "chest", "legs", "feet", "mainhand", "offhand"};

    private static JsonArray gear(PlayerEntity p) {
        JsonArray arr = new JsonArray();
        for (int i = 0; i < SLOTS.length; i++) {
            ItemStack st = p.getEquippedStack(SLOTS[i]);
            if (st.isEmpty()) continue;
            JsonObject g = new JsonObject();
            g.addProperty("slot", SLOT_NAMES[i]);
            g.addProperty("id", Registries.ITEM.getId(st.getItem()).toString());
            g.addProperty("damage", st.isDamageable() ? st.getDamage() : 0);
            g.addProperty("max", st.isDamageable() ? st.getMaxDamage() : 0);
            arr.add(g);
        }
        return arr;
    }

    // ---------------------------------------------------------------- helpers

    /** The opponent's player entity, if loaded. Matches by UUID, then by name (offline-mode servers change UUIDs). */
    private static java.util.UUID opponentUuid() {
        try {
            String u = match.opponent.uuid().replace("-", "");
            return new java.util.UUID(Long.parseUnsignedLong(u.substring(0, 16), 16), Long.parseUnsignedLong(u.substring(16), 16));
        } catch (Exception e) {
            return new java.util.UUID(0, 0);
        }
    }

    /** Our own names here: the account name, plus a nickname the server shows for us in the tab list. */
    private static java.util.List<String> myNames() {
        MinecraftClient mc = MinecraftClient.getInstance();
        java.util.List<String> out = new java.util.ArrayList<>();
        out.add(mc.getSession().getUsername().toLowerCase(Locale.ROOT));
        var h = mc.getNetworkHandler();
        if (h != null && mc.player != null) {
            var e = h.getPlayerListEntry(mc.player.getUuid());
            if (e != null && e.getProfile().name() != null) {
                String n = e.getProfile().name().toLowerCase(Locale.ROOT);
                if (!out.contains(n)) out.add(n);
            }
        }
        return out;
    }

    private static String nameIn(String t, java.util.List<String> names) {
        for (String n : names) if (t.contains(n)) return n;
        return null;
    }

    /** Kill messages naming both players, e.g. "Vilott was slain by 080724" or "080724 killed Vilott". */
    private static boolean deathMessage(String text) {
        String t = AutoDuel.plain(text);
        String me = nameIn(t, myNames()), them = nameIn(t, AutoDuel.opponentNames(match));
        if (me == null || them == null) return false;
        int a = t.indexOf(me), b = t.indexOf(them);
        if (a < 0 || b < 0) return false;
        if (!(t.contains("slain") || t.contains("killed") || t.contains("eliminated") || t.contains("died") || t.contains("was shot")
                || t.contains("blown up") || t.contains("fell") || t.contains("finished") || t.contains("defeated"))) return false;
        int by = t.indexOf(" by ");
        boolean iDied;
        if (by > 0 && Math.min(a, b) < by && Math.max(a, b) > by) iDied = a < by;   // "<victim> was ... by <killer>"
        else iDied = b < a;                                                       // "<killer> killed <victim>"
        roundEnd(iDied ? 1 : 0, "kill message");
        return true;
    }

    /** Big title text some duel servers show at the end of a round ("VICTORY", "DEFEAT", "YOU DIED"). */
    public static void onTitle(String text) {
        if (!active() || match == null || text == null) return;
        // Only if nothing else has just counted this round.
        if (tick - lastRoundTickForTitle < 160) return;
        String t = text.toLowerCase(Locale.ROOT);
        if (t.contains("victory") || t.contains("you won") || t.contains("you win") || t.contains("round won")) roundEnd(0, "title");
        else if (t.contains("defeat") || t.contains("you lost") || t.contains("you lose") || t.contains("you died") || t.contains("round lost")) roundEnd(1, "title");
    }

    public static PlayerEntity opponent() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.world == null || match == null) return null;
        String want = match.opponent.uuid().replace("-", "");
        for (PlayerEntity p : mc.world.getPlayers()) {
            if (p == mc.player) continue;
            if (p.getUuid().toString().replace("-", "").equalsIgnoreCase(want)) return p;
        }
        for (PlayerEntity p : mc.world.getPlayers()) {
            if (p != mc.player && p.getGameProfile().name().equalsIgnoreCase(match.opponent.name())) return p;
        }
        return null;
    }

    /**
     * The reach the held weapon allows. Spears carry an attack range component that reaches further than the usual
     * 3 blocks; the anti-cheat judges each hit against this, so spear hits never look like reach.
     */
    static float reachLimit(ItemStack held) {
        net.minecraft.component.type.AttackRangeComponent range = held.get(net.minecraft.component.DataComponentTypes.ATTACK_RANGE);
        if (range != null) return range.maxRange() + range.hitboxMargin();
        return net.minecraft.registry.Registries.ITEM.getId(held.getItem()).getPath().endsWith("_spear") ? 4.5f : 3.0f;
    }

    /** Distance from an eye position to the closest point of a hitbox (how reach is measured). */
    static float reach(Vec3d eye, Box box) {
        double x = Math.max(box.minX, Math.min(eye.x, box.maxX));
        double y = Math.max(box.minY, Math.min(eye.y, box.maxY));
        double z = Math.max(box.minZ, Math.min(eye.z, box.maxZ));
        return (float) eye.distanceTo(new Vec3d(x, y, z));
    }

    private static int count(PlayerEntity p, Item item) {
        int n = 0;
        for (int i = 0; i < p.getInventory().size(); i++) {
            ItemStack st = p.getInventory().getStack(i);
            if (st.isOf(item)) n += st.getCount();
        }
        return n;
    }

    private static int countBlocks(PlayerEntity p) {
        int n = 0;
        for (int i = 0; i < 9; i++) {
            ItemStack st = p.getInventory().getStack(i);
            if (st.getItem() instanceof BlockItem) n += st.getCount();
        }
        ItemStack off = p.getOffHandStack();
        if (off.getItem() instanceof BlockItem) n += off.getCount();
        return n;
    }

    private static float round1(float v) { return Math.round(v * 10) / 10f; }
    private static float round2(float v) { return Math.round(v * 100) / 100f; }

    // ---------------------------------------------------------------- HUD

    /** Small match bar at the top of the screen. */
    private static final com.oceranked.Motion.Value hudShow = new com.oceranked.Motion.Value(0f);
    private static final com.oceranked.Motion.Trigger scored = new com.oceranked.Motion.Trigger();
    private static int hudKind; // 1 = lobby line, 2 = live score
    private static String hudTop = "", hudWaiting = "";
    private static Object[] hudScore = {};
    private static int lastScoreSum = -1;

    /** The match bar at the top of the screen. It slides down into place and back up, and the score pops when it changes. */
    public static void renderHud(DrawContext ctx) {
        Ui.resetAlpha();
        MinecraftClient mc = MinecraftClient.getInstance();
        boolean allowed = Config.get().showHud && !mc.options.hudHidden && match != null;
        int kind = 0;
        if (allowed && waitingForDuel()) {
            kind = 1;
            hudTop = "Ranked " + ModeInfo.of(match.mode).name() + "  ·  vs " + match.opponent.name();
        } else if (allowed && active()) {
            kind = 2;
            hudTop = ModeInfo.of(match.mode).name() + "  ·  First to " + match.firstTo;
            hudScore = new Object[]{"You  ", Ui.GRAY, selfScore + " - " + oppScore, Ui.WHITE, "  " + match.opponent.name(), Ui.GRAY};
            hudWaiting = opponent() == null ? "Waiting for " + match.opponent.name() + "…" : "";
            int sum = selfScore + oppScore;
            if (lastScoreSum >= 0 && sum != lastScoreSum) scored.fire();
            lastScoreSum = sum;
        } else lastScoreSum = -1;
        if (kind != 0) hudKind = kind;
        float a = hudShow.to(kind != 0 ? 1f : 0f, kind != 0 ? com.oceranked.Motion.SMOOTH : com.oceranked.Motion.SNAPPY);
        if (a < 0.01f || hudKind == 0) return;

        int cx = ctx.getScaledWindowWidth() / 2;
        Ui.pushAlpha(a);
        ctx.getMatrices().pushMatrix();
        ctx.getMatrices().translate(0, -10f * (1f - com.oceranked.Motion.outCubic(a)));
        if (hudKind == 1) {
            // Lobby before the duel: just the match, no instructions.
            int w = Ui.width(hudTop) + 14;
            int x = cx - w / 2;
            Ui.fill(ctx, x, 3, x + w, 16, 0xC0121820);
            Ui.fill(ctx, x, 3, x + 2, 16, Ui.ACCENT);
            Ui.textCentered(ctx, hudTop, x + w / 2 + 1, 6, Ui.WHITE);
        } else {
            int w = Math.max(Ui.width(hudTop), Ui.partsWidth(hudScore)) + 16;
            int x = cx - w / 2, y = 3;
            Ui.fill(ctx, x, y, x + w, y + 24, 0xC0121820);
            Ui.fill(ctx, x, y, x + 2, y + 24, Ui.ACCENT);
            Ui.textCentered(ctx, hudTop, x + w / 2 + 1, y + 3, Ui.GRAY);
            // A point scored: the score line swells slightly and settles.
            float pop = 1f - com.oceranked.Motion.outCubic(scored.progress(320));
            float sc = 1f + 0.22f * pop;
            ctx.getMatrices().pushMatrix();
            ctx.getMatrices().translate(x + w / 2f + 1, y + 17.5f);
            ctx.getMatrices().scale(sc, sc);
            ctx.getMatrices().translate(-(x + w / 2f + 1), -(y + 17.5f));
            Ui.parts(ctx, x + w / 2 + 1 - Ui.partsWidth(hudScore) / 2, y + 14, hudScore);
            ctx.getMatrices().popMatrix();
            if (!hudWaiting.isEmpty()) Ui.textCentered(ctx, hudWaiting, cx, y + 26, Ui.GRAY);
        }
        ctx.getMatrices().popMatrix();
        Ui.popAlpha();
    }
}
