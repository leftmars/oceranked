/*
 * OCE Ranked, created by uumarlow.
 * Copyright (c) 2026 uumarlow. All rights reserved. See LICENSE.
 */
package com.oceranked;

import net.minecraft.client.MinecraftClient;
import net.minecraft.item.Item;
import net.minecraft.item.Items;

import java.util.List;

/**
 * Example data for the concept build. In the real mod this would come from the OCERANKED backend.
 * Every name and number here is made up (except your own username and skin).
 */
public final class DemoData {
    private DemoData() {}

    /** One gamemode's rank, TR and series state (changes as you simulate matches this session). */
    public static final class ModeStat extends TrSystem.State {
        private final String mode;
        private final Item icon;

        ModeStat(String mode, Item icon, String rank, int tr) {
            super(rank, tr);
            this.mode = mode;
            this.icon = icon;
        }

        ModeStat withSeries(TrSystem.Series series, int wins, int losses) {
            this.series = series;
            this.seriesWins = wins;
            this.seriesLosses = losses;
            return this;
        }

        public String mode() { return mode; }
        public Item icon() { return icon; }
        public String tier() { return rankName(); }
    }

    public static final List<ModeStat> MODES = List.of(
            new ModeStat("Sword", Items.DIAMOND_SWORD, "HT3", 76),
            new ModeStat("Axe", Items.DIAMOND_AXE, "LT2", 42),
            new ModeStat("Mace", Items.MACE, "HT2", 23),
            new ModeStat("Crystal", Items.END_CRYSTAL, "MT3", 91),
            new ModeStat("Pot", Items.SPLASH_POTION, "LT4", 100).withSeries(TrSystem.Series.PROMOTION, 1, 0),
            new ModeStat("UHC", Items.GOLDEN_APPLE, "LT3", 15));

    public record Leader(String name, String head, String tier, int tr) {}

    public static final List<Leader> TOP_10 = List.of(
            new Leader("TideBreaker", "a", "HT1", 100),
            new Leader("Saltwater", "b", "LT1", 88),
            new Leader("Coralfang", "c", "LT1", 40),
            new Leader("Kelpwalker", "opp", "HT2", 61),
            new Leader("Riptide_", "a", "HT2", 12),
            new Leader("Undertow", "b", "LT2", 77),
            new Leader("Bluebottle", "c", "LT2", 90),
            new Leader("Shoalz", "opp", "HT3", 98),
            new Leader("Driftwood", "a", "HT3", 80),
            new Leader("Brinewolf", "b", "HT3", 77));

    public record News(String title, String body) {}

    public static final List<News> NEWS = List.of(
            new News("Concept build 0.2", "New main menu, match found and results screens. Everything here is example data."),
            new News("Weekend Cup", "Sword, first to 3. Saturday 7pm AEDT. Sign up in Discord."),
            new News("Mace queue open", "Mace ranked is live for testing. Placements reset."),
            new News("Server pool", "PvP Club and PvPHQ are approved venues. More coming."));

    /** Yellow tilted lines next to the logo, like vanilla's splash text. */
    public static final List<String> SPLASHES = List.of(
            "First to 3!", "OCE's finest!", "W-tap or get tapped!", "Low ping edition!",
            "Kelp not included!", "Now 100% wetter!", "Touch grass, then sand!", "GG no re... jk, re!");

    /** trChange is null for promotion/demotion matches (they don't move TR); label describes those. */
    public record Recent(boolean win, String opponent, String score, String mode, String change) {}

    /** Newest first. Simulated matches are added to the top. */
    public static final java.util.ArrayList<Recent> RECENT = new java.util.ArrayList<>(List.of(
            new Recent(true, "Kelpwalker", "3-1", "Sword", "+8"),
            new Recent(true, "Coralfang", "3-2", "Sword", "+9"),
            new Recent(false, "Saltwater", "1-3", "Sword", "-7")));

    public static int WINS = 128, LOSSES = 74, STREAK = 4;
    public static final int OCE_RANK = 12, PING = 24;
    public static final int QUEUE_SIZE = 37, ONLINE = 412, FRIENDS_ONLINE = 3, INBOX = 2;
    public static final String QUEUE_WAIT = "0:45";
    /** Your last 5 results, newest first (simulated matches push in at the front). */
    public static final String LAST_5 = "WWLWW";

