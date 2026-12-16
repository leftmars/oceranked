/*
 * OCE Ranked, created by uumarlow.
 * Copyright (c) 2026 uumarlow. All rights reserved. See LICENSE.
 */
package com.oceranked.screen;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.oceranked.Config;
import com.oceranked.ModeInfo;
import com.oceranked.TrSystem;
import com.oceranked.TrSystem.Event;
import com.oceranked.TrSystem.Outcome;
import com.oceranked.Ui;
import com.oceranked.net.Live;
import com.oceranked.net.MatchView;
import com.oceranked.widget.IconButton;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Util;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Post-match results from the backend: result header, TR count-up, both players' gear with real durability bars
 * (draining from full to what each client reported), and a tabbed stats panel (Combat / Items / Rounds).
 */
public class ResultsScreen extends OceScreen {
    private static final int SLOT = 18, GEAR_SLOTS = 6;
    private static final Identifier EMPTY_OFFHAND = Identifier.withDefaultNamespace("container/slot/shield");

    // Which stats tab is open; remembered between matches.
    private static int tab = 0; // 0 = Combat, 1 = Items, 2 = Rounds (narrow windows only)

    /** label, your value, their value; neutral rows (like reach) get no "better" highlight. NaN = unknown. */
    record StatRow(String label, double you, double them, String format, boolean neutral) {
        String fmt(double v) { return Double.isNaN(v) ? "-" : String.format(format, v); }
    }

    /** better: 1 = your number is better, -1 = theirs is, 0 = no highlight. icon may be null. */
    record ItemRow(Item icon, String label, String you, String them, int better) {}

    record Round(boolean won, String time) {}

    @Nullable private final Screen parent;
    private final MatchView match;
    private final ModeInfo mode;
    private final boolean won, draw;
    private final int myScore, theirScore;
    private final Outcome outcome, theirOutcome;
    private final boolean held;
    private final String length, verified;
    private boolean eventSound;
    private final List<StatRow> statRows = new ArrayList<>();
    private final List<ItemRow> itemRows = new ArrayList<>();
    private final List<Round> rounds = new ArrayList<>();
    private final ItemStack[][] gearStacks = new ItemStack[2][GEAR_SLOTS];
    private final Item[][] gearItems = new Item[2][GEAR_SLOTS];
    private final float[][] gearLeft = new float[2][GEAR_SLOTS];
    private final boolean[] gearKnown = new boolean[2];
    private String bestMoment = "";


    private boolean victorySound, levelSound;
    private int lastOrbStep = -1;
    private float tabStart = 1.0f; // when the open tab's rows start revealing

    // Layout (all worked out in init so render and widgets agree).
    private boolean compact, wide;
    private int blockLeft, blockRight, statsW, roundsW;
    private int titleY, subY, playersY, barY, gearY, statsY, panelH, headerH, rowH, head;
    private final List<Button> tabButtons = new ArrayList<>();

    public ResultsScreen(@Nullable Screen parent, MatchView m) {
        super(Component.literal(m.iWon() ? "Victory!" : "Defeat"));
        this.parent = parent instanceof MatchFoundScreen || parent instanceof ResultsScreen || parent instanceof ReportScreen ? null : parent;
        this.match = m;
        this.mode = ModeInfo.of(m.mode);
        this.draw = m.winner.isEmpty();
        this.won = m.iWon();

        // Score from the winner's point of view ("3-1"), turned around to ours.
        int a = 0, b = 0;
        try {
            String[] parts = m.score.split("-");
            a = Integer.parseInt(parts[0].trim());
            b = Integer.parseInt(parts[1].trim());
        } catch (Exception ignored) {
        }
        myScore = won ? Math.max(a, b) : Math.min(a, b);
        theirScore = won ? Math.min(a, b) : Math.max(a, b);

        boolean heldNow = m.raw.has("trHeld") && !m.raw.get("trHeld").isJsonNull() && m.raw.get("trHeld").getAsInt() == 1;
        if (m.isTest() || heldNow) {
            Event e = m.isTest() ? Event.TEST_FIGHT : Event.TR_CHANGE;
            outcome = new Outcome(m.self.state(), m.self.state(), 0, 1f, e);
            theirOutcome = new Outcome(m.opponent.state(), m.opponent.state(), 0, 1f, e);
        } else {
            outcome = outcomeOf(m.result(m.self.uuid()), m.self.state());
            theirOutcome = outcomeOf(m.result(m.opponent.uuid()), m.opponent.state());
        }
        held = m.raw.has("trHeld") && !m.raw.get("trHeld").isJsonNull() && m.raw.get("trHeld").getAsInt() == 1;

        long ms = m.endedAt > 0 && m.startedAt > 0 ? m.endedAt - m.startedAt : 0;
        length = ms > 0 ? String.format("%d:%02d", ms / 60000, (ms / 1000) % 60) : "";
        verified = switch (m.confidence) {
            case "both" -> "Verified by both clients";
            case "single" -> "Reported by one client";
            case "staff" -> "Decided by staff";
            case "forfeit" -> "Forfeit";
            default -> "";
        };

        JsonObject mine = m.report(m.self.uuid()), theirs = m.report(m.opponent.uuid());
        buildStats(mine, theirs);
        buildRounds(mine, theirs);
        buildGear(0, mine, theirs, true);
        buildGear(1, theirs, mine, false);
        buildItems(mine, theirs);

    }

    // ------------------------------------------------------------------ data from the reports

    private static Outcome outcomeOf(@Nullable JsonObject res, TrSystem.State now) {
        if (res == null) return new Outcome(now, now, 0, 1f, Event.TR_CHANGE);
        TrSystem.State before = state(res.getAsJsonObject("before")), after = state(res.getAsJsonObject("after"));
        Event e = switch (res.has("event") ? res.get("event").getAsString() : "tr") {
            case "promo_started" -> Event.PROMO_STARTED;
            case "promo_win" -> Event.PROMO_WIN;
            case "promoted" -> Event.PROMOTED;
            case "promo_failed" -> Event.PROMO_FAILED;
            case "demo_started" -> Event.DEMO_STARTED;
            case "demo_progress" -> Event.DEMO_PROGRESS;
            case "demo_survived" -> Event.DEMO_SURVIVED;
            case "demoted" -> Event.DEMOTED;
            case "qual_ready", "test_ready" -> Event.QUALIFY_READY;
            case "challenge_ready" -> Event.CHALLENGE_READY;
            case "placement" -> Event.PLACEMENT;
            case "placed" -> Event.PLACED;
            case "strike" -> Event.STRIKE;
            default -> Event.TR_CHANGE;
        };
        // Tier 2+ demotions come from the strike score.
        if (e == Event.DEMOTED && before.high()) e = Event.STRIKE;
        float mult = res.has("multiplier") ? res.get("multiplier").getAsFloat() : 1f;
        int delta = e == Event.STRIKE && res.has("delta") ? res.get("delta").getAsInt() : after.tr - before.tr;
        return new Outcome(before, after, delta, mult, e);
    }

