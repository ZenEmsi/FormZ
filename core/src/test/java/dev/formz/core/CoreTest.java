package dev.formz.core;

import dev.formz.core.FormzException;
import dev.formz.core.assets.AssetWriter;
import dev.formz.core.content.BodyLockConfig;
import dev.formz.core.content.Box;
import dev.formz.core.content.ContentDefinition;
import dev.formz.core.content.DefinitionParser;
import dev.formz.core.content.SlotAllocator;
import dev.formz.core.io.Json;
import dev.formz.core.io.SafePaths;
import dev.formz.core.model.Mesh;
import dev.formz.core.model.ModelLoader;
import dev.formz.core.model.ModelTransform;
import dev.formz.core.pack.ExamplePacks;
import dev.formz.core.pack.FormzArchive;
import dev.formz.core.pack.PackLoader;
import dev.formz.core.sitting.BodyLock;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.*;

public class CoreTest {
    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    private static final BodyLockConfig LOCK = BodyLockConfig.DEFAULT;

    @Test
    public void bodyLockStopsAtBothLimits() {
        assertEquals(90, BodyLock.clampYaw(LOCK, 0, 80, 120), 1e-9);
        assertEquals(-90, BodyLock.clampYaw(LOCK, 0, -80, -120), 1e-9);
        assertEquals(45, BodyLock.clampPitch(LOCK, 80), 1e-9);
    }

    @Test
    public void bodyLockCrossesTheYawBoundaryWithoutJumping() {
        // Seat faces 170; turning right past 180 must stay continuous.
        assertEquals(200, BodyLock.clampYaw(LOCK, 170, 175, 200), 1e-9);
        assertEquals(200, BodyLock.clampYaw(LOCK, 170, 175, -160), 1e-9);
        // The same seat on a later turn keeps the camera on that turn.
        assertEquals(720 + 260, BodyLock.clampYaw(LOCK, 170, 720 + 250, 720 + 300), 1e-9);
    }

    @Test
    public void bodyLockNeverFlipsToTheOtherSide() {
        assertEquals(90, BodyLock.clampYaw(LOCK, 0, 90, 90 + 170), 1e-9);
    }

    @Test
    public void halfBlockLimitsBoxes() throws Exception {
        String base = "{\"id\":\"a\",\"name\":\"A\",\"model\":\"m.json\",\"texture\":\"t.png\",\"height\":";
        ContentDefinition.Block half = DefinitionParser.block(Json.parseObject(base + "\"HALF_BLOCK\"}", "t"));
        assertEquals(0.5, half.hitbox().maxY(), 0);
        assertThrows(FormzException.class, () -> DefinitionParser.block(
                Json.parseObject(base + "\"HALF_BLOCK\",\"collision\":[[0,0,0,1,1,1]]}", "t")));
        assertThrows(FormzException.class, () -> DefinitionParser.block(
                Json.parseObject(base + "\"TALL\"}", "t")));
    }

    @Test
    public void namedCollisionDefinitionsLoadIndependentlyForOneMultiCellBlock() throws Exception {
        var root=Json.parseObject("{\"id\":\"chair\",\"name\":\"Chair\",\"model\":\"chair.json\",\"dimensions\":{\"width\":3,\"height\":2,\"depth\":3}}","test");
        var collisions=new com.google.gson.JsonArray();
        for(int i=0;i<10;i++) {
            var c=new com.google.gson.JsonObject();c.addProperty("id","part_"+i);
            double x=i%3,z=(i/3)%3;c.add("box",dev.formz.core.studio.ShapeDocument.vector(x,.25,z,x+.5,.75,z+.5));
            c.addProperty("enabled",i!=4);collisions.add(c);
        }
        root.add("collisions",collisions);
        var original=DefinitionParser.block(root);
        assertEquals("chair",original.id());assertEquals(9,original.collision().size());
        assertEquals(2.5,original.collision().get(2).maxX(),0);
        assertEquals(2.5,original.collision().get(7).maxZ(),0);
        var reloaded=DefinitionParser.block(Json.parseObject(root.toString(),"reload"));
        assertEquals(original.collision(),reloaded.collision());
        assertEquals(9,reloaded.collision().size()); // the disabled definition remains in JSON but is not registered
        assertEquals("part_9",Json.parseObject(root.toString(),"reload").getAsJsonArray("collisions").get(9).getAsJsonObject().get("id").getAsString());
    }

