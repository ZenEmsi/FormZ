package dev.formz.gametest;

import dev.formz.fabric.FormzContent;
import dev.formz.fabric.client.FormzClient;
import dev.formz.fabric.client.FormzScreen;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.core.registries.BuiltInRegistries;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

@SuppressWarnings("UnstableApiUsage")
public class FormzClientTest implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext context) {
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            context.waitTicks(40);
            world.getServer().runCommand("gamemode creative @a");
            world.getServer().runCommand("clear @a");
            context.waitTicks(10);

            context.getInput().pressKey(FormzClient.openMenuKey());
            context.waitForScreen(FormzScreen.class);
            context.waitTicks(5);
            context.takeScreenshot("1_menu");

            click(context, 0);
            context.waitTicks(10);
            String first = heldInHotbar(world, 0);
            require(first.startsWith("formz:"), "the menu did not give an item, got " + first);

            addPack(context.computeOnClient(client -> FormzContent.packDirectory()));
            context.clickScreenButton("formz.menu.reload");
            context.waitTicks(200);
            require(context.computeOnClient(client -> FormzContent.entries().stream()
                    .anyMatch(e -> e.packId().equals("live_pack"))), "the new pack was not loaded");
            context.runOnClient(client -> ((FormzScreen) client.gui.screen()).selectTab("live_pack"));
            context.waitTicks(5);
            context.takeScreenshot("2_menu_after_reload");

            click(context, 0);
            context.waitTicks(10);
            String added = heldInHotbar(world, 1);
            require(added.equals("formz:slot_000"), "the new content should use slot 0, got " + added);

            context.runOnClient(client -> client.gui.setScreen(null));
            world.getServer().runCommand("tp @a 0.5 -60 0.5 0 30");
            world.getServer().runCommand("setblock -1 -60 3 formz:slot_000[facing=north]");
            world.getServer().runCommand("setblock 1 -60 3 formz:modern_furniture.wooden_chair[facing=north]");
            context.waitTicks(60);
            context.takeScreenshot("3_world");
        }
    }

    private static void click(ClientGameTestContext context, int cell) {
        context.runOnClient(client -> {
            FormzScreen screen = (FormzScreen) client.gui.screen();
            int[] at = screen.cellCenter(cell);
            screen.mouseClicked(new MouseButtonEvent(at[0], at[1], new MouseButtonInfo(0, 0)), false);
        });
    }

    private static String heldInHotbar(TestSingleplayerContext world, int slot) {
        return world.getServer().computeOnServer(server -> BuiltInRegistries.ITEM.getKey(
                server.getPlayerList().getPlayers().get(0).getInventory().getItem(slot).getItem()).toString());
    }

    /** A pack that did not exist at startup, reusing the sofa's model with the lantern's texture. */
    private static void addPack(Path packs) {
        try {
            Path pack = Files.createDirectories(packs.resolve("live_pack"));
            for (String folder : new String[]{"furniture", "models", "textures"}) {
                Files.createDirectories(pack.resolve(folder));
            }
            Files.writeString(pack.resolve("pack.json"), "{\"id\":\"live_pack\",\"name\":\"Live Pack\","
                    + "\"author\":\"test\",\"version\":\"1\",\"minecraft\":\"26.3\",\"formz\":\"0.1\"}");
            Files.writeString(pack.resolve("furniture/gold_sofa.json"), "{\"id\":\"gold_sofa\",\"name\":\"Gold Sofa\","
                    + "\"model\":\"models/sofa.json\",\"texture\":\"textures/gold.png\"}");
            Files.copy(packs.resolve("modern_furniture/models/sofa.json"), pack.resolve("models/sofa.json"));
            Files.copy(packs.resolve("decoration_blocks/textures/lantern_post.png"), pack.resolve("textures/gold.png"));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