    private static TrSystem.State state(JsonObject o) {
        JsonObject api = new JsonObject();
        api.addProperty("rankIndex", o.get("rank").getAsInt());
        api.addProperty("tr", o.get("tr").getAsInt());
        api.addProperty("series", o.has("series") ? o.get("series").getAsString() : "none");
        api.addProperty("sw", o.has("sw") ? o.get("sw").getAsInt() : 0);
        api.addProperty("sl", o.has("sl") ? o.get("sl").getAsInt() : 0);
        for (String k : new String[]{"strike", "placed", "games"}) if (o.has(k)) api.add(k, o.get(k));
        TrSystem.State s = new TrSystem.State("LT5", 0);
        s.readApi(api);
        return s;
    }

    private static double num(@Nullable JsonObject report, String group, String key) {
        if (report == null || !report.has(group) || !report.get(group).isJsonObject()) return Double.NaN;
        JsonObject g = report.getAsJsonObject(group);
        return g.has(key) && g.get(key).isJsonPrimitive() ? g.get(key).getAsDouble() : Double.NaN;
    }

    /** A stat for the opponent: their own report, or failing that what our client saw of them. */
    private static double theirs(@Nullable JsonObject theirs, @Nullable JsonObject mine, String key, String observedKey) {
        double v = num(theirs, "stats", key);
        return Double.isNaN(v) && observedKey != null ? num(mine, "observed", observedKey) : v;
    }

    /** How many attacks the report counted near the opponent (clicks logged), or NaN if unknown. */
    private static double attacks(@Nullable JsonObject report) {
        if (report == null) return Double.NaN;
        double a = num(report, "stats", "attacks");
        if (!Double.isNaN(a)) return a;
        if (report.has("evidence") && report.get("evidence").isJsonObject()) {
            JsonObject ev = report.getAsJsonObject("evidence");
            if (ev.has("clicks") && ev.get("clicks").isJsonArray()) return ev.getAsJsonArray("clicks").size();
        }
        return num(report, "stats", "swings");
    }

    private void buildStats(@Nullable JsonObject mine, @Nullable JsonObject theirs) {
        double myHits = num(mine, "stats", "hits"), myMiss = num(mine, "stats", "misses");
        double thHits = theirs(theirs, mine, "hits", "hitsOnMe"), thMiss = num(theirs, "stats", "misses");
        // Older mod versions could miss attack-key presses, leaving more hits than swings: misses unknown, not 0.
        if (attacks(mine) < myHits && myMiss == 0) myMiss = Double.NaN;
        if (attacks(theirs) < thHits && thMiss == 0) thMiss = Double.NaN;
        statRows.add(new StatRow("Hits landed", myHits, thHits, "%.0f", false));
        statRows.add(new StatRow("Hits missed", myMiss, thMiss, "%.0f", true));
        statRows.add(new StatRow("Accuracy", !Double.isNaN(myMiss) && myHits + myMiss > 0 ? 100 * myHits / (myHits + myMiss) : Double.NaN,
                !Double.isNaN(thMiss) && thHits + thMiss > 0 ? 100 * thHits / (thHits + thMiss) : Double.NaN, "%.0f%%", false));
        statRows.add(new StatRow("Longest combo", num(mine, "stats", "longestCombo"), num(theirs, "stats", "longestCombo"), "%.0f", false));
        statRows.add(new StatRow("Crits", num(mine, "stats", "crits"), num(theirs, "stats", "crits"), "%.0f", false));
        // Damage dealt is best measured by the player who took it (their own health), since servers often hide or
        // fake other players' health. Fall back to our own estimate when there's only one report.
        double myDealt = num(theirs, "stats", "damageTaken"), thDealt = num(mine, "stats", "damageTaken");
        if (Double.isNaN(myDealt)) myDealt = num(mine, "stats", "damageDealt");
        if (Double.isNaN(thDealt)) thDealt = num(theirs, "stats", "damageDealt");
        statRows.add(new StatRow("Damage dealt", myDealt / 2, thDealt / 2, "%.0f\u2764", false));
        statRows.add(new StatRow("W-taps", num(mine, "stats", "wtaps"), num(theirs, "stats", "wtaps"), "%.0f", false));
        statRows.add(new StatRow("Avg reach", num(mine, "stats", "avgReach"), num(theirs, "stats", "avgReach"), "%.2f", true));
        double combo = num(mine, "stats", "longestCombo");
        if (!Double.isNaN(combo) && combo >= 3) bestMoment = Math.round(combo) + "-hit combo";
    }

    private void buildRounds(@Nullable JsonObject mine, @Nullable JsonObject theirs) {
        JsonObject src = mine != null && mine.has("rounds") && mine.getAsJsonArray("rounds").size() > 0 ? mine : theirs;
        if (src == null || !src.has("rounds")) return;
        boolean flip = src == theirs;
        for (JsonElement e : src.getAsJsonArray("rounds")) {
            JsonObject r = e.getAsJsonObject();
            boolean selfWon = r.get("winner").getAsString().equals("self") != flip;
            long ms = r.get("ms").getAsLong();
            rounds.add(new Round(selfWon, String.format("%d:%02d", ms / 60000, (ms / 1000) % 60)));
        }
    }

    private static final String[] SLOT_NAMES = {"head", "chest", "legs", "feet", "mainhand", "offhand"};

