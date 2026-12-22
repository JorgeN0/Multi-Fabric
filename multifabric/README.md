# MultiFabric

An experiment: several Fabric servers running one Minecraft world together.

**Status: early.** The coordinator and the network link work. There is no Fabric mod yet, so this does nothing in game. Do not use it on a real server.

MultiFabric shares server load. It does not lower ping for faraway players.

## Layout

| Folder | What it is |
|---|---|
| `common` | Messages, wire format, and the client each server will use |
| `coordinator` | Program that all servers connect to |
| `docs/DESIGN.md` | Rules and open questions |

## Build and test

Needs JDK 17 or newer.

```
./gradlew build
```

## Run the coordinator

```
MULTIFABRIC_SECRET=pick-something-long ./gradlew :coordinator:run
```

It listens on `127.0.0.1:7420`. Change this with `MULTIFABRIC_BIND` and `MULTIFABRIC_PORT`. Traffic, including the secret, is not encrypted, so keep it on localhost or a private network.

## Roadmap

- [x] Coordinator, reconnects, and tests
- [ ] **0.1** Fabric mod: two servers share chat and join/leave messages
- [ ] **0.2** Players on one server appear as ghosts on the other
- [ ] **0.3** Block changes sync in one chunk with one owner
- [ ] **0.4** Chunk ownership moves between servers
- [ ] **0.5** Chests sync without dupes, even if a server is killed midway
