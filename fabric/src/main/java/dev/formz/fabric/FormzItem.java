package dev.formz.fabric;

import dev.formz.core.content.ContentDefinition;
import dev.formz.fabric.api.FormzApi;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.item.component.*;
import net.minecraft.world.item.enchantment.Enchantable;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.level.Level;

import java.util.List;
import java.util.Locale;
import java.util.Objects;

/** A custom item. Its definition can be replaced while the game runs. */
public final class FormzItem extends Item {
    private record Content(String key, ContentDefinition.Item definition) {}

    private volatile Content content;

    FormzItem(Properties properties) {
        super(properties);
    }

    static Properties configure(Properties p, ContentDefinition.Item d) {
        var o=d.options();
        if(o.fireResistant()) p.fireResistant();
        if(o.glint()) p.component(DataComponents.ENCHANTMENT_GLINT_OVERRIDE,true);
        if(o.enchantability()>0) p.enchantable(o.enchantability());
        if(o.nutrition()>0) p.food(new FoodProperties(o.nutrition(),(float)o.saturation(),o.alwaysEdible()),
                Consumables.defaultFood().consumeSeconds((float)o.consumeSeconds()).build());
        if(o.miningSpeed()>0) p.component(DataComponents.TOOL,new Tool(List.of(),(float)o.miningSpeed(),1,true));
        return p;
    }

    private static <T> void component(ItemStack stack, DataComponentType<T> type, T value) {
        if(value==null) { if(stack.has(type)) stack.remove(type); }
        else if(!Objects.equals(stack.get(type),value)) stack.set(type,value);
    }

    void update(String key, ContentDefinition.Item definition) {
        content = definition == null ? null : new Content(key, definition);
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        Content c = content;
        if (c == null) return InteractionResult.PASS;
        ItemStack stack = player.getItemInHand(hand);
        if (c.definition().onUse().isEmpty() && !FormzApi.hasCallbacks(FormzApi.Trigger.USE, c.key())) {
            return super.use(level,player,hand);
        }
        if (player.getCooldowns().isOnCooldown(stack)) return InteractionResult.FAIL;
        if (player instanceof ServerPlayer server) {
            FormzActions.run(FormzApi.Trigger.USE, server, c.key(), c.definition().onUse());
            finish(c, server, stack, hand);
        }
        if(c.definition().options().nutrition()>0) return super.use(level,player,hand);
        return InteractionResult.SUCCESS;
    }

    /** Left click on an entity or block, from the server's attack events. */
    void attack(ServerPlayer player, InteractionHand hand) {
        Content c = content;
        ItemStack stack = player.getItemInHand(hand);
        if (c == null || player.getCooldowns().isOnCooldown(stack)) return;
        if (c.definition().onAttack().isEmpty() && !FormzApi.hasCallbacks(FormzApi.Trigger.ATTACK, c.key())) return;
        FormzActions.run(FormzApi.Trigger.ATTACK, player, c.key(), c.definition().onAttack());
        finish(c, player, stack, hand);
    }

    private static void finish(Content c, ServerPlayer player, ItemStack stack, InteractionHand hand) {
        if (c.definition().cooldownTicks() > 0) {
            player.getCooldowns().addCooldown(stack, c.definition().cooldownTicks());
        }
        if (c.definition().durability() > 0 && !player.hasInfiniteMaterials()) stack.hurtAndBreak(1, player, hand);
    }

    /**
     * Items added while the game runs share spare registry entries with default properties, so each
     * stack is brought in line with its definition here. This also applies edits made by a reload.
     */
    @Override
    public void inventoryTick(ItemStack stack, ServerLevel level, Entity owner, EquipmentSlot slot) {
        Content c = content;
        if (c == null) return;
        ContentDefinition.Item d = c.definition();
        int max = d.durability() > 0 ? 1 : d.maxStackSize();
        // A stack larger than its limit cannot be saved, so trim it first.
        if (stack.getCount() > max) stack.setCount(max);
        if (stack.getMaxStackSize() != max) stack.set(DataComponents.MAX_STACK_SIZE, max);
        if (d.durability() > 0) {
            if (!Objects.equals(stack.get(DataComponents.MAX_DAMAGE), d.durability())) {
                stack.set(DataComponents.MAX_DAMAGE, d.durability());
                if (!stack.has(DataComponents.DAMAGE)) stack.set(DataComponents.DAMAGE, 0);
            }
        } else if (stack.has(DataComponents.MAX_DAMAGE)) {
            stack.remove(DataComponents.MAX_DAMAGE);
            stack.remove(DataComponents.DAMAGE);
        }
        Rarity rarity = rarity(d);
        if (stack.get(DataComponents.RARITY) != rarity) stack.set(DataComponents.RARITY, rarity);
        var o=d.options();
        component(stack,DataComponents.ENCHANTMENT_GLINT_OVERRIDE,o.glint()?true:null);
        component(stack,DataComponents.ENCHANTABLE,o.enchantability()>0?new Enchantable(o.enchantability()):null);
        component(stack,DataComponents.FOOD,o.nutrition()>0?new FoodProperties(o.nutrition(),(float)o.saturation(),o.alwaysEdible()):null);
        component(stack,DataComponents.CONSUMABLE,o.nutrition()>0?Consumables.defaultFood().consumeSeconds((float)o.consumeSeconds()).build():null);
        component(stack,DataComponents.TOOL,o.miningSpeed()>0?new Tool(List.of(),(float)o.miningSpeed(),1,true):null);
        component(stack,DataComponents.DAMAGE_RESISTANT,o.fireResistant()?new DamageResistant(
                level.registryAccess().lookupOrThrow(Registries.DAMAGE_TYPE).getOrThrow(DamageTypeTags.IS_FIRE)):null);
        ItemLore lore = new ItemLore(d.description().isEmpty() ? List.of()
                : List.of(Component.literal(d.description())));
        if (!lore.equals(stack.get(DataComponents.LORE))) stack.set(DataComponents.LORE, lore);
    }

    static Rarity rarity(ContentDefinition.Item definition) {
        return Rarity.valueOf(definition.rarity().toUpperCase(Locale.ROOT));
    }
}