    /** Gear for one side: from that player's own report, or failing that from what the other client saw. */
    private void buildGear(int side, @Nullable JsonObject own, @Nullable JsonObject other, boolean isMe) {
        JsonArray arr = null;
        if (own != null && own.has("gear") && own.getAsJsonObject("gear").has("self")) arr = own.getAsJsonObject("gear").getAsJsonArray("self");
        else if (other != null && other.has("gear") && other.getAsJsonObject("gear").has("opponent"))
            arr = other.getAsJsonObject("gear").getAsJsonArray("opponent");
        for (int i = 0; i < GEAR_SLOTS; i++) { gearStacks[side][i] = ItemStack.EMPTY; gearItems[side][i] = null; gearLeft[side][i] = 1f; }
        if (arr == null) return;
        gearKnown[side] = true;
        for (JsonElement e : arr) {
            JsonObject g = e.getAsJsonObject();
            int slot = java.util.Arrays.asList(SLOT_NAMES).indexOf(g.get("slot").getAsString());
            if (slot < 0) continue;
            Item item = BuiltInRegistries.ITEM.getValue(Identifier.parse(g.get("id").getAsString()));
            if (item == Items.AIR) continue;
            gearItems[side][slot] = item;
            ItemStack st = Ui.stack(item);
            if (st == null) continue;
            if (slot < 5 && st.isDamageableItem()) st.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
            int max = g.get("max").getAsInt(), dmg = g.get("damage").getAsInt();
            gearStacks[side][slot] = st;
            gearLeft[side][slot] = max > 0 ? Math.max(0f, (max - dmg) / (float) max) : 1f;
        }
    }

    private void buildItems(@Nullable JsonObject mine, @Nullable JsonObject theirs) {
        double myHp = num(mine, "health", "self"), thHp = num(theirs, "health", "self");
        if (Double.isNaN(thHp)) thHp = num(mine, "health", "opponent");
        if (Double.isNaN(myHp)) myHp = num(theirs, "health", "opponent");
        // Whoever lost the last round ended on 0, whatever the server set their health to afterwards.
        if (!draw) {
            if (won) thHp = 0;
            else myHp = 0;
        }
        if (!Double.isNaN(myHp) || !Double.isNaN(thHp))
            itemRows.add(new ItemRow(null, "Health left", hearts(myHp), hearts(thHp), cmp(myHp, thHp)));
        if (gearKnown[0] && gearKnown[1]) {
            double a = armorLost(0), b = armorLost(1);
            itemRows.add(new ItemRow(Items.DIAMOND_CHESTPLATE, "Armor dura lost", pct(a), pct(b), cmp(b, a)));
            if (!gearStacks[0][4].isEmpty() && gearStacks[0][4].isDamageableItem())
                itemRows.add(new ItemRow(gearStacks[0][4].getItem(), "Weapon dura lost", pct(1 - gearLeft[0][4]), pct(1 - gearLeft[1][4]), 0));
        }
        addCount(Items.TOTEM_OF_UNDYING, "Totems popped", mine, theirs, "totemsPopped", "totemsPopped", -1);
        addCount(Items.GOLDEN_APPLE, "Gapples eaten", mine, theirs, "gapples", "gapples", 0);
        addCount(Items.ENDER_PEARL, "Pearls thrown", mine, theirs, "pearls", "pearls", 0);
        addCount(Items.SPLASH_POTION, "Pots thrown", mine, theirs, "potions", "potions", 0);
        addCount(Items.END_CRYSTAL, "Crystals placed", mine, theirs, "crystals", null, 0);
        addCount(Items.WIND_CHARGE, "Wind charges", mine, theirs, "windCharges", null, 0);
        addCount(Items.EXPERIENCE_BOTTLE, "XP bottles", mine, theirs, "xpBottles", null, 0);
        addCount(Items.COBBLESTONE, "Blocks placed", mine, theirs, "blocksPlaced", null, 0);
        // Shields we disabled = shields the opponent lost.
        double sa = num(theirs, "stats", "shieldsLost"), sb = num(mine, "stats", "shieldsLost");
        if ((!Double.isNaN(sa) && sa > 0) || (!Double.isNaN(sb) && sb > 0))
            itemRows.add(new ItemRow(Items.SHIELD, "Shields disabled", count(sa), count(sb), cmp(sa, sb)));
        while (itemRows.size() > 8) itemRows.remove(itemRows.size() - 1);
    }

    /** Adds a count row if either player has a non-zero value. betterSign: 1 = more is better, -1 = less is better, 0 = neutral. */
    private void addCount(Item icon, String label, @Nullable JsonObject mine, @Nullable JsonObject theirs, String key, String observedKey, int betterSign) {
        double a = num(mine, "stats", key), b = theirs(theirs, mine, key, observedKey);
        if ((Double.isNaN(a) || a == 0) && (Double.isNaN(b) || b == 0)) return;
        int better = betterSign == 0 ? 0 : betterSign * cmp(a, b);
        itemRows.add(new ItemRow(icon, label, count(a), count(b), better));
    }

    private double armorLost(int side) {
        double sum = 0;
        int n = 0;
        for (int i = 0; i < 4; i++) if (!gearStacks[side][i].isEmpty()) { sum += 1 - gearLeft[side][i]; n++; }
        return n == 0 ? Double.NaN : sum / n;
    }

    private static int cmp(double a, double b) {
        if (Double.isNaN(a) || Double.isNaN(b) || a == b) return 0;
        return a > b ? 1 : -1;
    }

    private static String count(double v) { return Double.isNaN(v) ? "-" : String.valueOf(Math.round(v)); }
    private static String pct(double v) { return Double.isNaN(v) ? "-" : Math.round(v * 100) + "%"; }
    private static String hearts(double hp) {
        return Double.isNaN(hp) ? "-" : (hp / 2 == Math.floor(hp / 2) ? String.valueOf((int) (hp / 2)) : String.format("%.1f", hp / 2)) + " \u2764";
    }

    // ------------------------------------------------------------------ layout

