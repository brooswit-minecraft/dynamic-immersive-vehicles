package io.github.brooswitminecraft.div;
import dev.ryanhcode.sable.api.physics.constraint.GenericConstraintConfiguration;
import dev.ryanhcode.sable.api.physics.constraint.PhysicsConstraintHandle;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.api.physics.object.box.BoxPhysicsObject;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.Pose3d;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import net.minecraft.server.level.ServerLevel;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/**
 * Sable-touching counterpart to {@link ChassisEndTaper}: creates the two tilted end boxes for one
 * already-built target chassis box (the single chassis box, or the LOWER half of the two-body
 * chassis), holds each one to the target with a fixed joint (all six axes locked, contacts between
 * the pair disabled), and - in two-body mode - adds a contacts-off free joint between each end box
 * and the upper half, whose bottom face the end boxes' tops share. Same construction/rollback
 * shape as {@link TwoBodyLifecycle}: on any failure partway through, everything this call already
 * created is removed and the exception rethrown; it never returns a partial assembly.
 *
 * <p>The target box itself is created by the caller with {@link ChassisEndTaper.Plan#centralHalfExtents()}
 * and {@link ChassisEndTaper.Plan#centralMassKg()}, so its center (and therefore every existing
 * {@code box.getPose()} reference in {@code PhysicsBridge}) is unchanged.
 *
 * <p>Public for {@code ChassisEndTaperRampProbe}, which builds the exact production assembly to
 * measure real contact behavior rather than a reimplementation of it.
 */
public final class ChassisEndTaperBodies {
 private ChassisEndTaperBodies() {}

 /** One live end box. {@code upperJoint} is null outside two-body mode, {@code besideJoint} for
  * everything but the filler box. */
 public record PieceBody(ChassisEndTaper.Piece piece, BoxPhysicsObject box, RigidBodyHandle handle,
   PhysicsConstraintHandle fixedJoint, PhysicsConstraintHandle upperJoint, PhysicsConstraintHandle besideJoint) {}

 /** Everything one tapered chassis adds on top of its target box. {@code plan} is null for a piece
  * put on by {@link #attach}. */
 public record Assembly(ChassisEndTaper.Plan plan, List<PieceBody> pieces) {
  public boolean isActive() {
   for (PieceBody p : pieces) if (!p.box().isActive()) return false;
   return true;
  }
 }

 /**
  * @param target the already-live target box (central box), built at the target's planned pose
  * @param targetPosition/targetOrientation that box's construction pose (world)
  * @param upperBox the two-body upper half, or {@code null} in single-box mode
  * @param seedVelocity linear velocity to give a piece whose construction world position is the
  *  argument; {@code seedAngularVelocity} is shared by every piece (a rigid assembly)
  */
 public static Assembly create(ServerLevel level, BoxPhysicsObject target, Vector3dc targetPosition, Quaterniond targetOrientation,
   ChassisEndTaper.Plan plan, BoxPhysicsObject upperBox, Function<Vector3d, Vector3d> seedVelocity, Vector3dc seedAngularVelocity) {
  return build(level, target, targetPosition, targetOrientation, plan, plan.pieces(), upperBox, seedVelocity, seedAngularVelocity);
 }

 /** Holds one more solid box to a single-box vehicle in the same way, with no taper: the end of an
  * aircraft's hull that {@link LandingGear#balanced} leaves out of its main box. */
 static Assembly attach(ServerLevel level, BoxPhysicsObject target, Vector3dc targetPosition, Quaterniond targetOrientation,
   ChassisEndTaper.Piece piece, Function<Vector3d, Vector3d> seedVelocity, Vector3dc seedAngularVelocity) {
  return build(level, target, targetPosition, targetOrientation, null, List.of(piece), null, seedVelocity, seedAngularVelocity);
 }