    @Test
    public void collisionCountsOneThreeSixAndTenRemainOneBlock() throws Exception {
        for(int count:new int[]{1,3,6,10}) {
            var root=Json.parseObject("{\"id\":\"one_block\",\"name\":\"One Block\",\"model\":\"one.json\"}","test");
            var collisions=new com.google.gson.JsonArray();
            for(int i=0;i<count;i++) {
                var c=new com.google.gson.JsonObject();c.addProperty("id","collision_"+i);
                double x=(i%5)*.18,z=(i/5)*.35;
                c.add("box",dev.formz.core.studio.ShapeDocument.vector(x,.1,z,x+.12,.3,z+.12));collisions.add(c);
            }
            root.add("collisions",collisions);
            ContentDefinition.Block block=DefinitionParser.block(root);
            assertEquals("one_block",block.id());assertEquals(count,block.collision().size());
            assertEquals("one.json",block.model());
        }
    }

    @Test
    public void boxRotatesAroundTheBlockCentre() {
        Box north = new Box(0, 0, 0, 1, 1, 0.25);
        assertEquals(new Box(0.75, 0, 0, 1, 1, 1), north.rotate(1));
        assertEquals(north, north.rotate(4));
    }

    @Test
    public void unsafePathsAreRefused() throws Exception {
        Path root = temp.newFolder().toPath();
        for (String bad : new String[]{"../x", "a/../../x", "/etc/passwd", "a\\..\\x", "C:x", ""}) {
            assertThrows(bad, FormzException.class, () -> SafePaths.resolve(root, bad));
        }
    }

    @Test
    public void deeplyNestedJsonIsRefused() {
        assertThrows(FormzException.class, () -> Json.parseObject("[".repeat(100_000), "t"));
    }

    @Test
    public void javaJsonCubeHasOutwardFaces() throws Exception {
        Path root = temp.newFolder().toPath();
        StringBuilder faces = new StringBuilder();
        for (String f : new String[]{"north", "south", "east", "west", "up", "down"}) {
            if (!faces.isEmpty()) faces.append(',');
            faces.append('"').append(f).append("\":{\"texture\":\"#0\"}");
        }
        Path file = root.resolve("cube.json");
        Files.writeString(file, "{\"elements\":[{\"from\":[0,0,0],\"to\":[16,8,16],\"faces\":{" + faces + "}}]}");
        Mesh mesh = ModelLoader.load(file, root);
        assertEquals(12, mesh.triangles().size());
        assertArrayEquals(new double[]{0, 0, 0, 1, 0.5, 1}, mesh.bounds(), 1e-9);
        for (Mesh.Triangle t : mesh.triangles()) {
            var a = t.a();
            var b = t.b();
            var c = t.c();
            double ux = b.x() - a.x(), uy = b.y() - a.y(), uz = b.z() - a.z();
            double vx = c.x() - a.x(), vy = c.y() - a.y(), vz = c.z() - a.z();
            double outward = (uy * vz - uz * vy) * ((a.x() + b.x() + c.x()) / 3 - 0.5)
                    + (uz * vx - ux * vz) * ((a.y() + b.y() + c.y()) / 3 - 0.25)
                    + (ux * vy - uy * vx) * ((a.z() + b.z() + c.z()) / 3 - 0.5);
            assertTrue("face winds inward", outward > 0);
        }
    }

