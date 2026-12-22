/*
 * OCE Ranked, created by uumarlow.
 * Copyright (c) 2026 uumarlow. All rights reserved. See LICENSE.
 */
package com.oceranked.screen;

import com.oceranked.ModeInfo;
import com.oceranked.TrSystem;
import com.oceranked.Ui;
import com.oceranked.net.Live;
import com.oceranked.net.MatchView;
import com.oceranked.widget.IconButton;
import com.oceranked.track.MatchTracker;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.Items;

/** Match found: cinematic VS intro, the server vote, then "Join" for the chosen server. Driven by the backend. */
public class MatchFoundScreen extends OceScreen {
    @Nullable private final Screen parent;
    private MatchView match;
    private final ModeInfo mode;
    private final TrSystem.State myState, theirState;
    private boolean vsSoundPlayed, decidedSoundPlayed;
    private String lastTheirVote;

    private boolean compact;
    private int voteY;
    private final List<IconButton> voteButtons = new ArrayList<>();
    private IconButton joinButton, reportButton;
    /** Matches already auto-joined, so coming back to this screen never connects again. */
    private static final java.util.Set<String> AUTO_JOINED = new java.util.HashSet<>();
    private long autoJoinAt;
    private Button leaveButton, cantJoinButton;

    public MatchFoundScreen(@Nullable Screen parent, MatchView match) {
        super(Component.literal("Match Found"));
        // Don't stack match screens or come back to a stale results screen.
        this.parent = parent instanceof MatchFoundScreen m ? m.parent : parent instanceof ResultsScreen ? null : parent;
        this.match = match;
        this.mode = ModeInfo.of(match.mode);
        this.myState = match.self.state();
        this.theirState = match.opponent.state();
    }

    private boolean decided() {
        return !match.status.equals("voting") && match.server != null;
    }

    @Override
    protected void init() {
        compact = height < 290;
        int cx = width / 2;
        voteY = height / 2 + (compact ? 24 : 36);
        voteButtons.clear();
        int n = Math.max(1, match.servers.size());
        int bw = Math.min(150, (width - 20 - (n - 1) * 4) / n);
        int total = n * bw + (n - 1) * 4;
        for (int i = 0; i < match.servers.size(); i++) {
            MatchView.Server s = match.servers.get(i);
            Integer ping = Live.PINGS.get(s.id());
            String label = s.name() + (ping != null ? " · " + ping + "ms" : "");
            voteButtons.add(addRenderableWidget(new IconButton(cx - total / 2 + i * (bw + 4), voteY, bw, 20, Component.literal(label),
                    i == 0 ? Items.IRON_SWORD : i == 1 ? Items.NETHERITE_SWORD : Items.GOLDEN_SWORD, 1f, b -> vote(s))));
        }
        int jw = Math.min(150, (width - 30) / 2);
        joinButton = addRenderableWidget(new IconButton(cx - jw - 2, voteY, jw, 20, Component.literal("Join"), Items.ENDER_PEARL, 1f, b -> join()));
        joinButton.style(com.oceranked.widget.FlatButton.Style.PRIMARY);
        reportButton = addRenderableWidget(new IconButton(cx + 2, voteY, jw, 20, Component.literal("Report Result"), Items.WRITABLE_BOOK, 1f,
                b -> minecraft.gui.setScreen(new ReportScreen(this, match))));
        int by2 = voteY + (compact ? 36 : 48);
        leaveButton = addRenderableWidget(com.oceranked.widget.FlatButton.of(Component.literal("Forfeit"), b -> minecraft.gui.setScreen(new com.oceranked.screen.ConfirmDialog(yes -> {
                    if (yes) { MatchTracker.forfeit(match); minecraft.gui.setScreen(null); } else minecraft.gui.setScreen(this);
                }, Component.literal("Forfeit this match?"), Component.literal(match.opponent.name() + " gets the win and you lose TR straight away."))))
                .dimensions(cx - 122, by2, 120, 20).style(com.oceranked.widget.FlatButton.Style.DANGER).build());
        cantJoinButton = addRenderableWidget(com.oceranked.widget.FlatButton.of(Component.literal("Can't join server"), b -> minecraft.gui.setScreen(new com.oceranked.screen.ConfirmDialog(yes -> {
                    if (yes) Live.cantJoin(match.id, "banned");
                    minecraft.gui.setScreen(this);
                }, Component.literal("Can't join " + (match.server == null ? "the server" : match.server.name()) + "?"),
                Component.literal("Use this if you're banned there. The match moves to another server you can both use (or is cancelled with no TR change), and you won't be matched there again."))))
                .dimensions(cx + 2, by2, 120, 20).build());
        addRenderableWidget(com.oceranked.widget.FlatButton.of(Component.literal(inWorld() ? "Hide" : "Back"), b -> onClose())
                .dimensions(width - 54, 4, 50, 20).build());
        refreshButtons();
    }

