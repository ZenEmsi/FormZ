package dev.formz.fabric;

import dev.formz.core.assets.AssetWriter;
import dev.formz.core.content.ContentDefinition;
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

import java.util.ArrayList;
import java.util.List;

/** Registers blocks and their items. Registries are fixed after startup, so this runs once. */
final class FormzContent {
    private FormzContent() {}

    static int register(List<PackLoader.Pack> packs) {
        List<Item> items = new ArrayList<>();
        for (PackLoader.Pack pack : packs) {
            for (ContentDefinition definition : pack.content()) {
                String name = AssetWriter.registryName(pack.metadata().id(), definition.id());
                switch (definition) {
                    case ContentDefinition.Furniture f -> items.add(add(name, key -> new FormzBlock(
                            properties(key).strength(1.5f, 3).sound(SoundType.WOOD), f.collision(), f.hitbox())));
                    case ContentDefinition.Block b -> items.add(add(name, key -> new FormzBlock(
                            properties(key).strength((float) b.hardness(), (float) b.resistance())
                                    .sound(SoundType.STONE), b.collision(), b.hitbox())));
                    case ContentDefinition.Item ignored -> { }
                }
            }
        }
        if (!items.isEmpty()) {
            CreativeModeTab tab = FabricCreativeModeTab.builder()
                    .title(Component.literal("FormZ"))
                    .icon(() -> new ItemStack(items.get(0)))
                    .displayItems((parameters, output) -> items.forEach(output::accept))
                    .build();
            Registry.register(BuiltInRegistries.CREATIVE_MODE_TAB,
                    Identifier.fromNamespaceAndPath("formz", "content"), tab);
        }
        return items.size();
    }

    private static BlockBehaviour.Properties properties(ResourceKey<Block> key) {
        return BlockBehaviour.Properties.of().setId(key).noOcclusion();
    }

    private interface Factory {
        Block create(ResourceKey<Block> key);
    }

    private static Item add(String name, Factory factory) {
        Identifier id = Identifier.fromNamespaceAndPath("formz", name);
        ResourceKey<Block> blockKey = ResourceKey.create(Registries.BLOCK, id);
        Block block = Registry.register(BuiltInRegistries.BLOCK, blockKey, factory.create(blockKey));
        ResourceKey<Item> itemKey = ResourceKey.create(Registries.ITEM, id);
        return Registry.register(BuiltInRegistries.ITEM, itemKey,
                new BlockItem(block, new Item.Properties().setId(itemKey).useBlockDescriptionPrefix()));
    }
}
