package dev.formz.core.content;

/** Optional item components. Zero nutrition/enchantability disables the respective component. */
public record ItemOptions(boolean fireResistant, boolean glint, int enchantability,
                          int nutrition, double saturation, boolean alwaysEdible,
                          double consumeSeconds, double miningSpeed) {}
