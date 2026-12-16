/*
 * OCE Ranked, created by uumarlow.
 * Copyright (c) 2026 uumarlow. All rights reserved. See LICENSE.
 */
package com.oceranked;

import com.mojang.blaze3d.platform.InputConstants;
import com.oceranked.net.Live;
import com.oceranked.screen.RankedMenuScreen;
import com.oceranked.track.MatchTracker;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientEntityEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.fabricmc.fabric.api.event.client.player.ClientPreAttackCallback;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionResult;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * OCE Ranked client.
 * The ranked menu replaces the vanilla title screen (see MinecraftClientMixin); "Vanilla Menu" switches back.
 * In game, press O (rebindable) to open the ranked menu.
 * The mod signs in to the OCE Ranked backend with your Minecraft account, queues you, follows the match on whatever
 * server you play it on, and reports the result. See {@link Live} and {@link MatchTracker}.
 */
public class OceRankedClient implements ClientModInitializer {
    public static final String MOD_ID = "oceranked";
    public static final Logger LOG = LoggerFactory.getLogger("OCE Ranked");

    /** When true the vanilla title screen is shown instead of the OCE Ranked menu. */
    public static boolean showVanillaTitle = false;

    public static KeyMapping openMenuKey;
    private static String devResult = System.getenv("OCERANKED_OPEN_RESULT") == null || System.getenv("OCERANKED_OPEN_RESULT").isBlank() ? null : System.getenv("OCERANKED_OPEN_RESULT");
    private static String devReplay = System.getenv("OCERANKED_OPEN_REPLAY") == null || System.getenv("OCERANKED_OPEN_REPLAY").isBlank() ? null : System.getenv("OCERANKED_OPEN_REPLAY");

    public static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(MOD_ID, path);
    }

    public static String version() {
        return FabricLoader.getInstance().getModContainer(MOD_ID).map(c -> c.getMetadata().getVersion().getFriendlyString()).orElse("dev");
    }

    /** Backend address baked in at build time (-Papi_url=...), or the local test server. */
    public static String defaultApi() {
        return FabricLoader.getInstance().getModContainer(MOD_ID)
                .map(c -> c.getMetadata().getCustomValue("oceranked:api"))
                .map(v -> v.getAsString())
                .filter(s -> !s.isBlank() && !s.startsWith("$"))
                .orElse("http://localhost:8787");
    }

    @Override
    public void onInitializeClient() {
        KeyMapping.Category category = KeyMapping.Category.register(id("main"));
        openMenuKey = KeyMappingHelper.registerKeyMapping(
                new KeyMapping("key.oceranked.menu", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_O, category));

        ClientLifecycleEvents.CLIENT_STARTED.register(client -> Live.start());
        // The replay viewer draws both players into one 3D scene.
        net.fabricmc.fabric.api.client.rendering.v1.PictureInPictureRendererRegistry.register(ctx -> new com.oceranked.replay.ReplaySceneRenderer());

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            Live.tickPendingResult(client);
            Live.idleTick();
            com.oceranked.track.AutoDuel.tick(client);
            while (openMenuKey.consumeClick()) {
                if (client.gui.screen() == null) client.gui.setScreen(new RankedMenuScreen(null));
            }
            MatchTracker.tick(client);
            // Dev/test hook: OCERANKED_OPEN_REPLAY=<matchId> opens the replay viewer once the menu is up.
            if (devReplay != null && client.gui.screen() instanceof RankedMenuScreen && client.level == null) {
                client.gui.setScreen(new com.oceranked.screen.ReplayViewerScreen(client.gui.screen(), devReplay));
                devReplay = null;
            }
            if (devResult != null && client.gui.screen() instanceof RankedMenuScreen && client.level == null) {
                com.oceranked.net.Live.openResult(devResult);
                devResult = null;
            }
        });

        // Match tracking hooks.
        ClientPreAttackCallback.EVENT.register((client, player, clicks) -> {
            MatchTracker.onClicks(clicks);
            return false;
        });
        AttackEntityCallback.EVENT.register((player, world, hand, entity, hit) -> {
            if (world.isClientSide() && player == Minecraft.getInstance().player) MatchTracker.onAttack(player, entity);
            return InteractionResult.PASS;
        });
        ClientEntityEvents.ENTITY_LOAD.register((entity, world) -> MatchTracker.onEntityLoad(entity));
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            MatchTracker.onGameMessage(message.getString());
            if (!overlay) {
                com.oceranked.track.AutoDuel.onGameMessage(message);
                com.oceranked.track.AutoDuel.onDuelFailed(message.getString());
            }
        });
        // Some networks (Vinity) send duel requests as chat messages rather than system messages.
        ClientReceiveMessageEvents.CHAT.register((message, signed, sender, params, at) -> com.oceranked.track.AutoDuel.onGameMessage(message));
        net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents.COMMAND.register(MatchTracker::onCommand);
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> MatchTracker.onJoinServer());
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> MatchTracker.onLeaveServer());
        HudElementRegistry.attachElementAfter(VanillaHudElements.BOSS_BAR, id("match_bar"), (ctx, counter) -> MatchTracker.renderHud(ctx));

        ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
            if (screen instanceof com.oceranked.screen.OceScreen os) os.hookTransition();
            if (screen instanceof TitleScreen) {
                Screens.getWidgets(screen).add(Button.builder(Component.literal("OCE Ranked"), b -> {
                    showVanillaTitle = false;
                    client.gui.setScreen(new RankedMenuScreen(null));
                }).bounds(width / 2 + 104, height / 4 + 48, 72, 20).build());
            }
        });
    }
}
