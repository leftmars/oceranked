/*
 * OCE Ranked, created by uumarlow.
 * Copyright (c) 2026 uumarlow. All rights reserved. See LICENSE.
 */
package com.oceranked;

import java.util.List;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;

/** The ranked gamemodes (same ids and order as the website and backend). Rounds come from the backend per match. */
public record ModeInfo(String id, String name, Item icon) {
    public static final List<ModeInfo> ALL = List.of(
            new ModeInfo("sword", "Sword", Items.DIAMOND_SWORD),
            new ModeInfo("axe", "Axe", Items.DIAMOND_AXE),
            new ModeInfo("mace", "Mace", Items.MACE),
            new ModeInfo("crystal", "Crystal", Items.END_CRYSTAL),
            new ModeInfo("uhc", "UHC", Items.LAVA_BUCKET),
            new ModeInfo("smp", "SMP", Items.ENDER_PEARL),
            new ModeInfo("nethpot", "Neth Pot", Items.NETHERITE_CHESTPLATE),
            new ModeInfo("diapot", "Dia Pot", Items.SPLASH_POTION),
            new ModeInfo("cart", "Cart", Items.TNT_MINECART),
            new ModeInfo("spear", "Spear", Items.DIAMOND_SPEAR),
            new ModeInfo("dsmp", "Dia SMP", Items.CHORUS_FRUIT),
            new ModeInfo("bed", "Bed", net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(net.minecraft.resources.Identifier.withDefaultNamespace("red_bed"))),
            new ModeInfo("creeper", "Creeper", Items.CREEPER_SPAWN_EGG),
            new ModeInfo("hole", "Hole", Items.NETHERITE_PICKAXE));

    private static final java.util.Set<String> BIG = java.util.Set.of("sword", "axe", "mace", "crystal", "uhc", "smp", "nethpot",
            "diapot", "cart", "spear", "dsmp", "bed", "creeper", "hole");

    /** A 48 px picture of the icon for large cards, or null when there isn't one. */
    public net.minecraft.resources.Identifier bigIcon() {
        return BIG.contains(id) ? net.minecraft.resources.Identifier.fromNamespaceAndPath("oceranked", "textures/gui/modes/" + id + ".png") : null;
    }

    /** A 16 px picture for list rows where the game's own item looks rough, or null to draw the item. */
    public net.minecraft.resources.Identifier smallIcon() {
        return id.equals("creeper") || id.equals("bed") ? net.minecraft.resources.Identifier.fromNamespaceAndPath("oceranked", "textures/gui/modes/" + id + "_small.png") : null;
    }

    /** The icon as an item stack. Dia Pot shows a Splash Potion of Healing. */
    @org.jetbrains.annotations.Nullable
    public ItemStack stack() {
        ItemStack s = Ui.stack(icon);
        if (s != null && id.equals("diapot")) s.set(DataComponents.POTION_CONTENTS, new PotionContents(Potions.HEALING));
        return s;
    }

    /** Rounds to win a match in this mode (same as the backend). */
    public int firstTo() {
        return switch (id) {
            case "sword" -> 3;
            case "axe" -> 5;
            case "spear", "mace", "diapot" -> 2;
            default -> 1;
        };
    }

    /** A quiet hue that tints this mode's card. */
    public int hue() {
        return switch (id) {
            case "sword" -> 0xFF3FB6D3;
            case "axe" -> 0xFF4FC1A6;
            case "mace" -> 0xFF8C9BB0;
            case "crystal" -> 0xFFC86BD9;
            case "uhc" -> 0xFFE08A4A;
            case "smp" -> 0xFF4EBE86;
            case "nethpot" -> 0xFF8B7A86;
            case "diapot" -> 0xFFE0605A;
            case "cart" -> 0xFFD9A441;
            case "spear" -> 0xFF5C8FE0;
            case "dsmp" -> 0xFFA77BE0;
            case "bed" -> 0xFFD9645A;
            case "creeper" -> 0xFF5CC46A;
            case "hole" -> 0xFF8A7F8E;
            default -> 0xFF8D98A5;
        };
    }

    public static ModeInfo of(String id) {
        for (ModeInfo m : ALL) if (m.id.equals(id)) return m;
        return new ModeInfo(id, id, Items.IRON_SWORD);
    }

    public static int indexOf(String id) {
        for (int i = 0; i < ALL.size(); i++) if (ALL.get(i).id.equals(id)) return i;
        return 0;
    }
}
