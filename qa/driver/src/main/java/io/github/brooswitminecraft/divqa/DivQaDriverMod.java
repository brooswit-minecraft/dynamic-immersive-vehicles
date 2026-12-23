package io.github.brooswitminecraft.divqa;

import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * DIV QA driver: a test-only companion mod, never part of Dynamic Immersive Vehicles' own jar or
 * releases. It depends on Immersive Vehicles only, so it loads next to any DIV test jar. See
 * {@link QaDriver} and qa/driver/README.md.
 */
@Mod(DivQaDriverMod.MOD_ID)
public final class DivQaDriverMod {
 public static final String MOD_ID = "divqadriver";

 public DivQaDriverMod() {
  if (!QaDriver.enabled()) {
   QaDriver.LOGGER.info(QaDriver.TAG + "disabled (start the game with -D" + QaDriver.ENABLE_PROPERTY + "=true to use it)");
   return;
  }
  QaDriver.LOGGER.info(QaDriver.TAG + "enabled: /divqa status|start|drive [throttle] [ticks]|stop");
  NeoForge.EVENT_BUS.addListener((RegisterCommandsEvent event) -> QaDriver.register(event.getDispatcher()));
  NeoForge.EVENT_BUS.addListener((ServerTickEvent.Post event) -> QaDriver.serverTick());
  NeoForge.EVENT_BUS.addListener((ServerStoppedEvent event) -> QaDriver.forgetAll());
 }
}
