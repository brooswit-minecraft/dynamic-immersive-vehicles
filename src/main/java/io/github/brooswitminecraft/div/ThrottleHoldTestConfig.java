package io.github.brooswitminecraft.div;
import com.google.gson.Gson;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

/**
 * MINECRAFT-629 (John, Jira comments 58252/58255): {@code ThrottleHoldCommand} is a disposable
 * PLAYTEST TOOL, not a production feature - it must default OFF in any normal world and require
 * an explicit, per-world opt-in, never a blanket system-property flag (every
 * {@code experimental}-package probe in this ticket uses a JVM system property instead, which is
 * wrong HERE specifically: Tayne cannot relaunch the real Zippy server with custom JVM args, and
 * a system property is identical for every world on a given JVM, not scoped to "this one
 * disposable test world" the way John asked for).
 *
 * <p><b>Jira 58255 correction:</b> the first version of this gate used {@code
 * FMLPaths.CONFIGDIR} - WRONG for a NeoForge INTEGRATED server (singleplayer/LAN, which is what
 * Zippy's own "disposable save" setup actually is): that directory is per launcher PROFILE, not
 * per individual save/world - enabling the flag for one disposable save silently enabled it for
 * EVERY other save under that same profile too, a real safety leak. Fixed by binding the config
 * file to the ACTUAL SAVE ROOT instead - {@code MinecraftServer#getWorldPath(LevelResource.ROOT)}
 * (confirmed, via {@code javap} against the exact pinned {@code neoforge-21.1.265} jar, to be a
 * real, public method returning the specific world/level folder the running server is actually
 * using - the SAME directory {@code level.dat} itself lives in, never shared between two
 * different saves even under the same profile) - not {@code FMLPaths}, which this class no
 * longer even imports.
 *
 * <p>Still a dedicated file - same "separate file, never folded into {@code Overrides}' own
 * shared {@code Config} record" reasoning as before (a different file means a different, narrower
 * blast radius for review, and means this toggle can never silently ride along with an otherwise-
 * unrelated vehicle-overrides change) - just rooted at the save's own directory instead of the
 * profile-wide config directory. Simply never creating this file in a real save leaves this tool
 * fully inert there, and copying a real save elsewhere never carries an "enabled" value along
 * unless that exact file is copied too - the safe, explicit, correctly-SCOPED opt-in John asked
 * for.
 */
final class ThrottleHoldTestConfig {
 private ThrottleHoldTestConfig() {}
 static final String FILE_NAME = "dynamic-immersive-vehicles-throttlehold-test.json";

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

 /**
  * The real file-I/O check, parameterized on the ACTUAL save root directory rather than a live
  * {@code MinecraftServer} - split out specifically so a test can exercise this with two real,
  * independent directories (standing in for two different saves under the same shared profile)
  * and real file I/O, proving the mechanism is genuinely per-save-root, not merely "takes a
  * Path parameter so it looks parameterized." Deliberately NOT cached or hot-reload-polled the
  * way {@code OverridesHotReload} treats the shared vehicle-overrides file: this is an operator
  * typing a command by hand, not a per-tick hot path, so a plain synchronous read on every
  * invocation is simplest, always reflects the file's current real content, and needs no
  * separate reload-polling lifecycle to get wrong. Any I/O failure - including the file simply
  * not existing at all, the normal case for every real save - means disabled; never throws,
  * never defaults to enabled.
  */
 static boolean isEnabledForSaveRoot(Path saveRoot) {
  try {
   Path path = saveRoot.resolve(FILE_NAME);
   if (!Files.exists(path)) return false;
   return parseEnabled(Files.readString(path));
  } catch (Exception ex) {
   return false;
  }
 }

 /** The real, live check {@code ThrottleHoldCommand} calls on every {@code /div holdthrottle
  * <ticks>} invocation - resolves the CURRENT save's own real root directory fresh from the live
  * {@code server} every time (never cached), so a server that somehow serves more than one save
  * across its own lifetime (not a normal case, but never assumed impossible either) always
  * checks the save actually active right now. */
 static boolean isEnabled(MinecraftServer server) {
  return isEnabledForSaveRoot(server.getWorldPath(LevelResource.ROOT));
 }
}