 private static Assembly build(ServerLevel level, BoxPhysicsObject target, Vector3dc targetPosition, Quaterniond targetOrientation,
   ChassisEndTaper.Plan plan, List<ChassisEndTaper.Piece> pieces, BoxPhysicsObject upperBox, Function<Vector3d, Vector3d> seedVelocity, Vector3dc seedAngularVelocity) {
  var physics = SubLevelContainer.getContainer(level).physicsSystem();
  List<PieceBody> built = new ArrayList<>();
  // Created-so-far resources, for rollback in reverse order.
  List<PhysicsConstraintHandle> joints = new ArrayList<>();
  List<BoxPhysicsObject> boxes = new ArrayList<>();
  try {
   for (ChassisEndTaper.Piece piece : pieces) {
    Vector3d position = ChassisEndTaper.pieceWorldPosition(targetPosition, targetOrientation, piece);
    Quaterniond orientation = ChassisEndTaper.pieceWorldOrientation(targetOrientation, piece);
    BoxPhysicsObject pieceBox = new BoxPhysicsObject(new Pose3d(position, orientation, new Vector3d(), new Vector3d(1)),
      new Vector3d(piece.halfExtents()), piece.massKg());
    physics.addObject(pieceBox);
    boxes.add(pieceBox);
    RigidBodyHandle handle = RigidBodyHandle.of(level, pieceBox);
    var frames = ChassisEndTaper.jointFrames(piece);
    var fixed = physics.getPipeline().addConstraint(target, pieceBox, new GenericConstraintConfiguration(
      frames.anchorOnTarget(), frames.anchorOnPiece(), frames.orientationOnTarget(), frames.orientationOnPiece(),
      HitchJoint.lockedAxes(true, false)));
    if (fixed == null || !fixed.isValid()) throw new IllegalStateException("chassis end taper fixed joint ("+piece.label()+") construction failed or returned invalid");
    joints.add(fixed);
    fixed.setContactsEnabled(false);
    PhysicsConstraintHandle upperJoint = null;
    if (upperBox != null) {
     // No axes locked: this joint exists only to switch off contacts between the end box and
     // the upper half (the end box's top face lies on the upper half's bottom face). The fixed
     // joints already hold both of them to the lower half.
     upperJoint = physics.getPipeline().addConstraint(upperBox, pieceBox, new GenericConstraintConfiguration(
       new Vector3d(), new Vector3d(), new Quaterniond(), new Quaterniond()));
     if (upperJoint == null || !upperJoint.isValid()) throw new IllegalStateException("chassis end taper contact filter ("+piece.label()+") construction failed or returned invalid");
     joints.add(upperJoint);
     upperJoint.setContactsEnabled(false);
    }
    handle.addLinearAndAngularVelocity(seedVelocity.apply(new Vector3d(position)), new Vector3d(seedAngularVelocity));
    built.add(new PieceBody(piece, pieceBox, handle, fixed, upperJoint, null));
   }
   if (plan != null && plan.filler() != null) {
    // The end box leans back over the filler box beside it. Same contacts-off joint as above.
    int filler = pieces.indexOf(plan.filler());
    PieceBody one = built.get(filler), beside = built.get(pieces.indexOf(plan.besideFiller()));
    var filter = physics.getPipeline().addConstraint(one.box(), beside.box(), new GenericConstraintConfiguration(
      new Vector3d(), new Vector3d(), new Quaterniond(), new Quaterniond()));
    if (filter == null || !filter.isValid()) throw new IllegalStateException("chassis end taper contact filter (filler) construction failed or returned invalid");
    joints.add(filter);
    filter.setContactsEnabled(false);
    built.set(filler, new PieceBody(one.piece(), one.box(), one.handle(), one.fixedJoint(), one.upperJoint(), filter));
   }
  } catch (RuntimeException ex) {
   for (int i = joints.size() - 1; i >= 0; i--) removeJoint(joints.get(i));
   for (int i = boxes.size() - 1; i >= 0; i--) removeBox(physics, boxes.get(i));
   throw ex;
  }
  return new Assembly(plan, List.copyOf(built));
 }

 /** Retires every joint before any box (Sable 2.0.5 can keep a joint handle valid after its
  * bodies are gone - see TwoBodyLifecycle.remove), each step independently guarded so one
  * failure never skips the rest. Idempotent: inactive boxes and invalid joints are skipped. */
 public static void remove(ServerLevel level, Assembly assembly) {
  if (assembly == null) return;
  var container = SubLevelContainer.getContainer(level);
  if (container == null) return;
  for (PieceBody p : assembly.pieces()) { removeJoint(p.besideJoint()); removeJoint(p.upperJoint()); removeJoint(p.fixedJoint()); }
  for (PieceBody p : assembly.pieces()) if (p.box().isActive()) removeBox(container.physicsSystem(), p.box());
 }

 private static void removeJoint(PhysicsConstraintHandle joint) {
  if (joint == null) return;
  try { if (joint.isValid()) joint.remove(); }
  catch (RuntimeException ex) { LOGGER.error("[DIV chassisEndTaper] failed to remove joint", ex); }
 }
 private static void removeBox(dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem physics, BoxPhysicsObject box) {
  try { physics.removeObject(box); }
  catch (RuntimeException ex) { LOGGER.error("[DIV chassisEndTaper] failed to remove end box", ex); }
 }
 private static final org.slf4j.Logger LOGGER = com.mojang.logging.LogUtils.getLogger();
}