    @Test
    public void blockbenchUsesItsOwnResolution() throws Exception {
        Path root = temp.newFolder().toPath();
        Path file = root.resolve("m.bbmodel");
        Files.writeString(file, "{\"resolution\":{\"width\":64,\"height\":32},\"elements\":[{\"from\":[0,0,0],"
                + "\"to\":[16,16,16],\"faces\":{\"north\":{\"uv\":[0,0,64,32],\"texture\":0}}}]}");
        Mesh mesh = ModelLoader.load(file, root);
        assertEquals(1, mesh.triangles().get(0).c().u(), 1e-9);
        assertEquals(1, mesh.triangles().get(0).c().v(), 1e-9);
    }

    @Test
    public void objQuadIsTriangulatedAndTransformed() throws Exception {
        Path root = temp.newFolder().toPath();
        Path file = root.resolve("q.obj");
        Files.writeString(file, "v 0 0 0\nv 1 0 0\nv 1 1 0\nv 0 1 0\nf -4 -3 -2 -1\n");
        Mesh mesh = ModelLoader.load(file, root);
        assertEquals(2, mesh.triangles().size());
        Mesh moved = new ModelTransform(new double[]{2, 2, 2}, new double[3], new double[]{1, 0, 0},
                new double[3]).apply(mesh);
        assertArrayEquals(new double[]{1, 0, 0, 3, 2, 0}, moved.bounds(), 1e-9);
    }

    @Test
    public void glbTriangleLoadsAndBadAccessorIsRefused() throws Exception {
        Path root = temp.newFolder().toPath();
        Mesh mesh = ModelLoader.load(glb(root.resolve("t.glb"), 3), root);
        assertEquals(1, mesh.triangles().size());
        assertArrayEquals(new double[]{0, 2, 0, 1, 3, 0}, mesh.bounds(), 1e-6);
        Path broken = glb(root.resolve("b.glb"), 300);
        assertThrows(FormzException.class, () -> ModelLoader.load(broken, root));
    }

    private static Path glb(Path file, int count) throws IOException {
        String json = "{\"scenes\":[{\"nodes\":[0]}],\"nodes\":[{\"mesh\":0,\"translation\":[0,2,0]}],"
                + "\"meshes\":[{\"primitives\":[{\"attributes\":{\"POSITION\":0}}]}],"
                + "\"accessors\":[{\"bufferView\":0,\"componentType\":5126,\"count\":" + count + ",\"type\":\"VEC3\"}],"
                + "\"bufferViews\":[{\"buffer\":0,\"byteLength\":36}],\"buffers\":[{\"byteLength\":36}]}";
        while (json.length() % 4 != 0) json += " ";
        byte[] text = json.getBytes(StandardCharsets.UTF_8);
        ByteBuffer out = ByteBuffer.allocate(12 + 8 + text.length + 8 + 36).order(ByteOrder.LITTLE_ENDIAN);
        out.putInt(0x46546C67).putInt(2).putInt(out.capacity());
        out.putInt(text.length).putInt(0x4E4F534A).put(text);
        out.putInt(36).putInt(0x004E4942);
        for (float f : new float[]{0, 0, 0, 1, 0, 0, 0, 1, 0}) out.putFloat(f);
        return Files.write(file, out.array());
    }

    private static final Path EXAMPLES = Path.of(System.getProperty("formz.examples", "../examples"));

    @Test
    public void examplePacksLoadCleanly() {
        var result = new PackLoader().load(EXAMPLES);
        assertEquals(java.util.List.of(), result.errors());
        assertEquals(3, result.packs().size());
    }

    @Test
    public void formzRoundTripKeepsEveryFile() throws Exception {
        Path source = EXAMPLES.resolve("modern_furniture");
        Path archive = temp.getRoot().toPath().resolve("m.formz");
        FormzArchive.export(source, archive);
        Path installed = FormzArchive.install(archive, temp.newFolder().toPath());
        try (Stream<Path> files = Files.walk(source)) {
            for (Path f : files.filter(Files::isRegularFile).toList()) {
                assertArrayEquals(Files.readAllBytes(f),
                        Files.readAllBytes(installed.resolve(source.relativize(f).toString())));
            }
        }
        assertThrows(FormzException.class, () -> FormzArchive.install(archive, installed.getParent()));
    }

