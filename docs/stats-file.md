# The stats file

The relay writes the stats; the Swampface watch face reads them. This page is the contract between the
two.

## Where

One file, `stats.json`, in the face's own folder on the watch: `/Apps/<folder>/stats.json`, written
over UNA's Bluetooth file transfer service. The face opens it as `stats.json` because the kernel
roots an app's paths in its folder.

`<folder>` is the folder the `.uapp` was installed into. The official app installs into
`/Apps/<APP_ID>/`, and the relay always writes to `/Apps/3D9F503CB56463EE/`, the `APP_ID` the UNA
store issued on 2026-12-17; it has no setting for the folder. A face sideloaded over USB must go
into `Apps/3D9F503CB56463EE/` for the relay to reach it.

In the relay the folder is `StatsFilePath.FACE_APP_ID`
(`app/src/main/java/be/morraye/swampface/relay/watch/StatsFilePath.kt`). The store never changes
a published face's `APP_ID`, so neither does the relay.

## Example

[`stats-example.json`](stats-example.json), the stats for the member mimor on 2025-12-15:

```json
{"v":1,"ts":1765814280,"interval":10,"member":"mimor",
 "rank":{"score":718454,"tier":"Murk Beast"},
 "pass":{"tier":12,"of":15,"into":240,"span":750}}
```

The face draws it as `718k` and `Murk Beast` above the time, and a ring 32 % round marked `T12`.

## Fields

UTF-8 JSON, one object. Every number is a whole number from 0 to 4294967295 (the face reads each
one as an unsigned 32-bit value), written without a sign, fraction or exponent; anything else makes
the file unreadable. When swamp-club sends a number outside that range the relay writes nothing and
reports that the endpoint changed.

| Field | Required | Meaning |
|---|---|---|
| `v` | yes | Format version. Always `1` for this format. |
| `ts` | yes | When the relay fetched the stats: Unix seconds, UTC. |
| `interval` | yes | The refresh interval in minutes, 1 or more (the relay's setting is 5 to 120). |
| `member` | no | The member's username, for people reading the file. The face does not draw it. |
| `rank` | no | The member's Rank. Leave it out when swamp-club has none (`standingUnavailable`). |
| `rank.score` | with `rank` | All-time score, `canonicalScore`. |
| `rank.tier` | with `rank` | Rank tier name, `tierData.tierName`. |
| `pass` | no | The Season pass. Leave it out when the profile has none, for example between campaigns. |
| `pass.tier` | with `pass` | Current pass tier, `currentTier`. |
| `pass.of` | with `pass` | Number of tiers, `totalTiers`. |
| `pass.into` | with `pass` | XP earned inside the current tier, `xpIntoCurrent`. |
| `pass.span` | with `pass` | XP the current tier needs, `xpForNext`. `0` at the top tier. |

The relay maps swamp-club's fields and nothing more: shortening the score, working out the ring and
judging staleness are the face's job.

## How the face reads it

- **When:** at most once a minute, and whenever the face comes back on screen.
- **Fresh or stale:** stale when `now - ts` is more than `2 × interval` minutes. Stale stats stay
  on screen, dimmed, with their age (`25m`, `3h`, `2d`). A `ts` ahead of the watch's clock
  counts as fresh.
- **No file:** a quiet "NO STATS" line and an empty ring.
- **Unreadable file:** not JSON, over 2048 bytes, a `v` other than 1, a required field missing or
  of the wrong type, or a `rank` or `pass` with a field missing. If the face already had good
  stats it keeps showing them (judged against the clock as before), since a half-written file says
  nothing about the stats. Otherwise it shows a quiet "BAD STATS FILE" line, never a number.
- **Unknown fields** are ignored, at any level. Adding a field does not need a new `v`.
- **Ring:** `into / span` of the way round, full when `span` is 0 or `into` reaches it.
- **Score:** short form, rounded down: `999`, `7.2k`, `718k`, `1.2M`, `26.4M`.
- **Tier name:** up to 23 bytes are shown; longer names are cut. Characters outside printable
  ASCII show as `?`.

## Size

The example is about 140 bytes. Keep the file under 1 KB; the face refuses anything over 2 KB.

## Changing the format

Add fields freely. A change that an older face would misread (renaming, removing or redefining a
field) needs `v` raised to 2, and a face that understands it, before the relay writes it.

