package dev.formz.core;

import dev.formz.core.io.Json;
import dev.formz.core.studio.PackWorkspaceStore;
import dev.formz.core.studio.ProjectStore;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import static org.junit.Assert.*;

public class PackWorkspaceTest {
    @Rule public TemporaryFolder temp=new TemporaryFolder();

    @Test public void independentPacksAndArchiveRoundTrip() throws Exception {
        var root=temp.newFolder("packs").toPath();
        var packs=new PackWorkspaceStore(root);
        var a=packs.create("Modern Furniture","modern","Description","Author","1.2.0",null);
        packs.create("Garden","garden","","","1.0.0",null);
        packs.opened("modern");packs.opened("garden");
        assertEquals("garden",packs.recent().getFirst());
        var png=temp.getRoot().toPath().resolve("chair.png");
        ImageIO.write(new BufferedImage(16,16,BufferedImage.TYPE_INT_ARGB),"png",png.toFile());
        String texture=packs.projects().importAsset("modern",png,true);
        var data=Json.parseObject("{\"id\":\"chair\",\"name\":\"Chair\"}","test");
        data.addProperty("texture",texture);
        var item=packs.projects().save("modern",ProjectStore.Kind.ITEM,data,null);
        assertEquals(1,packs.content("modern").size());
        assertTrue(packs.content("garden").isEmpty());
        String renamed=packs.projects().transferAsset("modern",texture,"seat.png",true,true);
        assertEquals(renamed,packs.projects().open(item).get("texture").getAsString());
        assertTrue(packs.validate("modern").isEmpty());
        packs.settings("modern","Furniture","","Author","1.3.0",null);
        var archive=temp.getRoot().toPath().resolve("modern.formz");
        packs.export("modern",archive);
        try {packs.install(archive);fail("conflict accepted");} catch(FormzException expected) {}
        var other=new PackWorkspaceStore(temp.newFolder("other").toPath());
        assertEquals("modern",other.install(archive).id());
        assertEquals("1.3.0",other.get("modern").metadata().version().toString());
        assertEquals(1,other.content("modern").size());
        assertTrue(other.validate("modern").isEmpty());
        assertEquals(1,other.list().size());
    }

    @Test public void savesIntoExplicitEmptyPackWithDifferentFolderName() throws Exception {
        var root=temp.newFolder("packs").toPath();
        var packs=new PackWorkspaceStore(root);
        var pack=packs.create("Test","test","","","1",null);
        java.nio.file.Files.move(pack.folder(),root.resolve("different_folder"));
        var png=temp.getRoot().toPath().resolve("icon.png");
        ImageIO.write(new BufferedImage(16,16,BufferedImage.TYPE_INT_ARGB),"png",png.toFile());
        var data=Json.parseObject("{\"id\":\"stone\",\"name\":\"Stone\"}","test");
        data.addProperty("texture",packs.projects().importAsset("test",png,true));
        var saved=packs.projects().save("test",ProjectStore.Kind.BLOCK,data,null);
        assertTrue(saved.file().startsWith(root.resolve("different_folder")));
    }
}
