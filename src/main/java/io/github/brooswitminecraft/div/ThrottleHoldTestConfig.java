package io.github.brooswitminecraft.div;
import com.google.gson.Gson;
import net.neoforged.fml.loading.FMLPaths;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

/**
 * MINECRAFT-629 (John, Jira comment 58252): {@code ThrottleHoldCommand} is a disposable PLAYTEST
 * TOOL, not a production feature - it must default OFF in any normal world and require an
 * explicit, per-world opt-in, never a blanket system-property flag (every
 * {@code experimental}-package probe in this ticket uses a JVM system property instead, which is
 * wrong HERE specifically: Tayne cannot relaunch the real Zippy server with custom JVM args, and
 * a system property is identical for every world on a given JVM, not scoped to "this one
 * disposable test world" the way John asked for).
 *
 * <p>A dedicated config file - same {@code FMLPaths.CONFIGDIR}-relative convention {@code
 * Overrides}/{@code GroundSurfaceOverrides} already each use for their own separate files -
 * deliberately NOT added as a field on {@code Overrides}' own shared {@code Config} record, to
 * keep this disposable tool's on/off switch from ever being entangled with real vehicle-tuning
 * config at all (a different file means a different, narrower blast radius for review, and means
 * this toggle can never silently ride along with an otherwise-unrelated vehicle-overrides
 * change). The file is per-SERVER-INSTANCE (and therefore per-world, for the normal one-world-
 * per-server-process deployment a disposable test server actually is): copying a real production
 * world's own config directory never carries this file's "enabled" value along unless that exact
 * file is also copied, and simply never creating it on a real world leaves this tool fully inert
 * there - the safe, explicit opt-in John asked for.
 */
final class ThrottleHoldTestConfig {
 private ThrottleHoldTestConfig() {}
 private static Path configPath() { return FMLPaths.CONFIGDIR.get().resolve("dynamic-immersive-vehicles-throttlehold-test.json"); }

 /** Pure parsing/decision logic, no file I/O - {@code null}/blank/malformed JSON/a missing
  * {@code "enabled"} key/an explicit {@code false}/any non-boolean value under that key all mean
  * "disabled", the safe default. The ONLY way to get {@code true} is an explicit, well-formed
  * {@code {"enabled": true}}. Never throws. */
 static boolean parseEnabled(String jsonContent) {
  if (jsonContent == null || jsonContent.isBlank()) return false;
  try {
   Object obj = new Gson().fromJson(jsonContent, Map.class);
   return obj instanceof Map<?, ?> map && Boolean.TRUE.equals(map.get("enabled"));
  } catch (RuntimeException ex) {
   return false;
  }
 }

 /** The real, live check {@code ThrottleHoldCommand} calls on every {@code /div holdthrottle
  * <ticks>} invocation - deliberately NOT cached or hot-reload-polled the way
  * {@code OverridesHotReload} treats the shared vehicle-overrides file: this is an operator
  * typing a command by hand, not a per-tick hot path, so a plain synchronous read on every
  * invocation is simplest, always reflects the file's current real content, and needs no
  * separate reload-polling lifecycle to get wrong. Any I/O failure - including the file simply
  * not existing at all, the normal case for every real/production world - means disabled; never
  * throws, never defaults to enabled. */
 static boolean isEnabled() {
  try {
   Path path = configPath();
   if (!Files.exists(path)) return false;
   return parseEnabled(Files.readString(path));
  } catch (Exception ex) {
   return false;
  }
 }
}
