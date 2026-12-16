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
import com.oceranked.Ui;
import com.oceranked.net.Live;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * In-game staff panel. Every request goes through the backend, which checks the staff level (from Discord roles)
 * each time, so nothing here is trusted from the client.
 * Views: overview, reports, player search, bans, players waiting for a high tier test, a player's security profile
 * (with graph and ban), and one match's evidence. A sidebar on the left gets around; actions sit in the header.
 */
public class StaffScreen extends OceScreen {
    enum View { OVERVIEW, REPORTS, SEARCH, BANS, TESTS, PLAYER, MATCH }

    /** A clickable line in the list. */
    record Row(String text, int color, String right, int rightColor, Runnable onClick, boolean header) {
        static Row header(String t) { return new Row(t, Ui.YELLOW, "", 0, null, true); }
        static Row line(String t, int c) { return new Row(t, c, "", 0, null, false); }
    }

    private final Screen parent;
    private View view;
    private String arg;
    private JsonObject data;
    private String error = "", status = "";
    private boolean loading;
    private final List<Row> rows = new ArrayList<>();
    private int scroll;
    private String modeFilter = "";
    private int days = 0;
    private int selectedReport = -1;
    private long selectedDetection = -1;
    private EditBox search;
    private final com.oceranked.Motion.Trigger switched = new com.oceranked.Motion.Trigger();
    private long rowsAt;
    private int rowsCount = -1;
    private String lastQuery = "";

    // layout
    private int listX, listY, listW, listH, graphY, graphH, headerY;
    private boolean compact;
    private static final int ROW_H = 14;
    private static final int SIDE_W = 116;
    private int sideX, contentX, contentW, headerTop;
    private final com.oceranked.widget.ListHighlight navHighlight = new com.oceranked.widget.ListHighlight();
    private final com.oceranked.widget.ListHighlight rowHighlight = new com.oceranked.widget.ListHighlight();
    private final com.oceranked.Motion.Trigger statusShown = new com.oceranked.Motion.Trigger();
    private static final View[] NAV = { View.OVERVIEW, View.REPORTS, View.SEARCH, View.BANS, View.TESTS };
    private static final String[] NAV_NAMES = { "Overview", "Reports", "Players", "Bans", "High tests" };
    private static int openReports, waitingTests;

    public StaffScreen(Screen parent) {
        this(parent, View.OVERVIEW, null);
    }

    private StaffScreen(Screen parent, View view, String arg) {
        super(Component.literal("Staff Panel"));
        this.parent = parent;
        this.view = view;
        this.arg = arg;
    }

    private void go(View v, String a) {
        switched.fire(v.ordinal() >= view.ordinal() ? 1 : -1);
        view = v;
        arg = a;
        data = null;
        rows.clear();
        scroll = 0;
        selectedReport = -1;
        selectedDetection = -1;
        rebuildWidgets();
    }

    @Override
    protected void init() {
        // Sidebar on the left, content on the right. Actions for the open view sit in its header.
        sideX = 10;
        contentX = sideX + SIDE_W + 12;
        contentW = Math.min(width - contentX - 10, 620);
        headerTop = 12;
        int navY = headerTop + 28;
        for (int i = 0; i < NAV.length; i++) {
            final View v = NAV[i];
            addRenderableWidget(new NavItem(sideX + 4, navY + i * 18, SIDE_W - 8, 16, NAV_NAMES[i], () -> go(v, null)));
        }
        addRenderableWidget(com.oceranked.widget.FlatButton.of(Component.literal("Open website"), b -> openSite()).dimensions(sideX + 6, height - 52, SIDE_W - 12, 18).build());
        addRenderableWidget(com.oceranked.widget.FlatButton.of(Component.literal("Back"), b -> onClose()).dimensions(sideX + 6, height - 30, SIDE_W - 12, 18).build());

        listX = contentX;
        listW = contentW;
        listY = headerTop + 34;
        graphH = 0;
        int bottom = height - 12;
        int right = contentX + contentW;

        switch (view) {
            case SEARCH -> {
                search = new EditBox(font, listX + 1, listY + 1, listW - 86, 18, Component.literal("Player name"));
                search.setHint(Component.literal("Search by Minecraft name"));
                search.setValue(lastQuery);
                addRenderableWidget(search);
                setInitialFocus(search);
                addRenderableWidget(com.oceranked.widget.FlatButton.of(Component.literal("Search"), b -> runSearch()).dimensions(right - 80, listY, 80, 20)
                        .style(com.oceranked.widget.FlatButton.Style.PRIMARY).build());
                listY += 26;
            }
            case REPORTS -> {
                addRenderableWidget(com.oceranked.widget.FlatButton.of(Component.literal("Reviewed"), b -> setReport("reviewed")).dimensions(right - 222, headerTop + 2, 70, 18).build());
                addRenderableWidget(com.oceranked.widget.FlatButton.of(Component.literal("Resolve"), b -> setReport("resolved")).dimensions(right - 148, headerTop + 2, 64, 18).build());
                addRenderableWidget(com.oceranked.widget.FlatButton.of(Component.literal("Open player"), b -> openReportedPlayer()).dimensions(right - 80, headerTop + 2, 80, 18)
                        .style(com.oceranked.widget.FlatButton.Style.PRIMARY).build());
            }
            case PLAYER -> {
                boolean banned = data != null && data.has("player") && data.getAsJsonObject("player").get("banned").getAsBoolean();
                addRenderableWidget(com.oceranked.widget.FlatButton.of(Component.literal(banned ? "Unban" : "Ban"), b -> openBan())
                        .dimensions(right - 54, headerTop + 2, 54, 18).style(banned ? com.oceranked.widget.FlatButton.Style.NORMAL : com.oceranked.widget.FlatButton.Style.DANGER).build());
                addRenderableWidget(com.oceranked.widget.FlatButton.of(Component.literal(modeLabel()), b -> { cycleMode(); b.setMessage(Component.literal(modeLabel())); load(); })
                        .dimensions(right - 54 - 4 - 78, headerTop + 2, 78, 18).build());
                addRenderableWidget(com.oceranked.widget.FlatButton.of(Component.literal(daysLabel()), b -> { cycleDays(); b.setMessage(Component.literal(daysLabel())); load(); })
                        .dimensions(right - 54 - 4 - 78 - 4 - 78, headerTop + 2, 78, 18).build());
                compact = height < 320;
                headerY = listY;
                graphY = listY + (compact ? 34 : 74);
                graphH = compact ? 38 : Math.max(50, Math.min(90, height / 4));
                listY = graphY + graphH + 6;
                int by = bottom - 18;
                addRenderableWidget(com.oceranked.widget.FlatButton.of(Component.literal("Confirm flag"), b -> setDetection("confirmed")).dimensions(listX, by, 90, 18).build());
                addRenderableWidget(com.oceranked.widget.FlatButton.of(Component.literal("Dismiss flag"), b -> setDetection("dismissed")).dimensions(listX + 94, by, 90, 18).build());
                bottom = by - 6;
            }
            case MATCH -> {
                int by = bottom - 18;
                addRenderableWidget(com.oceranked.widget.FlatButton.of(Component.literal("Win: player 1"), b -> resolve(0)).dimensions(listX, by, 92, 18).build());
                addRenderableWidget(com.oceranked.widget.FlatButton.of(Component.literal("Win: player 2"), b -> resolve(1)).dimensions(listX + 96, by, 92, 18).build());
                addRenderableWidget(com.oceranked.widget.FlatButton.of(Component.literal("Void match"), b -> resolve(-1)).dimensions(listX + 192, by, 80, 18)
                        .style(com.oceranked.widget.FlatButton.Style.DANGER).build());
                addRenderableWidget(com.oceranked.widget.FlatButton.of(Component.literal("Watch replay"), b -> minecraft.gui.setScreen(new ReplayViewerScreen(this, arg))).dimensions(right - 92, headerTop + 2, 92, 18).build());
                bottom = by - 6;
            }
            default -> { }
        }
        listH = Math.max(40, bottom - listY);
        if (data == null && !loading) load();
        else buildRows();
    }