    private void vote(MatchView.Server s) {
        if (decided()) return;
        Ui.sound(SoundEvents.UI_BUTTON_CLICK, 1f);
        Live.vote(match.id, s.id());
    }

    /** Settings › Join the server automatically: a short countdown once the server is picked, then join. */
    private void autoJoin() {
        if (!com.oceranked.Config.get().autoJoinServer || !decided() || match.server == null || match.server.address().isBlank()
                || !(match.status.equals("ready") || match.status.equals("live")) || AUTO_JOINED.contains(match.id)) return;
        boolean here = minecraft.getCurrentServer() != null && minecraft.getCurrentServer().ip.equalsIgnoreCase(match.server.address());
        if (here) { AUTO_JOINED.add(match.id); return; }
        long t = System.currentTimeMillis();
        if (autoJoinAt == 0) autoJoinAt = t + 3000;
        refreshButtons();
        if (t >= autoJoinAt) {
            AUTO_JOINED.add(match.id);
            autoJoinAt = 0;
            join();
        }
    }

    private void join() {
        AUTO_JOINED.add(match.id);
        if (match.server == null) return;
        if (match.server.address().isBlank()) {
            Ui.toast("No address yet", "Staff haven't set an address for " + match.server.name() + ".");
            return;
        }
        String addr = match.server.address();
        ServerData info = new ServerData(match.server.name(), addr, ServerData.Type.OTHER);
        if (inWorld()) minecraft.disconnectWithProgressScreen();
        com.oceranked.track.MatchTracker.joinedFromQueue(match.id);
        ConnectScreen.startConnecting(new RankedMenuScreen(null), minecraft, ServerAddress.parseString(addr), info, false, null);
    }

    private void refreshButtons() {
        boolean decided = decided();
        for (IconButton b : voteButtons) b.visible = !decided;
        joinButton.visible = decided;
        if (cantJoinButton != null) cantJoinButton.visible = decided && (match.status.equals("ready") || match.status.equals("live"));
        if (cantJoinButton != null && leaveButton != null) leaveButton.setX(cantJoinButton.visible ? width / 2 - 122 : width / 2 - 60);
        reportButton.visible = decided;
        if (decided) {
            boolean here = minecraft.getCurrentServer() != null && match.server != null
                    && minecraft.getCurrentServer().ip.equalsIgnoreCase(match.server.address());
            long left = autoJoinAt > 0 ? autoJoinAt - System.currentTimeMillis() : -1;
            joinButton.setMessage(Component.literal(here ? "You're on " + match.server.name()
                    : left > 0 ? "Joining " + match.server.name() + " in " + (int) Math.ceil(left / 1000.0) + "…" : "Join " + match.server.name()));
            joinButton.active = !here;
        }
    }

