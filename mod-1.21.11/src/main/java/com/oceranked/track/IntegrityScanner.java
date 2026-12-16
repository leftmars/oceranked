/*
 * OCE Ranked, created by uumarlow.
 * Copyright (c) 2026 uumarlow. All rights reserved. See LICENSE.
 */
package com.oceranked.track;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.oceranked.OceRankedClient;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;

import java.io.InputStream;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.jar.JarFile;

/**
 * Client integrity report for staff (JVM injection checks + mod list).
 *
 * What it looks at:
 * - JVM start-up arguments: -javaagent, -agentlib, -agentpath, -Xbootclasspath/a (with file, size, SHA-256, agent classes).
 * - Dynamic agents: whether something attached to the JVM after start (the "Attach Listener" thread appears),
 *   whether dynamic agent loading is enabled (-XX:-EnableDynamicAgentLoading turns it off) and self-attach.
 * - Important Minecraft classes: where they were loaded from, and which mixins changed them.
 * - Known cheat client classes on the classpath.
 * - Every loaded mod (id, name, version, file, SHA-256) and this mod's own jar hash.
 *
 * This runs inside the player's own game, so a determined cheater can tamper with it. The backend treats it as
 * evidence and compares it over time; it never bans on its own.
 */
public final class IntegrityScanner {
    private IntegrityScanner() {}

    public static final String SESSION = UUID.randomUUID().toString();
    private static final Map<String, String> HASHES = new ConcurrentHashMap<>();
    private static JsonObject cachedStatic;

    /** Known cheat client entry classes (if any of these can be found, it is installed). */
    private static final List<String> CHEAT_CLASSES = List.of(
            "meteordevelopment.meteorclient.MeteorClient", "net.wurstclient.WurstClient", "net.ccbluex.liquidbounce.LiquidBounce",
            "com.mojang.aristois.Aristois", "org.bleachhack.BleachHack", "dev.boze.client.Boze", "me.rina.rocan.Rocan",
            "thunder.hack.ThunderHack", "org.rusherhack.client.RusherHack");

    /** Full report. The slow parts (file hashes, mod list) are worked out once per game session. */
    public static synchronized JsonObject scan() {
        if (cachedStatic == null) cachedStatic = staticPart();
        JsonObject o = cachedStatic.deepCopy();
        o.add("attach", attach());
        o.addProperty("at", System.currentTimeMillis());
        return o;
    }

    private static JsonObject staticPart() {
        JsonObject o = new JsonObject();
        o.addProperty("session", SESSION);
        JsonObject java = new JsonObject();
        java.addProperty("version", System.getProperty("java.version"));
        java.addProperty("vendor", System.getProperty("java.vendor"));
        java.addProperty("vm", System.getProperty("java.vm.name"));
        java.addProperty("os", System.getProperty("os.name") + " " + System.getProperty("os.arch"));
        o.add("java", java);
        o.add("agents", agents());
        o.add("classes", classes());
        o.add("suspiciousClasses", cheatClasses());
        o.add("mods", mods());
        JsonObject self = new JsonObject();
        self.addProperty("version", OceRankedClient.version());
        FabricLoader.getInstance().getModContainer(OceRankedClient.MOD_ID).ifPresent(c -> {
            for (Path p : c.getOrigin().getPaths()) if (Files.isRegularFile(p)) self.addProperty("sha256", hash(p));
        });
        o.add("self", self);
        return o;
    }

    private static JsonArray agents() {
        JsonArray arr = new JsonArray();
        try {
            for (String arg : ManagementFactory.getRuntimeMXBean().getInputArguments()) {
                String type = arg.startsWith("-javaagent:") ? "javaagent" : arg.startsWith("-agentlib:") ? "agentlib"
                        : arg.startsWith("-agentpath:") ? "agentpath" : arg.startsWith("-Xbootclasspath/a:") ? "bootclasspath" : null;
                if (type == null) continue;
                JsonObject a = new JsonObject();
                a.addProperty("type", type);
                a.addProperty("value", arg.length() > 300 ? arg.substring(0, 300) : arg);
                String rest = arg.substring(arg.indexOf(':') + 1);
                String file = type.equals("agentlib") ? null : rest.split("=", 2)[0];
                if (file != null) {
                    Path p = Path.of(file);
                    a.addProperty("file", p.toAbsolutePath().toString());
                    a.addProperty("exists", Files.isRegularFile(p));
                    if (Files.isRegularFile(p)) {
                        try {
                            a.addProperty("size", Files.size(p));
                            a.addProperty("sha256", hash(p));
                            if (type.equals("javaagent")) {
                                try (JarFile jar = new JarFile(p.toFile())) {
                                    var attrs = jar.getManifest() == null ? null : jar.getManifest().getMainAttributes();
                                    if (attrs != null) {
                                        if (attrs.getValue("Premain-Class") != null) a.addProperty("premainClass", attrs.getValue("Premain-Class"));
                                        if (attrs.getValue("Agent-Class") != null) a.addProperty("agentClass", attrs.getValue("Agent-Class"));
                                    }
                                }
                            }
                        } catch (Exception ignored) {
                        }
                    }
                }
                arr.add(a);
            }
        } catch (Exception e) {
            OceRankedClient.LOG.debug("agent scan failed", e);
        }
        return arr;
    }