    @Test
    public void examplesInstallOnceAndStayDeleted() throws Exception {
        Path root = temp.newFolder().toPath();
        Path packs = Files.createDirectories(root.resolve("pack"));
        Path marker = root.resolve("marker.txt");
        ExamplePacks.Source source = id -> {
            Path archive = root.resolve(id + ".formz");
            try {
                FormzArchive.export(EXAMPLES.resolve(id), archive);
            } catch (FormzException e) {
                throw new IOException(e);
            }
            return Files.newInputStream(archive);
        };
        // The player already has one example, under a different folder name.
        Path own = Files.createDirectories(packs.resolve("mine"));
        Files.copy(EXAMPLES.resolve("fantasy_items/pack.json"), own.resolve("pack.json"));
        assertEquals(java.util.List.of("modern_furniture", "decoration_blocks"),
                ExamplePacks.installOnce(source, packs, marker));
        assertEquals(java.util.List.of(), new PackLoader().load(packs).errors());
        Files.move(packs.resolve("modern_furniture"), root.resolve("removed"));
        assertTrue(ExamplePacks.installOnce(source, packs, marker).isEmpty());
        assertFalse(Files.exists(packs.resolve("modern_furniture")));
    }

    @Test
    public void assetsAreGeneratedForEveryFurnitureAndBlock() throws Exception {
        Path out = temp.newFolder().toPath().resolve("generated");
        var packs = new PackLoader().load(EXAMPLES).packs();
        assertEquals(java.util.List.of(), AssetWriter.write(packs, out));
        Path assets = out.resolve("assets/formz");
        String chair = "modern_furniture.wooden_chair";
        var model = Json.readObject(assets.resolve("models/block/" + chair + ".json"));
        assertEquals("formz:block/" + chair, model.getAsJsonObject("textures").get("0").getAsString());
        assertTrue(Files.isRegularFile(assets.resolve("textures/block/" + chair + ".png")));
        assertTrue(Files.isRegularFile(assets.resolve("items/" + chair + ".json")));
        try (Stream<Path> states = Files.list(assets.resolve("blockstates"))) {
            assertEquals(9, states.count()); // five furniture and four blocks
        }
        String wand = "fantasy_items.magic_wand";
        var wandModel = Json.readObject(assets.resolve("models/item/" + wand + ".json"));
        assertEquals("formz:block/" + wand, wandModel.getAsJsonObject("textures").get("0").getAsString());
        assertTrue(Files.isRegularFile(assets.resolve("items/" + wand + ".json")));
        // A second run replaces the folder instead of piling up.
        AssetWriter.write(java.util.List.of(), out);
        assertFalse(Files.exists(assets.resolve("blockstates")));
    }

    @Test
    public void slotsArePermanentAndLimited() throws Exception {
        Path file = temp.getRoot().toPath().resolve("slots.json");
        SlotAllocator slots = new SlotAllocator(file, 2);
        var own = java.util.Set.of("a.chair");
        assertEquals(java.util.List.of("b.three"),
                slots.assign(java.util.List.of("a.chair", "b.one", "b.two", "b.three"), own));
        assertEquals("a.chair", slots.registryPath("a.chair"));
        SlotAllocator again = new SlotAllocator(file, 2);
        assertEquals("slot_001", again.registryPath("b.two"));
        assertTrue(again.assign(java.util.List.of("b.two"), own).isEmpty());
    }

    @Test
    public void unusedSlotsGetInvisibleAssets() throws Exception {
        Path out = temp.newFolder().toPath().resolve("generated");
        var packs = new PackLoader().load(EXAMPLES).packs();
        AssetWriter.write(packs, out, name -> name.endsWith(".sofa") ? "slot_000" : name,
                java.util.List.of("slot_000", "slot_001"), name -> name, java.util.List.of());
        Path states = out.resolve("assets/formz/blockstates");
        assertTrue(Files.readString(states.resolve("slot_000.json")).contains("formz:block/slot_000"));
        assertTrue(Files.readString(states.resolve("slot_001.json")).contains("minecraft:block/air"));
    }

