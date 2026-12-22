# MultiFabric plan

Draft, 2026-12-21. Chunk 0 is built, but its CI has not run on GitHub yet. Chunk 1 is built except for the live test (1e). The rest is not started. See `DESIGN.md` for the rules this plan follows.

## Versions

| Piece | Version |
|---|---|
| Minecraft | 26.4.1 |
| Java (for the mod and CI) | 25 |
| Fabric Loader | 0.20.1 |
| Fabric API | 0.170.0+26.4.1 |
| Loom / Gradle | 1.19.7 / 9.8.0, which this Loom requires (project has 9.7.1) |

- The game is no longer obfuscated. Use Mojang names, with no mappings line and no Yarn.
- Plugin id is `net.fabricmc.fabric-loom`. Dependencies use `implementation`, not `modImplementation`.
- Once the `fabric` module exists, every Gradle run needs Java 25, including the coordinator's.

Sources: <https://meta.fabricmc.net/v2/versions/game>, <https://fabricmc.net/2026/12/08/264.html>, <https://fabricmc.net/2025/10/31/obfuscation.html>, <https://github.com/FabricMC/fabric-example-mod/tree/26.4>

## Modules

| Module | Job |
|---|---|
| `common` | Wire format and server link. No Minecraft code. |
| `coordinator` | Decides ownership. Later, the only store of world and player data. |
| `fabric` (new) | Server-only mod. Turns game events into messages and messages into game changes. |

The link's listener runs on a network thread, so the mod passes everything to `server.execute`. The link starts when the server has started and closes when it stops.

## Design choices (recommended, not yet approved)

1. **Ownership unit:** a square group of chunks, starting at 8x8, named by dimension and coordinates. The size stays configurable.
2. **Borders:** join neighbouring groups onto one server only where something is pending across the border (scheduled ticks, pistons), as MultiPaper does. Joining every pair of neighbours would chain, and could put nearly all loaded chunks on one server.
3. **Storage:** the coordinator holds chunk and player data. No shared world folder.
4. **Proof of ownership:** each grant has a time limit and a number that only goes up. The coordinator rejects old numbers, and saves the numbers to disk. An owner that cannot renew stops changing the chunk before the coordinator gives it away.
5. **Lost messages:** block change updates are not resent. Number them per group, and on a gap or reconnect fetch a fresh copy. Saves and edit requests are different: each carries an ID, is acknowledged, and is safe to send twice, even across a coordinator restart.
6. **Items:** only players on the owning server can open a container. That server saves the chunk and those players in one step, so a crash rolls both back together.
7. **Other mods:** vanilla only until 0.5. Data that mods keep outside chunks and players will not sync.

## Gaps in the current roadmap

- **Player data.** If each server keeps its own inventories, a player can duplicate items by switching servers. Central player data and one login per account are needed in 0.4, before chests.
- **World-wide state.** Time, weather, game rules, scoreboard, maps, bans and operators are not covered. Do these after 0.5.

- **Entities.** Mobs, dropped items, minecarts and entity IDs were not covered by any chunk. Added as chunk 4b.
- **New terrain.** Only the owner may generate a chunk, or two servers end up with different versions. Added to chunk 4.

## Open decision: shared areas or moving areas

Decide before the experiment. Chunks 0 and 1 are the same either way. Chunks 2 to 5 below describe shared areas.

| | Shared areas (MultiPaper, the roadmap) | Moving areas (Storia) |
|---|---|---|
| Players near each other | Can be on different servers | Always on one server |
| Kept in step live | Players, blocks, mobs, items | Little; the work is in handoffs |
| Hardest part | Keeping two copies identical | Moving areas and players between servers, through a proxy or transfer |
| Crowded spawn | Load partly shared | All on one server |

- **Recommendation:** moving areas. It removes ghosts and live block and mob syncing.
- **Cost:** it departs from MultiPaper, and switching servers may show a loading screen at first.
- **Evidence:** Storia says it has shipped this on Folia. We have not tested that. See <https://github.com/AKSHRK-Dev/Storia> (`CLUSTER.md`).
- **Ideas worth taking:** 32x32-chunk cells (one region file), keeping redstone builds on one server, only the server that loaded a player may save them, and queueing writes on disk while the coordinator is down.
- **If chosen:** chunks 2 to 5 are rewritten, and the experiment becomes moving a group of chunks between two running servers without loss.