    private static JsonObject attach() {
        JsonObject a = new JsonObject();
        boolean listener = Thread.getAllStackTraces().keySet().stream().anyMatch(t -> t.getName().equals("Attach Listener"));
        a.addProperty("attachListener", listener);
        a.addProperty("allowAttachSelf", "true".equalsIgnoreCase(System.getProperty("jdk.attach.allowAttachSelf")));
        try {
            var bean = ManagementFactory.getPlatformMXBean(com.sun.management.HotSpotDiagnosticMXBean.class);
            a.addProperty("dynamicAgentLoading", option(bean, "EnableDynamicAgentLoading"));
            a.addProperty("disableAttach", option(bean, "DisableAttachMechanism"));
        } catch (Throwable ignored) {
        }
        return a;
    }

    private static String option(com.sun.management.HotSpotDiagnosticMXBean bean, String name) {
        try {
            return bean.getVMOption(name).getValue();
        } catch (Throwable t) {
            return null;
        }
    }

    /** Where the game's most important classes came from, and which mixins (from which mods) changed them. */
    private static JsonArray classes() {
        JsonArray arr = new JsonArray();
        Class<?>[] important = {
                net.minecraft.client.MinecraftClient.class, net.minecraft.client.network.ClientPlayerInteractionManager.class,
                net.minecraft.client.network.ClientPlayerEntity.class, net.minecraft.client.Mouse.class,
                net.minecraft.client.option.KeyBinding.class, net.minecraft.client.render.GameRenderer.class,
                net.minecraft.entity.player.PlayerEntity.class, net.minecraft.entity.LivingEntity.class, net.minecraft.entity.Entity.class};
        String expected = source(net.minecraft.client.MinecraftClient.class);
        for (Class<?> c : important) {
            JsonObject o = new JsonObject();
            o.addProperty("name", readable(c));
            o.addProperty("source", source(c));
            o.addProperty("expected", expected);
            JsonArray mixins = new JsonArray();
            try {
                var info = org.spongepowered.asm.mixin.transformer.ClassInfo.fromCache(c.getName().replace('.', '/'));
                if (info != null) for (var m : info.getAppliedMixins()) mixins.add(m.getClassName() + " [" + m.getConfig().getName() + "]");
            } catch (Throwable ignored) {
            }
            o.add("mixins", mixins);
            arr.add(o);
        }
        return arr;
    }

    private static String readable(Class<?> c) {
        // Production class names are obfuscated; report the readable name too.
        String n = c.getName();
        String simple = c == net.minecraft.client.MinecraftClient.class ? "MinecraftClient"
                : c == net.minecraft.client.network.ClientPlayerInteractionManager.class ? "ClientPlayerInteractionManager"
                : c == net.minecraft.client.network.ClientPlayerEntity.class ? "ClientPlayerEntity"
                : c == net.minecraft.client.Mouse.class ? "Mouse" : c == net.minecraft.client.option.KeyBinding.class ? "KeyBinding"
                : c == net.minecraft.client.render.GameRenderer.class ? "GameRenderer" : c == net.minecraft.entity.player.PlayerEntity.class ? "PlayerEntity"
                : c == net.minecraft.entity.LivingEntity.class ? "LivingEntity" : c == net.minecraft.entity.Entity.class ? "Entity" : n;
        return simple.equals(n) ? n : simple + " (" + n + ")";
    }

    private static String source(Class<?> c) {
        try {
            var cs = c.getProtectionDomain().getCodeSource();
            return cs == null || cs.getLocation() == null ? "unknown" : cs.getLocation().toString();
        } catch (Throwable t) {
            return "unknown";
        }
    }

    private static JsonArray cheatClasses() {
        JsonArray arr = new JsonArray();
        ClassLoader cl = IntegrityScanner.class.getClassLoader();
        for (String n : CHEAT_CLASSES) {
            try (InputStream in = cl.getResourceAsStream(n.replace('.', '/') + ".class")) {
                if (in != null) arr.add(n);
            } catch (Exception ignored) {
            }
        }
        return arr;
    }

    private static JsonArray mods() {
        JsonArray arr = new JsonArray();
        for (ModContainer c : FabricLoader.getInstance().getAllMods()) {
            var meta = c.getMetadata();
            if (meta.getType().equals("builtin")) continue;
            JsonObject m = new JsonObject();
            m.addProperty("id", meta.getId());
            m.addProperty("name", meta.getName());
            m.addProperty("version", meta.getVersion().getFriendlyString());
            try {
                for (Path p : c.getOrigin().getPaths()) {
                    m.addProperty("file", p.getFileName() == null ? p.toString() : p.getFileName().toString());
                    if (Files.isRegularFile(p) && Files.size(p) < 60_000_000) m.addProperty("sha256", hash(p));
                    break;
                }
            } catch (Exception ignored) {
                // Nested jars have no single file of their own.
            }
            arr.add(m);
        }
        return arr;
    }

    static String hash(Path p) {
        return HASHES.computeIfAbsent(p.toAbsolutePath().toString(), k -> {
            try (InputStream in = Files.newInputStream(p)) {
                MessageDigest md = MessageDigest.getInstance("SHA-256");
                byte[] buf = new byte[1 << 16];
                for (int n; (n = in.read(buf)) > 0; ) md.update(buf, 0, n);
                return HexFormat.of().formatHex(md.digest());
            } catch (Exception e) {
                return "unreadable";
            }
        });
    }
}