    @Test
    public void traversalArchiveWritesNothingOutside() throws Exception {
        Path archive = temp.getRoot().toPath().resolve("evil.formz");
        try (OutputStream out = Files.newOutputStream(archive); ZipOutputStream zip = new ZipOutputStream(out)) {
            zip.putNextEntry(new ZipEntry("../escaped.txt"));
            zip.write(1);
        }
        Path packs = temp.newFolder("packs").toPath();
        assertThrows(FormzException.class, () -> FormzArchive.install(archive, packs));
        assertFalse(Files.exists(temp.getRoot().toPath().resolve("escaped.txt")));
        try (Stream<Path> left = Files.list(packs)) {
            assertEquals(0, left.count());
        }
    }

    @Test
    public void missingDependencyAndAssetAreReported() throws Exception {
        Path packs = temp.newFolder().toPath();
        String meta = "{\"id\":\"%s\",\"name\":\"N\",\"author\":\"A\",\"version\":\"1\",\"minecraft\":\"26.3\","
                + "\"formz\":\"0.1\"%s}";
        Path a = Files.createDirectories(packs.resolve("a"));
        Files.writeString(a.resolve("pack.json"), meta.formatted("a", ",\"dependencies\":[{\"id\":\"gone\"}]"));
        Path b = Files.createDirectories(packs.resolve("b/items"));
        Files.writeString(packs.resolve("b/pack.json"), meta.formatted("b", ""));
        Files.writeString(b.resolve("i.json"), "{\"id\":\"i\",\"name\":\"I\",\"texture\":\"textures/no.png\"}");
        var result = new PackLoader().load(packs);
        assertTrue(result.packs().isEmpty());
        assertTrue(result.errors().toString().contains("missing dependency"));
        assertTrue(result.errors().toString().contains("Missing texture"));
    }

    @Test
    public void actionsAreParsedAndOnlyKnownOnesAccepted() throws Exception {
        ContentDefinition.Item wand = DefinitionParser.item(Json.parseObject("{\"id\":\"w\",\"name\":\"W\","
                + "\"texture\":\"t.png\",\"on_use\":[{\"type\":\"effect\",\"effect\":\"minecraft:speed\"}]}",
                "test"));
        assertEquals(1, wand.onUse().size());
        assertEquals(200, wand.onUse().get(0).amount(), 0);
        for (String bad : new String[]{"{\"type\":\"command\"}", "{\"type\":\"sound\",\"sound\":\"Bad Id\"}"}) {
            assertThrows(FormzException.class, () -> DefinitionParser.item(Json.parseObject(
                    "{\"id\":\"w\",\"name\":\"W\",\"texture\":\"t.png\",\"on_use\":[" + bad + "]}", "test")));
        }
    }

    @Test
    public void olderExamplePacksAreUpgradedAndKept() throws Exception {
        Path packs = temp.newFolder("upgrade").toPath();
        Path marker = packs.resolveSibling("upgrade-marker.txt");
        ExamplePacks.Source source = id -> {
            Path archive = temp.getRoot().toPath().resolve(id + "-up.formz");
            try {
                FormzArchive.export(EXAMPLES.resolve(id), archive);
            } catch (FormzException e) {
                throw new IOException(e);
            }
            return Files.newInputStream(archive);
        };
        ExamplePacks.installOnce(source, packs, marker);
        Path json = packs.resolve("fantasy_items/pack.json");
        Files.writeString(json, Files.readString(json).replace("\"version\": \"1.1.0\"", "\"version\": \"1.0.0\""));
        assertEquals(java.util.List.of("fantasy_items"), ExamplePacks.installOnce(source, packs, marker));
        assertTrue(Files.isRegularFile(packs.resolve(".backup-fantasy_items-1.0.0/pack.json")));
        assertEquals(java.util.List.of(), new PackLoader().load(packs).errors());
        assertTrue(ExamplePacks.installOnce(source, packs, marker).isEmpty());
    }
}