## Chunks of work

### 0. Repo and link fixes
- **Repo:** move the CI workflow to the repo root, commit the Gradle wrapper jar, use Java 25 in CI, move to Gradle 9.8.0.
- **Link:** fix the four bugs below, each with a test that fails first.

| Severity | Bug | Where | Fix |
|---|---|---|---|
| High | A server that keeps sending while the others are quiet never sends a heartbeat, gets nothing back and drops after 10 seconds | `NodeClient.sendLoop` | Send heartbeats on a timer |
| Medium | After a quick reconnect, the old sender can reorder or drop the first message | `NodeClient.sendLoop` | One outbox per connection |
| Medium | A field over 65535 bytes is accepted by `send`, then breaks the link | `Protocol.write` | Refuse it in `send` |
| Medium | A frame near 1 MiB grows past the limit when relayed, disconnecting every other server | `Coordinator.relay` | Check the size before relaying |

- **Done when:** a fresh clone builds in CI and the new tests pass.

### 1. Chat (roadmap 0.1)
- **Scope:** add the `fabric` module with its own Java 25 setting (the root build sets 17), bundle `common` into the mod jar, read settings from a config file, relay chat, join and leave. When a server goes offline, treat all its players as gone, because queued leave messages are lost on shutdown. Announce when a server comes online or goes offline. Relayed chat shows as an unsigned system message.
- **Protocol:** no change.
- **Done when:** two servers show each other's chat, joins and leaves, and chat returns after a coordinator restart without the game stalling.
- **Risk:** the mod works in the development run but the built jar fails on a real server. Test both.

### Experiment (after chunk 1, throwaway branch)
Find every way the game changes blocks in one chunk, then try to stop them all on a non-owner.

1. Log every low-level block write with its call path, and audit the source.
2. Script each case: players, fluids, redstone, pistons, fire, explosions, growth, falling blocks, mobs, commands, block entities.
3. Block the changes on the non-owner, one case at a time.
4. Write a go or no-go note.

- **Pass:** in every case the non-owner's blocks and block entities stay unchanged, no item is lost or duplicated, and players' screens match the server.
- **Fail:** any case that needs large parts of the game rewritten. The fallback is one map area per server, moving players between servers at the edges.
- **Harder than it looks:** some writes skip the usual method, block entity data changes with no block change, and refusing too late can consume or duplicate items.

### 2. Ghosts (roadmap 0.2)
- **Scope:** show remote players using packets only, with no real entity on the server.
- **Not included:** hitting them, colliding with them, mobs noticing them.
- **Protocol:** player state updates (newest wins) and a full list when a server joins.
- **Done when:** ghosts move, and disappear on leave, disconnect or server crash.
- **Risk:** packet code breaks between Minecraft versions.

### 3. One chunk (roadmap 0.3)
- **Scope:** the owner is set in config and sends block changes. Edits on other servers are refused.
- **Not included:** chests, entities, moving ownership.
- **Protocol:** binary data (fields are text only today), version 2, subscribe, full copy, numbered changes, sending to chosen servers instead of all, queue limits counted in bytes.
- **Done when:** both servers match, including after a restart or dropped link.
- **Risk:** a missed way of changing blocks. Also, full chunk copies can overflow the queues: today a server silently drops messages past 1024, and the coordinator disconnects a server past 4096.

### 4. Ownership moves (roadmap 0.4)
- **Scope:** time-limited grants, coordinator storage, handoff (freeze, upload, grant), central player data, forwarding edits to the owner, telling the mod when the link drops so it stops writing, a per-run ID so two servers with one name do not evict each other forever.
- **Protocol:** transfers larger than 1 MiB on a separate connection, so they cannot delay heartbeats.
- **Done when:** after an owner is killed, another takes over, loses no more than the agreed window, and a late write from the old owner is rejected.
- **Also:** only the owner generates new terrain. Only the server that loaded a player may save them.
- **Risk:** missing part of a chunk's state (block entities, entities, scheduled ticks, light, points of interest).

### 4b. Entities
- **Scope:** mobs, dropped items and minecarts seen and used across servers, with entity IDs unique across all servers.
- **Done when:** both servers show the same entities, and picking up an item never duplicates it.
- **Risk:** the largest syncing job in the plan. It was one of MultiPaper's biggest patches.

