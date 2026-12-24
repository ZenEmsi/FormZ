package dev.formz.fabric.api;

import net.minecraft.server.level.ServerPlayer;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Lets other mods react to FormZ content. Content is named {@code packId:contentId}, and callbacks
 * run on the server thread after the pack's own actions. They survive pack reloads.
 */
public final class FormzApi {
    public enum Trigger { USE, ATTACK }

    @FunctionalInterface
    public interface Callback {
        void run(ServerPlayer player, String contentKey);
    }

    private static final Map<String, List<Callback>> CALLBACKS = new ConcurrentHashMap<>();

    private FormzApi() {}

    /** Right click: with an item in hand, or on placed furniture or a placed block. */
    public static void onUse(String contentKey, Callback callback) {
        on(Trigger.USE, contentKey, callback);
    }

    /** Left click on an entity or a block while holding the item. */
    public static void onAttack(String contentKey, Callback callback) {
        on(Trigger.ATTACK, contentKey, callback);
    }

    private static void on(Trigger trigger, String contentKey, Callback callback) {
        CALLBACKS.computeIfAbsent(trigger + " " + contentKey, k -> new CopyOnWriteArrayList<>()).add(callback);
    }

    public static boolean hasCallbacks(Trigger trigger, String contentKey) {
        return CALLBACKS.containsKey(trigger + " " + contentKey);
    }

    /** Called by FormZ itself. */
    public static void fire(Trigger trigger, ServerPlayer player, String contentKey) {
        CALLBACKS.getOrDefault(trigger + " " + contentKey, List.of()).forEach(c -> c.run(player, contentKey));
    }
}