    @Override
    public void tick() {
        MatchView latest = Live.match;
        if (latest != null && latest.id.equals(match.id) && latest != match) {
            String theirs = latest.theirVote();
            if (theirs != null && !theirs.equals(lastTheirVote)) Ui.sound(SoundEvents.NOTE_BLOCK_HAT, 1.2f);
            lastTheirVote = theirs;
            match = latest;
            refreshButtons();
        }
        autoJoin();
        if (decided() && !decidedSoundPlayed) {
            decidedSoundPlayed = true;
            Ui.sound(SoundEvents.NOTE_BLOCK_PLING, 1.5f);
        }
        // The match ended or was cancelled while this screen was open.
        if (Live.match == null && secondsOpen() > 2) onClose();
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor ctx, int mouseX, int mouseY, float delta) {
        extractBackground(ctx, mouseX, mouseY, delta); // sets up this screen's fade (the background itself is already drawn)
        int cx = width / 2;
        float t = secondsOpen();

        int barH = compact ? 6 : 12;

        int titleY = barH + (compact ? 14 : 22);
        float pop = Ui.easeOut(anim(0f, 0.3f));
        float ts = compact ? 1.5f : 2f;
        Ui.bigTextBold(ctx, "Match found", cx - Ui.widthBold("Match found") * ts / 2f, titleY - 4 * ts + (1 - pop) * 4, ts, Ui.withAlpha(Ui.WHITE, Math.max(0.02f, pop)));
        Ui.textCentered(ctx, mode.name() + "  ·  First to " + match.firstTo, cx, titleY + (compact ? 12 : 16), Ui.GRAY);
        drawStakes(ctx, cx, titleY + (compact ? 23 : 28));

        int cardW = Math.max(110, Math.min(170, (width - 60) / 2 - 20));
        int cardH = compact ? 44 : 58;
        int regionTop = titleY + (compact ? 33 : 40), regionBottom = voteY - (compact ? 24 : 28);
        int cardsY = Math.max(regionTop, regionTop + (regionBottom - regionTop - cardH) / 2);
        float slide = Ui.easeOut(anim(0.05f, 0.35f));
        int leftX = Math.round(cx - 22 - cardW - (1 - slide) * 12);
        int rightX = Math.round(cx + 22 + (1 - slide) * 12);
        drawCard(ctx, leftX, cardsY, cardW, cardH, true);
        drawCard(ctx, rightX, cardsY, cardW, cardH, false);

        if (!vsSoundPlayed) {
            Ui.sound(SoundEvents.NOTE_BLOCK_PLING, 1.4f);
            vsSoundPlayed = true;
        }
        Ui.popText(ctx, "vs", cx, cardsY + cardH / 2f, 1.5f, Ui.DARK_GRAY);

        super.extractRenderState(ctx, mouseX, mouseY, delta);

        if (!decided()) {
            long left = Math.max(0, match.voteDeadline - Live.now());
            long total = Math.max(1, match.voteDeadline - match.createdAt);
            Ui.textCentered(ctx, "Vote for a server  ·  " + (left + 999) / 1000 + "s", cx, voteY - 20, Ui.GRAY);
            Ui.xpBar(ctx, cx - 91, voteY - 9, 182, Math.min(1f, (float) left / total));
            for (int i = 0; i < voteButtons.size(); i++) {
                IconButton b = voteButtons.get(i);
                String id = match.servers.get(i).id();
                int hx = b.getX() + b.getWidth() - 12;
                if (id.equals(match.myVote())) { Ui.ownHead(ctx, hx, b.getY() - 10, 8); hx -= 11; }
                if (id.equals(match.theirVote())) Ui.playerHead(ctx, match.opponent.uuid(), hx, b.getY() - 10, 8);
            }
        } else {
            int ping = match.ping > 0 ? match.ping : Live.PINGS.getOrDefault(match.server.id(), 0);
            Ui.textCentered(ctx, match.server.name() + (ping > 0 ? "  ·  Ping ~" + ping + " ms" : ""), cx, voteY - 16, Ui.WHITE);
            String hint = com.oceranked.Config.get().autoDuel
                    ? "Join the server. The duel is sent and accepted for you."
                    : "Join, then type " + com.oceranked.track.AutoDuel.manualCommand(match) + " (first to " + match.firstTo + ").";
            if (Ui.width(hint) > width - 20) hint = "Join the server to play.";
            Ui.textCentered(ctx, hint, cx, voteY + 24, Ui.GRAY);
        }
    }