### 5. Chests (roadmap 0.5)
- **Scope:** save chunk and player changes together.
- **Done when:** repeated kills during item transfers never increase the item count.
- **Risk:** items crossing borders (hoppers, thrown items) and ender chests.

## Code we can reuse

No Fabric mod that runs one world across servers turned up. CurseForge blocked automated searches, so it is not covered.

| Source | License | For | How |
|---|---|---|---|
| [Polymer](https://github.com/Patbox/polymer) virtual entities | LGPL-3.0 | Ghosts (chunk 2) | Use as a dependency. Player skins not confirmed |
| [HuskSync](https://github.com/WiIIiam278/HuskSync) | Apache-2.0 | Capturing and applying player data (4) | Copy with notices |
| [MultiPaper](https://github.com/MultiPaper/MultiPaper) `MultiPaper-Master` and protocol | MIT | Region files, write locks, entity ID blocks (4) | Copy small classes with PureGero's notice |
| [Fabric Carpet](https://github.com/gnembon/fabric-carpet) | MIT | Fake players for testing | Install on test servers |
| [NATS Player Data Bridge](https://github.com/xSaVageAU/NATS-Player-Data-Bridge) | MIT | Freezing a player during a switch (4, 5) | Read or copy. Unproven |
| [FabricProxy-Lite](https://github.com/OKTW-Network/FabricProxy-Lite) | MIT | Velocity proxy support | Install if a proxy is added |
| MultiPaper server patches, Storia | GPL-3.0 | Design | Ideas only, no copied code |

Copied code keeps its license notice, listed in a `THIRD_PARTY_NOTICES.md`. Nothing found replaces our `common` link, so the chunk 0 fixes stand.

## Tasks for chunks 0 and 1

Tasks that run in parallel touch different files. New tests go in new files.

### Chunk 0 (0a to 0d in parallel)

| Task | Files | Done when | Work |
|---|---|---|---|
| 0a Gradle 9.8.0, track the wrapper jar | `gradle/wrapper/`, `gradlew*`, root `.gitignore` | `./gradlew --version` shows 9.8.0, build passes | Mechanical |
| 0b CI at the repo root, Java 25, working directory `multifabric` | `.github/workflows/build.yml` | The run passes | Mechanical |
| 0c Link bugs 1 to 3 | `NodeClient.java`, `Protocol.java`, new tests | Tests fail first, then pass | Judgement |
| 0d Link bug 4 | `Coordinator.java`, new test | Test fails first, then passes | Judgement |
| 0e Fresh clone, then push | none | Clone builds, CI passes (pushing needs approval) | Mechanical |

### Chunk 1 (1a first, then 1b to 1d in parallel)

| Task | Files | Done when | Work |
|---|---|---|---|
| 1a Module skeleton. Fixes the shape `Config(host, port, nodeId, secret)` | `settings.gradle`, `gradle.properties`, `fabric/build.gradle`, `fabric.mod.json`, stub entry point | Mod jar contains `common`, `common` still targets Java 17, dev server loads the mod | Judgement |
| 1b Config file: write a template if missing, reject a blank secret or bad node ID | `Config.java`, its test | `./gradlew :fabric:test` passes | Mechanical |
| 1c Relay chat, join, leave | entry point, `ChatLines.java` | Compiles, then 1e passes | Judgement |
| 1d Docs: Java 25 and mod setup | `README.md` | Steps match the build | Mechanical |
| 1e Two real servers, dev run and built jar | none | Chat, join, leave and coordinator restart work | Needs a person: accept the Minecraft EULA and join as players |

## Before the coordinator leaves localhost

Unconnected clients have no limit on threads or memory and no login deadline. One shared secret lets any holder take any server's name. Traffic is not encrypted. Fix these before using a network you do not control.

## Decisions for the owner

| Question | Recommendation |
|---|---|
| Shared areas or moving areas? | Moving areas. See the open decision above. |
| Is it acceptable for a crowded spawn to sit on one server? | Yes, at first. |
| How do players reach a server? | Connect directly for now. Add a proxy later. |
| How much progress may a crash undo? | Up to 30 seconds, but never a duplicated item. |
| How to test with two players? | A second account. Otherwise offline mode on localhost only. |

## Checked while building

- Loom bundles `common` into the mod jar, so no classes need copying.
- Relaying with `broadcastSystemMessage` does not fire the chat event again, so there is no loop.
- `/say` and `/me` from a player also fire the chat event. Only normal chat is relayed.
