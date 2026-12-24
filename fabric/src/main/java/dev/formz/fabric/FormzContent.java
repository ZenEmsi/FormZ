package dev.formz.fabric;

import dev.formz.core.FormzException;
import dev.formz.core.assets.AssetWriter;
import dev.formz.core.content.Box;
import dev.formz.core.content.ContentDefinition;
import dev.formz.core.content.HeightMode;
import dev.formz.core.content.SlotAllocator;
import dev.formz.core.pack.PackLoader;
import net.fabricmc.fabric.api.creativetab.v1.FabricCreativeModeTab;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Owns FormZ's Minecraft registrations and exposes a reloadable, registry-independent content view
 * for the dedicated FormZ menu.
 */
public final class FormzContent {
    private static final int SLOTS = 128;
    private static final Logger LOG = LoggerFactory.getLogger("FormZ");

    public enum Kind { FURNITURE, BLOCK, ITEM }

    /** A menu entry. {@code item} is null when content is discoverable but has no live MC registry item. */
    public record Entry(String packId, String packName, String id, String name, String description,
                        Kind kind, ContentDefinition definition, Item item) {
        public String key() { return packId + ":" + id; }
        public boolean placeable() { return item != null; }
    }

    public record Report(int packs, int entries, int errors, int warnings, int unregistered) {}

    private static final Map<String, FormzBlock> BLOCKS = new LinkedHashMap<>();
    private static final Map<String, Item> ITEMS = new LinkedHashMap<>();
    private static final java.util.Set<String> OWN_NAMES = new java.util.HashSet<>();
    private static volatile List<Entry> entries = List.of();
    private static volatile List<String> loadErrors = List.of();
    private static volatile List<String> loadWarnings = List.of();
    private static SlotAllocator slots;
    private static Path packDirectory;

    private FormzContent() {}

    public static List<Entry> entries() { return entries; }
    public static List<String> loadErrors() { return loadErrors; }
    public static List<String> loadWarnings() { return loadWarnings; }
    public static Path packDirectory() { return packDirectory; }

    static void start(Path packs) throws FormzException {
        packDirectory = packs;
        slots = new SlotAllocator(packs.resolveSibling("slots.json"), SLOTS);
        PackLoader.Result result = load();
        Map<String, ContentDefinition> content = placeable(result);
        Map<String, ContentDefinition> bySlot = new LinkedHashMap<>();
        content.forEach((name, definition) -> {
            if (slots.hasSlot(name)) bySlot.put(slots.registryPath(name), definition);
            else { OWN_NAMES.add(name); register(name, definition); }
        });
        for (int i = 0; i < SLOTS; i++) register(SlotAllocator.slotName(i), bySlot.get(SlotAllocator.slotName(i)));
        apply(result, content);
        createTab();
        LOG.info("Registered {} furniture and block entries and {} spare slots", OWN_NAMES.size(), SLOTS);
        LOG.info("FormZ ready: {} pack(s), {} error(s)", result.packs().size(), result.errors().size());
    }

    public static synchronized Report reload() throws FormzException {
        PackLoader.Result result = load();
        Map<String, ContentDefinition> content = placeable(result);
        for (String name : slots.assign(content.keySet(), OWN_NAMES)) {
            LOG.error("No spare slot left for {}; restart the game to load it", name);
            content.remove(name);
        }
        apply(result, content);
        int unregistered = (int) entries.stream().filter(e -> !e.placeable()).count();
        LOG.info("Reloaded: {} pack(s), {} entries, {} error(s)", result.packs().size(), entries.size(), result.errors().size());
        return new Report(result.packs().size(), entries.size(), result.errors().size(), result.warnings().size(), unregistered);
    }

