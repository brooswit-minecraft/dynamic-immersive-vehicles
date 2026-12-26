package io.github.brooswitminecraft.div;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.regex.Pattern;
/**
 * Which physical groups a vehicle belongs to. A group is what one physics fix applies to ("its
 * wheels stand on one line"), never a list of tuned numbers; a vehicle can be in any number of
 * them, and DIV puts every vehicle into the right ones by itself, from its own wheels and center
 * of mass ({@link RollStability}). A content pack, a data pack or DIV's own list of tested
 * vehicles can add a vehicle to a group or take it out of one, with files at
 *
 * <pre>data/&lt;any namespace&gt;/dynamicimmersivevehicles/vehicle_groups/&lt;any name&gt;.json</pre>
 * <pre>{"format": 1, "vehicles": {"mypack:trike": {"add": ["dynamicimmersivevehicles:narrow_track"], "remove": []}}}</pre>
 *
 * <p>The result never depends on the order files are found in: first what the geometry says, then
 * DIV's own list, then every other file together. Within one of those steps names are a set, so
 * the same group twice is that group once, and a removal wins over an addition. Names nobody
 * knows are kept and do nothing. A file that can't be read is left out as a whole and named in the
 * log; the others still count.
 */
final class PhysicsGroups {
 private PhysicsGroups() {}
 static final String MOD = "dynamicimmersivevehicles";
 /** The folder below {@code data/<namespace>/}. */
 static final String FOLDER = MOD + "/vehicle_groups";
 static final int FORMAT = 1;
 /** Wheels on one line: banks into its turns. */
 static final String SINGLE_TRACK = MOD + ":single_track";
 /** More than one track, but too narrow for its height: resists being tipped out of a turn. */
 static final String NARROW_TRACK = MOD + ":narrow_track";
 static final Set<String> KNOWN = Set.of(SINGLE_TRACK, NARROW_TRACK);
 /** What one step says about one vehicle. */
 record Change(SortedSet<String> add, SortedSet<String> remove) {
  static final Change NONE = new Change(new TreeSet<>(), new TreeSet<>());
  void applyTo(Set<String> groups) { groups.addAll(add); groups.removeAll(remove); }
 }
 /** Every file's changes by vehicle ({@code packID:systemName}): DIV's own, then everybody else's. */
 record Contributions(Map<String, Change> own, Map<String, Change> others) {
  static final Contributions NONE = new Contributions(Map.of(), Map.of());
  int vehicles() {
   var names = new TreeSet<>(own.keySet());
   names.addAll(others.keySet());
   return names.size();
  }
 }
 private static volatile Contributions current = Contributions.NONE;
 static void use(Contributions contributions) { current = contributions; }
 static Contributions current() { return current; }
 /** The vehicle's groups, given the ones its geometry puts it in. */
 static SortedSet<String> of(Contributions contributions, String vehicleKey, Set<String> fromGeometry) {
  var groups = new TreeSet<>(fromGeometry);
  contributions.own().getOrDefault(vehicleKey, Change.NONE).applyTo(groups);
  contributions.others().getOrDefault(vehicleKey, Change.NONE).applyTo(groups);
  return groups;
 }
 /** {@code files} by their id, {@code namespace:name}. {@code problem} gets one line for each file
  * that is left out and each vehicle whose files disagree. */
 static Contributions read(Map<String, JsonElement> files, Consumer<String> problem) {
  Map<String, Change> own = new TreeMap<>(), others = new TreeMap<>();
  for (var file : new TreeMap<>(files).entrySet()) {
   try {
    var target = file.getKey().startsWith(MOD + ":") ? own : others;
    parse(file.getValue()).forEach((vehicle, change) -> {
     var all = target.computeIfAbsent(vehicle, k -> new Change(new TreeSet<>(), new TreeSet<>()));
     all.add().addAll(change.add());
     all.remove().addAll(change.remove());
    });
   } catch (RuntimeException ex) {
    problem.accept(file.getKey() + " left out: " + ex.getMessage());
   }
  }
  for (var step : List.of(own, others)) step.forEach((vehicle, change) -> {
   var both = new TreeSet<>(change.add());
   both.retainAll(change.remove());
   if (!both.isEmpty()) problem.accept(vehicle + " is both added to and removed from " + both + "; removed");
  });
  return new Contributions(own, others);
 }
 /** One file, all of it or an exception. */
 private static Map<String, Change> parse(JsonElement json) {
  JsonObject file = object(json, "the file");
  JsonElement format = file.get("format");
  if (format == null || !format.isJsonPrimitive() || !format.getAsJsonPrimitive().isNumber() || format.getAsDouble() != FORMAT)
   throw new JsonParseException("\"format\" must be " + FORMAT + ", is " + format);
  Map<String, Change> changes = new TreeMap<>();
  for (var vehicle : object(file.get("vehicles"), "\"vehicles\"").entrySet()) {
   if (!name(vehicle.getKey())) throw new JsonParseException("\"" + vehicle.getKey() + "\" is not packID:vehicleName in lower case");
   JsonObject entry = object(vehicle.getValue(), vehicle.getKey());
   changes.put(vehicle.getKey(), new Change(names(entry, "add"), names(entry, "remove")));
  }
  return changes;
 }
 private static JsonObject object(JsonElement json, String what) {
  if (json == null || !json.isJsonObject()) throw new JsonParseException(what + " must be an object");
  return json.getAsJsonObject();
 }
 private static SortedSet<String> names(JsonObject entry, String list) {
  var names = new TreeSet<String>();
  JsonElement json = entry.get(list);
  if (json == null) return names;
  if (!json.isJsonArray()) throw new JsonParseException("\"" + list + "\" must be a list");
  for (JsonElement name : json.getAsJsonArray()) {
   if (!name.isJsonPrimitive() || !name(name.getAsString())) throw new JsonParseException(name + " is not namespace:name in lower case");
   names.add(name.getAsString());
  }
  return names;
 }
 /** Minecraft's own rule for {@code namespace:name}, but with the namespace always written out.
  * Vehicles are items, so theirs follow it too. */
 private static final Pattern NAME = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");
 private static boolean name(String text) { return NAME.matcher(text).matches(); }
 /** Names in {@code contributions} that this version of DIV has no fix for. */
 static List<String> unknown(Contributions contributions) {
  var names = new TreeSet<String>();
  for (var step : List.of(contributions.own(), contributions.others()))
   for (Change change : step.values()) { names.addAll(change.add()); names.addAll(change.remove()); }
  names.removeAll(KNOWN);
  return new ArrayList<>(names);
 }
}
