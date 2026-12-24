package dev.formz.core.assets;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.formz.core.FormzException;
import dev.formz.core.content.ContentDefinition;
import dev.formz.core.content.Size;
import dev.formz.core.io.Json;
import dev.formz.core.io.SafePaths;
import dev.formz.core.pack.PackLoader;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

/**
 * Turns content definitions into the files Minecraft renders from. The output folder is
 * owned by FormZ and rebuilt on every call.
 */
public final class AssetWriter {
    private static final String[] FACINGS = {"north", "east", "south", "west"};

    private AssetWriter() {}

    /** Registry path of a definition. IDs never contain '.', so this cannot collide. */
    public static String registryName(String packId, String contentId) {
        return packId + "." + contentId;
    }

    /** Returns warnings. */
    public static List<String> write(List<PackLoader.Pack> packs, Path output) throws FormzException {
        return write(packs, output, name -> name, List.of(), name -> name, List.of());
    }

    /**
     * @param blockPath maps {@code packId.contentId} to the registered block that shows it
     * @param blocks    every registered block path; those without content get invisible assets
     * @param itemPath  the same mapping for items that are not blocks
     * @param items     every registered path of such items
     */
    public static List<String> write(List<PackLoader.Pack> packs, Path output, UnaryOperator<String> blockPath,
                                     Collection<String> blocks, UnaryOperator<String> itemPath,
                                     Collection<String> items) throws FormzException {
        List<String> warnings = new ArrayList<>();
        try {
            delete(output);
            Path assets = Files.createDirectories(output.resolve("assets/formz"));
            JsonObject language = new JsonObject();
            Set<String> empty = new LinkedHashSet<>(blocks);
            Set<String> emptyItems = new LinkedHashSet<>(items);
            for (PackLoader.Pack pack : packs) {
                for (ContentDefinition d : pack.content()) {
                    if (d instanceof ContentDefinition.Item i) {
                        String name = itemPath.apply(registryName(pack.metadata().id(), d.id()));
                        emptyItems.remove(name);
                        item(pack.root(), i, assets, name, warnings);
                        language.addProperty("item.formz." + name, d.name());
                        continue;
                    }
                    String name = blockPath.apply(registryName(pack.metadata().id(), d.id()));
                    empty.remove(name);
                    texture(pack.root(), d.texture(), assets.resolve("textures/block/" + name + ".png"));
                    JsonObject whole = model(pack.root(), d, "formz:block/" + name, name, warnings);
                    Size size = d instanceof ContentDefinition.Furniture f ? f.size() : Size.ONE;
                    if (size.cells() > 1 && whole.has("elements")) {
                        JsonArray elements = whole.getAsJsonArray("elements");
                        for (int cell = 0; cell < size.cells(); cell++) {
                            JsonObject part = whole.deepCopy();
                            part.add("elements", ModelSlicer.slice(elements, size, cell));
                            put(assets.resolve("models/block/" + name + "/c" + cell + ".json"), part);
                        }
                        whole.add("elements", ModelSlicer.shrink(elements, size));
                        put(assets.resolve("blockstates/" + name + ".json"), cellStates("formz:block/" + name, size));
                    } else {
                        put(assets.resolve("blockstates/" + name + ".json"), blockstate("formz:block/" + name));
                    }
                    put(assets.resolve("models/block/" + name + ".json"), whole);
                    put(assets.resolve("items/" + name + ".json"), itemDefinition("formz:block/" + name));
                    language.addProperty("block.formz." + name, d.name());
                }
            }
            for (String name : empty) {
                put(assets.resolve("blockstates/" + name + ".json"), blockstate("minecraft:block/air"));
                JsonObject nothing = new JsonObject();
                nothing.addProperty("type", "minecraft:empty");
                JsonObject item = new JsonObject();
                item.add("model", nothing);
                put(assets.resolve("items/" + name + ".json"), item);
                language.addProperty("block.formz." + name, "Empty FormZ slot");
            }
            for (String name : emptyItems) {
                JsonObject nothing = new JsonObject();
                nothing.addProperty("type", "minecraft:empty");
                JsonObject item = new JsonObject();
                item.add("model", nothing);
                put(assets.resolve("items/" + name + ".json"), item);
                language.addProperty("item.formz." + name, "Empty FormZ item slot");
            }
            put(assets.resolve("lang/en_us.json"), language);
            return warnings;
        } catch (IOException e) {
            throw new FormzException("Cannot write the generated assets: " + e.getMessage(), e);
        }
    }