    @Override
    protected void init() {
        compact = height < 300;
        wide = width >= 470;
        if (wide && tab == 2) tab = 0;
        int cx = width / 2;
        roundsW = wide ? 140 : 0;
        statsW = wide ? Math.min(320, width - 30 - roundsW) : Math.min(320, width - 20);
        int total = statsW + (wide ? 10 + roundsW : 0);
        blockLeft = cx - total / 2;
        blockRight = blockLeft + total;

        head = compact ? 24 : 32;
        headerH = 18;
        rowH = compact ? 10 : 12;
        float scoreScale = compact ? 2f : 3f;

        // Lay everything out from y = 0, then centre the whole block vertically.
        int ty = compact ? 22 : 30;
        int sy = ty + (compact ? 13 : 20);
        int py = sy + (compact ? 13 : 26);
        int by = py + Math.round(8 * scoreScale) + 4;
        int centerBottom = by + (compact ? 18 : 22);
        int gy = py + head + 4;
        int playersBottom = gy + SLOT;
        int st = Math.max(centerBottom, playersBottom) + (compact ? 12 : 16);
        int rows = Math.max(statRows.size(), Math.max(itemRows.size(), 7));
        int ph = headerH + rowH * rows + 4;
        boolean oneRow = width >= 420;
        int buttonsH = oneRow ? 20 : 42;
        int gapAbove = compact ? 6 : 10;
        int oy = Math.max(0, (height - (st + ph + gapAbove + buttonsH) - 4) / 2);

        titleY = oy + ty;
        subY = oy + sy;
        playersY = oy + py;
        barY = oy + by;
        gearY = oy + gy;
        statsY = oy + st;
        int buttonsTop = Math.min(statsY + ph + gapAbove, height - buttonsH - 4);
        panelH = Math.min(ph, buttonsTop - gapAbove - statsY);

        // Bottom buttons.
        int w = 98, gap = 4;
        int bx = oneRow ? cx - (4 * w + 3 * gap) / 2 : cx - (2 * w + gap) / 2;
        int[][] pos = oneRow
                ? new int[][]{{bx, buttonsTop}, {bx + (w + gap), buttonsTop}, {bx + 2 * (w + gap), buttonsTop}, {bx + 3 * (w + gap), buttonsTop}}
                : new int[][]{{bx, buttonsTop}, {bx + w + gap, buttonsTop}, {bx, buttonsTop + 22}, {bx + w + gap, buttonsTop + 22}};
        addRenderableWidget(new IconButton(pos[0][0], pos[0][1], w, 20, Component.literal("Watch Replay"), Items.ENDER_EYE, 1f,
                b -> minecraft.gui.setScreen(new ReplayViewerScreen(this, match.id))));
        addRenderableWidget(new IconButton(pos[1][0], pos[1][1], w, 20, Component.literal("Full Stats"), Items.WRITABLE_BOOK, 1f,
                b -> Util.getPlatform().openUri(Config.api() + "/#match/" + match.id)));
        addRenderableWidget(new IconButton(pos[2][0], pos[2][1], w, 20, Component.literal("Queue Again"), mode.stack(), 1f,
                b -> { dismissed = true; minecraft.gui.setScreen(new RankedMenuScreen(inWorld() ? null : parent, true)); }))
                .style(com.oceranked.widget.FlatButton.Style.PRIMARY);
        addRenderableWidget(com.oceranked.widget.FlatButton.of(Component.literal("Report"), b -> minecraft.gui.setScreen(new PlayerReportScreen(this, match.opponent.name(), match.id)))
                .dimensions(blockRight - 60, titleY - 11, 52, 14).build());
        addRenderableWidget(new IconButton(pos[3][0], pos[3][1], w, 20, Component.literal(inWorld() ? "Back to Game" : "Main Menu"), Items.OAK_DOOR, 1f,
                b -> onClose()));

        // Tabs in the stats panel header.
        tabButtons.clear();
        List<String> names = new ArrayList<>(List.of("Combat", "Items"));
        if (!wide) names.add("Rounds");
        int[] widths = new int[names.size()];
        int tabsW = 0;
        for (int i = 0; i < names.size(); i++) {
            widths[i] = Ui.width(names.get(i)) + 10;
            tabsW += widths[i] + (i > 0 ? 2 : 0);
        }
        int tx = blockLeft + statsW / 2 - tabsW / 2;
        for (int i = 0; i < names.size(); i++) {
            final int index = i;
            tabButtons.add(addRenderableWidget(com.oceranked.widget.FlatButton.of(Component.literal(names.get(i)), b -> {
                tab = index;
                tabStart = secondsOpen();
                updateTabs();
            }).dimensions(tx, statsY + 1, widths[i], headerH - 2).style(com.oceranked.widget.FlatButton.Style.TAB).build()));
            tx += widths[i] + 2;
        }
        updateTabs();
    }

    private void updateTabs() {
        for (int i = 0; i < tabButtons.size(); i++) tabButtons.get(i).active = i != tab;
    }

    // ------------------------------------------------------------------ drawing

    /** The player closed it themselves (as opposed to the server opening a loading screen over it). */
    public boolean dismissed;
    /** How long it has actually been on screen; the TR animation takes about 2 seconds. */
    public long visibleMs;
    private long lastFrameMs;

