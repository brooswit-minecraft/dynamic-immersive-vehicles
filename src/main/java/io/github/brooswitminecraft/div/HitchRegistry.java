package io.github.brooswitminecraft.div;
import dev.ryanhcode.sable.api.physics.constraint.PhysicsConstraintHandle;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.BiPredicate;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Pure joint-lifecycle bookkeeping, by identity, for "which towing-vehicle key (if any) is this
 * trailer key currently jointed to" - the same kind of seam {@link BodyRegistry} provides for
 * body lifecycle, deliberately kept separate from it and from any live entity/Sable type (only
 * {@link PhysicsConstraintHandle}, a small interface with no live-runtime dependency of its own,
 * is required), so PhysicsBridge's hitch-joint reconciliation and release are testable with fake
 * keys and a fake handle instead of a live entity/world/Sable runtime. Operating on keys only -
 * never touching a body - is what proves a towing vehicle losing its own body can never also
 * remove the trailer's: this class has no way to reach a body at all.
 */
final class HitchRegistry<K> {
 private final Map<K, PhysicsConstraintHandle> joints = new IdentityHashMap<>();
 private final Map<K, K> partners = new IdentityHashMap<>();
 /** Which hitch and which hook each trailer's joint was made for. A joint keeps the anchor points it
  * was made with, so the same two vehicles coupled by another hitch or hook need a new one. */
 private final Map<K, Object> couplings = new IdentityHashMap<>();
 /** The two connection points of one coupling, by identity: which entity each is on, the vehicle
  * itself or one of its parts, and which of its connections it is. */
 record Coupling(Object towingEntity, Object hitch, Object towedEntity, Object hook) {
  @Override public boolean equals(Object other) {
   return other instanceof Coupling c && towingEntity == c.towingEntity && hitch == c.hitch && towedEntity == c.towedEntity && hook == c.hook;
  }
  @Override public int hashCode() { return System.identityHashCode(hitch) * 31 + System.identityHashCode(hook); }
 }
 /** Each trailer's contact filters: joints that hold nothing and only switch off contacts between
  * two solid pieces of the coupled vehicles. They live and die with the trailer's own joint. */
 private final Map<K, List<PhysicsConstraintHandle>> filters = new IdentityHashMap<>();
 /** Handles that should be gone but whose removal failed, by trailer. Forgetting one would leave
  * the two vehicles held together, or passing through each other, for good, so every later
  * {@link #reconcile}, of any vehicle, tries them again until they are gone. */
 private final Map<K, List<PhysicsConstraintHandle>> leftovers = new IdentityHashMap<>();
 /** Contact filters of trailers that were uncoupled while their solid pieces still reached into the
  * towing vehicle's, which is where a fifth-wheel trailer's nose always is. With contacts back at
  * once the solver throws the two apart, so these stay until the two are clear of each other. A
  * filter dies with the body it holds: after {@link #replacing} the list is empty until the next
  * {@link #reconcile} has made them again for the new body. */
 private final Map<K, List<Parting<K>>> partings = new IdentityHashMap<>();
 private record Parting<K>(K towing, List<PhysicsConstraintHandle> filters) {}
 boolean isJointed(K trailer) { return joints.containsKey(trailer); }
 /** Whether this very joint is the one that holds the trailer, and still works. */
 boolean isHeldBy(K trailer, PhysicsConstraintHandle joint) { return joints.get(trailer) == joint && joint.isValid(); }
 K partnerOf(K trailer) { return partners.get(trailer); }
 /**
  * Whether {@code trailer} currently holds a joint to exactly {@code desired}, with a still-
  * valid handle and every one of its contact filters valid too - the stronger fact {@code PhysicsBridge.reconcileOrRollBack} needs to tell a
  * previously healthy hitch (safe to preserve if a later reconcile attempt fails) from a stale,
  * invalid, or mismatched-partner one. Plain map membership ({@link #isJointed}) is not enough
  * for that: {@link #reconcile} tears down an invalid or mismatched existing joint regardless of
  * whether its replacement succeeds, so by the time a failed replacement is discovered, the old
  * entry this trailer "was jointed" to is already gone - checking only {@code isJointed} before
  * that call wrongly treats the about-to-be-destroyed stale entry as equivalent to a currently
  * healthy one. This mirrors {@link #reconcile}'s own no-op condition exactly, so
  * {@code isCoherentlyJointedTo(trailer, desired)} being true implies a {@link #reconcile} call
  * with that same {@code desired} would be a no-op (never call {@code release} or {@code create}).
  */
 boolean isCoherentlyJointedTo(K trailer, K desired) {
  PhysicsConstraintHandle existing = joints.get(trailer);
  return existing != null && intact(trailer, existing) && Objects.equals(partners.get(trailer), desired);
 }
 /** The same, and the joint was made for exactly this {@code coupling}. */
 boolean isCoherentlyJointedTo(K trailer, K desired, Object coupling) {
  return isCoherentlyJointedTo(trailer, desired) && Objects.equals(couplings.get(trailer), coupling);
 }
 /** Without one of its filters a pair pushes itself apart again, however good its joint is. */
 private boolean intact(K trailer, PhysicsConstraintHandle joint) {
  if (!joint.isValid()) return false;
  for (PhysicsConstraintHandle filter : filters.getOrDefault(trailer, List.of())) if (!filter.isValid()) return false;
  return true;
 }
 /**
  * Brings {@code trailer}'s joint in line with {@code desired} (its towing-vehicle key, or
  * {@code null} if it should have no joint right now): does nothing if already correctly
  * jointed to {@code desired} with a still-valid handle, otherwise releases any existing joint
  * and, only if {@code desired} is non-null, constructs exactly one new one via {@code create}.
  * {@code create} is never called when the existing joint already matches and is valid, and
  * never called at all when {@code desired} is {@code null}.
  *
  * <p>A {@code null} result from {@code create} is treated as a failed creation, exactly like a
  * thrown exception - neither {@code joints} nor {@code partners} records anything for
  * {@code trailer} (self-review finding, MINECRAFT-498 post-integration: an earlier revision
  * stored the raw, possibly-null result unconditionally; the no-op condition above's own
  * {@code existing == null} half - needed to tell "never jointed" from "jointed with a since-
  * invalidated handle" apart from a currently-valid one - cannot also distinguish a key absent
  * from the map from a key explicitly mapped to {@code null}, so a stored null handle was
  * silently treated as an already-healthy joint to {@code desired} forever after, never retried
  * or cleared). Throwing here instead means a null result rolls back exactly like any other
  * failed {@code create} call through the existing catch-and-retry path at the caller
  * ({@code PhysicsBridge.reconcileHitch}/{@code reconcileOrRollBack}) - no separate handling is
  * needed there.
  */
 void reconcile(K trailer, K desired, Supplier<PhysicsConstraintHandle> create) {
  reconcile(trailer, desired, create, made -> {});
 }
 void reconcile(K trailer, K desired, Supplier<PhysicsConstraintHandle> create, Consumer<List<PhysicsConstraintHandle>> createFilters) {
  reconcile(trailer, desired, create, (towing, made) -> createFilters.accept(made), (a, b) -> false);
 }
 /** The same, with the contact filters that go with a new joint. {@code createFilters} adds each
  * to the list as soon as it exists. When it fails, those and the joint they belong to are taken
  * back and nothing is recorded, like any other failed {@code create}.
  *
  * <p>{@code touching} says whether the solid pieces of a trailer and a towing vehicle reach into
  * each other right now. A trailer that lets go while they do keeps that pair's filters, and the
  * first call that finds the two apart removes them. {@code createFilters} is told which towing
  * vehicle the filters are for, because those of an uncoupled one may have to be made again. */
 void reconcile(K trailer, K desired, Supplier<PhysicsConstraintHandle> create, BiConsumer<K, List<PhysicsConstraintHandle>> createFilters, BiPredicate<K, K> touching) {
  reconcile(trailer, desired, null, create, createFilters, touching);
 }
 /** The same for a pair that can be coupled in more than one way. When {@code coupling} is another
  * one than the joint was made for, the trailer lets go and is coupled anew, all in this call, also
  * when it stays with the same towing vehicle. */
 void reconcile(K trailer, K desired, Object coupling, Supplier<PhysicsConstraintHandle> create, BiConsumer<K, List<PhysicsConstraintHandle>> createFilters, BiPredicate<K, K> touching) {
  retryLeftovers();
  RuntimeException partingFailure = endPartings(trailer, parting -> !touching.test(trailer, parting.towing()));
  if (partingFailure != null) throw partingFailure;
  for (Parting<K> parting : partings.getOrDefault(trailer, List.of()))
   if (parting.filters().isEmpty() && !Objects.equals(parting.towing(), desired)) parting.filters().addAll(makeFilters(trailer, parting.towing(), createFilters));
  PhysicsConstraintHandle existing = joints.get(trailer);
  K old = partners.get(trailer);
  boolean recoupled = !Objects.equals(desired, old) || existing != null && !Objects.equals(coupling, couplings.get(trailer));
  if (!recoupled && (existing == null || intact(trailer, existing))) return;
  if (existing != null && old != null && recoupled && filters.containsKey(trailer) && touching.test(trailer, old))
   partings.computeIfAbsent(trailer, k -> new ArrayList<>()).add(new Parting<>(old, filters.remove(trailer)));
  // Only this trailer's own hitch: whatever it tows itself stays coupled to it.
  RuntimeException[] failure = new RuntimeException[1];
  releaseOwn(trailer, failure);
  partners.remove(trailer);
  if (failure[0] != null) throw failure[0];
  if (desired == null) return;
  PhysicsConstraintHandle created = create.get();
  if (created == null) throw new IllegalStateException("create() returned a null constraint handle");
  List<PhysicsConstraintHandle> made;
  try { made = makeFilters(trailer, desired, createFilters); }
  catch (RuntimeException ex) {
   RuntimeException alsoFailed = remove(trailer, created);
   if (alsoFailed != null) ex.addSuppressed(alsoFailed);
   throw ex;
  }
  filters.put(trailer, made);
  joints.put(trailer, created);
  partners.put(trailer, desired);
  couplings.put(trailer, coupling);
  // Coupled again before they were apart: the new filters take over from the old ones.
  RuntimeException again = endPartings(trailer, parting -> Objects.equals(parting.towing(), desired));
  if (again != null) throw again;
 }
 /** All of a pair's filters, or none: when one fails, those made before it are taken back. */
 private List<PhysicsConstraintHandle> makeFilters(K trailer, K towing, BiConsumer<K, List<PhysicsConstraintHandle>> createFilters) {
  List<PhysicsConstraintHandle> made = new ArrayList<>();
  try { createFilters.accept(towing, made); return made; }
  catch (RuntimeException ex) {
   for (PhysicsConstraintHandle handle : made) {
    RuntimeException alsoFailed = remove(trailer, handle);
    if (alsoFailed != null) ex.addSuppressed(alsoFailed);
   }
   throw ex;
  }
 }
 /** Removes the filters of this trailer's partings that are over. Returns the first failure. */
 private RuntimeException endPartings(K trailer, Predicate<Parting<K>> over) {
  List<Parting<K>> own = partings.get(trailer);
  if (own == null) return null;
  RuntimeException[] first = new RuntimeException[1];
  own.removeIf(parting -> {
   if (!over.test(parting)) return false;
   RuntimeException failure = removeAll(trailer, parting.filters());
   if (first[0] == null) first[0] = failure;
   return true;
  });
  if (own.isEmpty()) partings.remove(trailer);
  return first[0];
 }
 private RuntimeException removeAll(K trailer, List<PhysicsConstraintHandle> handles) {
  RuntimeException first = null;
  for (PhysicsConstraintHandle handle : handles) if (mayBeValid(handle)) {
   RuntimeException failure = remove(trailer, handle);
   if (first == null) first = failure;
  }
  handles.clear();
  return first;
 }
 boolean isParting(K trailer) { return partings.containsKey(trailer); }
 /**
  * Releases {@code key}'s own joint if it is a trailer, and any joints held by trailers
  * currently jointed TO {@code key} if it is (also) a towing vehicle - without touching any
  * body. Safe (a no-op) if {@code key} holds no joint in either role.
  */
 /**
  * MINECRAFT-545/547 (John's comment 55104, confirmed by direct source+bytecode reading): the
  * ORIGINAL version of this method called {@code own.remove()} before clearing
  * {@code partners.remove(key)} and before the sweep below that releases every OTHER trailer
  * jointed TO {@code key} - a throwing {@code remove()}/{@code joint.remove()} (own or any
  * individual partnered trailer's) skipped every remaining, otherwise-independent cleanup step,
  * including releasing UNRELATED trailers' joints that have nothing to do with the one that
  * actually threw. Each removal below is now individually guarded so one throwing release can
  * never prevent any of the others - own, the partner-map clear, and every other partnered
  * trailer's own release all still happen regardless. The ORIGINAL exception (the first one
  * encountered, if any) is still re-thrown at the end, not swallowed - this fixes WHICH cleanup
  * still runs despite a failure, not whether the failure is still reported.
  */
 void release(K key) {
  RuntimeException[] firstFailure = new RuntimeException[1];
  releaseOwn(key, firstFailure);
  for (K trailer : new ArrayList<>(partings.keySet())) {
   RuntimeException failure = endPartings(trailer, parting -> trailer == key || Objects.equals(parting.towing(), key));
   if (firstFailure[0] == null) firstFailure[0] = failure;
  }
  partners.remove(key);
  partners.entrySet().removeIf(e -> {
   if (!Objects.equals(e.getValue(), key)) return false;
   releaseOwn(e.getKey(), firstFailure);
   return true;
  });
  if (firstFailure[0] != null) throw firstFailure[0];
 }
 /**
  * {@link #release} for a vehicle that only swaps its body for a new one, because its shape or its
  * parts changed. It still stands where it stood, so a pair that is uncoupled but isn't clear yet
  * must not collide afterwards either: its filters go with the old body, and the next
  * {@link #reconcile} makes them again.
  */
 void replacing(K key) {
  RuntimeException[] firstFailure = new RuntimeException[1];
  Map<K, List<K>> unfinished = new IdentityHashMap<>();
  partings.forEach((trailer, own) -> own.removeIf(parting -> {
   if (trailer != key && !Objects.equals(parting.towing(), key)) return false;
   RuntimeException failure = removeAll(trailer, parting.filters());
   if (firstFailure[0] == null) firstFailure[0] = failure;
   unfinished.computeIfAbsent(trailer, k -> new ArrayList<>()).add(parting.towing());
   return true;
  }));
  partings.values().removeIf(List::isEmpty);
  // A coupled pair counts as well. Taking off the part that held the hitch uncouples the two and
  // changes the body in one go. Those that stay coupled drop this again with their new joint.
  partners.forEach((trailer, towing) -> {
   if ((trailer == key || Objects.equals(towing, key)) && filters.containsKey(trailer)) unfinished.computeIfAbsent(trailer, k -> new ArrayList<>()).add(towing);
  });
  try { release(key); }
  catch (RuntimeException ex) { if (firstFailure[0] == null) firstFailure[0] = ex; }
  unfinished.forEach((trailer, towings) -> {
   for (K towing : towings) partings.computeIfAbsent(trailer, k -> new ArrayList<>()).add(new Parting<>(towing, new ArrayList<>()));
  });
  if (firstFailure[0] != null) throw firstFailure[0];
 }
 private void releaseOwn(K trailer, RuntimeException[] firstFailure) {
  List<PhysicsConstraintHandle> own = new ArrayList<>();
  List<PhysicsConstraintHandle> contacts = filters.remove(trailer);
  if (contacts != null) for (PhysicsConstraintHandle filter : contacts) if (mayBeValid(filter)) own.add(filter);
  PhysicsConstraintHandle joint = joints.remove(trailer);
  couplings.remove(trailer);
  if (joint != null) own.add(joint);
  for (PhysicsConstraintHandle handle : own) {
   RuntimeException failure = remove(trailer, handle);
   if (failure != null && firstFailure[0] == null) firstFailure[0] = failure;
  }
 }
 /** Removes one handle and returns what went wrong, if anything. One that is still there afterwards
  * is kept in {@link #leftovers}. */
 private RuntimeException remove(K trailer, PhysicsConstraintHandle handle) {
  try { handle.remove(); return null; }
  catch (RuntimeException ex) {
   if (mayBeValid(handle)) leftovers.computeIfAbsent(trailer, k -> new ArrayList<>()).add(handle);
   return ex;
  }
 }
 private void retryLeftovers() {
  if (leftovers.isEmpty()) return;
  leftovers.values().removeIf(handles -> {
   handles.removeIf(handle -> {
    if (!mayBeValid(handle)) return true;
    // Its first failure was already reported. This one is tried again next time.
    try { handle.remove(); return true; } catch (RuntimeException stillFailing) { return !mayBeValid(handle); }
   });
   return handles.isEmpty();
  });
 }
 /** Stops retrying for trailers whose physics world is gone, and the constraints with it. */
 void forgetLeftovers(Predicate<K> worldGone) { leftovers.keySet().removeIf(worldGone); }
 boolean hasLeftovers() { return !leftovers.isEmpty(); }
 private static boolean mayBeValid(PhysicsConstraintHandle handle) {
  try { return handle.isValid(); } catch (RuntimeException unknown) { return true; }
 }
}
