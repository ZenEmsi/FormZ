package dev.formz.core;

import dev.formz.core.io.Json;
import dev.formz.core.studio.PackWorkspaceStore;
import dev.formz.core.studio.ProjectStore;
import dev.formz.core.pack.FormzArchive;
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
    @Test public void reviewImportConflictAndInvalidResources() throws Exception {
        var packs=new PackWorkspaceStore(temp.newFolder("installed packs").toPath());
        packs.create("First","first","","","1",null);
        var png=temp.getRoot().toPath().resolve("a texture.png");
        ImageIO.write(new BufferedImage(16,16,BufferedImage.TYPE_INT_ARGB),"png",png.toFile());
        String texture=packs.projects().importAsset("first",png,true);
        var data=Json.parseObject("{\"id\":\"thing\",\"name\":\"Thing\",\"custom\":\"first:thing\"}","test");
        data.addProperty("texture",texture);
        packs.projects().save("first",ProjectStore.Kind.ITEM,data,null);
        var archive=temp.getRoot().toPath().resolve("a pack.formz");
        packs.export("first",archive);
        assertTrue(packs.inspectArchive(archive).conflict());
        var copy=packs.importArchive(archive,"second");
        assertEquals("second",copy.id());
        assertEquals("second:thing",packs.projects().open(packs.content("second").getFirst()).get("custom").getAsString());
        assertEquals(1,packs.content("first").size());
        assertTrue(packs.validate("second").isEmpty());
        var roundtrip=temp.getRoot().toPath().resolve("second.formz");
        packs.export("second",roundtrip);
        assertFalse(packs.inspectArchive(roundtrip).conflict()==false);
        java.nio.file.Files.delete(packs.get("first").folder().resolve(texture));
        var broken=temp.getRoot().toPath().resolve("broken.formz");
        FormzArchive.export(packs.get("first").folder(),broken);
        assertFalse(packs.inspectArchive(broken).problems().isEmpty());
        try {packs.importArchive(broken,"third");fail("missing texture accepted");} catch(FormzException expected) {}
        try {packs.openFolder(temp.newFolder("invalid folder").toPath());fail("invalid folder accepted");} catch(FormzException expected) {}
        packs.trash("second");
        assertEquals(1,packs.list().size());
    }
}