    @Override
    public void extractRenderState(GuiGraphicsExtractor ctx, int mouseX, int mouseY, float delta) {
        extractBackground(ctx, mouseX, mouseY, delta); // sets up this screen's fade (the background itself is already drawn)
        long nowMs = Util.getMillis();
        if (lastFrameMs > 0 && nowMs - lastFrameMs < 250) visibleMs += nowMs - lastFrameMs;
        lastFrameMs = nowMs;
        int cx = width / 2;
        float t = secondsOpen();

        if (!victorySound) {
            if (won) Ui.sound(SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, 1f);
            else { Ui.sound(SoundEvents.NOTE_BLOCK_BASS, 0.8f); Ui.sound(SoundEvents.NOTE_BLOCK_BASS, 0.6f); }
            victorySound = true;
        }
        // Header card behind the title, players and score.
        Ui.panel(ctx, blockLeft, titleY - 18, blockRight - blockLeft, statsY - 8 - (titleY - 18));
        com.oceranked.Ui.fill(ctx, blockLeft + 1, titleY - 17, blockRight - 1, titleY - 15, draw ? Ui.GRAY : won ? Ui.GREEN : Ui.RED);

        // VICTORY! pops in.
        float pop = Ui.easeOut(anim(0f, 0.3f));
        if (pop > 0.01f) popBold(ctx, draw ? "Draw" : won ? "Victory" : "Defeat", cx, titleY + (1 - pop) * 4, compact ? 2f : 2.5f,
                Ui.withAlpha(draw ? Ui.WHITE : won ? Ui.GREEN : Ui.RED, pop));
        String sub = mode.name() + "  ·  First to " + match.firstTo + (match.server != null ? "  ·  " + match.server.name() : "")
                + (length.isEmpty() ? "" : "  ·  " + length);
        int vColor = match.confidence.equals("both") ? Ui.GREEN : Ui.GOLD;
        if (compact) {
            Object[] line = {sub + "   ", Ui.GRAY, match.confidence.equals("both") ? "Verified" : verified, vColor};
            Ui.parts(ctx, cx - Ui.partsWidth(line) / 2, subY, line);
        } else {
            Ui.textCentered(ctx, sub, cx, subY, Ui.GRAY);
            Ui.textCentered(ctx, verified, cx, subY + 11, Ui.DARK_GRAY);
        }

        // TR counts after the title lands.
        float count = Ui.easeOut(anim(0.6f, 1.2f));
        int trChange = outcome.trDelta();
        int shownDelta = Math.round(trChange * count);
        boolean plainTr = !held && !match.isTest() && (outcome.event() == Event.TR_CHANGE || outcome.event() == Event.PROMO_STARTED
                || outcome.event() == Event.DEMO_STARTED || outcome.event() == Event.QUALIFY_READY
                || outcome.event() == Event.CHALLENGE_READY);
        if (plainTr && count > 0 && count < 1 && shownDelta != lastOrbStep) {
            lastOrbStep = shownDelta;
            Ui.sound(SoundEvents.EXPERIENCE_ORB_PICKUP, trChange >= 0 ? 0.8f + count * 0.7f : 1.2f - count * 0.5f);
        }
        if (count >= 1 && !eventSound) {
            eventSound = true;
            switch (outcome.event()) {
                case PROMOTED -> { Ui.sound(SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, 1.2f); Ui.sound(SoundEvents.PLAYER_LEVELUP, 1f); }
                case PROMO_STARTED, QUALIFY_READY, CHALLENGE_READY, DEMO_SURVIVED, PLACED -> Ui.sound(SoundEvents.PLAYER_LEVELUP, 1.4f);
                case DEMOTED, PROMO_FAILED -> Ui.sound(SoundEvents.ITEM_BREAK, 0.8f);
                case DEMO_STARTED -> Ui.sound(SoundEvents.NOTE_BLOCK_BASS, 0.5f);
                default -> { if (won) Ui.sound(SoundEvents.NOTE_BLOCK_PLING, 1.6f); }
            }
        }

        // Players.
        int rowLeft = blockLeft + 8;
        int rowRight = blockRight - 8;
        int line = compact ? 9 : 10;
        int y = playersY;
        Ui.ownHead(ctx, rowLeft, y, head);
        int tx = rowLeft + head + 6;
        Ui.text(ctx, match.self.name(), tx, y + 1, Ui.WHITE);
        boolean strikeRow = !held && !match.isTest() && outcome.event() == Event.STRIKE && outcome.after().rank == outcome.before().rank
                && outcome.before().rank != TrSystem.HT1;
        if (plainTr || strikeRow) {
            int from = strikeRow ? outcome.before().strike : outcome.before().tr;
            int ex = Ui.parts(ctx, tx, y + 1 + line, from + " → ", Ui.GRAY, (from + shownDelta) + (strikeRow ? " strike" : " TR"), Ui.WHITE);
            if (count > 0) {
                String d = trChange == 0 ? "±0" : (trChange > 0 ? "+" : "") + shownDelta;
                float p = Ui.easeOutBack(anim(0.6f, 0.3f));
                Ui.popText(ctx, d, ex + 4 + Ui.width(d) / 2f, y + 1 + line + 4, Math.max(0.01f, p), trChange > 0 ? Ui.GREEN : trChange < 0 ? Ui.RED : Ui.GRAY);
            }
        } else {
            Ui.text(ctx, seriesShort(), tx, y + 1 + line, seriesColor());
        }
        if (!compact) {
            TrSystem.State shown = count >= 1 ? outcome.after() : outcome.before();
            int bw = Ui.tierBadge(ctx, shown.rankName(), tx, y + 2 * line - 1);
            Ui.text(ctx, match.self.wins() + "W " + match.self.losses() + "L", tx + bw + 3, y + 1 + 2 * line, Ui.GRAY);
        }
        Ui.playerHead(ctx, match.opponent.uuid(), rowRight - head, y, head);
        int rx = rowRight - head - 6;
        Ui.textRight(ctx, match.opponent.name(), rx, y + 1, Ui.WHITE);
        int theirDelta = Math.round(theirOutcome.trDelta() * count);
        boolean theirStrike = theirOutcome.event() == Event.STRIKE && theirOutcome.after().rank == theirOutcome.before().rank
                && theirOutcome.before().rank != TrSystem.HT1 && !match.isTest() && !held;
        boolean theirPlain = theirStrike || (theirOutcome.event() == Event.TR_CHANGE && theirOutcome.before().placed && !theirOutcome.before().high() && !match.isTest() && !held);
        int theirFrom = theirStrike ? theirOutcome.before().strike : theirOutcome.before().tr;
        Object[] theirTr = theirPlain ? new Object[]{theirFrom + " → ", Ui.GRAY, (theirFrom + theirDelta) + (theirStrike ? " strike " : " TR "), Ui.WHITE,
                theirOutcome.trDelta() == 0 ? "±0" : (theirDelta >= 0 ? "+" : "") + theirDelta, theirOutcome.trDelta() > 0 ? Ui.GREEN : theirOutcome.trDelta() < 0 ? Ui.RED : Ui.GRAY}
                : new Object[]{(count >= 1 ? theirOutcome.after() : theirOutcome.before()).shortStatus(), Ui.GRAY};
        Ui.parts(ctx, rx - Ui.partsWidth(theirTr), y + 1 + line, theirTr);
        if (!compact) {
            String r = match.opponent.wins() + "W " + match.opponent.losses() + "L";
            String oppTier = (count >= 1 ? theirOutcome.after() : theirOutcome.before()).rankName();
            Ui.textRight(ctx, r, rx, y + 1 + 2 * line, Ui.GRAY);
            Ui.tierBadge(ctx, oppTier, rx - Ui.width(r) - 3 - Ui.tierBadgeWidth(oppTier), y + 2 * line - 1);
        }

        // Gear rows: durability drains from full to the final value reported by each client.
        float wear = Ui.easeOut(anim(0.9f, 1.1f));
        List<FormattedCharSequence> tooltip = null;
        List<FormattedCharSequence> tip = drawGear(ctx, rowLeft, gearY, 0, wear, mouseX, mouseY);
        if (tip != null) tooltip = tip;
        tip = drawGear(ctx, rowRight - GEAR_SLOTS * SLOT, gearY, 1, wear, mouseX, mouseY);
        if (tip != null) tooltip = tip;

        // Score, then the TR bar and what happened.
        drawScore(ctx, cx, playersY, compact ? 2f : 3f);
        drawTrBar(ctx, cx, barY, count);

        // Stats panel.
        int sx = blockLeft;
        Ui.panel(ctx, sx, statsY, statsW, panelH);
        ctx.enableScissor(sx, statsY, sx + statsW, statsY + panelH);
        int lx = sx + 36, rxv = sx + statsW - 36, mid = sx + statsW / 2;
        if (tab != 2) {
            Ui.textCentered(ctx, "You", lx, statsY + 5, Ui.WHITE);
            Ui.textCentered(ctx, match.opponent.name(), rxv, statsY + 5, Ui.WHITE);
            Ui.divider(ctx, sx + 1, statsY + headerH - 1, statsW - 2);
        }
        int ry = statsY + headerH + 2;
        if (tab == 0) drawCombatRows(ctx, sx, ry, lx, rxv, mid);
        else if (tab == 1) drawItemRows(ctx, sx, ry, lx, rxv, mid);
        else drawRounds(ctx, sx + 6, ry, sx + statsW - 6, statsY + panelH - 2);
        ctx.disableScissor();

        // Rounds panel on the right (wide windows only).
        if (wide) {
            int rx0 = blockRight - roundsW;
            Ui.panel(ctx, rx0, statsY, roundsW, panelH);
            ctx.enableScissor(rx0, statsY, rx0 + roundsW, statsY + panelH);
            Ui.label(ctx, "Rounds", rx0 + 6, statsY + 5);
            Ui.divider(ctx, rx0 + 1, statsY + headerH - 1, roundsW - 2);
            drawRounds(ctx, rx0 + 6, statsY + headerH + 2, rx0 + roundsW - 6, statsY + panelH - 2);
            ctx.disableScissor();
        }

        super.extractRenderState(ctx, mouseX, mouseY, delta);
        if (tooltip != null) ctx.setTooltipForNextFrame(tooltip, mouseX, mouseY);
    }

