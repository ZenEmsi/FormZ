package dev.formz.fabric;

import dev.formz.core.FormzException;
import dev.formz.core.assets.AssetWriter;
import dev.formz.core.pack.ExamplePacks;
import dev.formz.core.pack.PackLoader;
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
        PackLoader.Result result = new PackLoader().load(packs);
        result.errors().forEach(LOG::error);
        result.warnings().forEach(LOG::warn);
        result.packs().forEach(p -> LOG.info("Loaded pack {} {} ({} entries)",
                p.metadata().id(), p.metadata().version(), p.content().size()));
        try {
            Path generated = packs.resolveSibling("generated");
            AssetWriter.write(result.packs(), generated).forEach(LOG::warn);
            FormzResources.set(generated);
        } catch (FormzException e) {
            LOG.error(e.getMessage(), e);
        }
        LOG.info("Registered {} furniture and block entries", FormzContent.register(result.packs()));
        LOG.info("FormZ ready: {} pack(s), {} error(s)", result.packs().size(), result.errors().size());
    }
}
