package io.github.brooswitminecraft.div;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.mojang.logging.LogUtils;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import org.slf4j.Logger;
/** Reads the {@link PhysicsGroups} files of every mod and data pack, when a world loads and on
 * {@code /reload}. Vehicles already standing in the world follow on their next tick. */
final class PhysicsGroupFiles extends SimpleJsonResourceReloadListener {
 private static final Logger LOGGER = LogUtils.getLogger();
 PhysicsGroupFiles() { super(new Gson(), PhysicsGroups.FOLDER); }
 @Override protected void apply(Map<ResourceLocation, JsonElement> found, ResourceManager resources, ProfilerFiller profiler) {
  Map<String, JsonElement> files = new HashMap<>();
  found.forEach((id, json) -> files.put(id.toString(), json));
  var read = PhysicsGroups.read(files, problem -> LOGGER.warn("[DIV physics groups] {}", problem));
  var unknown = PhysicsGroups.unknown(read);
  if (!unknown.isEmpty()) LOGGER.info("[DIV physics groups] not known to this version, so they do nothing: {}", unknown);
  LOGGER.info("[DIV physics groups] {} vehicles named by {} files", read.vehicles(), files.size());
  PhysicsGroups.use(read);
 }
}