    /** Draws one player's six gear slots; returns tooltip lines if the mouse is over a slot. */
    @Nullable
    private List<FormattedCharSequence> drawGear(GuiGraphicsExtractor ctx, int x, int y, int side, float wear, int mouseX, int mouseY) {
        float[] left = gearLeft[side];
        List<FormattedCharSequence> tooltip = null;
        for (int i = 0; i < GEAR_SLOTS; i++) {
            int sx = x + i * SLOT;
            slot(ctx, sx, y);
            ItemStack st = gearStacks[side][i];
            if (st.isEmpty() && gearItems[side][i] != null) {
                Ui.item(ctx, null, gearItems[side][i], sx + 1, y + 1); // no stacks yet (26.x menu): plain icon
                continue;
            }
            if (st.isEmpty()) {
                if (i == 5) ctx.blitSprite(RenderPipelines.GUI_TEXTURED, EMPTY_OFFHAND, sx + 1, y + 1, 16, 16);
                continue;
            }
            int max = st.getMaxDamage();
            if (st.isDamageableItem()) st.setDamageValue(Math.round(max * (1 - left[i]) * wear));
            ctx.item(st, sx + 1, y + 1);
            ctx.itemDecorations(Ui.font(), st, sx + 1, y + 1);
            if (mouseX >= sx && mouseX < sx + SLOT && mouseY >= y && mouseY < y + SLOT) {
                com.oceranked.Ui.fill(ctx, sx + 1, y + 1, sx + SLOT - 1, y + SLOT - 1, 0x40FFFFFF);
                tooltip = gearTooltip(st, side, i);
            }
        }
        return tooltip;
    }

    private List<FormattedCharSequence> gearTooltip(ItemStack st, int side, int slotIndex) {
        List<Component> lines = new ArrayList<>();
        lines.add(st.getHoverName().copy().withStyle(ChatFormatting.WHITE));
        if (st.isDamageableItem()) {
            int max = st.getMaxDamage();
            float left = gearLeft[side][slotIndex];
            int remaining = Math.round(max * left);
            int usedPct = Math.round((1 - left) * 100);
            lines.add(Component.literal("Durability: " + remaining + " / " + max).withStyle(ChatFormatting.GRAY));
            lines.add(Component.literal("Used this match: " + usedPct + "%").withStyle(usedPct >= 30 ? ChatFormatting.RED : ChatFormatting.YELLOW));
        } else {
            lines.add(Component.literal(slotIndex == 5 ? "Off hand at the end of the match" : "No durability").withStyle(ChatFormatting.GRAY));
        }
        lines.add(Component.literal(side == 0 ? "Reported by your client" : "Reported by " + match.opponent.name() + "'s client")
                .withStyle(ChatFormatting.DARK_GRAY));
        List<FormattedCharSequence> out = new ArrayList<>();
        for (Component l : lines) out.add(l.getVisualOrderText());
        return out;
    }

    /** Inventory-style slot. */
    private static void slot(GuiGraphicsExtractor ctx, int x, int y) {
        com.oceranked.Ui.fill(ctx, x, y, x + SLOT, y + SLOT, Ui.SURFACE_2);
        Ui.outline(ctx, x, y, SLOT, SLOT, Ui.BORDER);
    }

    private void drawCombatRows(GuiGraphicsExtractor ctx, int sx, int ry, int lx, int rxv, int mid) {
        for (int i = 0; i < statRows.size(); i++) {
            float reveal = Ui.easeOut(anim(tabStart + i * 0.09f, 0.25f));
            if (reveal <= 0) break;
            StatRow row = statRows.get(i);
            int off = Math.round((1 - reveal) * -18);
            if (i % 2 == 1) com.oceranked.Ui.fill(ctx, sx + 1, ry - 2, sx + statsW - 1, ry + rowH - 2, Ui.withAlpha(0x0AFFFFFF, reveal));
            boolean youBetter = !row.neutral() && row.you() > row.them();
            boolean themBetter = !row.neutral() && row.them() > row.you();
            Ui.textCentered(ctx, row.fmt(row.you()), lx + off, ry, Ui.withAlpha(youBetter ? Ui.AQUA : Ui.WHITE, reveal));
            Ui.textCentered(ctx, row.label(), mid, ry, Ui.withAlpha(Ui.GRAY, reveal));
            Ui.textCentered(ctx, row.fmt(row.them()), rxv - off, ry, Ui.withAlpha(themBetter ? Ui.GOLD : Ui.WHITE, reveal));
            ry += rowH;
        }
    }

