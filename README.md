# OCE Ranked

Ranked PvP for Oceania, played on any server. Created by **uumarlow**.

Website: https://ranked.1upffa.net · Discord: https://discord.gg/UFDEqXdVVG

## Why the code is public

OCE Ranked asks you to install a mod and sign in with your Minecraft account, so you should be able to check it's
safe. This repository is the full source of the mod, so anyone can see exactly what it does on their computer. It is **not** a guide to running your own copy (see [LICENSE](LICENSE)).

## What the mod does on your computer

- **Signs you in without your password.** The mod never sees your password and never sends your Minecraft login
  token anywhere except Mojang. It asks Mojang for your account's chat-signing key, the same key vanilla Minecraft
  uses on servers, and signs a one-time code with it. Only the *public* half of the key and that signature go to OCE
  Ranked. See `verifyDirect` in
  [`Live.java`](mod-1.21.11/src/main/java/com/oceranked/net/Live.java).
- **Only talks to:** the OCE Ranked server (`ranked.1upffa.net`),
  Mojang's own services, and the practice servers in the ranked server list. Those it only opens a connection to and
  closes straight away, to measure your ping (`pingServers` in `Live.java`). Every request is in
  [`Api.java`](mod-1.21.11/src/main/java/com/oceranked/net/Api.java) and
  [`Live.java`](mod-1.21.11/src/main/java/com/oceranked/net/Live.java).
- **Only writes its own files:** `config/oceranked.json` (your settings and the install ID) and `config/oceranked/` (menu backgrounds).
  It doesn't download or run any code, and auto duel will only ever type duel commands (`/duel`, `/duel accept` and
  the like). It refuses anything else, even if a server or the OCE Ranked settings ask for it (`safeDuelCommand` in
  [`AutoDuel.java`](mod-1.21.11/src/main/java/com/oceranked/track/AutoDuel.java)).

## What it sends to OCE Ranked, and when

| What | When | Why |
| --- | --- | --- |
| Your Minecraft name, UUID and mod version | Signing in | Your ranked account |
| A random install ID, made once and kept in `config/oceranked.json` | Signing in | To spot alt accounts |
| Queue choices (gamemodes, servers you're happy to play on, ping to them) | When you queue | Matchmaking |
| The fight: hits, rounds, positions, items used | Only during a ranked match | Results and anti-cheat ([`MatchTracker.java`](mod-1.21.11/src/main/java/com/oceranked/track/MatchTracker.java)) |
| Server chat lines that mention the duel or your opponent | Only during a ranked match | So staff can see why a duel didn't start ([`DuelLog.java`](mod-1.21.11/src/main/java/com/oceranked/track/DuelLog.java)) |
| An integrity report: Java version, OS name, your loaded mods (name, version, file hash), Java agents and known cheat clients | Signing in | Anti-cheat ([`IntegrityScanner.java`](mod-1.21.11/src/main/java/com/oceranked/track/IntegrityScanner.java)) |

It never reads anything outside the game: no browser data, no Discord token, no files from your computer apart from
hashing the jars in your mods folder for the integrity report.

## Check your download is the official one

Every official build is listed here with its SHA-256 fingerprint. On Windows run
`certutil -hashfile OCE-Ranked-0.9.0-mc1.21.11.jar SHA256`, on Mac or Linux `shasum -a 256 <file>`, and compare.

| File (0.9.0) | SHA-256 |
| --- | --- |
| `OCE-Ranked-0.9.0-mc1.21.11.jar` | `dfa222283115c0c3ba11e20e605f5c96eecbd720d0676c362f47aa7d28485624` |
| `OCE-Ranked-0.9.0-mc26.1.jar` | `2487eb81ead80954397eb1f7d9cb2396c9ebc8490cfcc2ac2a70bd75db1df112` |
| `OCE-Ranked-0.9.0-mc26.2.jar` | `f519cfe2bcfb0df3e01e3b6aa5c9a50625227e2189ac77da762ef2ad3a588d19` |

Only download OCE Ranked from https://ranked.1upffa.net.

## What's in this repository

The OCE Ranked server (website, Discord bot and database) is private and not part of this repository.

| Folder | What it is |
| --- | --- |
| `mod-1.21.11/` | The Fabric mod for Minecraft 1.21.11 |
| `mod-26.1/`, `mod-26.2/` | The same mod for Minecraft 26.1 and 26.2 |

### The mod (`com.oceranked`)

| Package | What it does |
| --- | --- |
| `screen/` | Every menu: ranked menu, play, match found, results, profile, leaderboards, settings, staff |
| `net/` | Talking to the server: `Api` (requests), `Live` (sign-in, queue, live match), `MatchView` |
| `track/` | `MatchTracker` (follows the fight), `AutoDuel` (sends or accepts the duel), `IntegrityScanner`, `DuelLog` |
| `widget/`, `Ui`, `Motion`, `Background*` | Menu drawing and style |

## Licence

Copyright (c) 2026 uumarlow. All rights reserved. You can read this code and check it; you can't copy, reupload or
run your own version of it. See [LICENSE](LICENSE).