    private static PackLoader.Result load() {
        PackLoader.Result result = new PackLoader().load(packDirectory);
        loadErrors = List.copyOf(result.errors());
        loadWarnings = List.copyOf(result.warnings());
        result.errors().forEach(LOG::error);
        result.warnings().forEach(LOG::warn);
        result.packs().forEach(p -> LOG.info("Loaded pack {} {} ({} entries)",
                p.metadata().id(), p.metadata().version(), p.content().size()));
        return result;
    }

    private static Map<String, ContentDefinition> placeable(PackLoader.Result result) {
        Map<String, ContentDefinition> content = new LinkedHashMap<>();
        for (PackLoader.Pack pack : result.packs()) {
            for (ContentDefinition d : pack.content()) {
                if (d instanceof ContentDefinition.Item) continue;
                content.put(AssetWriter.registryName(pack.metadata().id(), d.id()), d);
            }
        }
        return content;
    }

    private static void apply(PackLoader.Result result, Map<String, ContentDefinition> content) throws FormzException {
        Map<String, ContentDefinition> byPath = new LinkedHashMap<>();
        content.forEach((name, d) -> byPath.put(slots.registryPath(name), d));
        BLOCKS.forEach((path, block) -> {
            switch (byPath.get(path)) {
                case ContentDefinition.Furniture f -> block.update(f.collision(), f.hitbox());
                case ContentDefinition.Block b -> block.update(b.collision(), b.hitbox());
                case null, default -> block.update(List.<Box>of(), Box.footprint(HeightMode.FULL_BLOCK));
            }
        });
        Path generated = packDirectory.resolveSibling("generated");
        AssetWriter.write(result.packs(), generated, slots::registryPath, BLOCKS.keySet()).forEach(LOG::warn);
        FormzResources.set(generated);

        List<Entry> list = new ArrayList<>();
        for (PackLoader.Pack pack : result.packs()) {
            for (ContentDefinition d : pack.content()) {
                String name = AssetWriter.registryName(pack.metadata().id(), d.id());
                Item item = ITEMS.get(slots.registryPath(name));
                Kind kind = d instanceof ContentDefinition.Furniture ? Kind.FURNITURE
                        : d instanceof ContentDefinition.Block ? Kind.BLOCK : Kind.ITEM;
                list.add(new Entry(pack.metadata().id(), pack.metadata().name(), d.id(), d.name(),
                        d.description(), kind, d, item));
            }
        }
        entries = List.copyOf(list);
    }

    private static void createTab() {
        CreativeModeTab tab = FabricCreativeModeTab.builder()
                .title(Component.literal("FormZ"))
                .icon(() -> entries.stream().filter(Entry::placeable).findFirst()
                        .map(e -> new ItemStack(e.item())).orElse(ItemStack.EMPTY))
                .displayItems((parameters, output) -> entries.stream().filter(Entry::placeable)
                        .forEach(e -> output.accept(e.item())))
                .build();
        Registry.register(BuiltInRegistries.CREATIVE_MODE_TAB,
                Identifier.fromNamespaceAndPath("formz", "content"), tab);
    }

    private static void register(String path, ContentDefinition definition) {
        Identifier id = Identifier.fromNamespaceAndPath("formz", path);
        ResourceKey<Block> blockKey = ResourceKey.create(Registries.BLOCK, id);
        BlockBehaviour.Properties properties = BlockBehaviour.Properties.of().setId(blockKey).noOcclusion().dynamicShape();
        if (definition instanceof ContentDefinition.Block b) {
            properties.strength((float) b.hardness(), (float) b.resistance()).sound(SoundType.STONE);
        } else properties.strength(1.5f, 3).sound(SoundType.WOOD);
        FormzBlock block = Registry.register(BuiltInRegistries.BLOCK, blockKey, new FormzBlock(properties));
        ResourceKey<Item> itemKey = ResourceKey.create(Registries.ITEM, id);
        ITEMS.put(path, Registry.register(BuiltInRegistries.ITEM, itemKey,
                new BlockItem(block, new Item.Properties().setId(itemKey).useBlockDescriptionPrefix())));
        BLOCKS.put(path, block);
    }
}