    /** A model item renders like a block model; a texture-only item is the usual flat sprite. */
    private static void item(Path root, ContentDefinition.Item d, Path assets, String name, List<String> warnings)
            throws FormzException, IOException {
        boolean solid = d.model() != null;
        String texture = "formz:" + (solid ? "block/" : "item/") + name;
        // Without a texture of its own, a model item shows Minecraft's plain planks.
        if (d.texture() != null) {
            texture(root, d.texture(), assets.resolve("textures/" + (solid ? "block/" : "item/") + name + ".png"));
        } else texture = "minecraft:block/oak_planks";
        JsonObject model;
        if (solid) {
            model = model(root, d, texture, name, warnings);
        } else {
            model = new JsonObject();
            model.addProperty("parent", "minecraft:item/generated");
            JsonObject textures = new JsonObject();
            textures.addProperty("layer0", texture);
            model.add("textures", textures);
        }
        put(assets.resolve("models/item/" + name + ".json"), model);
        put(assets.resolve("items/" + name + ".json"), itemDefinition("formz:item/" + name));
    }

    private static JsonObject itemDefinition(String model) {
        JsonObject reference = new JsonObject();
        reference.addProperty("type", "minecraft:model");
        reference.addProperty("model", model);
        JsonObject item = new JsonObject();
        item.add("model", reference);
        return item;
    }

    private static void texture(Path root, String source, Path target) throws FormzException, IOException {
        BufferedImage image = ImageIO.read(SafePaths.resolve(root, source).toFile());
        if (image == null) throw new FormzException("Cannot decode texture " + source);
        Files.createDirectories(target.getParent());
        ImageIO.write(image, "png", target.toFile());
    }

    private static JsonObject model(Path root, ContentDefinition d, String texture, String name,
                                    List<String> warnings) throws FormzException {
        JsonObject textures = new JsonObject();
        textures.addProperty("particle", texture);
        JsonObject out = new JsonObject();
        JsonObject source = d.model().toLowerCase().endsWith(".json")
                ? Json.readObject(SafePaths.resolve(root, d.model())) : null;
        if (source == null || !source.has("elements")) {
            warnings.add(name + ": only Java JSON models can be shown in game yet; showing a plain cube");
            out.addProperty("parent", "minecraft:block/cube_all");
            textures.addProperty("all", texture);
            out.add("textures", textures);
            return out;
        }
        // The definition has one texture, so every slot the model mentions points at it.
        for (JsonElement element : Json.array(source, "elements")) {
            JsonObject faces = Json.object(element.getAsJsonObject(), "faces");
            for (String side : faces.keySet()) {
                JsonObject face = Json.object(faces, side);
                String slot = Json.string(face, "texture", "#0");
                if (!slot.startsWith("#")) slot = "#0";
                face.addProperty("texture", slot);
                textures.addProperty(slot.substring(1), texture);
            }
        }
        out.addProperty("parent", "minecraft:block/block");
        out.add("textures", textures);
        JsonArray elements = Json.array(source, "elements");
        out.add("elements", elements);
        if (source.has("display")) out.add("display", source.get("display"));
        return out;
    }

    private static JsonObject blockstate(String model) {
        JsonObject variants = new JsonObject();
        for (int turn = 0; turn < FACINGS.length; turn++) {
            JsonObject variant = new JsonObject();
            variant.addProperty("model", model);
            if (turn > 0) variant.addProperty("y", turn * 90);
            variants.add("facing=" + FACINGS[turn], variant);
        }
        JsonObject state = new JsonObject();
        state.add("variants", variants);
        return state;
    }

    /** One variant for every facing and cell; cells the furniture does not use stay invisible. */
    private static JsonObject cellStates(String model, Size size) {
        JsonObject variants = new JsonObject();
        for (int turn = 0; turn < FACINGS.length; turn++) {
            for (int cell = 0; cell < Size.MAX_CELLS; cell++) {
                JsonObject variant = new JsonObject();
                variant.addProperty("model", cell < size.cells() ? model + "/c" + cell : "minecraft:block/air");
                if (turn > 0) variant.addProperty("y", turn * 90);
                variants.add("cell=" + cell + ",facing=" + FACINGS[turn], variant);
            }
        }
        JsonObject state = new JsonObject();
        state.add("variants", variants);
        return state;
    }

    private static void put(Path file, JsonObject json) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, json.toString(), StandardCharsets.UTF_8);
    }

    private static void delete(Path root) throws IOException {
        if (!Files.exists(root)) return;
        try (Stream<Path> walk = Files.walk(root)) {
            // Files.walk does not follow links, so nothing outside the folder is touched.
            for (Path p : walk.sorted(Comparator.reverseOrder()).toList()) Files.delete(p);
        }
    }
}
