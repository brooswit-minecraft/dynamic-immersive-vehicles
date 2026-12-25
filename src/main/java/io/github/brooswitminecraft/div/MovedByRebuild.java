package io.github.brooswitminecraft.div;

/**
 * A vehicle that has to tell its clients how far it moved while its physics body was built anew.
 * The new body is placed where the old one had got to, so that tick's movement is over before the
 * vehicle's own move is measured, and clients would otherwise never hear of it. Implemented by
 * {@code VehicleMovementMixin}.
 */
public interface MovedByRebuild {
 void div$movedByRebuild(double x, double y, double z);
}
