package io.github.brooswitminecraft.div;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/**
 * MINECRAFT-629 (John, Jira comment 58252): {@code ThrottleHoldCommand} must default OFF in any
 * normal world and require an EXPLICIT per-world opt-in, never a blanket system-property flag -
 * see {@link ThrottleHoldTestConfig}'s own doc for why. This covers {@link
 * ThrottleHoldTestConfig#parseEnabled}'s pure parsing/decision logic directly - no live FML
 * config directory, no file I/O - exercising every way a real config file on disk could read as
 * "disabled" (the safe default) vs. the one, explicit way to read as "enabled".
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
}