    // ---------------------------------------------------------------- loading

    private void load() {
        String path = switch (view) {
            case OVERVIEW -> "/overview";
            case REPORTS -> "/reports?status=all";
            case SEARCH -> lastQuery.length() >= 2 ? "/players?q=" + lastQuery : null;
            case PLAYER -> "/players/" + arg + "?mode=" + modeFilter + (days > 0 ? "&days=" + days : "");
            case MATCH -> "/matches/" + arg;
            case BANS -> "/bans";
            case TESTS -> "/high-tests/waiting";
        };
        if (path == null) { buildRows(); return; }
        loading = true;
        error = "";
        View requested = view;
        Live.staff(path, null, json -> {
            loading = false;
            if (view != requested) return;
            data = json;
            // The player view's header buttons depend on the data (Ban or Unban).
            if (view == View.PLAYER) rebuildWidgets();
            else buildRows();
        }, err -> {
            loading = false;
            error = err;
        });
    }

    private void runSearch() {
        lastQuery = search.getValue().trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_]", "");
        load();
    }

    private void post(String path, JsonObject body, String done) {
        status = "Saving…";
        statusShown.fire();
        Live.staff(path, body, ok -> { status = done; statusShown.fire(); load(); }, err -> { status = ""; error = err; statusShown.fire(); });
    }

    private void setReport(String st) {
        if (selectedReport < 0) { status = "Click a report first."; return; }
        JsonObject b = new JsonObject();
        b.addProperty("status", st);
        post("/reports/" + selectedReport, b, "Report #" + selectedReport + " marked " + st + ".");
    }

    private void openReportedPlayer() {
        if (selectedReport < 0 || data == null) { status = "Click a report first."; return; }
        for (JsonElement e : data.getAsJsonArray("reports")) {
            JsonObject r = e.getAsJsonObject();
            if (r.get("id").getAsInt() == selectedReport) { go(View.PLAYER, s(r, "reported")); return; }
        }
    }

    private void setDetection(String st) {
        if (selectedDetection < 0) { status = "Click a flag in the list first."; return; }
        JsonObject b = new JsonObject();
        b.addProperty("status", st);
        post("/detections/" + selectedDetection, b, "Flag " + st + ".");
    }

    private void openBan() {
        if (data == null || !data.has("player")) return;
        JsonObject p = data.getAsJsonObject("player");
        minecraft.gui.setScreen(new BanDialog(this, s(p, "uuid"), s(p, "name"), p.get("banned").getAsBoolean(), done -> {
            status = done;
            statusShown.fire();
            data = null;
            load();
        }));
    }

    private void resolve(int side) {
        if (data == null || !data.has("players")) return;
        JsonObject b = new JsonObject();
        if (side < 0) b.addProperty("winner", "void");
        else b.addProperty("winner", data.getAsJsonArray("players").get(side).getAsJsonObject().get("uuid").getAsString());
        post("/matches/" + arg + "/resolve", b, side < 0 ? "Match voided." : "Match resolved.");
    }

    private void openSite() {
        String hash = switch (view) {
            case PLAYER -> "#player/" + arg;
            case MATCH -> "#match/" + arg;
            default -> "";
        };
        // Ask for a one-time login link so the website opens already signed in.
        JsonObject b = new JsonObject();
        b.addProperty("go", hash.isEmpty() ? "overview" : hash.substring(1));
        Live.staff("/weblink", b, r -> Util.getPlatform().openUri(r.get("url").getAsString()),
                err -> Util.getPlatform().openUri(Config.api() + "/admin" + hash));
    }

    private String modeLabel() {
        return modeFilter.isEmpty() ? "All modes" : ModeInfo.of(modeFilter).name();
    }

    private void cycleMode() {
        int i = modeFilter.isEmpty() ? -1 : ModeInfo.indexOf(modeFilter);
        i++;
        modeFilter = i >= ModeInfo.ALL.size() ? "" : ModeInfo.ALL.get(i).id();
    }

    private String daysLabel() {
        return days == 0 ? "All time" : "Last " + days + " days";
    }

    private void cycleDays() {
        days = days == 0 ? 7 : days == 7 ? 30 : days == 30 ? 90 : 0;
    }

    // ---------------------------------------------------------------- rows

    private void buildRows() {
        rows.clear();
        if (data == null) return;
        switch (view) {
            case OVERVIEW -> overviewRows();
            case REPORTS -> reportRows();
            case SEARCH -> {
                for (JsonElement e : arr(data, "players")) {
                    JsonObject p = e.getAsJsonObject();
                    String uuid = s(p, "uuid");
                    rows.add(new Row(s(p, "name") + (p.get("banned").getAsInt() == 1 ? "  [banned]" : ""), Ui.WHITE,
                            "suspicion " + p.get("suspicion").getAsInt() + "%", suspicionColor(p.get("suspicion").getAsInt()), () -> go(View.PLAYER, uuid), false));
                }
                if (rows.isEmpty()) rows.add(Row.line(lastQuery.isEmpty() ? "Type a name and press Search." : "No players found.", Ui.GRAY));
            }
            case PLAYER -> playerRows();
            case MATCH -> matchRows();
            case BANS -> {
                for (JsonElement e : arr(data, "bans")) {
                    JsonObject b = e.getAsJsonObject();
                    String uuid = s(b, "uuid");
                    long until = num(b, "until") > 0 ? (long) num(b, "until") : 0;
                    rows.add(new Row(s(b, "name") + "  ·  " + s(b, "reason") + (s(b, "note").isEmpty() ? "" : "  ·  " + s(b, "note")), Ui.WHITE,
                            until > 0 ? Math.max(0, (until - System.currentTimeMillis()) / 86_400_000L + 1) + " days left" : "permanent", Ui.RED, () -> go(View.PLAYER, uuid), false));
                }
                if (rows.isEmpty()) rows.add(Row.line("Nobody is banned.", Ui.GRAY));
            }
            case TESTS -> {
                rows.add(Row.header("Waiting for a high tier test (record results on the website)"));
                for (JsonElement e : arr(data, "waiting")) {
                    JsonObject t = e.getAsJsonObject();
                    String uuid = s(t, "uuid");
                    rows.add(new Row(s(t, "name") + "  ·  " + ModeInfo.of(s(t, "mode")).name() + "  ·  " + s(t, "rank") + " → " + s(t, "target")
                            + (t.get("linked").getAsBoolean() ? "" : "  ·  not linked to Discord"), Ui.WHITE, s(t, "region"), Ui.GRAY, () -> go(View.PLAYER, uuid), false));
                }
                if (arr(data, "waiting").isEmpty()) rows.add(Row.line("Nobody is waiting.", Ui.GRAY));
            }
        }
        if (view == View.OVERVIEW && data.has("counts")) {
            JsonObject c = data.getAsJsonObject("counts");
            openReports = c.has("openReports") ? c.get("openReports").getAsInt() : 0;
            waitingTests = c.has("waitingTests") ? c.get("waitingTests").getAsInt() : 0;
        }
    }

    private void emptyIfNone(int before, String text) {
        if (rows.size() == before) rows.add(Row.line(text, Ui.DARK_GRAY));
    }

    private void overviewRows() {
        JsonObject c = data.getAsJsonObject("counts");
        rows.add(Row.line(c.get("players").getAsInt() + " players · " + c.get("matches").getAsInt() + " matches · " + c.get("live").getAsInt()
                + " live · " + c.get("openReports").getAsInt() + " open reports", Ui.GRAY));
        rows.add(Row.header("Matches waiting for staff"));
        int disputesStart = rows.size();
        for (JsonElement e : arr(data, "disputes")) {
            JsonObject d = e.getAsJsonObject();
            String id = s(d, "id");
            String why = d.has("verification") && d.get("verification").isJsonObject() ? String.join("; ", strings(d.getAsJsonObject("verification").getAsJsonArray("reasons"))) : "clients disagree";
            rows.add(new Row(ModeInfo.of(s(d, "mode")).name() + " · " + s(d, "n1") + " vs " + s(d, "n2") + " · " + why, Ui.GOLD, id, Ui.DARK_GRAY, () -> go(View.MATCH, id), false));
        }
        emptyIfNone(disputesStart, "Nothing waiting.");
        rows.add(Row.header("Open reports"));
        int reportsStart = rows.size();
        for (JsonElement e : arr(data, "reports")) {
            JsonObject r = e.getAsJsonObject();
            String uuid = s(r, "reported");
            rows.add(new Row("#" + r.get("id").getAsInt() + " " + s(r, "reported_name") + " · " + s(r, "reason") + " · by " + s(r, "reporter_name"),
                    Ui.WHITE, s(r, "status"), Ui.GRAY, () -> go(View.PLAYER, uuid), false));
        }
        emptyIfNone(reportsStart, "No open reports.");
        rows.add(Row.header("Highest suspicion"));
        int suspectsStart = rows.size();
        for (JsonElement e : arr(data, "suspects")) {
            JsonObject p = e.getAsJsonObject();
            String uuid = s(p, "uuid");
            int sus = p.get("suspicion").getAsInt();
            rows.add(new Row(s(p, "name"), Ui.WHITE, sus + "%", suspicionColor(sus), () -> go(View.PLAYER, uuid), false));
        }
        emptyIfNone(suspectsStart, "Nobody flagged.");
        rows.add(Row.header("Recent alerts (7 days)"));
        int alertsStart = rows.size();
        for (JsonElement e : arr(data, "alerts")) {
            JsonObject a = e.getAsJsonObject();
            String uuid = s(a, "uuid");
            rows.add(new Row(s(a, "label") + " · " + s(a, "name") + " · " + s(a, "summary"), "integrity".equals(s(a, "kind")) ? Ui.RED : Ui.GOLD,
                    ago(a.get("last_seen").getAsLong()), Ui.DARK_GRAY, () -> go(View.PLAYER, uuid), false));
        }
        emptyIfNone(alertsStart, "No alerts this week.");
    }

    private void reportRows() {
        for (JsonElement e : arr(data, "reports")) {
            JsonObject r = e.getAsJsonObject();
            int id = r.get("id").getAsInt();
            String st = s(r, "status");
            rows.add(new Row("#" + id + " " + s(r, "reported_name") + " · " + s(r, "reason") + " · by " + s(r, "reporter_name")
                    + (s(r, "details").isEmpty() ? "" : " · \"" + s(r, "details") + "\""),
                    st.equals("open") ? Ui.WHITE : st.equals("reviewed") ? Ui.GOLD : Ui.GRAY, st, st.equals("resolved") ? Ui.GREEN : Ui.GRAY,
                    () -> { selectedReport = id; buildRows(); }, false));
        }
        if (rows.isEmpty()) rows.add(Row.line("No reports.", Ui.GRAY));
    }

    private void playerRows() {
        JsonObject sus = data.getAsJsonObject("suspicion");
        rows.add(Row.header("Why the suspicion rate is " + sus.get("mode").getAsInt() + "% (each flag's points after confidence, age and review)"));
        for (JsonElement e : arr(sus, "contributions")) {
            JsonObject c = e.getAsJsonObject();
            long id = c.get("id").getAsLong();
            rows.add(new Row(s(c, "label") + " · " + s(c, "summary"),
                    "integrity".equals(s(c, "kind")) ? Ui.RED : Ui.GOLD,
                    String.format(Locale.ROOT, "%.1f pts · %s", c.get("points").getAsDouble(), s(c, "status")), Ui.GRAY,
                    () -> { selectedDetection = id; buildRows(); }, false));
        }
        if (arr(sus, "contributions").isEmpty()) rows.add(Row.line("No flags on record.", Ui.GREEN));
        rows.add(Row.header("Reports against this player"));
        for (JsonElement e : arr(data, "reports")) {
            JsonObject r = e.getAsJsonObject();
            rows.add(Row.line("#" + r.get("id").getAsInt() + " " + s(r, "reason") + " by " + s(r, "reporter_name") + " · " + s(r, "status") + " · " + ago(r.get("created_at").getAsLong()), Ui.WHITE));
        }
        rows.add(Row.header("Matches (newest first, click to inspect)"));
        JsonArray ms = arr(data, "matches");
        for (int i = ms.size() - 1; i >= 0; i--) {
            JsonObject m = ms.get(i).getAsJsonObject();
            String id = s(m, "match_id");
            int won = m.get("won").getAsInt();
            boolean flagged = m.has("suspicious") && m.get("suspicious").isJsonObject();
            rows.add(new Row((won == 1 ? "W " : won == 0 ? "L " : "D ") + ModeInfo.of(s(m, "mode")).name() + " vs " + s(m, "opponent_name")
                    + " · hits " + n(m, "hits") + " missed " + n(m, "misses") + " · acc " + pct(m, "accuracy") + " · gap " + n(m, "avg_hit_gap") + "ms",
                    flagged ? Ui.GOLD : won == 1 ? Ui.WHITE : Ui.GRAY, flagged ? "flagged" : ago(m.get("ended_at").getAsLong()),
                    flagged ? Ui.RED : Ui.DARK_GRAY, () -> go(View.MATCH, id), false));
        }
        rows.add(Row.header("Opponents"));
        for (JsonElement e : arr(data, "opponents")) {
            JsonObject o = e.getAsJsonObject();
            rows.add(Row.line(s(o, "name") + " · " + o.get("matches").getAsInt() + " matches · " + o.get("wins").getAsInt() + " wins · acc " + pct(o, "accuracy"), Ui.WHITE));
        }
        if (data.has("integrity") && data.get("integrity").isJsonObject()) {
            JsonObject in = data.getAsJsonObject("integrity");
            rows.add(Row.header("Client (latest integrity report)"));
            if (in.has("java")) rows.add(Row.line("Java " + s(in.getAsJsonObject("java"), "version") + " · " + s(in.getAsJsonObject("java"), "vm"), Ui.GRAY));
            for (JsonElement e : arr(in, "agents")) rows.add(Row.line("Agent: " + s(e.getAsJsonObject(), "value"), Ui.RED));
            if (in.has("attach") && in.get("attach").isJsonObject()) {
                JsonObject a = in.getAsJsonObject("attach");
                rows.add(Row.line("Attach listener: " + s(a, "attachListener") + " · dynamic agent loading: " + s(a, "dynamicAgentLoading"), Ui.GRAY));
            }
            List<String> mods = new ArrayList<>();
            for (JsonElement e : arr(in, "mods")) mods.add(s(e.getAsJsonObject(), "id"));
            rows.add(Row.line(mods.size() + " mods: " + String.join(", ", mods), Ui.GRAY));
        }
    }

    private void matchRows() {
        JsonArray players = arr(data, "players");
        String n1 = s(players.get(0).getAsJsonObject(), "name"), n2 = s(players.get(1).getAsJsonObject(), "name");
        rows.add(Row.line(ModeInfo.of(s(data, "mode")).name() + " · first to " + n(data, "firstTo") + " · " + s(data, "status")
                + " · player 1 = " + n1 + ", player 2 = " + n2, Ui.WHITE));
        if (data.has("verification") && data.get("verification").isJsonObject()) {
            JsonObject v = data.getAsJsonObject("verification");
            rows.add(Row.line("Gamemode: " + s(v, "status") + (arr(v, "reasons").isEmpty() ? "" : " · " + String.join("; ", strings(arr(v, "reasons")))),
                    "verified".equals(s(v, "status")) ? Ui.GREEN : Ui.GOLD));
        }
        for (String f : strings(arr(data, "flags"))) rows.add(Row.line("Note: " + f, Ui.GRAY));
        JsonObject analysis = data.has("analysis") && data.get("analysis").isJsonObject() ? data.getAsJsonObject("analysis") : null;
        for (JsonElement pe : players) {
            JsonObject p = pe.getAsJsonObject();
            String uuid = s(p, "uuid");
            int sus = data.getAsJsonObject("suspicion").has(uuid) ? data.getAsJsonObject("suspicion").get(uuid).getAsInt() : 0;
            rows.add(new Row(s(p, "name") + " · suspicion " + sus + "%", Ui.YELLOW, "open profile", Ui.AQUA, () -> go(View.PLAYER, uuid), true));
            if (analysis != null && analysis.has("combat") && analysis.getAsJsonObject("combat").has(uuid)) {
                JsonObject c = analysis.getAsJsonObject("combat").getAsJsonObject(uuid);
                rows.add(Row.line("Hits " + n(c, "hits") + " · missed " + n(c, "misses") + " · accuracy " + pct(c, "accuracy")
                        + " · avg delay " + n(c, "avgHitGap") + " ms · consistency (CV) " + n(c, "hitGapCv"), Ui.WHITE));
                JsonObject r = c.getAsJsonObject("reaction");
                rows.add(Row.line("TBot: score " + n(c, "tbotScore") + " · " + pct(r, "fastShare") + " of " + n(r, "samples") + " attacks within 0-1 ticks · mean "
                        + n(r, "meanTicks") + " ticks", Ui.WHITE));
                rows.add(Row.line("Reach avg " + n(c, "avgReach") + " max " + n(c, "maxReach") + " · past weapon reach: " + n(c, "farHits")
                        + " · stuns " + n(c, "stuns") + " · slams " + n(c, "slams") + " · peak CPS " + n(c, "maxCps"), Ui.WHITE));
                StringBuilder tl = new StringBuilder("Hit timings: ");
                int k = 0;
                for (JsonElement h : arr(c, "timeline")) {
                    if (k++ >= 24) { tl.append("…"); break; }
                    JsonObject ho = h.getAsJsonObject();
                    tl.append(String.format(Locale.ROOT, "%.2fs", ho.get("t").getAsDouble() / 1000));
                    if (ho.has("gap") && !ho.get("gap").isJsonNull()) tl.append("(+").append(ho.get("gap").getAsInt()).append(")");
                    tl.append(" ");
                }
                rows.add(Row.line(tl.toString(), Ui.GRAY));
            }
        }
        rows.add(Row.header("Flags from this match"));
        for (JsonElement e : arr(data, "detections")) {
            JsonObject d = e.getAsJsonObject();
            rows.add(Row.line(s(d, "label") + " · " + s(d, "name") + " · " + Math.round(d.get("confidence").getAsDouble() * 100) + "% · " + s(d, "summary"),
                    "integrity".equals(s(d, "kind")) ? Ui.RED : Ui.GOLD));
        }
        if (arr(data, "detections").isEmpty()) rows.add(Row.line("None.", Ui.GREEN));
    }

    // ---------------------------------------------------------------- render

    @Override
    public void extractRenderState(GuiGraphicsExtractor ctx, int mouseX, int mouseY, float delta) {
        extractBackground(ctx, mouseX, mouseY, delta); // sets up this screen's fade (the background itself is already drawn)
        // Sidebar.
        Ui.panel(ctx, sideX, headerTop, SIDE_W, height - headerTop - 8);
        Ui.label(ctx, "Staff · " + Live.staffLevelName, sideX + 10, headerTop + 12);
        int sel = -1;
        View navView = view == View.PLAYER || view == View.MATCH ? null : view;
        for (int i = 0; i < NAV.length; i++) if (NAV[i] == navView) sel = i;
        navHighlight.draw(ctx, sideX + 4, SIDE_W - 8, headerTop + 28, 18, NAV.length, sel, mouseX, mouseY, height);

        // Header: title, what it's for, and the view's actions (buttons, drawn with the children).
        String[] t = titles();
        Ui.bigTextBold(ctx, t[0], contentX, headerTop + 2, 1.5f, Ui.WHITE);
        int actions = view == View.PLAYER || view == View.REPORTS ? 230 : view == View.MATCH ? 100 : 0;
        Ui.text(ctx, clip(t[1], contentW - actions), contentX, headerTop + 18, Ui.GRAY);
        if (view == View.PLAYER && data != null && data.has("player")) drawPlayerHeader(ctx, mouseX, mouseY);

        Ui.panel(ctx, listX, listY, listW, listH);
        // The list's contents slide over when switching views, and new results fade in a few rows at a time.
        float sw = com.oceranked.Motion.outCubic(switched.progress(com.oceranked.Motion.BASE));
        if (rows.size() != rowsCount) {
            rowsCount = rows.size();
            rowsAt = com.oceranked.Motion.now();
        }
        Ui.pushAlpha(sw);
        ctx.pose().pushMatrix();
        ctx.pose().translate(switched.direction() * 8f * (1f - sw), 0);
        ctx.enableScissor(listX + 1, listY + 1, listX + listW - 1, listY + listH - 1);
        int top = listY + 3 - scroll;
        // Hover and selection backgrounds (selected report or flag).
        int selectedRow = -1;
        for (int i = 0; i < rows.size(); i++) {
            String txt = rows.get(i).text();
            if ((view == View.REPORTS && selectedReport >= 0 && txt.startsWith("#" + selectedReport + " "))
                    || (view == View.PLAYER && selectedDetection >= 0 && i == detectionRow(selectedDetection))) selectedRow = i;
        }
        int hoverRow = mouseX >= listX && mouseX < listX + listW && mouseY >= listY && mouseY < listY + listH ? (int) Math.floor((mouseY - top) / (double) ROW_H) : -1;
        if (hoverRow >= 0 && (hoverRow >= rows.size() || rows.get(hoverRow).onClick() == null)) hoverRow = -1;
        rowHighlight.draw(ctx, listX, listW, top, ROW_H, rows.size(), selectedRow, hoverRow >= 0 ? mouseX : -1, hoverRow >= 0 ? mouseY : -1, listY + listH + ROW_H);
        int y = top;
        int index = 0;
        for (Row r : rows) {
            float rv = com.oceranked.Motion.outCubic(com.oceranked.Motion.progress(rowsAt + Math.min(index++, 20) * 12L, com.oceranked.Motion.BASE));
            if (y > listY - ROW_H && y < listY + listH) {
                Ui.pushAlpha(rv);
                if (r.header()) {
                    if (y > listY + 4) Ui.divider(ctx, listX + 8, y + 1, listW - 16);
                    Ui.label(ctx, r.text(), listX + 8, y + 5);
                } else {
                    int rightW = r.right().isEmpty() ? 0 : Ui.width(r.right()) + 8;
                    boolean clickable = r.onClick() != null;
                    Ui.text(ctx, clip(r.text(), listW - 22 - rightW), listX + 9, y + 4, r.color());
                    if (!r.right().isEmpty()) Ui.textRight(ctx, r.right(), listX + listW - (clickable ? 16 : 8), y + 4, r.rightColor());
                    if (clickable) Ui.textRight(ctx, "›", listX + listW - 6, y + 4, hoverRow == index - 1 ? Ui.ACCENT : Ui.DARK_GRAY);
                }
                Ui.popAlpha();
            }
            y += ROW_H;
        }
        ctx.disableScissor();
        ctx.pose().popMatrix();
        Ui.popAlpha();
        if (loading) Ui.loading(ctx, "Loading", listX + listW / 2, listY + listH / 2);
        for (var child : children()) if (child instanceof net.minecraft.client.gui.components.Renderable d) d.extractRenderState(ctx, mouseX, mouseY, delta);
        // Status: a pill at the bottom that fades out after a few seconds.
        String foot = !error.isEmpty() ? error : status;
        float age = statusShown.progress(4000);
        if (!foot.isEmpty() && (age < 1f || !error.isEmpty() || foot.endsWith("…"))) {
            float a = error.isEmpty() && !foot.endsWith("…") ? 1f - com.oceranked.Motion.inCubic(Math.max(0, (age - 0.8f) / 0.2f)) : 1f;
            Ui.pushAlpha(a * com.oceranked.Motion.outCubic(statusShown.progress(com.oceranked.Motion.BASE)));
            int w = Ui.width(foot) + 20, px = contentX + contentW - w, py = headerTop + 23;
            Ui.fill(ctx, px, py, px + w, py + 16, 0xF0121820);
            Ui.outline(ctx, px, py, w, 16, error.isEmpty() ? Ui.withAlpha(Ui.GREEN, 0.6f) : Ui.withAlpha(Ui.RED, 0.7f));
            Ui.text(ctx, foot, px + 10, py + 4, error.isEmpty() ? Ui.WHITE : Ui.RED);
            Ui.popAlpha();
        }
    }

    private int detectionRow(long id) {
        if (data == null || !data.has("suspicion")) return -1;
        JsonArray cs = arr(data.getAsJsonObject("suspicion"), "contributions");
        for (int i = 0; i < cs.size(); i++) if (cs.get(i).getAsJsonObject().get("id").getAsLong() == id) return i + 1; // after the header row
        return -1;
    }

    private String[] titles() {
        return switch (view) {
            case OVERVIEW -> new String[]{"Overview", "What needs attention. Suspicion rates are investigation scores, not proof."};
            case REPORTS -> new String[]{"Reports", "Click a report, then mark it reviewed or resolved."};
            case SEARCH -> new String[]{"Players", "Search by Minecraft name, then open a player."};
            case BANS -> new String[]{"Bans", "Everyone banned from ranked. Timed bans lift themselves."};
            case TESTS -> new String[]{"High tier tests", "Players waiting for an LT2+ test. Record results on the website."};
            case PLAYER -> new String[]{"Player", "Security profile. Click a flag to confirm or dismiss it."};
            case MATCH -> new String[]{"Match " + arg, "Evidence from both clients."};
        };
    }

    /** A sidebar entry: label, with a count badge for things that need attention. */
    private static final class NavItem extends com.oceranked.widget.FlatButton {
        NavItem(int x, int y, int w, int h, String label, Runnable run) {
            super(x, y, w, h, net.minecraft.network.chat.Component.literal(label), b -> run.run());
        }

        @Override
        protected boolean flashOnPress() {
            return false;
        }

        @Override
        protected void drawContent(GuiGraphicsExtractor ctx, int mouseX, int mouseY, float delta) {
            String label = getMessage().getString();
            float k = hoverAmount();
            Ui.text(ctx, label, getX() + 8 + Math.round(2 * k), getY() + 5, Ui.lerpColor(Ui.GRAY, Ui.WHITE, k));
            int count = label.equals("Reports") ? openReports : label.equals("High tests") ? waitingTests : 0;
            if (count > 0) {
                String c = String.valueOf(count);
                int w = Ui.width(c) + 8, x = getX() + getWidth() - w - 4;
                Ui.fill(ctx, x, getY() + 3, x + w, getY() + 13, label.equals("Reports") ? 0x55E0605A : 0x553FB6D3);
                Ui.text(ctx, c, x + 4, getY() + 5, Ui.WHITE);
            }
        }
    }

    private void drawPlayerHeader(GuiGraphicsExtractor ctx, int mouseX, int mouseY) {
        JsonObject p = data.getAsJsonObject("player");
        JsonObject sus = data.getAsJsonObject("suspicion");
        int x = listX, y = headerY;
        Ui.playerHead(ctx, s(p, "uuid"), x, y, 20);
        String region = s(p, "region");
        int nameEnd = Ui.parts(ctx, x + 26, y + 1, s(p, "name"), Ui.WHITE, region.isEmpty() || region.equals("OCE") ? "" : "  " + region, Ui.GOLD);
        JsonObject ban = p.has("ban") && p.get("ban").isJsonObject() ? p.getAsJsonObject("ban") : null;
        if (ban != null) {
            long until = num(ban, "until") > 0 ? (long) num(ban, "until") : 0;
            Ui.text(ctx, "  Banned: " + s(ban, "reasonName") + (until > 0 ? " · " + Math.max(1, (until - System.currentTimeMillis()) / 86_400_000L + 1) + " days left" : " · permanent"), nameEnd, y + 1, Ui.RED);
        }
        List<String> seen = strings(arr(p, "countries"));
        Ui.text(ctx, "Mod " + s(p, "modVersion") + " · no-shows " + n(p, "noShows") + (seen.size() > 1 ? " · connected from " + String.join(", ", seen) : ""), x + 26, y + 11,
                seen.size() > 1 ? Ui.GOLD : Ui.GRAY);
        int rate = sus.get("mode").getAsInt();
        if (compact) {
            // Small window: rate next to the name, summary hidden (it's on the website and in the list below).
            int nx = x + 26 + Ui.width(s(p, "name") + "  ") + 30;
            Ui.parts(ctx, Math.min(nx, listX + listW - 330), y + 22, "Suspicion ", Ui.GRAY, rate + "%", suspicionColor(rate),
                    " · overall " + sus.get("overall").getAsInt() + "%", Ui.GRAY);
            drawGraph(ctx, mouseX, mouseY);
            return;
        }
        Ui.bigText(ctx, rate + "%", x, y + 26, 2f, suspicionColor(rate));
        Ui.text(ctx, "suspicion" + (modeFilter.isEmpty() ? "" : " in " + ModeInfo.of(modeFilter).name()) + " · overall " + sus.get("overall").getAsInt() + "%",
                x + 4 + Ui.width(rate + "%") * 2, y + 32, Ui.GRAY);
        // Summary like the website: Boosting / JVM / TBot / Hit timing / OpSec...
        JsonObject sum = sus.getAsJsonObject("summary");
        int sx = x + 200, sy = y + 22, col = 0, colW = (listW - 200) / 2;
        for (var e : sum.entrySet()) {
            String v = e.getValue().getAsString();
            boolean bad = !(v.startsWith("Not") || v.equals("Normal") || v.equals("None"));
            String key = clip(e.getKey() + ": ", colW - Ui.width(v) - 6);
            Ui.parts(ctx, sx + (col % 2) * colW, sy + (col / 2) * 10, key, Ui.GRAY, v, bad ? Ui.RED : Ui.GREEN);
            col++;
        }
        drawGraph(ctx, mouseX, mouseY);
    }

    /** Match-by-match graph: accuracy line, hits landed (green) and missed (red) bars, flagged matches marked. */
    private void drawGraph(GuiGraphicsExtractor ctx, int mouseX, int mouseY) {
        JsonArray ms = arr(data, "matches");
        int x = listX, y = graphY, w = listW, h = graphH;
        Ui.inset(ctx, x, y, w, h);
        if (!compact) Ui.text(ctx, "Accuracy (line) · hits landed / missed (bars) · red = flagged match · click a point", x + 3, y - 10, Ui.GRAY);
        if (ms.isEmpty()) { Ui.textCentered(ctx, "No recorded matches" + (modeFilter.isEmpty() ? "" : " in this mode"), x + w / 2, y + h / 2 - 4, Ui.DARK_GRAY); return; }
        int n = ms.size();
        float step = (w - 12f) / Math.max(1, n - 1);
        double maxHits = 1;
        for (JsonElement e : ms) { JsonObject m = e.getAsJsonObject(); maxHits = Math.max(maxHits, num(m, "hits") + num(m, "misses")); }
        // baseline accuracy
        double base = 0; int cnt = 0;
        for (JsonElement e : ms) { double a = num(e.getAsJsonObject(), "accuracy"); if (a >= 0) { base += a; cnt++; } }
        if (cnt > 0) {
            int by = y + h - 4 - (int) Math.round(base / cnt * (h - 8));
            for (int xx = x + 2; xx < x + w - 2; xx += 4) com.oceranked.Ui.fill(ctx, xx, by, xx + 2, by + 1, 0x80FFFF55);
            Ui.textRight(ctx, "baseline " + Math.round(base / cnt * 100) + "%", x + w - 3, by - 9, Ui.YELLOW);
        }
        int prevX = -1, prevY = -1;
        hoveredMatch = null;
        for (int i = 0; i < n; i++) {
            JsonObject m = ms.get(i).getAsJsonObject();
            int px = x + 6 + Math.round(i * step);
            double hits = num(m, "hits"), miss = num(m, "misses");
            if (hits >= 0) {
                int hh = (int) Math.round(Math.max(0, hits) / maxHits * (h - 8) * 0.5);
                int mh = (int) Math.round(Math.max(0, miss) / maxHits * (h - 8) * 0.5);
                int bw = Math.max(1, Math.min(4, (int) step - 1));
                com.oceranked.Ui.fill(ctx, px - bw, y + h - 2 - hh, px, y + h - 2, 0x8055FF55);
                com.oceranked.Ui.fill(ctx, px, y + h - 2 - mh, px + bw, y + h - 2, 0x80FF5555);
            }
            double acc = num(m, "accuracy");
            boolean flagged = m.has("suspicious") && m.get("suspicious").isJsonObject();
            if (acc >= 0) {
                int py = y + h - 4 - (int) Math.round(acc * (h - 8));
                if (prevX >= 0) line(ctx, prevX, prevY, px, py, 0xFF55FFFF);
                com.oceranked.Ui.fill(ctx, px - 1, py - 1, px + 2, py + 2, flagged ? 0xFFFF5555 : m.get("won").getAsInt() == 1 ? 0xFFFFFFFF : 0xFF888888);
                if (Math.abs(mouseX - px) <= Math.max(2, step / 2) && mouseY >= y && mouseY < y + h) hoveredMatch = m;
                prevX = px; prevY = py;
            }
            if (flagged) com.oceranked.Ui.fill(ctx, px - 1, y + 1, px + 2, y + 4, 0xFFFF5555);
        }
        if (hoveredMatch != null) {
            JsonObject m = hoveredMatch;
            String tip = ModeInfo.of(s(m, "mode")).name() + " vs " + s(m, "opponent_name") + " · " + (m.get("won").getAsInt() == 1 ? "win" : "loss")
                    + " · acc " + pct(m, "accuracy") + " · " + n(m, "hits") + "/" + n(m, "misses")
                    + (m.has("suspicious") && m.get("suspicious").isJsonObject() ? " · " + strings(m.getAsJsonObject("suspicious").getAsJsonArray("labels")) : "");
            int tw = Ui.width(tip) + 6;
            int tx = Math.max(2, Math.min(mouseX + 6, width - tw - 2));
            com.oceranked.Ui.fill(ctx, tx, mouseY - 12, tx + tw, mouseY - 1, 0xE0000000);
            Ui.text(ctx, tip, tx + 3, mouseY - 10, Ui.WHITE);
        }
    }

    private JsonObject hoveredMatch;

    private static void line(GuiGraphicsExtractor ctx, int x0, int y0, int x1, int y1, int color) {
        int steps = Math.max(Math.abs(x1 - x0), Math.abs(y1 - y0));
        for (int i = 0; i <= steps; i++) {
            int x = x0 + (steps == 0 ? 0 : (x1 - x0) * i / steps), y = y0 + (steps == 0 ? 0 : (y1 - y0) * i / steps);
            com.oceranked.Ui.fill(ctx, x, y, x + 1, y + 1, color);
        }
    }

    // ---------------------------------------------------------------- input

    @Override
    public boolean mouseClicked(MouseButtonEvent click, boolean doubled) {
        if (super.mouseClicked(click, doubled)) return true;
        if (click.button() != 0) return false;
        if (view == View.PLAYER && hoveredMatch != null) { go(View.MATCH, s(hoveredMatch, "match_id")); return true; }
        double mx = click.x(), my = click.y();
        if (mx < listX || mx >= listX + listW || my < listY || my >= listY + listH) return false;
        int idx = (int) Math.floor((my - listY - 3 + scroll) / ROW_H);
        if (idx >= 0 && idx < rows.size() && rows.get(idx).onClick() != null) {
            Ui.sound(net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK.value(), 1f);
            rows.get(idx).onClick().run();
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        int max = Math.max(0, rows.size() * ROW_H - listH + 6);
        scroll = (int) Math.max(0, Math.min(max, scroll - verticalAmount * ROW_H * 3));
        return true;
    }

    @Override
    public boolean keyPressed(net.minecraft.client.input.KeyEvent input) {
        if (view == View.SEARCH && search != null && search.isFocused() && (input.key() == 257 || input.key() == 335)) { runSearch(); return true; }
        return super.keyPressed(input);
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(parent);
    }

    // ---------------------------------------------------------------- helpers

    private static JsonArray arr(JsonObject o, String k) {
        return o != null && o.has(k) && o.get(k).isJsonArray() ? o.getAsJsonArray(k) : new JsonArray();
    }

    private static List<String> strings(JsonArray a) {
        List<String> out = new ArrayList<>();
        if (a != null) for (JsonElement e : a) out.add(e.isJsonPrimitive() ? e.getAsString() : e.toString());
        return out;
    }

    private static String s(JsonObject o, String k) {
        return o != null && o.has(k) && !o.get(k).isJsonNull() ? (o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : o.get(k).toString()) : "";
    }

    private static double num(JsonObject o, String k) {
        return o != null && o.has(k) && !o.get(k).isJsonNull() && o.get(k).isJsonPrimitive() ? o.get(k).getAsDouble() : -1;
    }

    private static String n(JsonObject o, String k) {
        double v = num(o, k);
        if (v < 0 && !(o != null && o.has(k) && !o.get(k).isJsonNull())) return "-";
        return v == Math.rint(v) ? String.valueOf((long) v) : String.format(Locale.ROOT, "%.2f", v);
    }

    private static String pct(JsonObject o, String k) {
        double v = num(o, k);
        return v < 0 ? "-" : Math.round(v * 100) + "%";
    }

    private static int suspicionColor(int rate) {
        return rate >= 70 ? Ui.RED : rate >= 40 ? Ui.GOLD : rate >= 15 ? Ui.YELLOW : Ui.GREEN;
    }

    private static String ago(long t) {
        long s = (System.currentTimeMillis() - t) / 1000;
        return s < 90 ? "just now" : s < 5400 ? s / 60 + "m ago" : s < 172800 ? s / 3600 + "h ago" : s / 86400 + "d ago";
    }

    private static String clip(String s, int w) {
        if (Ui.width(s) <= w) return s;
        while (s.length() > 1 && Ui.width(s + "…") > w) s = s.substring(0, s.length() - 1);
        return s + "…";
    }

    @Override
    protected Screen backScreen() {
        return parent;
    }
}
