package dev.formz.fabric.client;

import com.mojang.blaze3d.platform.InputConstants;
import dev.formz.fabric.FormzContent;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.renderer.entity.EntityRenderers;
import net.minecraft.client.renderer.entity.NoopRenderer;
import net.minecraft.resources.Identifier;

/** Registers the key that opens the FormZ menu (K unless the player changes it). */
public final class FormzClient implements ClientModInitializer {
    private static KeyMapping openMenu;

    public static KeyMapping openMenuKey() {
        return openMenu;
    }

    @Override
    public void onInitializeClient() {
        // The seat itself is never drawn.
        EntityRenderers.register(FormzContent.seatType(), NoopRenderer::new);
        KeyMapping.Category category = KeyMapping.Category.register(Identifier.fromNamespaceAndPath("formz", "main"));
        openMenu = KeyMappingHelper.registerKeyMapping(
                new KeyMapping("key.formz.open_menu", InputConstants.KEY_K, category));
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (openMenu.consumeClick()) {
                if (client.gui.screen() == null && client.player != null) client.gui.setScreen(new FormzScreen());
            }
        });
    }
}
