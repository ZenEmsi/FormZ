package dev.formz.fabric;

import dev.formz.core.content.Action;
import dev.formz.fabric.api.FormzApi;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

/** Runs a pack's actions and then the Java callbacks, on the server. */
final class FormzActions {
    private static final Logger LOG = LoggerFactory.getLogger("FormZ");

    private FormzActions() {}

    static void run(FormzApi.Trigger trigger, ServerPlayer player, String key, List<Action> actions) {
        for (Action action : actions) {
            switch (action.type()) {
                case MESSAGE -> player.sendOverlayMessage(Component.literal(action.value()));
                case SOUND -> BuiltInRegistries.SOUND_EVENT.getOptional(Identifier.parse(action.value()))
                        .ifPresentOrElse(sound -> player.level().playSound(null, player.getX(), player.getY(),
                                        player.getZ(), sound, SoundSource.PLAYERS, (float) action.amount(),
                                        (float) action.extra()),
                                () -> LOG.warn("{}: unknown sound {}", key, action.value()));
                case EFFECT -> BuiltInRegistries.MOB_EFFECT.get(Identifier.parse(action.value()))
                        .ifPresentOrElse(effect -> player.addEffect(new MobEffectInstance(effect,
                                        (int) action.amount(), (int) action.extra())),
                                () -> LOG.warn("{}: unknown effect {}", key, action.value()));
                case HEAL -> player.heal((float) action.amount());
            }
        }
        FormzApi.fire(trigger, player, key);
    }
}
