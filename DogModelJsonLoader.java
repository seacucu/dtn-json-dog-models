package doggytalents.client.entity.model;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import doggytalents.api.events.RegisterCustomDogModelsEvent.DogModelProps;
import doggytalents.client.entity.model.dog.CustomDogModel;
import doggytalents.common.lib.Constants;
import doggytalents.common.util.Util;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.geom.builders.PartDefinition;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/**
 * Loads dog models supplied as data by resource packs, from
 * {@code assets/<namespace>/doggytalents/dog_models/<name>.json}, and registers
 * them into {@link DogModelRegistry} under {@code <namespace>:<name>} so that
 * {@code skin.json} entries can reference them via {@code use_model}.
 *
 * Coordinate conventions of the json, which differ from vanilla's builders in
 * three ways. Pivots and cube {@code from}/{@code to} are absolute rather than
 * relative to the parent part and to their own part. Rotations are in degrees
 * rather than radians. And the vertical axis points up from the ground, whereas
 * vanilla model space points down from the top, so it needs the same
 * {@code 24 - y} flip Blockbench applies when it exports an entity model.
 * Flipping the vertical axis also mirrors rotation around the other two, so
 * {@code x} and {@code z} rotations are negated while {@code y} is not.
 */
public class DogModelJsonLoader {

    public static final Logger LOGGER = LogManager.getLogger(Constants.MOD_ID + "/dogModelJson");
    private static final Gson GSON = new Gson();
    private static final String DIR = "doggytalents/dog_models";
    private static final String SUFFIX = ".json";

    /** Height the vertical axis is flipped about, as in Blockbench's entity export. */
    private static final float Y_FLIP = 24f;

    /**
     * DogModelProps demands a layer, but json models bake their own geometry and
     * never look it up, so every one of them can share this placeholder.
     */
    private static final ModelLayerLocation JSON_LAYER =
        new ModelLayerLocation(Util.getResource("json_dog_model"), "main");

    public static void loadAndRegister(ResourceManager resMan) {
        if (!DogModelRegistry.isInitialized()) {
            LOGGER.warn("Dog model registry is not ready yet, skipping json dog models.");
            return;
        }

        int loaded = 0, skipped = 0, failed = 0;
        var candidates = resMan.listResources(DIR, rl -> rl.getPath().endsWith(SUFFIX));
        for (var entry : candidates.entrySet()) {
            var res_loc = entry.getKey();
            try {
                var id = toModelId(res_loc);
                if (id == null) {
                    ++failed;
                    continue;
                }
                // Never let a pack shadow a model that is already registered,
                // which also keeps the built-in models safe from being hijacked.
                if (DogModelRegistry.getDogModelHolder(id) != null) {
                    ++skipped;
                    continue;
                }
                JsonObject json;
                try (var reader = new InputStreamReader(entry.getValue().open(), StandardCharsets.UTF_8)) {
                    json = GSON.fromJson(reader, JsonObject.class);
                }
                registerOne(id, json);
                ++loaded;
            } catch (Exception e) {
                ++failed;
                LOGGER.error("Failed to load dog model [" + res_loc + "] : " + e);
            }
        }

        if (loaded > 0)
            LOGGER.info("Successfully registered " + loaded + " dog model(s) from resource packs.");
        if (skipped > 0)
            LOGGER.info("Skipped " + skipped + " json dog model(s) which were already registered.");
        if (failed > 0)
            LOGGER.warn("Failed to load " + failed + " json dog model(s).");
    }

    /** {@code ns:doggytalents/dog_models/corgi.json} becomes {@code ns:corgi}. */
    private static ResourceLocation toModelId(ResourceLocation res_loc) {
        var path = res_loc.getPath();
        var file = path.substring(path.lastIndexOf('/') + 1);
        if (file.length() <= SUFFIX.length())
            return null;
        var name = file.substring(0, file.length() - SUFFIX.length());
        try {
            return ResourceLocation.fromNamespaceAndPath(res_loc.getNamespace(), name);
        } catch (Exception e) {
            return null;
        }
    }

    private static void registerOne(ResourceLocation id, JsonObject json) {
        var parts = json.getAsJsonArray("parts");
        if (parts == null)
            throw new IllegalArgumentException("Model has no \"parts\" array.");

        int tex_width = 64, tex_height = 32;
        var tex_size = json.getAsJsonArray("texture_size");
        if (tex_size != null && tex_size.size() >= 2) {
            tex_width = tex_size.get(0).getAsInt();
            tex_height = tex_size.get(1).getAsInt();
        }

        var mesh = new MeshDefinition();
        var root = mesh.getRoot();
        boolean glowing_eyes = false;
        for (var part : parts) {
            var part_obj = part.getAsJsonObject();
            addPart(root, part_obj, 0f, 0f, 0f);
            if ("glowing_eyes".equals(getString(part_obj, "id"))
                && hasChildNamed(part_obj, "real_glowing_eyes"))
                glowing_eyes = true;
        }

        final var layer = LayerDefinition.create(mesh, tex_width, tex_height);
        final var props = buildProps(id, json, glowing_eyes);
        DogModelRegistry.register(id, ctx -> new CustomDogModel(layer.bakeRoot(), props));

        // Json models bake from their own layer definition and ignore the render
        // context, so resolve now instead of relying on DogModelRegistry.resolve()
        // having already run for this reload.
        var holder = DogModelRegistry.getDogModelHolder(id);
        if (holder != null && holder.getValue() == null)
            holder.resolve(null);
    }

