# Manual boat/trailer reconnect checklist (Tayne)

Context: MINECRAFT-547. The dead-handle crash on towing-vehicle replacement is
already fixed and shipped (`PhysicsBridge.activeOrReclaimStale`, in `main`).
What remains open is a client-sync gap: in one specific, narrow case, a
reconnect can leave a tracking client's own local attachment state
(`towedByConnection`/`towingConnections`/parking brake) stale. A bounded fix
(`StaleAttachmentClearPayload`) now sends an explicit notification on this
exact path - but it has NOT been validated live yet (no automated Minecraft
boot can verify real packet delivery; see VERIFICATION.md). Your playtest is
the first real confirmation this correction actually reaches a live client,
not just that it compiles and passes no-boot unit coverage. See
`VERIFICATION.md`, "M547 client-sync gap" for the full code-level trace; this
is the short, practical version for playtesting.

## Fixture and reproduction requirements (per John's comment 57807 - read before testing)

- **Fixture must be an actual buoyant pair.** Belroft Mk 18 (CurseForge file 9934016) was
  checked and ruled out - its M89 calls for ground wheels, so it cannot stand in for a buoyant
  pair. Use two actual float-only hulls (the same class of fixture `BuoyantHitchProbe`/
  `MissingIndexFallbackProbe` use), not a wheeled vehicle re-skinned as a "boat."
- **The merged `MissingIndexFallbackProbe` is a topology reference, not client proof.** It shows
  how the missing-index fallback is structurally reached server-side - useful for recreating the
  same topology by hand - but it is server-only and proves nothing about whether a real client
  actually receives/applies the new notification. Running the probe is not a substitute for the
  manual test below.
- **This specifically means the fallback branch, not an ordinary detach.** You must confirm you
  actually hit the missing-index fallback (the rare case where the towed vehicle's own connection
  is no longer present in the towing vehicle's own connection list) - an ordinary detach already
  works via MTS's own existing sync and proves nothing about this fix. Retain a marker of having
  hit that specific branch (e.g. the server log line this round's own fallback emits, naming the
  vehicle UUID) as part of your evidence.
- **Must observe BEFORE/AFTER state on an ALREADY-TRACKING client** - a second player/client who
  was already rendering the towed vehicle before the fallback fired, not the player who caused
  it. The log line alone does not pass as evidence, and neither does the acting player's own
  client (they are not the one with potentially-stale state to observe).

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

**Validation expectation (please confirm or refute, don't assume):** the
affected client's own state should now correct itself automatically, within
about a tick or two of the fallback firing, with no action needed from the
player - that is what `StaleAttachmentClearPayload` is supposed to do. This
has only been checked at the source/unit level, never against a real running
client. If you see the symptoms above and they clear on their own almost
immediately, that's the fix working as intended - please report that
explicitly, it's the first live confirmation we'd have. If the symptoms
persist, use the manual fallback below and report that the automatic
correction did NOT happen - that's the more important finding.

1. **Automatic (expected, unverified):** do nothing for a couple of seconds
   and see whether the towed vehicle's state corrects itself on its own.
2. **Manual fallback, if (1) doesn't resolve it:** have the affected player
   re-enter render distance of the towed vehicle (leave and come back), or
   relog. Both force a fresh state send and clear the stale local copy.
3. Server-side state is correct throughout either way - this is a
   display/interaction bug, not a physics or save-data bug. No server
   restart is needed.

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
