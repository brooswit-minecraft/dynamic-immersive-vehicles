# Manual boat/trailer reconnect checklist (Tayne)

Context: MINECRAFT-547. The dead-handle crash on towing-vehicle replacement is
already fixed and shipped (`PhysicsBridge.activeOrReclaimStale`, in `main`).
What remains open is a client-sync gap: in one specific, narrow case, a
reconnect can leave a tracking client's own local attachment state
(`towedByConnection`/`towingConnections`/parking brake) stale, with no
automatic correction. See `VERIFICATION.md`, "M547 client-sync gap" for the
full code-level trace; this is the short, practical version for playtesting.

## When this can happen

Only when a reconnect hits the **fallback path** - i.e. the towed vehicle
still has a `towedByConnection` object, but that connection is no longer
present in the towing vehicle's own connection list (the ordinary case, where
the index lookup succeeds, already syncs clients correctly via MTS's own
`PacketEntityTowingChange` and needs no manual check). In practice this is
rare and most likely right after a towing-vehicle despawn/respawn
(reconnect-after-despawn), not on an everyday attach/detach.

## What to look for

On the client of anyone who was already tracking the towed vehicle before
the fallback fires:

- The towed boat/trailer visually still looks "hitched" (follows, or appears
  locked in position relative to where the old towing vehicle was) even
  though the server has released it.
- The parking brake indicator on the towed vehicle doesn't match what the
  server shows.
- Trying to interact with the towed vehicle behaves as if it's still in a
  towing connection (e.g. hitch/unhitch prompts are wrong) from that client's
  point of view, while other clients (or the server) see it as free.

## How to confirm and clear it manually

1. Have the affected player re-enter render distance of the towed vehicle
   (leave and come back), or relog. Both force a fresh state send and clear
   the stale local copy - there's no in-place "nudge" needed.
2. If that's inconvenient mid-session, having the player open and close the
   world's pause menu does **not** help; a render-distance change or relog is
   required because this is a one-time sync model, not a periodic one.
3. Server-side state is correct throughout - this is a display/interaction
   bug, not a physics or save-data bug. No server restart is needed.

## What NOT to do

- Don't try to "fix" it by re-hitching and re-detaching on the server side -
  the server's own state was never wrong.
- Don't treat this as evidence of a new physics instability; if you see an
  actual runaway/angular-lock, that's a different, already-fixed class of
  bug (MINECRAFT-545) - report separately with reproduction steps.

## Reporting back

If you can reliably reproduce the stale-client symptom above, note: what the
towing vehicle was (fresh spawn vs. pre-existing), whether the original
towing vehicle despawned first, and roughly how long after despawn the
reconnect happened. That's the exact scenario this ticket's fallback-path
gap needs confirmed live, not just at the code level.
