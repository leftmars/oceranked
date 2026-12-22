/*
 * OCE Ranked, created by uumarlow.
 * Copyright (c) 2026 uumarlow. All rights reserved. See LICENSE.
 */
package com.oceranked.net;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.oceranked.Config;
import com.oceranked.ModeInfo;
import com.oceranked.OceRankedClient;
import com.oceranked.TrSystem;
import com.oceranked.Ui;
import com.oceranked.screen.MatchFoundScreen;
import com.oceranked.screen.ResultsScreen;
import com.oceranked.track.MatchTracker;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.AllowedAddressResolver;
import net.minecraft.client.network.Address;
import net.minecraft.client.network.ServerAddress;
import net.minecraft.sound.SoundEvents;

import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Everything the mod knows from the OCE Ranked backend, plus the background work that keeps it fresh.
 * Network calls run on {@link #IO}; their results are applied on the game thread.
 */
public final class Live {
    private Live() {}

    public enum Conn { CONNECTING, ONLINE, OFFLINE, LOGIN_FAILED }

    public static final ExecutorService IO = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "OCE Ranked network");
        t.setDaemon(true);
        return t;
    });

    public static volatile Conn conn = Conn.CONNECTING;
    public static volatile String message = "Connecting…";
    /** Why we're not signed in (offline, banned, sign-in failed), or null. */
    public static volatile Notice problem;
    /** Maintenance message from staff, or null; and the message for you if maintenance or the whitelist keeps you out. */
    private static volatile String maintenance, blocked;
    private static volatile String minVersion = "";

    /** The most important thing to tell the player on the ranked menu, or null when all is well. */
    public static Notice notice() {
        if (problem != null) return problem;
        if (!minVersion.isBlank() && newer(minVersion, OceRankedClient.version())) return Notice.updateNeeded();
        // Signed in, the server says whether it applies to you (staff can play during maintenance).
        if (online() ? blocked != null && maintenance != null : maintenance != null) return Notice.maintenance(maintenance);
        if (online() && blocked != null) return Notice.whitelist(blocked);
        return updateVersion != null ? Notice.update() : null;
    }

    // ---------------------------------------------------------------- profile
    public static String uuid = "", name = "";
    public static boolean linked;
    /** Servers this player is banned on (never matched there). */
    public static volatile List<String> blockedServers = List.of();
    /** 0 player, 1 Helper, 2 Moderator, 3 Admin (checked by the backend against Discord roles). */
    public static volatile int staffLevel;
    public static volatile String staffLevelName = "";

    /** One gamemode's rank and record. */
    public static final class Rating extends TrSystem.State {
        public final ModeInfo mode;
        public int wins, losses;
        public String form = "";

        Rating(ModeInfo mode) {
            super("LT5", 0);
            this.mode = mode;
        }

        public String tier() { return rankName(); }
    }

    public static final List<Rating> RATINGS = new ArrayList<>();
    static {
        for (ModeInfo m : ModeInfo.ALL) RATINGS.add(new Rating(m));
    }

    public record Recent(String id, String mode, String opponent, boolean win, boolean draw, String score, int delta, String note) {}
    /** Past-season badges, e.g. "S1 · HT2 Sword". */
    public static List<String> badges = List.of();
    public static List<Recent> recent = List.of();

    /** An open high tier test in one gamemode. */
    public record Test(String target, int phase, int phases, String status, String text) {}
    public static java.util.Map<String, Test> tests = java.util.Map.of();

    // ---------------------------------------------------------------- status
    public record News(String title, String body) {}
    public record Leader(int position, String name, String uuid, String rank, int tr, int strike) {
        public Leader(int position, String name, String uuid, String rank, int tr) { this(position, name, uuid, rank, tr, -1); }
    }
    public record Board(List<Leader> top, int yourPosition) {}

    public static int online, liveMatches;
    public static Map<String, Integer> queues = new HashMap<>();
    /** Rough wait per gamemode, e.g. "usually under a minute". */
    public static Map<String, String> waits = Map.of();
    public static List<MatchView.Server> servers = List.of();
    public static List<News> news = List.of();
    public static final Map<String, Board> BOARDS = new ConcurrentHashMap<>();
    /** Measured ping (ms) to each approved server, by server id. */
    public static final Map<String, Integer> PINGS = new ConcurrentHashMap<>();

    // ---------------------------------------------------------------- queue and match
    public record Queue(String mode, List<String> modes, long joinedAt, int inQueue) {
        public Queue(String mode, long joinedAt, int inQueue) { this(mode, List.of(mode), joinedAt, inQueue); }

        public boolean has(String modeId) { return modes.contains(modeId); }
    }
    public static volatile Queue queue;
    public static volatile MatchView match;
    /** serverTime - local time, so countdowns match the backend's clock. */
    public static volatile long clockOffset;
    private static String version = "";
    private static final AtomicBoolean polling = new AtomicBoolean();
    private static String shownMatchId = "";
    private static String lastOpenMatchId = "";

    public static Rating rating(String modeId) {
        return RATINGS.get(ModeInfo.indexOf(modeId));
    }

    public static long now() {
        return System.currentTimeMillis() + clockOffset;
    }

    public static boolean online() {
        return conn == Conn.ONLINE;
    }

    // ================================================================ start-up and login

    public static void start() {
        IO.execute(() -> {
            if (!ensureLogin()) { loadStatus(); return; }   // maintenance and update notices still show
            refreshNow(Config.get().mode);
            pollOnce(); // resume a queue or match after a restart
            sendIntegrity();
        });
    }

    private static volatile boolean integritySent;

    /** Client integrity report once per game session (also attached to every match report). */
    private static void sendIntegrity() {
        if (integritySent) return;
        try {
            JsonObject scan = com.oceranked.track.IntegrityScanner.scan();
            Api.post("/api/integrity", scan, true);
            integritySent = true;
        } catch (Exception e) {
            OceRankedClient.LOG.warn("Integrity report failed: {}", e.toString());
        }
    }

    // ================================================================ reports and staff API

    /** Sends a player report. done gets null on success or an error message. */
    public static void reportPlayer(String player, String matchId, String reason, String details, Consumer<String> done) {
        IO.execute(() -> {
            try {
                JsonObject b = new JsonObject();
                b.addProperty("player", player);
                if (matchId != null) b.addProperty("matchId", matchId);
                b.addProperty("reason", reason);
                b.addProperty("details", details);
                Api.post("/api/reports", b, true);
                MinecraftClient.getInstance().execute(() -> done.accept(null));
            } catch (Api.ApiException e) {
                String msg = switch (e.code) {
                    case "already_reported" -> "You've already reported this player for this match.";
                    case "too_many" -> "You've sent 5 reports today. Staff will get to them.";
                    case "self" -> "You can't report yourself.";
                    default -> e.getMessage();
                };
                MinecraftClient.getInstance().execute(() -> done.accept(msg));
            }
        });
    }

    /** Staff API call (GET when body is null). The backend checks the staff level on every call. */
    public static void staff(String path, JsonObject body, Consumer<JsonObject> ok, Consumer<String> fail) {
        IO.execute(() -> {
            try {
                JsonObject r = body == null ? Api.get("/api/admin" + path, true, 20) : Api.post("/api/admin" + path, body, true);
                MinecraftClient.getInstance().execute(() -> ok.accept(r));
            } catch (Api.ApiException e) {
                String msg = e.status == 403 ? "Your staff level can't do that." : e.status == 401 ? "Not signed in as staff." : e.getMessage();
                MinecraftClient.getInstance().execute(() -> fail.accept(msg));
            }
        });
    }

    /** Makes sure we have a valid token. Blocks; call from IO. */
    private static boolean renameTried;

    private static synchronized boolean ensureLogin() {
        MinecraftClient mc = MinecraftClient.getInstance();
        UUID id = mc.getSession().getUuidOrNull();
        String myUuid = id == null ? "" : id.toString().replace("-", "");
        Config cfg = Config.get();
        if (!cfg.token.isEmpty() && myUuid.equalsIgnoreCase(cfg.tokenUuid)) {
            try {
                applyMe(Api.get("/api/me", true, 10));
                // Changed your Minecraft name? Sign in again so the backend (and your opponents' /duel) use the new one.
                if (name.isEmpty() || name.equalsIgnoreCase(mc.getSession().getUsername()) || renameTried) {
                    setConn(Conn.ONLINE, "");
                    return true;
                }
                renameTried = true;   // once per game session, in case Mojang still reports the old name
                OceRankedClient.LOG.info("Name changed ({} -> {}): signing in again", name, mc.getSession().getUsername());
            } catch (Api.ApiException e) {
                if (e.offline() || e.status == 403) { failed(e, e.getMessage()); return false; }
                // Token expired: log in again below.
            }
        }
        setConn(Conn.CONNECTING, "Signing in…");
        try {
            String username = mc.getSession().getUsername();
            JsonObject body = new JsonObject();
            body.addProperty("name", username);
            JsonObject ch = Api.post("/api/auth/challenge", body, false);
            JsonObject res;
            try {
                res = verifyWith(mc, mc.getProfileKeys(), ch, myUuid);
            } catch (Api.ApiException e) {
                if (!e.code.startsWith("not_verified")) throw e;
                // The game's keys can belong to the account it started with (account switchers) or be stale:
                // fetch fresh ones for the account signed in now and try once more.
                OceRankedClient.LOG.warn("Sign-in refused ({}); asking Mojang directly for {}'s key", e.code, username);
                JsonObject ch2 = Api.post("/api/auth/challenge", body, false);
                res = verifyDirect(mc, ch2, myUuid);
            }
            cfg.token = res.get("token").getAsString();
            cfg.tokenUuid = res.get("uuid").getAsString();
            Config.save();
            applyMe(Api.get("/api/me", true, 10));
            setConn(Conn.ONLINE, "");
            return true;
        } catch (Api.ApiException e) {
            String msg = e.getMessage();
            if (e.code.equals("not_verified:no_key") && !lastKeyProblem.isEmpty()) msg += " (" + lastKeyProblem + ")";
            failed(e, msg);
            return false;
        }
    }

    /**
     * Proof of account ownership that doesn't need the backend to reach Mojang: the account's Mojang-signed public key
     * (the one used for signed chat) plus our signature over the login challenge. Null for offline accounts.
     */
    private static JsonObject verifyWith(MinecraftClient mc, net.minecraft.client.session.ProfileKeys keys, JsonObject ch, String myUuid) throws Api.ApiException {
        JsonObject v = new JsonObject();
        v.addProperty("nonce", ch.get("nonce").getAsString());
        v.addProperty("uuid", myUuid);
        v.addProperty("device", Config.get().installId);
        JsonObject cert = certificate(keys, ch.get("serverId").getAsString());
        if (cert != null) v.add("certificate", cert);
        return Api.post("/api/auth/verify", v, false);
    }

    /**
     * Asks Mojang for the signed-in account's key ourselves, bypassing the game's copy. That covers launchers that
     * start the game without one (it decides from the account type it's given) and account switchers. If Mojang
     * refuses, the reason is sent along so it shows in the error and in the staff log.
     */
    private static JsonObject verifyDirect(MinecraftClient mc, JsonObject ch, String myUuid) throws Api.ApiException {
        JsonObject v = new JsonObject();
        v.addProperty("nonce", ch.get("nonce").getAsString());
        v.addProperty("uuid", myUuid);
        v.addProperty("device", Config.get().installId);
        String problem = "";
        try {
            var auth = new com.mojang.authlib.yggdrasil.YggdrasilAuthenticationService(mc.getNetworkProxy());
            var api = auth.createUserApiService(mc.getSession().getAccessToken());
            var r = api.getKeyPair();
            if (r == null || r.keyPair() == null || r.publicKeySignature() == null) {
                problem = "Mojang gave no key for this account";
            } else {
                var priv = net.minecraft.network.encryption.NetworkEncryptionUtils.decodeRsaPrivateKeyPem(r.keyPair().privateKey());
                var pub = net.minecraft.network.encryption.NetworkEncryptionUtils.decodeRsaPublicKeyPem(r.keyPair().publicKey());
                java.security.Signature sig = java.security.Signature.getInstance("SHA256withRSA");
                sig.initSign(priv);
                sig.update(("oceranked-login:" + ch.get("serverId").getAsString()).getBytes(java.nio.charset.StandardCharsets.UTF_8));
                var b64 = java.util.Base64.getEncoder();
                var sigBuf = r.publicKeySignature().duplicate();
                byte[] keySig = new byte[sigBuf.remaining()];
                sigBuf.get(keySig);
                JsonObject c = new JsonObject();
                c.addProperty("publicKey", b64.encodeToString(pub.getEncoded()));
                c.addProperty("expiresAt", java.time.Instant.parse(r.expiresAt()).toEpochMilli());
                c.addProperty("keySignature", b64.encodeToString(keySig));
                c.addProperty("signature", b64.encodeToString(sig.sign()));
                v.add("certificate", c);
            }
        } catch (Throwable e) {
            problem = e.getClass().getSimpleName() + ": " + e.getMessage();
            OceRankedClient.LOG.warn("Mojang refused the key request: {}", e.toString());
        }
        if (!v.has("certificate")) {
            if (net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("nochatreports")) problem += " (No Chat Reports is installed)";
            if (mc.getProfileKeys() == net.minecraft.client.session.ProfileKeys.MISSING) problem += " [game started without a key]";
            v.addProperty("keyProblem", problem.length() > 180 ? problem.substring(0, 180) : problem);
            lastKeyProblem = problem;
        }
        return Api.post("/api/auth/verify", v, false);
    }

    /** Why Mojang wouldn't give this account a key, for the error message. */
    public static volatile String lastKeyProblem = "";

    private static JsonObject certificate(net.minecraft.client.session.ProfileKeys keys, String serverId) {
        if (keys == net.minecraft.client.session.ProfileKeys.MISSING) return null;
        try {
            var pair = keys.fetchKeyPair().get(20, java.util.concurrent.TimeUnit.SECONDS);
            if (pair.isEmpty()) return null;
            var data = pair.get().publicKey().data();
            java.security.Signature sig = java.security.Signature.getInstance("SHA256withRSA");
            sig.initSign(pair.get().privateKey());
            sig.update(("oceranked-login:" + serverId).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            var b64 = java.util.Base64.getEncoder();
            JsonObject c = new JsonObject();
            c.addProperty("publicKey", b64.encodeToString(data.key().getEncoded()));
            c.addProperty("expiresAt", data.expiresAt().toEpochMilli());
            c.addProperty("keySignature", b64.encodeToString(data.keySignature()));
            c.addProperty("signature", b64.encodeToString(sig.sign()));
            return c;
        } catch (Exception e) {
            OceRankedClient.LOG.warn("Could not get the account's signing key: {}", e.toString());
            return null;
        }
    }

    private static void setConn(Conn c, String msg) {
        problem = null;
        conn = c;
        message = msg;
    }

    private static void failed(Api.ApiException e, String msg) {
        Notice n = Notice.of(e);
        setConn(e.offline() ? Conn.OFFLINE : Conn.LOGIN_FAILED, msg);
        problem = n != null ? n : Notice.signIn(msg);
    }

    /** Retry after being offline (the menu's "Retry" and Settings' "Save"). */
    public static void reconnect() {
        setConn(Conn.CONNECTING, "Connecting…");
        start();
    }

    // ================================================================ menu data

    private static long lastRefresh;

    /** Refreshes profile, status and the mode's leaderboard if older than 45 s (or forced). */
    public static void refresh(String modeId, boolean force) {
        if (!force && System.currentTimeMillis() - lastRefresh < 45_000 && BOARDS.containsKey(modeId)) return;
        lastRefresh = System.currentTimeMillis();
        IO.execute(() -> refreshNow(modeId));
    }

    /** Leaderboard for one mode, fetched once and then refreshed with the menu. */
    public static void loadBoard(String modeId) {
        if (BOARDS.containsKey(modeId)) return;
        IO.execute(() -> loadBoardNow(modeId));
    }

    private static void refreshNow(String modeId) {
        if (!loadStatus()) return;
        if (conn != Conn.ONLINE && !ensureLogin()) return;
        try {
            applyMe(Api.get("/api/me", true, 10));
            loadBoardNow(modeId);
            pingServers();
        } catch (Api.ApiException e) {
            handle(e);
        }
    }

    /** Queue counts, notices and servers: needs no sign-in. False when OCE Ranked can't be reached. */
    private static boolean loadStatus() {
        try {
            JsonObject st = Api.get("/api/status", false, 10);
            MinecraftClient.getInstance().execute(() -> applyStatus(st));
            return true;
        } catch (Api.ApiException e) {
            handle(e);
            return !e.offline();
        }
    }

    private static long lastStatus;

    /** Keeps the queue counts fresh while the Play screen is open. */
    public static void statusTick() {
        long t = System.currentTimeMillis();
        if (t - lastStatus < 30_000 || t - lastRefresh < 30_000 || !online()) return;
        lastStatus = t;
        IO.execute(Live::loadStatus);
    }

    /** a > b for versions like 0.8.10 vs 0.8.9. */
    public static boolean newer(String a, String b) {
        String[] x = a.split("[.+-]"), y = b.split("[.+-]");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int p = i < x.length ? num(x[i]) : 0, q = i < y.length ? num(y[i]) : 0;
            if (p != q) return p > q;
        }
        return false;
    }

    private static int num(String s) {
        try { return Integer.parseInt(s.replaceAll("\\D", "")); } catch (Exception e) { return 0; }
    }

    private static void loadBoardNow(String modeId) {
        try {
            JsonObject b = Api.get("/api/leaderboard/" + modeId + "?limit=10&me=" + uuid, false, 10);
            List<Leader> top = new ArrayList<>();
            for (JsonElement e : b.getAsJsonArray("top")) {
                JsonObject l = e.getAsJsonObject();
                top.add(new Leader(l.get("position").getAsInt(), l.get("name").getAsString(), l.get("uuid").getAsString(),
                        l.get("rank").getAsString(), l.get("tr").getAsInt(),
                        l.has("strike") && !l.get("strike").isJsonNull() ? l.get("strike").getAsInt() : -1));
            }
            JsonObject you = b.has("you") && b.get("you").isJsonObject() ? b.getAsJsonObject("you") : null;
            int pos = you != null && you.has("position") && !you.get("position").isJsonNull() ? you.get("position").getAsInt() : 0;
            BOARDS.put(modeId, new Board(top, pos));
        } catch (Api.ApiException e) {
            handle(e);
        }
    }

    private static void applyMe(JsonObject me) {
        MinecraftClient.getInstance().execute(() -> {
            uuid = me.get("uuid").getAsString();
            name = me.get("name").getAsString();
            blocked = me.has("notice") && !me.get("notice").isJsonNull() ? me.get("notice").getAsString() : null;
            List<String> past = new ArrayList<>();
            if (me.has("seasons")) for (JsonElement e : me.getAsJsonArray("seasons")) past.add(MatchView.str(e.getAsJsonObject(), "text"));
            badges = past;
            linked = me.has("linked") && me.get("linked").getAsBoolean();
            staffLevel = me.has("staffLevel") ? me.get("staffLevel").getAsInt() : 0;
            staffLevelName = me.has("staffLevelName") ? me.get("staffLevelName").getAsString() : "";
            List<String> blocked = new ArrayList<>();
            if (me.has("blockedServers")) for (JsonElement e : me.getAsJsonArray("blockedServers")) blocked.add(e.getAsString());
            blockedServers = blocked;
            java.util.Map<String, Test> open = new java.util.HashMap<>();
            if (me.has("tests") && me.get("tests").isJsonObject()) for (var e : me.getAsJsonObject("tests").entrySet()) {
                JsonObject t = e.getValue().getAsJsonObject();
                open.put(e.getKey(), new Test(MatchView.str(t, "target"), (int) MatchView.num(t, "phase"), Math.max(1, (int) MatchView.num(t, "phases")),
                        MatchView.str(t, "status"), MatchView.str(t, "text")));
            }
            tests = open;
            JsonObject ratings = me.getAsJsonObject("ratings");
            for (Rating r : RATINGS) {
                if (ratings != null && ratings.has(r.mode.id())) {
                    JsonObject o = ratings.getAsJsonObject(r.mode.id());
                    r.readApi(o);
                    r.wins = o.get("wins").getAsInt();
                    r.losses = o.get("losses").getAsInt();
                    r.form = o.has("form") ? o.get("form").getAsString() : "";
                } else if (ratings != null) {
                    // Never played this mode: placement games come first.
                    r.placed = false;
                    r.games = 0;
                }
            }
            List<Recent> list = new ArrayList<>();
            if (me.has("recent")) for (JsonElement e : me.getAsJsonArray("recent")) {
                JsonObject o = e.getAsJsonObject();
                list.add(new Recent(MatchView.str(o, "id"), MatchView.str(o, "mode"), MatchView.str(o, "opponent"),
                        o.get("win").getAsBoolean(), o.get("draw").getAsBoolean(), MatchView.str(o, "score"),
                        o.get("delta").getAsInt(), MatchView.str(o, "note")));
            }
            recent = list;
        });
    }

    /** Newest mod version and where to get it, from the server (null when this one is current). */
    public static String updateVersion = null, updateUrl = null;
    private static boolean updateToasted;

    private static void applyStatus(JsonObject st) {
        if (st.has("latestVersion") && st.get("latestVersion").isJsonPrimitive()) {
            String latest = st.get("latestVersion").getAsString();
            String url = st.has("downloadUrl") && st.get("downloadUrl").isJsonPrimitive() ? st.get("downloadUrl").getAsString() : Config.api() + "/#download";
            if (newer(latest, com.oceranked.OceRankedClient.version())) {
                updateVersion = latest; updateUrl = url;
                if (!updateToasted) { updateToasted = true; if (!(MinecraftClient.getInstance().currentScreen instanceof com.oceranked.screen.RankedMenuScreen)) com.oceranked.Ui.toast("OCE Ranked " + latest + " is out", "Open the ranked menu and press Update to download it."); }
            } else updateVersion = null;
        }
        maintenance = st.has("maintenance") && !st.get("maintenance").isJsonNull() ? st.get("maintenance").getAsString() : null;
        minVersion = MatchView.str(st, "minVersion");
        Map<String, String> w = new HashMap<>();
        if (st.has("waits")) for (var e : st.getAsJsonObject("waits").entrySet()) w.put(e.getKey(), e.getValue().getAsString());
        waits = w;
        online = st.get("online").getAsInt();
        liveMatches = st.get("liveMatches").getAsInt();
        Map<String, Integer> q = new HashMap<>();
        for (var e : st.getAsJsonObject("queues").entrySet()) q.put(e.getKey(), e.getValue().getAsInt());
        queues = q;
        List<MatchView.Server> s = new ArrayList<>();
        for (JsonElement e : st.getAsJsonArray("servers")) {
            JsonObject o = e.getAsJsonObject();
            s.add(MatchView.server(o));
        }
        servers = s;
        List<News> n = new ArrayList<>();
        for (JsonElement e : st.getAsJsonArray("news")) {
            JsonObject o = e.getAsJsonObject();
            n.add(new News(MatchView.str(o, "title"), MatchView.str(o, "body")));
        }
        news = n;
    }

    /** Rough ping: how long a TCP connection to each server takes. */
    private static void pingServers() {
        for (MatchView.Server s : servers) {
            if (s.address().isBlank()) continue;
            try {
                Optional<Address> a = AllowedAddressResolver.DEFAULT.resolve(ServerAddress.parse(s.address()));
                if (a.isEmpty()) continue;
                InetSocketAddress sock = a.get().getInetSocketAddress();
                long t0 = System.nanoTime();
                try (Socket socket = new Socket()) {
                    socket.connect(sock, 3000);
                }
                PINGS.put(s.id(), (int) ((System.nanoTime() - t0) / 1_000_000));
            } catch (Exception ignored) {
                // Unreachable servers simply have no ping.
            }
        }
    }

    private static void handle(Api.ApiException e) {
        if (e.offline() || e.code.equals("banned")) failed(e, e.getMessage());
        else if (e.status == 401) {
            Config.get().token = "";
            Config.save();
            setConn(Conn.CONNECTING, "Signing in again…");
        }
    }

    // ================================================================ queue

    public static void joinQueue(String modeId, Consumer<String> onError) {
        joinQueue(List.of(modeId), onError);
    }

    /** Queue for one or more gamemodes at once: the first fair opponent in any of them is your match. */
    public static void joinQueue(List<String> modeIds, Consumer<String> onError) {
        String modeId = modeIds.get(0);
        IO.execute(() -> {
            try {
                JsonObject body = new JsonObject();
                body.addProperty("mode", modeId);
                JsonArray ms = new JsonArray();
                modeIds.forEach(ms::add);
                body.add("modes", ms);
                JsonArray pool = new JsonArray();
                if (Config.get().servers.isEmpty()) pool.add("any");
                else Config.get().servers.forEach(pool::add);
                body.add("servers", pool);
                JsonObject pings = new JsonObject();
                PINGS.forEach(pings::addProperty);
                body.add("pings", pings);
                JsonObject res = Api.post("/api/queue", body, true);
                MinecraftClient.getInstance().execute(() -> {
                    queue = new Queue(modeId, List.copyOf(modeIds), System.currentTimeMillis(), 1);
                    if (res.has("match") && res.get("match").isJsonObject()) onMatch(new MatchView(res.getAsJsonObject("match"), uuid));
                });
                startPolling();
            } catch (Api.ApiException e) {
                handle(e);
                Notice n = Notice.of(e);
                MinecraftClient.getInstance().execute(() -> {
                    queue = null;   // PlayScreen showed us as queued straight away
                    if (n != null) com.oceranked.screen.NoticeDialog.show(n);
                    else onError.accept(e.getMessage());
                });
            }
        });
    }

    public static void leaveQueue() {
        queue = null;
        IO.execute(() -> {
            try {
                Api.delete("/api/queue");
            } catch (Api.ApiException e) {
                handle(e);
            }
        });
    }

    // ================================================================ match actions

    public static void vote(String matchId, String serverId) {
        IO.execute(() -> {
            try {
                JsonObject b = new JsonObject();
                b.addProperty("server", serverId);
                JsonObject res = Api.post("/api/matches/" + matchId + "/vote", b, true);
                MinecraftClient.getInstance().execute(() -> onMatch(new MatchView(res, uuid)));
            } catch (Api.ApiException e) {
                handle(e);
            }
        });
    }

    /** Heartbeat while on the match server (also "fight started", and "left the server" on disconnect). */
    public static void heartbeat(String matchId, boolean fight, boolean onServer, boolean left) {
        heartbeat(matchId, fight, onServer, left, false);
    }

    /** duel: this player started the /duel on a hub server (the other client starts tracking too). */
    public static void heartbeat(String matchId, boolean fight, boolean onServer, boolean left, boolean duel) {
        IO.execute(() -> {
            try {
                JsonObject b = new JsonObject();
                if (duel) b.addProperty("duel", true);
                b.addProperty("fight", fight);
                b.addProperty("onServer", onServer);
                b.addProperty("left", left);
                JsonObject res = Api.post("/api/matches/" + matchId + "/present", b, true);
                MinecraftClient.getInstance().execute(() -> onMatch(new MatchView(res, uuid)));
            } catch (Api.ApiException e) {
                handle(e);
            }
        });
    }

    /** This player can't get onto the match server (e.g. banned there): the backend moves or cancels the match. */
    public static void cantJoin(String matchId, String reason) {
        IO.execute(() -> {
            try {
                JsonObject b = new JsonObject();
                b.addProperty("reason", reason);
                JsonObject res = Api.post("/api/matches/" + matchId + "/cant-join", b, true);
                MinecraftClient.getInstance().execute(() -> {
                    if (res.has("cancelled")) Ui.toast("Match cancelled", "No other server you can both play on. No TR change.");
                    if (res.has("view") && res.get("view").isJsonObject()) onMatch(new MatchView(res.getAsJsonObject("view"), uuid));
                });
                refreshMe();
            } catch (Api.ApiException e) {
                MinecraftClient.getInstance().execute(() -> Ui.toast("Couldn't move the match",
                        e.code.equals("too_late") ? "A result was already reported. Forfeit or ask staff." : e.getMessage()));
            }
        });
    }

    /** Clears (or sets) a server this player is banned on. */
    public static void setBlocked(String serverId, boolean blocked) {
        IO.execute(() -> {
            try {
                JsonObject b = new JsonObject();
                b.addProperty("server", serverId);
                b.addProperty("blocked", blocked);
                JsonObject res = Api.post("/api/me/blocked", b, true);
                List<String> list = new ArrayList<>();
                for (JsonElement e : res.getAsJsonArray("blockedServers")) list.add(e.getAsString());
                MinecraftClient.getInstance().execute(() -> blockedServers = list);
            } catch (Api.ApiException e) {
                handle(e);
            }
        });
    }

    private static void refreshMe() {
        try {
            applyMe(Api.get("/api/me", true, 10));
        } catch (Api.ApiException ignored) {
            // Not important.
        }
    }

    /** Sends the result report, then waits for the backend's decision and opens the results. */
    public static void report(String matchId, JsonObject body) {
        IO.execute(() -> {
            try {
                Api.post("/api/matches/" + matchId + "/report", body, true);
            } catch (Api.ApiException e) {
                MinecraftClient.getInstance().execute(() -> Ui.toast("Result not sent", e.getMessage()));
                if (!e.code.equals("match_closed")) return;
            }
            waitForResult(matchId);
        });
    }

    /** Polls the match until it is decided (both reports in, or the 3-minute single-report rule), up to ~4 minutes. */
    private static void waitForResult(String matchId) {
        for (int i = 0; i < 50; i++) {
            if (i == 1) MinecraftClient.getInstance().execute(() -> Ui.toast("Result sent", "Waiting for your opponent's client…"));
            try {
                JsonObject m = Api.get("/api/matches/" + matchId, false, 10);
                String st = m.get("status").getAsString();
                if (!st.equals("voting") && !st.equals("ready") && !st.equals("live")) {
                    MinecraftClient.getInstance().execute(() -> showResult(new MatchView(m, uuid)));
                    IO.execute(() -> refreshNow(Config.get().mode));
                    return;
                }
                Thread.sleep(i < 10 ? 3000 : 6000);
            } catch (Api.ApiException e) {
                if (e.offline()) sleepQuietly(6000);
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    /** Opens the results for a finished match, or explains what happened. */
    public static void showResult(MatchView m) {
        if (m.id.equals(shownResultId)) return;
        shownResultId = m.id;
        MinecraftClient mc = MinecraftClient.getInstance();
        switch (m.status) {
            case "completed" -> {
                // Servers often send you back to their lobby right as the match ends, and the loading screen would
                // replace the results. Keep it, and show it (animation and all) once the game is settled again.
                ResultsScreen rs = new ResultsScreen(mc.currentScreen, m);
                pendingResult = rs;
                pendingSince = net.minecraft.util.Util.getMeasuringTimeMs();
                if (!transientScreen(mc.currentScreen)) mc.setScreen(rs);
            }
            case "disputed" -> Ui.toast("Result disputed", "The two clients disagree. Staff will decide in Discord.");
            case "cancelled" -> {
                String why = m.reason.isBlank() ? "No rating change." : m.reason;
                // In the menus there's room to say it properly; in game a toast doesn't get in the way.
                if (mc.world == null) com.oceranked.screen.NoticeDialog.show(new Notice(Notice.Kind.INFO, "Match cancelled", why + " You can queue again now.", null, null));
                else Ui.toast("Match cancelled", why);
            }
            default -> { }
        }
    }

    private static String shownResultId = "";
    private static ResultsScreen pendingResult;
    private static long pendingSince;
    private static int settledTicks;

    private static boolean transientScreen(net.minecraft.client.gui.screen.Screen s) {
        return s instanceof net.minecraft.client.gui.screen.world.LevelLoadingScreen
                || s instanceof net.minecraft.client.gui.screen.ProgressScreen
                || s instanceof net.minecraft.client.gui.screen.multiplayer.ConnectScreen
                || s instanceof net.minecraft.client.gui.screen.ReconfiguringScreen
                || s instanceof net.minecraft.client.gui.screen.DeathScreen
                || s instanceof net.minecraft.client.gui.screen.ingame.HandledScreen<?>;
    }

    /** A results screen waiting to be shown (the game was busy when the result came in), or null. */
    public static ResultsScreen takePendingResult() {
        ResultsScreen rs = pendingResult;
        pendingResult = null;
        return rs != null && !rs.dismissed ? rs : null;
    }

    /** Every client tick: brings back a results screen that something other than the player closed. */
    public static void tickPendingResult(MinecraftClient mc) {
        ResultsScreen rs = pendingResult;
        if (rs == null) return;
        if (rs.dismissed || net.minecraft.util.Util.getMeasuringTimeMs() - pendingSince > 90_000) { pendingResult = null; return; }
        // Wait while anything else is open (a loading screen, the server's menu, or a screen opened from the results).
        if (mc.currentScreen != null || mc.world == null) { settledTicks = 0; return; }
        if (++settledTicks < 10) return;
        settledTicks = 0;
        if (rs.visibleMs < 3000) { rs.visibleMs = 0; rs.restartAnimation(); }
        mc.setScreen(rs);
    }

    /** Loads a match's full details (reports included) and opens its results screen. */
    public static void openResult(String matchId) {
        IO.execute(() -> {
            try {
                JsonObject m = Api.get("/api/matches/" + matchId, false, 10);
                MinecraftClient.getInstance().execute(() -> {
                    shownResultId = "";
                    showResult(new MatchView(m, uuid));
                });
            } catch (Api.ApiException e) {
                MinecraftClient.getInstance().execute(() -> Ui.toast("Couldn't load the match", e.getMessage()));
            }
        });
    }

    public static void requestLinkCode(Consumer<String> done) {
        IO.execute(() -> {
            try {
                JsonObject r = Api.post("/api/link/start", new JsonObject(), true);
                String code = r.get("code").getAsString();
                MinecraftClient.getInstance().execute(() -> done.accept(code));
            } catch (Api.ApiException e) {
                MinecraftClient.getInstance().execute(() -> done.accept(null));
            }
        });
    }

    // ================================================================ state long-poll

    public static void startPolling() {
        if (!polling.compareAndSet(false, true)) return;
        IO.execute(() -> {
            try {
                int failures = 0;
                while (true) {
                    try {
                        JsonObject st = Api.get("/api/me/state?wait=20&since=" + version, true, 35);
                        failures = 0;
                        if (conn == Conn.OFFLINE) setConn(Conn.ONLINE, "");   // it was only a blip
                        version = st.get("version").getAsString();
                        clockOffset = st.get("serverTime").getAsLong() - System.currentTimeMillis();
                        boolean keepGoing = applyStateBlocking(st);
                        if (!keepGoing) break;
                    } catch (Api.ApiException e) {
                        handle(e);
                        if (e.status == 401 && !ensureLogin()) break;
                        if (++failures > 30) break;
                        sleepQuietly(Math.min(15_000, 2000L * failures));
                    }
                }
            } finally {
                polling.set(false);
            }
        });
    }

    private static long lastIdleCheck;

    /**
     * High tier test fights are started by staff, not by queueing, so while nothing is being polled the mod checks for
     * an open match every 15 seconds (one cheap request).
     */
    public static void idleTick() {
        if (polling.get() || !online() || Config.get().token == null || Config.get().token.isEmpty()) return;
        long t = System.currentTimeMillis();
        if (t - lastIdleCheck < 15_000) return;
        lastIdleCheck = t;
        IO.execute(Live::pollOnce);
    }

    private static void pollOnce() {
        try {
            JsonObject st = Api.get("/api/me/state?wait=0", true, 10);
            version = st.get("version").getAsString();
            clockOffset = st.get("serverTime").getAsLong() - System.currentTimeMillis();
            if (applyStateBlocking(st)) startPolling();
        } catch (Api.ApiException e) {
            handle(e);
        }
    }

    /** Applies a state on the game thread; returns whether polling should continue. */
    private static boolean applyStateBlocking(JsonObject st) {
        boolean hasQueue = st.has("queue") && st.get("queue").isJsonObject();
        boolean hasMatch = st.has("match") && st.get("match").isJsonObject();
        MinecraftClient.getInstance().submit(() -> {
            if (hasQueue) {
                JsonObject q = st.getAsJsonObject("queue");
                List<String> ms = new ArrayList<>();
                if (q.has("modes") && q.get("modes").isJsonArray()) for (JsonElement e : q.getAsJsonArray("modes")) ms.add(e.getAsString());
                if (ms.isEmpty()) ms.add(q.get("mode").getAsString());
                queue = new Queue(q.get("mode").getAsString(), ms, q.get("joinedAt").getAsLong(), q.get("inQueue").getAsInt());
            } else {
                queue = null;
            }
            if (hasMatch) onMatch(new MatchView(st.getAsJsonObject("match"), uuid));
            else onNoMatch();
        }).join();
        return hasQueue || hasMatch || MatchTracker.active();
    }

    /** A new or updated open match. */
    private static void onMatch(MatchView m) {
        match = m;
        if (!m.open()) {
            onNoMatch();
            return;
        }
        queue = null;
        lastOpenMatchId = m.id;
        MinecraftClient mc = MinecraftClient.getInstance();
        if (!m.id.equals(shownMatchId)) {
            shownMatchId = m.id;
            Ui.sound(SoundEvents.BLOCK_NOTE_BLOCK_PLING, 1.0f);
            Ui.sound(SoundEvents.BLOCK_NOTE_BLOCK_BELL, 1.5f);
            if (!(mc.currentScreen instanceof MatchFoundScreen)) mc.setScreen(new MatchFoundScreen(mc.currentScreen, m));
        }
        MatchTracker.onMatchUpdate(m);
        startPolling();
    }

    /** No open match any more: if we were in one, find out how it ended. */
    private static void onNoMatch() {
        match = null;
        if (lastOpenMatchId.isEmpty()) return;
        String id = lastOpenMatchId;
        lastOpenMatchId = "";
        MatchTracker.onMatchClosed(id);
        IO.execute(() -> {
            try {
                JsonObject m = Api.get("/api/matches/" + id, false, 10);
                MinecraftClient.getInstance().execute(() -> showResult(new MatchView(m, uuid)));
                refreshNow(Config.get().mode);
            } catch (Api.ApiException e) {
                handle(e);
            }
        });
    }

    private static void sleepQuietly(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
