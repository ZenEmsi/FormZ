package dev.formz.core;

import com.google.gson.JsonObject;
import dev.formz.core.content.DefinitionParser;
import dev.formz.core.io.Json;
import dev.formz.core.pack.PackLoader;
import dev.formz.core.sitting.SeatSelector;
import dev.formz.core.studio.ProjectHistory;
import dev.formz.core.studio.ProjectStore;
import dev.formz.core.studio.DraftStore;
import dev.formz.core.content.StructureSize;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.util.Map;
import static org.junit.Assert.*;

public class StudioTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();

    @Test public void saveReopenDuplicateAndDelete() throws Exception {
        var root = temp.newFolder("packs").toPath();
        var image = temp.getRoot().toPath().resolve("texture.png");
        ImageIO.write(new BufferedImage(32,16,BufferedImage.TYPE_INT_ARGB),"png",image.toFile());
        var store = new ProjectStore(root);
        String texture = store.importAsset("test",image,true);
        JsonObject item = Json.parseObject("{\"id\":\"orb\",\"name\":\"Orb\"}","test");
        item.addProperty("texture",texture);
        var first = store.save("test", ProjectStore.Kind.ITEM,item,null);
        assertEquals(item,store.open(first));
        item.addProperty("id","orb_copy");
        var copy=store.save("test", ProjectStore.Kind.ITEM,item,null);
        assertEquals(2,store.list().size());
        assertEquals(2,new PackLoader().load(root).packs().getFirst().content().size());
        try { store.save("test", ProjectStore.Kind.ITEM,item,null); fail("duplicate accepted"); }
        catch (FormzException expected) { assertTrue(expected.getMessage().contains("already exists")); }
        store.delete(copy);
        assertEquals(1,store.list().size());
        assertTrue(Files.exists(store.packRoot("test").resolve(texture)));
    }

    @Test public void historyDoesNotExposeMutableSnapshots() {
        JsonObject initial=new JsonObject();
        initial.addProperty("name","A");
        var h=new ProjectHistory(initial);
        JsonObject next=h.current(); next.addProperty("name","B"); h.replace(next);
        next.addProperty("name","C");
        assertEquals("B",h.current().get("name").getAsString());
        h.undo(); assertFalse(h.dirty());
        h.redo(); assertTrue(h.dirty());
        h.markSaved(); assertFalse(h.dirty());
    }

    @Test public void independentSeatsAndFallback() throws Exception {
        var furniture=DefinitionParser.furniture(Json.parseObject("""
            {"id":"sofa","name":"Sofa","model":"models/sofa.json","sitting":{"enabled":true,"points":[
             {"id":"a","position":[0.2,0.5,0.5],"default":true},
             {"id":"b","position":[0.8,0.5,0.5],"priority":10},
             {"id":"c","position":[0.5,0.5,0.5],"enabled":false}
            ]}}
            ""","seat"));
        var points=furniture.sitting().points();
        assertEquals(1,SeatSelector.select(points,1,Map.of(),i->true));
        assertEquals(0,SeatSelector.select(points,2,Map.of(),i->true));
        assertEquals(1,SeatSelector.select(points,2,Map.of(0,1),i->true));
        assertEquals(-1,SeatSelector.select(points,0,Map.of(0,1,1,1),i->true));
    }

    @Test public void structureRotatesWithoutOverlaps() {
        var size=new StructureSize(6,2,3);
        for(int i=0;i<4;i++) {
            var cells=size.cells(i);
            assertEquals(36,cells.size());
            assertEquals(36,new java.util.HashSet<>(cells).size());
            assertTrue(cells.contains(new StructureSize.Cell(0,0,0)));
        }
        assertTrue(size.cells(1).contains(new StructureSize.Cell(-2,1,5)));
    }

    @Test public void draftRoundTrip() throws Exception {
        var drafts=new DraftStore(temp.newFolder("packs").toPath());
        var data=Json.parseObject("{\"id\":\"chair\"}","draft");
        drafts.write("studio",ProjectStore.Kind.FURNITURE,"studio:chair",data);
        assertEquals(data,drafts.read().getAsJsonObject("definition"));
        drafts.clear();
        assertFalse(drafts.exists());
    }
}