    public static String form() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < Math.min(5, RECENT.size()); i++) sb.append(RECENT.get(i).win() ? 'W' : 'L');
        // The three example matches are the newest part of LAST_5; anything older comes from it.
        String older = LAST_5.substring(Math.min(3, LAST_5.length()));
        return (sb + older).substring(0, Math.min(5, sb.length() + older.length()));
    }

    public record Server(String name, int ping, Item icon) {}

    public static final List<Server> SERVERS = List.of(
            new Server("PvP Club", 190, Items.IRON_SWORD),
            new Server("PvPHQ", 31, Items.NETHERITE_SWORD));

    public static final List<String> SERVER_POOLS = List.of("PvP Club, PvPHQ", "PvPHQ only", "PvP Club only", "Any server");

    public static final String OPPONENT = "Kelpwalker";
    public static final String OPPONENT_HEAD = "opp";
    public static final String OPPONENT_TIER = "HT2";

    /** Matchmaking pairs you with someone near your rank: the example opponent is one rank above you in each mode. */
    public static String opponentTier(TrSystem.State you) {
        return TrSystem.RANKS.get(Math.min(TrSystem.RANKS.size() - 1, you.rank + 1));
    }
    public static final int OPPONENT_TR = 61;
    public static final int OPPONENT_RANK = 4;
    public static final String OPPONENT_LAST_5 = "WLWWL";
    public static final int OPPONENT_WINS = 211, OPPONENT_LOSSES = 140;

    /** label, your value, their value; neutral rows (like reach) get no "better" highlight. */
    public record StatRow(String label, double you, double them, String format, boolean neutral) {
        public StatRow(String label, double you, double them, String format) { this(label, you, them, format, false); }
        public String fmt(double v) { return String.format(format, v); }
    }

    public static final List<StatRow> RESULT_STATS = List.of(
            new StatRow("Hits landed", 64, 51, "%.0f"),
            new StatRow("Accuracy", 71, 62, "%.0f%%"),
            new StatRow("Longest combo", 7, 4, "%.0f"),
            new StatRow("Crits", 22, 18, "%.0f"),
            new StatRow("Damage dealt", 98, 83, "%.0f"),
            new StatRow("W-taps", 31, 20, "%.0f"),
            new StatRow("Avg CPS", 7.8, 8.4, "%.1f"),
            new StatRow("Avg reach", 2.84, 2.91, "%.2f", true));

    public record Round(boolean won, String time) {}

    public static final List<Round> ROUNDS = List.of(
            new Round(true, "0:58"), new Round(false, "1:20"), new Round(true, "0:49"), new Round(true, "1:05"));

    public static final String MATCH_LENGTH = "4:12";

    // ---------------------------------------------------------------- gear and items (results screen)

    /** Six slots: helmet, chestplate, leggings, boots, main hand, off hand (null = empty).
     *  you/them = durability left at the end of the match (0..1), as reported by each player's own client. */
    public record GearSet(List<Item> slots, float[] you, float[] them) {}

    private static final float[] YOU_LEFT = {0.82f, 0.63f, 0.71f, 0.86f, 0.91f, 0.58f};
    private static final float[] THEM_LEFT = {0.58f, 0.37f, 0.49f, 0.69f, 0.87f, 0.33f};

    public static GearSet gear(ModeStat m) {
        List<Item> diamond = List.of(Items.DIAMOND_HELMET, Items.DIAMOND_CHESTPLATE, Items.DIAMOND_LEGGINGS, Items.DIAMOND_BOOTS);
        List<Item> netherite = List.of(Items.NETHERITE_HELMET, Items.NETHERITE_CHESTPLATE, Items.NETHERITE_LEGGINGS, Items.NETHERITE_BOOTS);
        List<Item> armor = switch (m.mode()) {
            case "Mace", "Crystal" -> netherite;
            default -> diamond;
        };
        Item main = switch (m.mode()) {
            case "Axe" -> Items.DIAMOND_AXE;
            case "Mace" -> Items.MACE;
            case "Crystal" -> Items.NETHERITE_SWORD;
            default -> Items.DIAMOND_SWORD;
        };
        Item off = switch (m.mode()) {
            case "Axe", "UHC" -> Items.SHIELD;
            case "Mace", "Crystal" -> Items.TOTEM_OF_UNDYING;
            default -> null;
        };
        java.util.ArrayList<Item> slots = new java.util.ArrayList<>(armor);
        slots.add(main);
        slots.add(off);
        return new GearSet(java.util.Collections.unmodifiableList(slots), YOU_LEFT, THEM_LEFT);
    }

    /** better: 1 = your number is better, -1 = theirs is, 0 = no highlight. icon may be null. */
    public record ItemRow(Item icon, String label, String you, String them, int better) {}

    public static List<ItemRow> itemRows(ModeStat m) {
        float youArmor = 1 - (YOU_LEFT[0] + YOU_LEFT[1] + YOU_LEFT[2] + YOU_LEFT[3]) / 4f;
        float themArmor = 1 - (THEM_LEFT[0] + THEM_LEFT[1] + THEM_LEFT[2] + THEM_LEFT[3]) / 4f;
        GearSet g = gear(m);
        java.util.ArrayList<ItemRow> rows = new java.util.ArrayList<>();
        rows.add(new ItemRow(null, "Health left", "6.5 \u2764", "0 \u2764", 1));
        rows.add(new ItemRow(g.slots().get(1), "Armor dura lost", pct(youArmor), pct(themArmor), 1));
        rows.add(new ItemRow(g.slots().get(4), "Weapon dura lost", pct(1 - YOU_LEFT[4]), pct(1 - THEM_LEFT[4]), 1));
        switch (m.mode()) {
            case "Axe" -> {
                rows.add(new ItemRow(Items.SHIELD, "Shields disabled", "5", "3", 1));
                rows.add(new ItemRow(Items.SHIELD, "Hits blocked", "14", "9", 1));
            }
            case "Mace" -> {
                rows.add(new ItemRow(Items.WIND_CHARGE, "Wind charges", "12", "9", 0));
                rows.add(new ItemRow(Items.ENDER_PEARL, "Pearls thrown", "4", "5", 0));
                rows.add(new ItemRow(Items.GOLDEN_APPLE, "Gapples eaten", "2", "3", 0));
                rows.add(new ItemRow(Items.TOTEM_OF_UNDYING, "Totems popped", "1", "2", 1));
            }
            case "Crystal" -> {
                rows.add(new ItemRow(Items.END_CRYSTAL, "Crystals placed", "86", "71", 0));
                rows.add(new ItemRow(Items.TOTEM_OF_UNDYING, "Totems popped", "2", "3", 1));
                rows.add(new ItemRow(Items.GOLDEN_APPLE, "Gapples eaten", "3", "4", 0));
                rows.add(new ItemRow(Items.ENDER_PEARL, "Pearls thrown", "6", "5", 0));
                rows.add(new ItemRow(Items.EXPERIENCE_BOTTLE, "XP bottles", "40", "52", 0));
            }
            case "Pot" -> {
                rows.add(new ItemRow(Items.SPLASH_POTION, "Pots thrown", "14", "16", 0));
                rows.add(new ItemRow(Items.SPLASH_POTION, "Pot accuracy", "93%", "81%", 1));
                rows.add(new ItemRow(Items.ENDER_PEARL, "Pearls thrown", "3", "4", 0));
            }
            case "UHC" -> {
                rows.add(new ItemRow(Items.GOLDEN_APPLE, "Gapples eaten", "3", "2", 0));
                rows.add(new ItemRow(Items.WATER_BUCKET, "Water buckets", "6", "4", 0));
                rows.add(new ItemRow(Items.COBBLESTONE, "Blocks placed", "42", "30", 0));
            }
            default -> {
                rows.add(new ItemRow(Items.IRON_CHESTPLATE, "Dmg blocked", "61", "48", 1));
                rows.add(new ItemRow(Items.NETHERITE_SWORD, "Biggest hit", "3.5 \u2764", "3 \u2764", 1));
                rows.add(new ItemRow(Items.COOKED_BEEF, "Food eaten", "3", "5", 0));
                rows.add(new ItemRow(Items.BREAD, "Hunger left", "17/20", "12/20", 1));
            }
        }
        return rows;
    }

    private static String pct(float f) {
        return Math.round(f * 100) + "%";
    }

    /** Your real Minecraft username, so the screens feel like yours. */
    public static String playerName() {
        return MinecraftClient.getInstance().getSession().getUsername();
    }
}