    private void drawItemRows(GuiGraphicsExtractor ctx, int sx, int ry, int lx, int rxv, int mid) {
        for (int i = 0; i < itemRows.size(); i++) {
            float reveal = Ui.easeOut(anim(tabStart + i * 0.09f, 0.25f));
            if (reveal <= 0) break;
            ItemRow row = itemRows.get(i);
            int off = Math.round((1 - reveal) * -18);
            if (i % 2 == 1) com.oceranked.Ui.fill(ctx, sx + 1, ry - 2, sx + statsW - 1, ry + rowH - 2, Ui.withAlpha(0x0AFFFFFF, reveal));
            int labelW = Ui.width(row.label());
            int iconSpace = row.icon() != null ? 12 : 0;
            int labelX = mid - (labelW + iconSpace) / 2;
            if (row.icon() != null) {
                float s = compact ? 0.5f : 0.625f;
                ctx.pose().pushMatrix();
                ctx.pose().translate(labelX, ry - (compact ? 0 : 1));
                ctx.pose().scale(s, s);
                Ui.item(ctx, row.icon(), 0, 0);
                ctx.pose().popMatrix();
            }
            Ui.text(ctx, row.label(), labelX + iconSpace, ry, Ui.withAlpha(Ui.GRAY, reveal));
            int youColor = row.label().startsWith("Health") ? Ui.RED : row.better() > 0 ? Ui.AQUA : Ui.WHITE;
            int themColor = row.label().startsWith("Health") ? Ui.RED : row.better() < 0 ? Ui.GOLD : Ui.WHITE;
            Ui.textCentered(ctx, row.you(), lx + off, ry, Ui.withAlpha(youColor, reveal));
            Ui.textCentered(ctx, row.them(), rxv - off, ry, Ui.withAlpha(themColor, reveal));
            ry += rowH;
        }
    }

    /** Round list that always fits the panel: extra columns for long matches, "best moment" only if there's room. */
    private void drawRounds(GuiGraphicsExtractor ctx, int x, int y, int right, int bottom) {
        if (rounds.isEmpty()) { Ui.text(ctx, "Not recorded", x, y, Ui.DARK_GRAY); return; }
        int best = bestMoment.isEmpty() ? 0 : 34;
        int fit = Math.max(1, (bottom - y) / rowH);
        boolean showBest = best > 0 && rounds.size() <= (bottom - y - best) / rowH;
        int perCol = showBest ? Math.max(1, (bottom - y - best) / rowH) : fit;
        int cols = Math.max(1, (rounds.size() + perCol - 1) / perCol);
        perCol = (rounds.size() + cols - 1) / cols;
        int colW = (right - x + 8) / cols;
        boolean shortLabel = colW < 92;
        for (int i = 0; i < rounds.size(); i++) {
            Round r = rounds.get(i);
            int cx = x + (i / perCol) * colW, cy = y + (i % perCol) * rowH;
            int cr = cx + colW - (cols > 1 ? 10 : 0);
            if (cols == 1) cr = right;
            Ui.formGuide(ctx, r.won() ? "W" : "L", cx, cy - 1);
            Ui.text(ctx, (shortLabel ? "R" : "Round ") + (i + 1), cx + 13, cy, Ui.WHITE);
            Ui.textRight(ctx, r.time(), cr, cy, Ui.GRAY);
        }
        if (!showBest) return;
        int by = y + perCol * rowH + 4;
        Ui.text(ctx, "Best moment", x, by, Ui.YELLOW);
        Ui.text(ctx, bestMoment, x, by + 10, Ui.WHITE);
        Ui.text(ctx, "Watch it in the replay", x, by + 20, Ui.GRAY);
    }

