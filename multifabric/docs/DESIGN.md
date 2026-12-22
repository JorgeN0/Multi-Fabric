# Design

## Rules

1. Every chunk has exactly one owner. Only the owner changes it; others ask the owner.
2. The coordinator decides who owns what. Servers never decide between themselves.
3. Network code never touches the game directly. It hands work to Minecraft's main thread.
4. A slow or dead server must not stall the others.

## What the link promises today

- Messages from one server arrive in the order they were sent while the link stays up.
- Messages can be lost when a link drops. They are not resent.
- That is fine for chat. It is not fine for blocks or items, which need acknowledgements and IDs so a resend is not applied twice.
- If two connections use the same node ID, the newest wins. Give every server a unique ID.

## Open questions

- Who saves a chunk to disk, and what happens if its owner dies before saving?
- How does a server prove it still owns a chunk after being cut off? (Leases or increasing ownership numbers.)
- How do redstone, water, and mobs cross between chunks with different owners?
- Which Fabric mods must work, and how do they store data?
