package dev.formz.fabric;

import dev.formz.core.FormzException;
import dev.formz.core.pack.ExamplePacks;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Creates FormZ/pack in the game directory and reports what it finds there. */
public final class FormzMod implements ModInitializer {
    private static final Logger LOG = LoggerFactory.getLogger("FormZ");

    @Override
    public void onInitialize() {
        Path packs = FabricLoader.getInstance().getGameDir().resolve("FormZ").resolve("pack");
        try {
            Files.createDirectories(packs);
        } catch (IOException e) {
            LOG.error("Cannot create {}", packs, e);
            return;
        }
        LOG.info("Pack folder: {}", packs.toAbsolutePath().normalize());
        try {
            ExamplePacks.installOnce(id -> FormzMod.class.getResourceAsStream("/formz_examples/" + id + ".formz"),
                    packs, packs.resolveSibling("examples-installed.txt"))
                    .forEach(id -> LOG.info("Installed example pack {}", id));
        } catch (FormzException e) {
            LOG.error(e.getMessage(), e);
        }
        try {
            FormzContent.start(packs);
        } catch (FormzException e) {
            LOG.error(e.getMessage(), e);
        }
    }
}