    /** TR bar under the score: animates the change, or shows series progress / promotion / demotion. */
    private void drawTrBar(GuiGraphicsExtractor ctx, int cx, int y, float count) {
        TrSystem.State before = outcome.before(), after = outcome.after();
        Event e = outcome.event();
        int textY = y + 8;
        if (held) {
            Ui.trBar(ctx, cx - 91, y, 182, before.tr / 100f, TrSystem.Series.NONE);
            Ui.textCentered(ctx, compact ? "TR on hold for staff" : "TR on hold: staff are checking this match", cx, textY, Ui.GOLD);
            return;
        }
        switch (e) {
            case TEST_FIGHT -> {
                Ui.trBar(ctx, cx - 91, y, 182, before.high() ? 1 : before.tr / 100f, TrSystem.Series.NONE);
                Ui.textCentered(ctx, compact ? "Test fight · see #high-results" : "High tier test fight · progress in #high-results", cx, textY, Ui.GOLD);
            }
            case PLACEMENT -> {
                Ui.trBar(ctx, cx - 91, y, 182, after.games / (float) TrSystem.PLACEMENT_GAMES * Math.max(count, 0.01f), TrSystem.Series.NONE);
                Ui.textCentered(ctx, "Placement " + after.games + "/" + TrSystem.PLACEMENT_GAMES, cx, textY, Ui.AQUA);
            }
            case PLACED -> {
                Ui.trBar(ctx, cx - 91, y, 182, after.tr / 100f * count, TrSystem.Series.NONE);
                if (count >= 1) {
                    float p = Ui.easeOutBack(anim(1.8f, 0.35f));
                    Ui.popText(ctx, "Placed in " + after.rankName() + "!", cx, textY + 4, Math.max(0.01f, p * (compact ? 1f : 1.2f)), Ui.GOLD);
                }
            }
            case STRIKE -> {
                int from = Math.max(0, before.strike), to = after.high() ? Math.max(0, after.strike) : 0;
                Ui.trBar(ctx, cx - 91, y, 182, Math.min(1f, (from + (to - from) * count) / 40f), after.rank < before.rank ? TrSystem.Series.DEMOTION : TrSystem.Series.NONE);
                String d = (outcome.trDelta() >= 0 ? "+" : "") + outcome.trDelta();
                String txt = after.rank < before.rank ? "Strike below 0 · demoted to " + after.rankName()
                        : before.rank == TrSystem.HT1 ? "HT1 · ranked games don't change it" : "Strike " + d + " · now " + after.strike;
                if (count >= 1 || after.rank == before.rank) Ui.textCentered(ctx, txt, cx, textY, after.rank < before.rank ? Ui.RED : won ? Ui.GREEN : Ui.RED);
            }
            case PROMOTED -> {
                Ui.trBar(ctx, cx - 91, y, 182, count, TrSystem.Series.NONE);
                if (count >= 1) {
                    float p = Ui.easeOutBack(anim(1.8f, 0.35f));
                    float pulse = 1f + 0.06f * (float) Math.sin(secondsOpen() * 6f);
                    Ui.popText(ctx, "PROMOTED to " + after.rankName() + "!", cx, textY + 4, Math.max(0.01f, p * pulse * (compact ? 1f : 1.25f)), Ui.GOLD);
                }
            }
            case DEMOTED -> {
                Ui.trBar(ctx, cx - 91, y, 182, 0, TrSystem.Series.DEMOTION);
                if (count >= 1) Ui.textCentered(ctx, "Demoted to " + after.rankName() + " · " + after.tr + " TR", cx, textY, Ui.RED);
            }
            case PROMO_WIN, DEMO_PROGRESS -> {
                Ui.trBar(ctx, cx - 91, y, 182, 1, before.series);
                TrSystem.State shown = count >= 1 ? after : before;
                int pw = Ui.seriesPips(ctx, cx - 16, textY, shown);
                Ui.textRight(ctx, e == Event.PROMO_WIN ? "Promotion" : "Demotion", cx - 20, textY + 1,
                        e == Event.PROMO_WIN ? Ui.GOLD : Ui.RED);
                Ui.text(ctx, e == Event.PROMO_WIN ? (TrSystem.PROMOTION_WINS - after.seriesWins) + " to go" : "best of 3",
                        cx - 16 + pw + 4, textY + 1, Ui.GRAY);
            }
            case PROMO_FAILED -> {
                Ui.trBar(ctx, cx - 91, y, 182, 1 - 0.2f * count, TrSystem.Series.NONE);
                Ui.textCentered(ctx, "Promotion failed · back to " + after.tr + " TR", cx, textY, Ui.RED);
            }
            case DEMO_SURVIVED -> {
                Ui.trBar(ctx, cx - 91, y, 182, 0.2f * count, TrSystem.Series.NONE);
                Ui.textCentered(ctx, compact ? "Survived · " + after.tr + " TR" : "Survived demotion · back to " + after.tr + " TR", cx, textY, Ui.GREEN);
            }
            default -> { // ordinary TR change, possibly unlocking a series
                float from = before.tr / 100f, to = after.tr / 100f;
                boolean full = count >= 1 && after.series != TrSystem.Series.NONE;
                Ui.trBar(ctx, cx - 91, y, 182, from + (to - from) * count, full ? after.series : TrSystem.Series.NONE);
                String why;
                if (e == Event.PROMO_STARTED) why = compact ? "Promotion series!" : "100 TR! Promotion series unlocked";
                else if (e == Event.QUALIFY_READY) why = compact ? "High tier test unlocked!" : "100 TR! Request your high tier test";
                else if (e == Event.CHALLENGE_READY) why = compact ? "HT1 challenge unlocked!" : "100 TR! HT1 challenge unlocked";
                else if (e == Event.DEMO_STARTED) why = compact ? "Demotion series next" : "0 TR · demotion series next";
                else why = reasonText();
                int c = e == Event.DEMO_STARTED ? Ui.RED : e == Event.TR_CHANGE ? (won ? Ui.GREEN : Ui.RED) : Ui.GOLD;
                if (count >= 1 || e == Event.TR_CHANGE) Ui.textCentered(ctx, why, cx, textY, c);
            }
        }
    }

    /** Why the TR change was bigger or smaller than the baseline. */
    private String reasonText() {
        float m = outcome.multiplier();
        if (outcome.trDelta() == 0 && !won) return compact ? "±0 TR" : "±0 TR · you can't drop below 0 at " + outcome.before().rankName();
        String base = (outcome.trDelta() >= 0 ? "+" : "") + outcome.trDelta() + " TR";
        if (compact || Math.abs(m - 1f) < 0.001f) return base;
        // The server's multiplier: score margin, catching up to your real level, and early-game speed.
        return base + String.format(" · x%.2f", m);
    }

    private String seriesShort() {
        TrSystem.State a = outcome.after();
        return switch (outcome.event()) {
            case PROMOTED -> outcome.before().rankName() + " → " + a.rankName();
            case DEMOTED -> outcome.before().rankName() + " → " + a.rankName();
            case PROMO_FAILED -> "Promotion failed";
            case DEMO_SURVIVED -> "Kept " + a.rankName();
            case PLACED -> "Placed in " + a.rankName();
            default -> a.shortStatus();
        };
    }

    private int seriesColor() {
        return switch (outcome.event()) {
            case PROMOTED, DEMO_SURVIVED -> Ui.GOLD;
            case DEMOTED, PROMO_FAILED -> Ui.RED;
            case PLACEMENT -> Ui.AQUA;
            case TEST_FIGHT -> Ui.GOLD;
            default -> outcome.after().series == TrSystem.Series.DEMOTION ? Ui.RED : Ui.GOLD;
        };
    }

    private void drawScore(GuiGraphicsExtractor ctx, int cx, int y, float s) {
        String a = String.valueOf(myScore), dash = " - ", b = String.valueOf(theirScore);
        float total = (Ui.width(a) + Ui.width(dash) + Ui.width(b)) * s;
        float x = cx - total / 2f;
        Ui.bigTextBold(ctx, a, x, y, s, selfScoreColor());
        x += Ui.width(a) * s;
        Ui.bigText(ctx, dash, x, y, s, Ui.DARK_GRAY);
        x += Ui.width(dash) * s;
        Ui.bigTextBold(ctx, b, x, y, s, oppScoreColor());
    }

    private static void popBold(GuiGraphicsExtractor ctx, String s, float cx, float cy, float scale, int color) {
        Ui.bigTextBold(ctx, s, cx - Ui.widthBold(s) * scale / 2f, cy - 4 * scale, scale, color);
    }

    private int selfScoreColor() {
        return won ? Ui.WHITE : Ui.GRAY;
    }

    private int oppScoreColor() {
        return won || draw ? Ui.GRAY : Ui.WHITE;
    }

    @Override
    public void onClose() {
        dismissed = true;
        minecraft.gui.setScreen(inWorld() ? parent : new RankedMenuScreen(parent));
    }

    @Override
    protected Screen backScreen() {
        return parent;
    }
}
