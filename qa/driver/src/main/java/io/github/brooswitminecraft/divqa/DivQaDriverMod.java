package io.github.brooswitminecraft.divqa;

import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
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
 static final String SELF_TEST_PROPERTY = "divqa.selfTest";

 public DivQaDriverMod() {
  if (!QaDriver.enabled()) {
   QaDriver.LOGGER.info(QaDriver.TAG + "disabled (start the game with -D" + QaDriver.ENABLE_PROPERTY + "=true to use it)");
   return;
  }
  QaDriver.LOGGER.info(QaDriver.TAG + "enabled: /divqa status|start|drive [throttle] [ticks] [distance]|reverse [throttle] [ticks] [distance]|neutral|stop");
  NeoForge.EVENT_BUS.addListener((RegisterCommandsEvent event) -> QaDriver.register(event.getDispatcher()));
  NeoForge.EVENT_BUS.addListener((ServerTickEvent.Post event) -> QaDriver.serverTick());
  NeoForge.EVENT_BUS.addListener((ServerStoppedEvent event) -> QaDriver.forgetAll());
  // CI only: dispatch /divqa status, reverse and drive from the server console through the real command tree, then stop.
  if (Boolean.getBoolean(SELF_TEST_PROPERTY)) {
   NeoForge.EVENT_BUS.addListener((ServerStartedEvent event) -> {
    var server = event.getServer();
    QaDriver.LOGGER.info(QaDriver.TAG + "self-test: dispatching /divqa status from the console");
    server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "divqa status");
    QaDriver.LOGGER.info(QaDriver.TAG + "self-test: dispatching /divqa reverse 0.3 100 6 from the console");
    server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "divqa reverse 0.3 100 6");
    QaDriver.LOGGER.info(QaDriver.TAG + "self-test: dispatching /divqa drive 0.3 100 6 from the console");
    server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "divqa drive 0.3 100 6");
    QaDriver.LOGGER.info(QaDriver.TAG + "self-test: done, stopping the server");
    server.halt(false);
   });
  }
 }
}
