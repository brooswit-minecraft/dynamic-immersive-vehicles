package io.github.brooswitminecraft.div.mixin;
import io.github.brooswitminecraft.div.BodyTiltSuppression;
import minecrafttransportsimulator.baseclasses.AnimationSwitchbox;
import minecrafttransportsimulator.entities.components.AEntityD_Definable;
import minecrafttransportsimulator.rendering.DurationDelayClock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Client-only. IV applies every animated-object rotation in
 * {@code AnimationSwitchbox#runRotation}, which reads the animation's value and skips the rotation
 * when it is 0. This wraps that one read: IV's own call still runs (so the animation's duration
 * clock keeps its state), and {@link BodyTiltSuppression#suppress} decides whether the value is
 * used. It returns false for everything except a DIV-driven client vehicle's own motion-derived
 * pitch/roll, so every other switchbox (lights, sounds, parts, instruments, cameras, variable
 * modifiers, which override {@code runRotation} anyway) gets IV's value unchanged.
 */
@Mixin(value=AnimationSwitchbox.class, remap=false)
public abstract class BodyTiltMixin {
 @Redirect(method="runRotation",
   at=@At(value="INVOKE",
     target="Lminecrafttransportsimulator/entities/components/AEntityD_Definable;getAnimatedVariableValue(Lminecrafttransportsimulator/rendering/DurationDelayClock;DF)D"))
 private double div$bodyTilt(AEntityD_Definable<?> entity, DurationDelayClock clock, double scaleFactor, float partialTicks) {
  double value = entity.getAnimatedVariableValue(clock, scaleFactor, partialTicks);
  return BodyTiltSuppression.suppress(entity, clock) ? 0 : value;
 }
}
