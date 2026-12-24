package dev.formz.core.content;

import java.util.List;

/**
 * Reloadable data for one piece of content, addressed as {@code packId:id}. This is deliberately
 * separate from any Minecraft registry entry, so it can be replaced while the game runs.
 */
public sealed interface ContentDefinition {
    String id();

    String name();

    String description();

    /** Pack-relative path, or null. */
    String model();

    /** Pack-relative path, or null. */
    String texture();

    record Furniture(String id, String name, String description, String model, String texture,
                     HeightMode height, List<Box> collision, Box hitbox, SittingConfig sitting,
                     BodyLockConfig bodyLock, String sound, List<Action> onUse, StructureSize size,
                     List<HitboxConfig> hitboxes) implements ContentDefinition {
        public Furniture {
            collision = List.copyOf(collision);
            onUse = List.copyOf(onUse);
            hitboxes = List.copyOf(hitboxes);
        }
    }

    record Block(String id, String name, String description, String model, String texture,
                 HeightMode height, List<Box> collision, Box hitbox,
                 double hardness, double resistance, String sound, List<Action> onUse,
                 SittingConfig sitting, BodyLockConfig bodyLock, StructureSize size, List<HitboxConfig> hitboxes)
            implements ContentDefinition {
        public Block {
            collision = List.copyOf(collision);
            onUse = List.copyOf(onUse);
            hitboxes = List.copyOf(hitboxes);
        }
    }

    record Item(String id, String name, String description, String model, String texture,
                int maxStackSize, int durability, String rarity, int cooldownTicks,
                List<Action> onUse, List<Action> onAttack, ItemOptions options) implements ContentDefinition {
        public Item {
            onUse = List.copyOf(onUse);
            onAttack = List.copyOf(onAttack);
        }
    }
}
