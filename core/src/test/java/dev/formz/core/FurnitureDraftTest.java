package dev.formz.core;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.formz.core.assets.AssetWriter;
import dev.formz.core.content.Box;
import dev.formz.core.content.Size;
import dev.formz.core.io.Json;
import dev.formz.core.content.ContentDefinition;
import dev.formz.core.editor.FurnitureDraft;
import dev.formz.core.pack.PackLoader;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class FurnitureDraftTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();

    private static List<PackLoader.Pack> load(Path packs) {
        PackLoader.Result result = new PackLoader().load(packs);
        assertEquals(List.of(), result.errors());
        return result.packs();
    }

    @Test
    public void everyTemplateSavesALoadablePackWithAssets() throws Exception {
        Path packs = temp.newFolder("pack").toPath();
        for (FurnitureDraft.Template template : FurnitureDraft.Template.values()) {
            FurnitureDraft draft = FurnitureDraft.create();
            draft.apply(template);
            draft.name(template.name() + " satu");
            draft.save(packs);
        }
        List<PackLoader.Pack> loaded = load(packs);
        assertEquals(5, loaded.get(0).content().size());
        assertEquals(List.of(), AssetWriter.write(loaded, temp.newFolder("out").toPath()));
    }

    @Test
    public void sameNameGetsNewIdAndSavingAgainUpdates() throws Exception {
        Path packs = temp.newFolder("pack").toPath();
        FurnitureDraft a = FurnitureDraft.create();
        assertEquals("kursi_saya", a.save(packs));
        assertEquals("kursi_saya_2", FurnitureDraft.create().save(packs));
        a.select(-1);
        a.resize(1, -3);
        a.name("Kursi Pendek");
        a.moveSeat(1, -0.0625);
        assertEquals("kursi_saya", a.save(packs));

        FurnitureDraft again = FurnitureDraft.load(packs, "kursi_saya");
        assertEquals("Kursi Pendek", again.name());
        assertEquals(0.5, again.seat(1), 1e-9);
        again.save(packs);
        ContentDefinition.Furniture f = (ContentDefinition.Furniture) load(packs).get(0).content().get(0);
        assertEquals(13.0 / 16, f.hitbox().maxY(), 1e-9);
        assertEquals(0.5, f.sitting().positions().get(0).y(), 1e-9);
    }

    @Test
    public void cubesStayInsideTheBlockAndUndoRestores() {
        FurnitureDraft d = FurnitureDraft.create();
        d.apply(FurnitureDraft.Template.BLOCK);
        d.move(0, 5);
        d.resize(1, 5);
        assertEquals(0, d.from(0), 0);
        assertEquals(16, d.size(1), 0);
        d.resize(1, -40);
        assertEquals(1, d.size(1), 0);
        d.undo();
        assertEquals(16, d.size(1), 0);
        d.removeCube();
        assertEquals(1, d.count());
    }

    @Test
    public void bigSofaWithASwitchedOffSeat() throws Exception {
        Path packs = temp.newFolder("pack").toPath();
        FurnitureDraft d = FurnitureDraft.create();
        for (int i = 0; i < 5; i++) d.cycleSize(0);
        for (int i = 0; i < 5; i++) d.cycleSize(1);
        d.apply(FurnitureDraft.Template.SOFA);
        d.selectSeat(1);
        d.toggleSeat();
        d.save(packs);
        List<PackLoader.Pack> loaded = load(packs);
        ContentDefinition.Furniture f = (ContentDefinition.Furniture) loaded.get(0).content().get(0);
        assertEquals(new Size(6, 6, 1), f.size());
        assertEquals(6, f.sitting().positions().size());
        assertEquals(5, f.sitting().maxOccupants());
        // Clicking beside the switched off seat 2 uses seat 1; an enabled seat is taken directly.
        assertEquals(0, f.sitting().seatFor(1.5, 2.6, 0.5, Set.of()));
        assertEquals(3, f.sitting().seatFor(3.5, 2.6, 0.5, Set.of()));
        assertEquals(2, f.sitting().seatFor(1.5, 2.6, 0.5, Set.of(0)));

        Path out = temp.newFolder("out").toPath();
        assertEquals(List.of(), AssetWriter.write(loaded, out));
        Path models = out.resolve("assets/formz/models/block/my_furniture." + f.id());
        for (int cell = 0; cell < 36; cell++) {
            JsonObject part = Json.parseObject(Files.readString(models.resolve("c" + cell + ".json")), "part");
            for (JsonElement e : part.getAsJsonArray("elements")) {
                for (String key : new String[]{"from", "to"}) {
                    for (JsonElement v : e.getAsJsonObject().getAsJsonArray(key)) {
                        assertTrue(v.getAsDouble() >= 0 && v.getAsDouble() <= 16);
                    }
                }
            }
        }
        FurnitureDraft again = FurnitureDraft.load(packs, f.id());
        assertEquals(6, again.size3(1));
        again.selectSeat(1);
        assertFalse(again.seatEnabled());
    }

    @Test
    public void sizeIsLimitedAndCellOffsetsFollowTheFacing() {
        FurnitureDraft d = FurnitureDraft.create();
        for (int i = 0; i < 5; i++) d.cycleSize(0);
        for (int i = 0; i < 5; i++) d.cycleSize(1);
        d.cycleSize(2);
        assertEquals(1, d.size3(2));
        Size size = new Size(3, 2, 2);
        for (int turn = 0; turn < 4; turn++) {
            for (int cell = 0; cell < size.cells(); cell++) {
                Box box = new Box(size.x(cell), 0, size.z(cell), size.x(cell) + 1, 1, size.z(cell) + 1).rotate(turn);
                assertEquals(box.minX(), size.offset(cell, turn)[0], 1e-9);
                assertEquals(box.minZ(), size.offset(cell, turn)[2], 1e-9);
            }
        }
    }

    @Test
    public void brokenPackIsLeftAlone() throws Exception {
        Path packs = temp.newFolder("pack").toPath();
        FurnitureDraft.create().save(packs);
        Path broken = packs.resolve("my_furniture/furniture/broken.json");
        Files.writeString(broken, "{");
        FurnitureDraft d = FurnitureDraft.create();
        d.name("Lain");
        try {
            d.save(packs);
            throw new AssertionError("saved into a broken pack");
        } catch (FormzException expected) {
            assertFalse(Files.exists(packs.resolve("my_furniture/models/lain.json")));
        }
    }

    @Test
    public void previewDrawsSomethingInsideTheCanvas() {
        List<FurnitureDraft.Run> runs = FurnitureDraft.create().preview(130, 130, 35);
        assertTrue(runs.size() > 50);
        for (FurnitureDraft.Run r : runs) {
            assertTrue(r.x() >= 0 && r.y() >= 0 && r.x() + r.length() <= 130 && r.y() < 130);
        }
    }
}
