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
                     BodyLockConfig bodyLock) implements ContentDefinition {
        public Furniture {
            collision = List.copyOf(collision);
        }
    }

    record Block(String id, String name, String description, String model, String texture,
                 HeightMode height, List<Box> collision, Box hitbox,
                 double hardness, double resistance) implements ContentDefinition {
        public Block {
            collision = List.copyOf(collision);
        }
    }

    record Item(String id, String name, String description, String model, String texture,
                int maxStackSize, int durability, String rarity, int cooldownTicks)
            implements ContentDefinition {}
}