    /** What this match is worth: TR at stake, or which series match it is. */
    private void drawStakes(GuiGraphicsExtractor ctx, int cx, int y) {
        int opp = theirState.rank;
        if (match.isTest()) {
            Ui.textCentered(ctx, "High tier test fight · no TR · the test checks the score", cx, y, Ui.GOLD);
            return;
        }
        String kind = match.self.previewKind();
        if (!myState.placed || "placement".equals(kind)) {
            Ui.textCentered(ctx, "Placement game " + Math.min(myState.placementGames, myState.games + 1) + "/" + myState.placementGames
                    + " · your rank shows after the last one", cx, y, Ui.AQUA);
            return;
        }
        if (myState.high()) {
            if (myState.rank == TrSystem.HT1) { Ui.textCentered(ctx, "You hold HT1 · ranked games don't change it", cx, y, Ui.GOLD); return; }
            // Strike changes by the round difference (1 to first-to); losing to a lower tier costs 3 more.
            int ft = Math.max(1, match.firstTo);
            int extra = TrSystem.tierOf(theirState.rank) > TrSystem.tierOf(myState.rank) ? 3 : 0;
            String win = ft == 1 ? "+1" : "+1 to +" + ft, lose = ft == 1 ? "-" + (1 + extra) : "-" + (1 + extra) + " to -" + (ft + extra);
            Object[] parts = {"Strike " + myState.strike + " · Win ", Ui.GRAY, win, Ui.GREEN, " · Lose ", Ui.GRAY, lose, Ui.RED};
            if (Ui.partsWidth(parts) > width - 20) parts = new Object[]{"Win ", Ui.GRAY, win, Ui.GREEN, " · Lose ", Ui.GRAY, lose, Ui.RED};
            Ui.parts(ctx, cx - Ui.partsWidth(parts) / 2, y, parts);
            return;
        }
        switch (myState.series) {
            case PROMOTION -> {
                String s = "Promotion match " + (myState.seriesWins + 1) + "/" + TrSystem.PROMOTION_WINS
                        + " · win " + (TrSystem.PROMOTION_WINS - myState.seriesWins) + " in a row to reach "
                        + TrSystem.RANKS.get(Math.min(myState.rank + 1, TrSystem.RANKS.size() - 1));
                if (Ui.width(s) > width - 20) s = "Promotion match " + (myState.seriesWins + 1) + "/" + TrSystem.PROMOTION_WINS;
                Ui.textCentered(ctx, s, cx, y, Ui.GOLD);
            }
            case DEMOTION -> Ui.textCentered(ctx, "Demotion match · " + (2 - myState.seriesWins) + " more win"
                    + (myState.seriesWins == 1 ? "" : "s") + " to keep " + myState.rankName(), cx, y, Ui.RED);
            default -> {
                boolean server = "tr".equals(kind);
                int win = server ? match.self.preview(true) : TrSystem.gain(myState.rank, opp);
                int loss = server ? -match.self.preview(false) : TrSystem.loss(myState.rank, opp);
                String why = win > loss + 3 ? " (stronger opponent)" : loss > win + 3 ? " (weaker opponent)" : "";
                Object[] parts = {"Win ", Ui.GRAY, "+" + win + " TR", Ui.GREEN, " · Lose ", Ui.GRAY, "-" + loss + " TR", Ui.RED, why, Ui.GRAY};
                if (Ui.partsWidth(parts) > width - 20) parts = new Object[]{"Win ", Ui.GRAY, "+" + win, Ui.GREEN, " · Lose ", Ui.GRAY, "-" + loss, Ui.RED};
                Ui.parts(ctx, cx - Ui.partsWidth(parts) / 2, y, parts);
            }
        }
    }

    private void drawCard(GuiGraphicsExtractor ctx, int x, int y, int w, int h, boolean you) {
        Ui.panel(ctx, x, y, w, h);
        int head = compact ? 32 : 44;
        int hy = y + (h - head) / 2;
        MatchView.Side p = you ? match.self : match.opponent;
        TrSystem.State st = you ? myState : theirState;
        String form = new StringBuilder(p.form() == null ? "" : p.form()).reverse().toString();
        int lineGap = compact ? 11 : 13;
        int ty = y + (h - (compact ? 3 : 4) * lineGap) / 2 + 2;
        String status = st.shortStatus();
        int statusColor = !st.placed ? Ui.AQUA : st.series == TrSystem.Series.NONE ? Ui.GRAY : st.series == TrSystem.Series.DEMOTION ? Ui.RED : Ui.GOLD;

        if (you) {
            Ui.ownHead(ctx, x + 6, hy, head);
            int tx = x + head + 12;
            Ui.text(ctx, p.name(), tx, ty, Ui.WHITE);
            int bw = Ui.rankBadge(ctx, st, tx, ty + lineGap - 2) + 3;
            Ui.text(ctx, status, tx + bw, ty + lineGap, statusColor);
            Ui.text(ctx, p.wins() + "W " + p.losses() + "L", tx, ty + 2 * lineGap, Ui.GRAY);
            if (!compact && !form.isEmpty()) Ui.formGuide(ctx, form, tx, ty + 3 * lineGap - 1);
        } else {
            Ui.playerHead(ctx, p.uuid(), x + w - 6 - head, hy, head);
            int rx = x + w - head - 12;
            Ui.textRight(ctx, p.name(), rx, ty, Ui.WHITE);
            Ui.textRight(ctx, status, rx, ty + lineGap, statusColor);
            int bw = Ui.tierBadgeWidth(st.placed ? st.rankName() : "LT5");
            Ui.rankBadge(ctx, st, rx - Ui.width(status) - 3 - bw, ty + lineGap - 2);
            Ui.textRight(ctx, p.wins() + "W " + p.losses() + "L", rx, ty + 2 * lineGap, Ui.GRAY);
            if (!compact && !form.isEmpty()) Ui.formGuide(ctx, form, rx - form.length() * 10 + 1, ty + 3 * lineGap - 1);
        }
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(parent != null ? parent : inWorld() ? null : new RankedMenuScreen(null));
    }

    @Override
    protected Screen backScreen() {
        return parent;
    }
}
