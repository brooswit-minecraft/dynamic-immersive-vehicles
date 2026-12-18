package io.github.brooswitminecraft.div;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

/**
 * MINECRAFT-629 (John, Jira comments 58252/58255): {@code ThrottleHoldCommand} must default OFF
 * in any normal world and require an EXPLICIT per-SAVE opt-in, never a blanket system-property
 * flag, and never a profile-wide one either - see {@link ThrottleHoldTestConfig}'s own doc for
 * why {@code FMLPaths.CONFIGDIR} (per launcher PROFILE on a NeoForge integrated server, the real
 * bug Jira 58255 found) was wrong and {@code MinecraftServer#getWorldPath(LevelResource.ROOT)}
 * (per actual save) is correct. This covers {@link ThrottleHoldTestConfig#parseEnabled}'s pure
 * parsing/decision logic directly - no live FML config directory, no file I/O - exercising every
 * way a real config file on disk could read as "disabled" (the safe default) vs. the one,
 * explicit way to read as "enabled"; and {@link
 * ThrottleHoldTestConfig#isEnabledForSaveRoot(Path)} with REAL, independent directories standing
 * in for two different saves sharing one profile, proving the scoping fix with real file I/O,
 * not just by inspecting the source.
 */
class ThrottleHoldTestConfigTest {
 @Test void nullContentIsDisabled() {
  assertFalse(ThrottleHoldTestConfig.parseEnabled(null));
 }

 @Test void blankContentIsDisabled() {
  assertFalse(ThrottleHoldTestConfig.parseEnabled(""));
  assertFalse(ThrottleHoldTestConfig.parseEnabled("   "));
 }

 @Test void malformedJsonIsDisabled() {
  assertFalse(ThrottleHoldTestConfig.parseEnabled("not json at all {"));
 }

 @Test void validJsonWithNoEnabledKeyIsDisabled() {
  assertFalse(ThrottleHoldTestConfig.parseEnabled("{}"));
  assertFalse(ThrottleHoldTestConfig.parseEnabled("{\"somethingElse\": true}"));
 }

 @Test void explicitFalseIsDisabled() {
  assertFalse(ThrottleHoldTestConfig.parseEnabled("{\"enabled\": false}"));
 }

 @Test void nonBooleanEnabledValueIsDisabled() {
  // A string "true" (quoted) must NOT be treated the same as the real boolean true - this is a
  // disposable safety gate, not a lenient parser; any ambiguity must resolve to disabled.
  assertFalse(ThrottleHoldTestConfig.parseEnabled("{\"enabled\": \"true\"}"));
  assertFalse(ThrottleHoldTestConfig.parseEnabled("{\"enabled\": 1}"));
 }

 @Test void explicitTrueIsTheOnlyWayToEnableIt() {
  assertTrue(ThrottleHoldTestConfig.parseEnabled("{\"enabled\": true}"));
 }

 @Test void explicitTrueStillWorksAlongsideOtherUnrelatedKeys() {
  assertTrue(ThrottleHoldTestConfig.parseEnabled("{\"note\": \"disposable test world only\", \"enabled\": true}"));
 }

 /**
  * MINECRAFT-629 Jira 58255's own explicitly required test: "enabled-save-A / disabled-save-B
  * within the SAME profile". {@code sharedProfile} stands in for the single launcher profile
  * directory Jira 58255 found {@code FMLPaths.CONFIGDIR} resolves to on a NeoForge integrated
  * server - {@code saves/A} and {@code saves/B} are two REAL, independent directories under it,
  * standing in for two different disposable saves. Writing the opt-in file into ONLY save A's
  * own directory and asserting save B (same profile, no file of its own) still reads disabled
  * proves - with real file I/O against real, separate directories, not merely by reading the
  * source - that enabling one disposable save can never silently enable another save sharing
  * the same profile, the exact leak Jira 58255 reported against the prior {@code FMLPaths}-based
  * version.
  */
 @Test void enablingOneSaveWithinASharedProfileNeverEnablesAnotherSaveInThatSameProfile(@TempDir Path sharedProfile) throws IOException {
  Path saveA = Files.createDirectories(sharedProfile.resolve("saves").resolve("A"));
  Path saveB = Files.createDirectories(sharedProfile.resolve("saves").resolve("B"));

  Files.writeString(saveA.resolve(ThrottleHoldTestConfig.FILE_NAME), "{\"enabled\": true}");
  // Deliberately no such file ever written under saveB - the normal state for every real/
  // production save, including every OTHER disposable save sharing this same profile.

  assertTrue(ThrottleHoldTestConfig.isEnabledForSaveRoot(saveA), "save A explicitly opted in - must read enabled");
  assertFalse(ThrottleHoldTestConfig.isEnabledForSaveRoot(saveB), "save B never opted in, despite sharing A's own profile directory - must read disabled");
 }

 @Test void noFileAtAllInAGivenSaveRootIsDisabled(@TempDir Path saveRoot) {
  assertFalse(ThrottleHoldTestConfig.isEnabledForSaveRoot(saveRoot));
 }
}