    private static void addPart(PartDefinition parent, JsonObject obj,
            float parent_pivot_x, float parent_pivot_y, float parent_pivot_z) {
        var name = getString(obj, "id");
        if (name == null || name.isEmpty())
            return;

        var pivot = readVec(obj.get("pivot"), 3);
        var rotation = readVec(obj.get("rotation"), 3);

        // The same pivot in vanilla's downward vertical axis. Only the vertical
        // component changes, so the horizontal ones are reused as they are.
        float flipped_pivot_y = Y_FLIP - pivot[1];

        var cubes = CubeListBuilder.create();
        boolean part_mirror = readBool(obj, "mirror");
        if (part_mirror)
            cubes.mirror();

        var cube_arr = obj.getAsJsonArray("cubes");
        if (cube_arr != null) {
            for (var cube : cube_arr) {
                var cube_obj = cube.getAsJsonObject();
                var from = readVec(cube_obj.get("from"), 3);
                var to = readVec(cube_obj.get("to"), 3);
                var uv = readVec(cube_obj.get("uv"), 2);
                float inflate = cube_obj.has("inflate") ? cube_obj.get("inflate").getAsFloat() : 0f;

                boolean cube_mirror = !part_mirror && readBool(cube_obj, "mirror");
                if (cube_mirror)
                    cubes.mirror();
                // Vanilla grows a box downward from its origin, so the origin is
                // the json's upper edge once the vertical axis is flipped. The
                // 24 cancels out against the part's own flipped pivot.
                cubes.texOffs((int) uv[0], (int) uv[1])
                    .addBox(
                        from[0] - pivot[0], pivot[1] - to[1], from[2] - pivot[2],
                        to[0] - from[0], to[1] - from[1], to[2] - from[2],
                        new CubeDeformation(inflate)
                    );
                if (cube_mirror)
                    cubes.mirror(false);
            }
        }

        var pose = PartPose.offsetAndRotation(
            pivot[0] - parent_pivot_x, flipped_pivot_y - parent_pivot_y, pivot[2] - parent_pivot_z,
            (float) -Math.toRadians(rotation[0]),
            (float) Math.toRadians(rotation[1]),
            (float) -Math.toRadians(rotation[2])
        );
        var self = parent.addOrReplaceChild(name, cubes, pose);

        var children = obj.getAsJsonArray("children");
        if (children != null) {
            for (var child : children)
                addPart(self, child.getAsJsonObject(), pivot[0], flipped_pivot_y, pivot[2]);
        }
    }

    /**
     * The json's {@code render_talent_model} and {@code scale_baby} have no
     * DogModelProps counterpart, so they are ignored.
     */
    private static DogModelProps buildProps(ResourceLocation id, JsonObject json, boolean glowing_eyes) {
        var builder = new DogModelProps.Builder(id, JSON_LAYER);

        var props = json.getAsJsonObject("props");
        if (props != null) {
            var accessory = props.getAsJsonObject("accessory_props");
            var state = accessory == null ? null : getString(accessory, "compatibility_state");
            if ("compatible".equals(state))
                builder.withAccessory();
            else if ("model_only".equals(state))
                builder.modelAccessoryOnly();

            if (readBool(props, "render_incap"))
                builder.withIncap();
        }
        if (glowing_eyes)
            builder.withGlowingEyes();

        return builder.build();
    }

    private static float[] readVec(JsonElement element, int size) {
        var out = new float[size];
        if (element == null || !element.isJsonArray())
            return out;
        var arr = element.getAsJsonArray();
        for (int i = 0; i < size && i < arr.size(); ++i)
            out[i] = arr.get(i).getAsFloat();
        return out;
    }

    private static boolean readBool(JsonObject obj, String key) {
        var element = obj.get(key);
        return element != null && element.isJsonPrimitive() && element.getAsBoolean();
    }

    private static String getString(JsonObject obj, String key) {
        var element = obj.get(key);
        return (element == null || !element.isJsonPrimitive()) ? null : element.getAsString();
    }

    private static boolean hasChildNamed(JsonObject parent, String name) {
        var children = parent.getAsJsonArray("children");
        if (children == null)
            return false;
        for (var child : children) {
            if (child.isJsonObject() && name.equals(getString(child.getAsJsonObject(), "id")))
                return true;
        }
        return false;
    }
}
