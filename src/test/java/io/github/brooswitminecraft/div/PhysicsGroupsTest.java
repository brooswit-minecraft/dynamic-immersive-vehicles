package io.github.brooswitminecraft.div;
import static io.github.brooswitminecraft.div.PhysicsGroups.NARROW_TRACK;
import static io.github.brooswitminecraft.div.PhysicsGroups.SINGLE_TRACK;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
class PhysicsGroupsTest {
 private final List<String> problems = new ArrayList<>();
 private PhysicsGroups.Contributions read(String... idThenJson) {
  Map<String, JsonElement> files = new LinkedHashMap<>();
  for (int i = 0; i < idThenJson.length; i += 2) files.put(idThenJson[i], JsonParser.parseString(idThenJson[i + 1]));
  return PhysicsGroups.read(files, problems::add);
 }
 private static String file(String vehicle, String add, String remove) {
  return "{\"format\": 1, \"vehicles\": {\"" + vehicle + "\": {\"add\": [" + add + "], \"remove\": [" + remove + "]}}}";
 }
 private static String quoted(String name) { return "\"" + name + "\""; }
 private static final String SINGLE = quoted(SINGLE_TRACK), NARROW = quoted(NARROW_TRACK);
 @Test void withoutAnyFileTheGeometryDecides() {
  var none = PhysicsGroups.Contributions.NONE;
  assertEquals(Set.of(SINGLE_TRACK), PhysicsGroups.of(none, "a:bike", Set.of(SINGLE_TRACK)));
  assertEquals(Set.of(), PhysicsGroups.of(none, "a:car", Set.of()));
 }
 @Test void severalFilesAddUpAndTheSameGroupTwiceIsThatGroupOnce() {
  var files = read("a:one", file("a:trike", NARROW, ""), "b:two", file("a:trike", NARROW + ", \"b:loud\"", ""));
  assertEquals(Set.of(NARROW_TRACK, "b:loud"), PhysicsGroups.of(files, "a:trike", Set.of(NARROW_TRACK)));
  assertEquals(List.of("b:loud"), PhysicsGroups.unknown(files));
  assertEquals(List.of(), problems);
 }
 @Test void aRemovalWinsInWhicheverOrderTheFilesAreFound() {
  String add = file("a:trike", NARROW, ""), remove = file("a:trike", "", NARROW);
  assertEquals(Set.of(), PhysicsGroups.of(read("a:one", add, "b:two", remove), "a:trike", Set.of(NARROW_TRACK)));
  assertEquals(Set.of(), PhysicsGroups.of(read("b:two", remove, "a:one", add), "a:trike", Set.of()));
  assertEquals(2, problems.size());
  assertTrue(problems.get(0).contains("a:trike"), problems.get(0));
 }
 @Test void aPacksOwnWordCountsOverDivsList() {
  var files = read("a:mine", file("a:trike", NARROW, SINGLE), PhysicsGroups.MOD + ":tested", file("a:trike", SINGLE, NARROW));
  assertEquals(Set.of(NARROW_TRACK), PhysicsGroups.of(files, "a:trike", Set.of(SINGLE_TRACK)));
  assertEquals(List.of(), problems);
 }
 @Test void aBrokenFileIsLeftOutWholeAndTheOthersStillCount() {
  for (String broken : List.of("[]", "{}", "{\"format\": 2, \"vehicles\": {}}", "{\"format\": \"1\", \"vehicles\": {}}", "{\"format\": 1.5, \"vehicles\": {}}", "{\"format\": 1}", file("trike", "", ""),
    file("a:Trike", "", ""), file("a:trike:b", "", ""), file(":trike", "", ""), file("a:trike", "\"a:my group\"", ""), file("a:trike", "", "\"a/b:c\""),
    file("a:trike", "3", ""), file("a:trike", "\"narrow\"", ""), "{\"format\": 1, \"vehicles\": {\"a:car\": {\"add\": [" + NARROW + "]}, \"a:trike\": 3}}")) {
   problems.clear();
   var files = read("a:broken", broken, "b:good", file("b:bike", SINGLE, ""));
   assertEquals(1, problems.size(), broken);
   assertTrue(problems.get(0).startsWith("a:broken left out: "), problems.get(0));
   assertEquals(1, files.vehicles(), broken);
   assertEquals(Set.of(SINGLE_TRACK), PhysicsGroups.of(files, "b:bike", Set.of()));
  }
 }
 @Test void divsOwnListReadsWithoutAFaultAndUsesOnlyGroupsItKnows() throws Exception {
  try (var in = getClass().getResourceAsStream("/data/" + PhysicsGroups.MOD + "/" + PhysicsGroups.FOLDER + "/tested.json")) {
   var files = read(PhysicsGroups.MOD + ":tested", new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
   assertEquals(List.of(), problems);
   assertEquals(List.of(), PhysicsGroups.unknown(files));
   assertTrue(files.vehicles() > 0);
  }
 }
}
