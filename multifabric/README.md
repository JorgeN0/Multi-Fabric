# MultiFabric

An experiment: several Fabric servers running one Minecraft world together.

**Status: early.** The Fabric mod shares chat and join/leave messages between servers. It does not share the world yet. It has not been tested on real servers with players yet. Do not use it on a real server.

MultiFabric shares server load. It does not lower ping for faraway players.

## Layout

| Folder | What it is |
|---|---|
| `common` | Messages, wire format, and the client each server will use |
| `coordinator` | Program that all servers connect to |
| `fabric` | Server-only mod that links a Fabric server to the coordinator |
| `docs/DESIGN.md` | Rules and open questions |

## Build and test

Needs JDK 25.

```
./gradlew build
```

The mod jar is written to `fabric/build/libs/multifabric-0.1.0-SNAPSHOT.jar`.

## Run the coordinator

```
MULTIFABRIC_SECRET=pick-something-long ./gradlew :coordinator:run
```

Use plain letters, digits and symbols in the secret. Accented characters can fail on some systems.

It listens on `127.0.0.1:7420`. Change this with `MULTIFABRIC_BIND` and `MULTIFABRIC_PORT`. Traffic, including the secret, is not encrypted, so keep it on localhost or a private network.

## Set up a server

Needs Minecraft 26.4.1, Java 25, Fabric Loader 0.20.1 or newer, and Fabric API.

1. Put the mod jar and Fabric API in `mods/`.
2. Start the server once. This creates `config/multifabric.properties`.
3. Fill in `node-id` and `secret`. `node-id` must be different on every server (letters, digits, `-` and `_`, up to 32). `secret` is the same as `MULTIFABRIC_SECRET` on the coordinator.
4. Change `coordinator-host` and `coordinator-port` only if the coordinator is not on `127.0.0.1:7420`.
5. Restart the server.

If the settings are missing or wrong, the server still runs, without the link, and the log says why.

Only normal chat is shared, not `/say` or `/me`. Shared chat shows as an unsigned system message.

## For development

These start two test servers in `fabric/run/a` and `fabric/run/b`:

```
./gradlew :fabric:runServer
./gradlew :fabric:runServerB
```

Each needs its own `node-id` and a different `server-port` in `server.properties`. You must accept the Minecraft EULA yourself in each `eula.txt`.

## Roadmap

- [x] Coordinator, reconnects, and tests
- [ ] **0.1** Fabric mod: two servers share chat and join/leave messages
- [ ] **0.2** Players on one server appear as ghosts on the other
- [ ] **0.3** Block changes sync in one chunk with one owner
- [ ] **0.4** Chunk ownership moves between servers
- [ ] **0.5** Chests sync without dupes, even if a server is killed midway

More detail is in [docs/PLAN.md](docs/PLAN.md).
