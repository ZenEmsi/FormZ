package dev.formz.fabric;

import dev.formz.core.FormzException;
import dev.formz.core.assets.AssetWriter;
import dev.formz.core.content.Box;
import dev.formz.core.content.ContentDefinition;
import dev.formz.core.content.HeightMode;
import dev.formz.core.content.SlotAllocator;
import dev.formz.core.pack.PackLoader;
import net.fabricmc.fabric.api.creativetab.v1.FabricCreativeModeTab;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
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
    private static final Map<String, FormzItem> CUSTOM_ITEMS = new LinkedHashMap<>();
    private static final java.util.Set<String> OWN_ITEM_NAMES = new java.util.HashSet<>();
    private static final java.util.Set<String> OWN_NAMES = new java.util.HashSet<>();
    private static volatile List<Entry> entries = List.of();
    private static volatile List<String> loadErrors = List.of();
    private static volatile List<String> loadWarnings = List.of();
    private static SlotAllocator slots;
    private static SlotAllocator itemSlots;
    private static EntityType<FormzSeat> seatType;
    private static BlockEntityType<FormzStructureEntity> structureType;
    private static Path packDirectory;

    private FormzContent() {}

    public static List<Entry> entries() { return entries; }
    public static List<String> loadErrors() { return loadErrors; }
    public static List<String> loadWarnings() { return loadWarnings; }
    public static Path packDirectory() { return packDirectory; }
    public static EntityType<FormzSeat> seatType() { return seatType; }
    public static BlockEntityType<FormzStructureEntity> structureType() { return structureType; }

    static void start(Path packs) throws FormzException {
        packDirectory = packs;
        slots = new SlotAllocator(packs.resolveSibling("slots.json"), SLOTS);
        itemSlots = new SlotAllocator(packs.resolveSibling("item-slots.json"), SLOTS, "item_slot_");
        registerSeat();
        PackLoader.Result result = load();
        Map<String, ContentDefinition> content = placeable(result);
        Map<String, ContentDefinition> bySlot = new LinkedHashMap<>();
        content.forEach((name, definition) -> {
            if (slots.hasSlot(name)) bySlot.put(slots.registryPath(name), definition);
            else { OWN_NAMES.add(name); register(name, definition); }
        });
        for (int i = 0; i < SLOTS; i++) register(slots.slotName(i), bySlot.get(slots.slotName(i)));
        structureType = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE,
                Identifier.fromNamespaceAndPath("formz", "structure"),
                new BlockEntityType<>(FormzStructureEntity::new, java.util.Set.copyOf(BLOCKS.values())));
        Map<String, ContentDefinition.Item> items = items(result);
        Map<String, ContentDefinition.Item> itemsBySlot = new LinkedHashMap<>();
        items.forEach((name, definition) -> {
            if (itemSlots.hasSlot(name)) itemsBySlot.put(itemSlots.registryPath(name), definition);
            else { OWN_ITEM_NAMES.add(name); registerItem(name, definition); }
        });
        for (int i = 0; i < SLOTS; i++) registerItem(itemSlots.slotName(i), itemsBySlot.get(itemSlots.slotName(i)));
        apply(result, content);
        registerAttacks();
        createTab();
        LOG.info("Registered {} furniture and block entries, {} items and {} spare slots of each",
                OWN_NAMES.size(), OWN_ITEM_NAMES.size(), SLOTS);
        LOG.info("FormZ ready: {} pack(s), {} error(s)", result.packs().size(), result.errors().size());
    }

    public static synchronized Report reload() throws FormzException {
        PackLoader.Result result = load();
        Map<String, ContentDefinition> content = placeable(result);
        for (String name : slots.assign(content.keySet(), OWN_NAMES)) {
            LOG.error("No spare slot left for {}; restart the game to load it", name);
            content.remove(name);
        }
        for (String name : itemSlots.assign(items(result).keySet(), OWN_ITEM_NAMES)) {
            LOG.error("No spare item slot left for {}; restart the game to load it", name);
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

    private static Map<String, ContentDefinition.Item> items(PackLoader.Result result) {
        Map<String, ContentDefinition.Item> items = new LinkedHashMap<>();
        for (PackLoader.Pack pack : result.packs()) {
            for (ContentDefinition d : pack.content()) {
                if (d instanceof ContentDefinition.Item i) {
                    items.put(AssetWriter.registryName(pack.metadata().id(), d.id()), i);
                }
            }
        }
        return items;
    }

    private static void apply(PackLoader.Result result, Map<String, ContentDefinition> content) throws FormzException {
        Map<String, ContentDefinition> byPath = new LinkedHashMap<>();
        content.forEach((name, d) -> byPath.put(slots.registryPath(name), d));
        Map<String, String> keys = new LinkedHashMap<>();
        for (PackLoader.Pack pack : result.packs()) {
            for (ContentDefinition d : pack.content()) {
                String name = AssetWriter.registryName(pack.metadata().id(), d.id());
                SlotAllocator allocator = d instanceof ContentDefinition.Item ? itemSlots : slots;
                keys.put(allocator.registryPath(name), pack.metadata().id() + ":" + d.id());
            }
        }
        Map<String, ContentDefinition.Item> itemsByPath = new LinkedHashMap<>();
        items(result).forEach((name, d) -> itemsByPath.put(itemSlots.registryPath(name), d));
        CUSTOM_ITEMS.forEach((path, item) -> item.update(keys.get(path), itemsByPath.get(path)));
        BLOCKS.forEach((path, block) -> {
            block.content(keys.get(path), byPath.get(path));
            switch (byPath.get(path)) {
                case ContentDefinition.Furniture f -> block.update(f.collision(), f.hitbox(), f.hitboxes());
                case ContentDefinition.Block b -> block.update(b.collision(), b.hitbox(), b.hitboxes());
                case null, default -> block.update(List.<Box>of(), Box.footprint(HeightMode.FULL_BLOCK));
            }
        });
        Path generated = packDirectory.resolveSibling("generated");
        AssetWriter.write(result.packs(), generated, slots::registryPath, BLOCKS.keySet(),
                itemSlots::registryPath, CUSTOM_ITEMS.keySet()).forEach(LOG::warn);
        FormzResources.set(generated);

        List<Entry> list = new ArrayList<>();
        for (PackLoader.Pack pack : result.packs()) {
            for (ContentDefinition d : pack.content()) {
                String name = AssetWriter.registryName(pack.metadata().id(), d.id());
                Item item = ITEMS.get((d instanceof ContentDefinition.Item ? itemSlots : slots).registryPath(name));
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

    private static void registerItem(String path, ContentDefinition.Item definition) {
        ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath("formz", path));
        Item.Properties properties = new Item.Properties().setId(key);
        if (definition != null) {
            FormzItem.configure(properties,definition);
            properties.rarity(FormzItem.rarity(definition));
            if (definition.durability() > 0) properties.durability(definition.durability());
            else properties.stacksTo(definition.maxStackSize());
        }
        FormzItem item = Registry.register(BuiltInRegistries.ITEM, key, new FormzItem(properties));
        ITEMS.put(path, item);
        CUSTOM_ITEMS.put(path, item);
    }

    private static void registerSeat() {
        ResourceKey<EntityType<?>> key = ResourceKey.create(Registries.ENTITY_TYPE,
                Identifier.fromNamespaceAndPath("formz", "seat"));
        seatType = Registry.register(BuiltInRegistries.ENTITY_TYPE, key,
                EntityType.Builder.<FormzSeat>of(FormzSeat::new, MobCategory.MISC)
                        .sized(0.01f, 0.01f).noSummon().noLootTable().clientTrackingRange(8).build(key));
    }

    private static void registerAttacks() {
        AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) -> attack(player, hand));
        AttackBlockCallback.EVENT.register((player, level, hand, pos, direction) -> attack(player, hand));
        // A seated player who disconnects must not take the seat with them.
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            if (handler.player.getVehicle() instanceof FormzSeat seat) {
                handler.player.stopRiding();
                seat.discard();
            }
        });
    }

    private static InteractionResult attack(Player player, InteractionHand hand) {
        if (player instanceof ServerPlayer server && !server.isSpectator()
                && server.getItemInHand(hand).getItem() instanceof FormzItem item) {
            item.attack(server, hand);
        }
        return InteractionResult.PASS;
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
                new FormzBlockItem(block, new Item.Properties().setId(itemKey).useBlockDescriptionPrefix())));
        BLOCKS.put(path, block);
    }
}
