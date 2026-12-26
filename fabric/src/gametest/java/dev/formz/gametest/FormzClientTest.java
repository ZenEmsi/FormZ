package dev.formz.gametest;

import dev.formz.fabric.FormzContent;
import dev.formz.fabric.FormzSeat;
import dev.formz.fabric.api.FormzApi;
import dev.formz.fabric.client.FormzClient;
import dev.formz.fabric.client.FormzScreen;
import dev.formz.fabric.client.StudioScreen;
import dev.formz.core.studio.ProjectStore;
import dev.formz.core.io.Json;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.input.KeyEvent;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CameraType;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.phys.shapes.CollisionContext;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;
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
            assertResponsive(context);

            click(context, 0);
            context.waitTicks(10);
            String first = heldInHotbar(world, 0);
            require(first.startsWith("formz:"), "the menu did not give an item, got " + first);
            clickPackTab(context,1);
            require(context.computeOnClient(c->readStringField(c.gui.screen(),"filter")).equals("FURNITURE"),
                    "Furniture tab click did not select its filter");
            clickPackTab(context,0);

            addPack(context.computeOnClient(client -> FormzContent.packDirectory()));
            // Reload sits on the pack page and is drawn by the screen itself, so it is clicked by position.
            studioButton(context, "< Pack", false);
            context.runOnClient(client -> {
                var screen = client.gui.screen();
                int x = Math.max(0, (screen.width - 290) / 2), y = Math.max(0, (screen.height - 234) / 2);
                screen.mouseClicked(new MouseButtonEvent(x + 242, y + 15, new MouseButtonInfo(
                        com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT, 0)), false);
            });
            context.waitTicks(200);
            require(context.computeOnClient(client -> FormzContent.entries().stream()
                    .anyMatch(e -> e.packId().equals("live_pack"))), "the new pack was not loaded");
            require(context.computeOnClient(c->FormzContent.entries().stream()
                    .filter(e->e.packId().equals("live_pack")&&e.id().equals("z_collision_test")).count())==1,
                    "Multiple collisions created duplicate content entries");
            int runtimeBoxes=context.computeOnClient(c->{
                var entry=FormzContent.entries().stream().filter(e->e.packId().equals("live_pack")&&e.id().equals("z_collision_test")).findFirst().orElseThrow();
                var block=((BlockItem)entry.item()).getBlock();
                return block.defaultBlockState().getCollisionShape(c.level,BlockPos.ZERO,CollisionContext.empty()).toAabbs().size();
            });
            require(runtimeBoxes==9,"Runtime did not preserve 9 enabled independent collision shapes: "+runtimeBoxes);
            double[] runtimeBounds=context.computeOnClient(c->{
                var entry=FormzContent.entries().stream().filter(e->e.packId().equals("live_pack")&&e.id().equals("z_collision_test")).findFirst().orElseThrow();
                var block=((BlockItem)entry.item()).getBlock();var shape=block.defaultBlockState().getCollisionShape(c.level,BlockPos.ZERO,CollisionContext.empty());
                return new double[]{shape.bounds().minX,shape.bounds().maxX};
            });
            require(runtimeBounds[0]<0&&runtimeBounds[1]>1,"Runtime collision did not follow both one-block side overhangs");
            int stairBoxes=context.computeOnClient(c->presetShapeBoxes("live_pack","z_stair_test",c));
            int slabBoxes=context.computeOnClient(c->presetShapeBoxes("live_pack","z_slab_test",c));
            int fullBoxes=context.computeOnClient(c->presetShapeBoxes("live_pack","z_full_test",c));
            require(stairBoxes==2,"Stair preset did not register two Minecraft collision volumes: "+stairBoxes);
            require(slabBoxes==1&&fullBoxes==1,"Slab or Full Block preset did not register as one collision volume");
            context.runOnClient(client -> ((FormzScreen) client.gui.screen()).selectTab("live_pack"));
            context.waitTicks(5);
            context.takeScreenshot("2_menu_after_reload");

            click(context, 0);
            context.waitTicks(10);
            String added = heldInHotbar(world, 1);
            require(added.startsWith("formz:slot_"), "the newly loaded content did not receive a runtime slot: " + added);

            context.runOnClient(client -> client.gui.setScreen(null));
            world.getServer().runCommand("tp @a 0.5 -60 0.5 0 30");
            world.getServer().runCommand("setblock -1 -60 3 "+added+"[facing=north]");
            world.getServer().runCommand("setblock 1 -60 3 formz:modern_furniture.wooden_chair[facing=north]");
            context.waitTicks(60);
            context.takeScreenshot("3_world");

            directionalCollisionMovement(context,world);
            gameplay(context, world);
            studio(context, world);
        }
    }

    /** Exercises the guided flow using the actual screen widgets and persisted runtime data. */
    private static void studio(ClientGameTestContext context, TestSingleplayerContext world) {
        try {
            var packs=context.computeOnClient(c->FormzContent.packDirectory());
            var store=new ProjectStore(packs);
            context.runOnClient(c->c.gui.setScreen(new StudioScreen()));
            context.waitTicks(5);
            assertResponsive(context);
            var packStore=new dev.formz.core.studio.PackWorkspaceStore(packs);
            var browseDir=java.nio.file.Files.createTempDirectory("FormZ browse test ");
            var archive=browseDir.resolve("Test Pack.formz");
            packStore.export("modern_furniture",archive);
            studioButton(context,"Import Pack",false);
            assertResponsive(context);
            studioPath(context,archive);
            assertResponsive(context);
            studioButton(context,"Open",false);
            require(context.computeOnClient(c->c.gui.screen().getTitle().getString().equals("Review Pack Import")),
                    "Archive browser did not open the import review");
            assertResponsive(context);
            context.runOnClient(c->{
                for(var child:c.gui.screen().children()) if(child instanceof net.minecraft.client.gui.components.EditBox box
                        && box.getMessage().getString().equals("New namespace")){box.setValue("import_browse_test");return;}
                throw new AssertionError("Import conflict field missing");
            });
            studioButton(context,"Import as Copy",false);
            require(java.nio.file.Files.isRegularFile(packs.resolve("import_browse_test/pack.json")),"Browser import failed");
            studioButton(context,"< Pack",false);
            assertResponsive(context);
            studioButton(context,"Open Folder",false);
            studioPath(context,packs.resolve("modern_furniture"));
            studioButton(context,"Use Folder",false);
            require(context.computeOnClient(c->c.gui.screen().getTitle().getString().equals("Pack Workspace")),
                    "Folder browser did not open the pack workspace");
            assertResponsive(context);
            studioButton(context,"< Pack",false);
            studioButton(context,"Open Folder",false);
            studioPath(context,browseDir);
            studioButton(context,"Use Folder",false);
            require(context.computeOnClient(c->c.gui.screen().getTitle().getString().equals("FormZ Studio")),
                    "Invalid folder should return to the dashboard");
            packStore.trash("import_browse_test");
            java.nio.file.Files.delete(archive);java.nio.file.Files.delete(browseDir);
            context.runOnClient(c->c.gui.setScreen(new StudioScreen()));
            studioButton(context,"Create New Pack",false);
            assertResponsive(context);
            context.runOnClient(c->{
                for(var child:c.gui.screen().children()) if(child instanceof net.minecraft.client.gui.components.EditBox box
                        && box.getMessage().getString().equals("Pack name")) {box.setValue("Workspace Test");return;}
                throw new AssertionError("Pack name field missing");
            });
            studioButton(context,"Create & Open",false);
            require(java.nio.file.Files.isRegularFile(packs.resolve("workspace_test/pack.json")),"Pack wizard did not create a pack");
            studioButton(context,"Items",false);
            studioButton(context,"+ Create",false);
            require(context.computeOnClient(c->c.gui.screen().getTitle().getString().equals("Content Editor")),
                    "Pack did not open the Content Editor");
            context.runOnClient(c->c.gui.screen().onClose());
            studioButton(context,"< Pack",false);
            context.runOnClient(c->c.gui.setScreen(new StudioScreen()));
            java.nio.file.Files.delete(packs.resolve("workspace_test/pack.json"));
            java.nio.file.Files.delete(packs.resolve("workspace_test"));
            var data=Json.parseObject("""
                    {"id":"studio_test","name":"Studio Test","model":"models/sofa.json",
                     "texture":"textures/sofa.png"}
                    ""","studio test");
            store.save("modern_furniture",ProjectStore.Kind.FURNITURE,data,null);
            context.runOnClient(c->c.gui.setScreen(new StudioScreen()));
            context.waitTicks(5);
            studioButton(context,"Modern Furniture",true);
            studioButton(context,"Open",false);
            studioButton(context,"Furniture",false);
            context.runOnClient(c->{
                for(var child:c.gui.screen().children()) if(child instanceof net.minecraft.client.gui.components.EditBox box
                        && box.getMessage().getString().equals("Search")){box.setValue("Studio Test");return;}
                throw new AssertionError("Project search field missing");
            });
            context.waitTicks(3);
            context.runOnClient(c->{
                var screen=c.gui.screen();
                int x=Math.max(0,(screen.width-320)/2),y=Math.max(0,(screen.height-220)/2);
                screen.mouseClicked(new MouseButtonEvent(x+94,y+62,new MouseButtonInfo(
                        com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT,0)),false);
            });
            studioButton(context,"Open Editor",false);
            context.waitTicks(10);
            context.takeScreenshot("8_studio_preview");
            assertResponsive(context);
            context.runOnClient(c->{
                var screen=c.gui.screen();
                for(int i=0;i<12;i++) screen.mouseScrolled(screen.width-20,screen.height/2.0,0,-1);
            });
            require(context.computeOnClient(c->readInt(c.gui.screen(),"panelScroll"))>0,
                    "Studio panel did not scroll down");
            studioButton(context,"Block sound:",true);
            require(context.computeOnClient(c->c.gui.screen().getTitle().getString().equals("Block Sound")),
                    "Block Sound selector did not open");
            assertResponsive(context);
            context.runOnClient(c->{
                for(var child:c.gui.screen().children()) if(child instanceof net.minecraft.client.gui.components.EditBox box
                        && box.getMessage().getString().equals("Search sounds")){box.setValue("entity.");return;}
                throw new AssertionError("Sound search field missing");
            });
            require(context.computeOnClient(c->c.gui.screen().getTitle().getString().equals("Block Sound")),
                    "Sound search rebuild closed or crashed the selector");
            String previewSound=context.computeOnClient(c->net.minecraft.core.registries.BuiltInRegistries.SOUND_EVENT.keySet().stream()
                    .filter(id->id.getNamespace().equals("minecraft")&&id.getPath().startsWith("block."))
                    .findFirst().orElseThrow().toString());
            context.runOnClient(c->{
                for(var child:c.gui.screen().children()) if(child instanceof net.minecraft.client.gui.components.EditBox box
                        && box.getMessage().getString().equals("Sound ID")){box.setValue(previewSound);return;}
                throw new AssertionError("Custom sound ID field missing");
            });
            studioButton(context,"Play",false);
            studioButton(context,"Use ID",false);
            require(context.computeOnClient(c->readEditorDocument(c.gui.screen()).get("sound").getAsString().equals(previewSound)),
                    "Sound selector did not apply the registered sound");
            context.runOnClient(c->{
                var screen=c.gui.screen();
                screen.mouseScrolled(screen.width-20,screen.height/2.0,0,-1);
            });
            studioButton(context,"Configure on-use actions",true);
            require(context.computeOnClient(c->c.gui.screen().getTitle().getString().equals("Use Actions")),
                    "Use actions settings did not open");
            assertResponsive(context);
            studioButton(context,"+ Add action",false);
            studioButton(context,"Apply",false);
            require(context.computeOnClient(c->readEditorDocument(c.gui.screen()).getAsJsonArray("on_use").size()==1),
                    "Use action editor did not persist the added action");
            context.runOnClient(c->{
                var screen=c.gui.screen();
                for(int i=0;i<20;i++) screen.mouseScrolled(screen.width-20,screen.height/2.0,0,1);
            });
            studioButton(context,"Model Editor",false);
            context.waitTicks(5);
            require(context.computeOnClient(c->c.gui.screen().getTitle().getString().equals("Model Workspace")),
                    "Model workspace did not open");
            assertResponsive(context);
            context.takeScreenshot("9_model_workspace");
            studioButton(context,"Shapes",false);
            studioButton(context,"Shapes",false);
            studioButton(context,"+ Cube",false);
            studioButton(context,"UV",false);
            studioButton(context,"Face:",true);
            studioButton(context,"UV",false);
            studioButton(context,"Undo",false);
            studioButton(context,"Save Copy",false);
            context.waitTicks(5);
            studioButton(context,"Parts",false);
            studioButton(context,"Part 1",true);
            studioButton(context,"Edit",false);
            require(context.computeOnClient(c->c.gui.screen().getTitle().getString().equals("Selected Object")),
                    "Selected model part did not open its inspector");
            studioButton(context,"Back",false);
            studioButton(context,"Clear",false);
            context.runOnClient(c->c.gui.screen().mouseScrolled(c.gui.screen().width-20,
                    c.gui.screen().height/2.0,0,-1));
            context.runOnClient(c->{
                boolean id=false,name=false;
                for(var child:c.gui.screen().children()) if(child instanceof net.minecraft.client.gui.components.EditBox box) {
                    if(box.getMessage().getString().equals("ID")){box.setValue("studio_test");id=true;}
                    if(box.getMessage().getString().equals("Display name")){box.setValue("Studio Test");name=true;}
                }
                if(!id||!name)throw new AssertionError("Identity fields missing from the unified editor");
            });
            context.runOnClient(c->{
                var screen=c.gui.screen();
                for(int i=0;i<20;i++) screen.mouseScrolled(screen.width-20,screen.height/2.0,0,-1);
            });
            int maximumScroll=context.computeOnClient(c->readInt(c.gui.screen(),"maxPanelScroll"));
            require(maximumScroll>0,"Unified settings did not expose a scroll range");
            require(context.computeOnClient(c->readInt(c.gui.screen(),"panelScroll"))==maximumScroll,
                    "Mouse wheel did not clamp at the bottom of unified settings");
            context.runOnClient(c->{
                var screen=c.gui.screen();
                var top=new MouseButtonEvent(screen.width-5,76,new MouseButtonInfo(
                        com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT,0));
                screen.mouseClicked(top,false);
                var bottom=new MouseButtonEvent(screen.width-5,screen.height-49,new MouseButtonInfo(
                        com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT,0));
                screen.mouseDragged(bottom,0,screen.height-125);
                screen.mouseReleased(bottom);
                for(int i=0;i<4;i++) screen.mouseScrolled(screen.width-20,screen.height/2.0,0,1);
            });
            require(context.computeOnClient(c->readInt(c.gui.screen(),"panelScroll"))<maximumScroll,
                    "Dragging the scrollbar thumb did not move it");
            context.takeScreenshot("studio_unified_settings_scroll");
            var beforeDetect=context.computeOnClient(c->readEditorDocument(c.gui.screen()));
            var dimensionsBeforeDetect=beforeDetect.has("dimensions")?beforeDetect.getAsJsonObject("dimensions").deepCopy():new com.google.gson.JsonObject();
            String modelBeforeDetect=beforeDetect.get("model").getAsString();
            String textureBeforeDetect=beforeDetect.has("texture")?beforeDetect.get("texture").getAsString():null;
            studioButton(context,"Detect collision",false);
            var detected=context.computeOnClient(c->readEditorDocument(c.gui.screen()));
            require(java.util.Objects.equals(detected.getAsJsonObject("dimensions"),dimensionsBeforeDetect.isEmpty()?null:dimensionsBeforeDetect),
                    "Detect collision changed structure dimensions");
            require(detected.get("model").getAsString().equals(modelBeforeDetect),
                    "Detect collision changed the visual model reference");
            require(java.util.Objects.equals(detected.has("texture")?detected.get("texture").getAsString():null,textureBeforeDetect),
                    "Detect collision changed the visual texture reference");
            require(detected.has("collisions") && detected.getAsJsonArray("collisions").size()==1
                            && detected.getAsJsonArray("collisions").get(0).getAsJsonObject().has("preset"),
                    "Detect collision did not select a supported collision preset");
            studioButton(context,"Collision & sitting editor",false);
            require(context.computeOnClient(c->c.gui.screen().getTitle().getString().equals("Collision Manager")),
                    "Collision manager did not open");
            assertResponsive(context);
            studioButton(context,"Reset",true);
            studioButton(context,"Grid",true);studioButton(context,"Grid",true);
            studioButton(context,"Shapes",true);studioButton(context,"Shapes",true);
            studioButton(context,"Collision 1",false);
            context.waitTicks(5);
            context.takeScreenshot("10_collision_preset_editor");
            String collisionStateBeforeCheck=context.computeOnClient(c->readEditorDocument(c.gui.screen()).toString());
            studioButton(context,"Detect",true);
            studioButton(context,"Recheck",true);
            require(context.computeOnClient(c->readEditorDocument(c.gui.screen()).toString().equals(collisionStateBeforeCheck)),
                    "Collision detection modified collision definitions");
            studioButton(context,"Clear",true);
            studioButton(context,"Warn",true);
            studioButton(context,"Warn",true);
            studioButton(context,"Stair",false);
            context.runOnClient(c->{
                for(var child:c.gui.screen().children()) if(child instanceof net.minecraft.client.gui.components.EditBox box
                        &&box.getMessage().getString().equals("Position X")){box.setValue("1.2");return;}
                throw new AssertionError("Integer collision position input missing");
            });
            studioButton(context,"Apply Changes",false);
            require(context.computeOnClient(c->{var collision=readEditorDocument(c.gui.screen()).getAsJsonArray("collisions")
                            .get(0).getAsJsonObject();return collision.has("grid_position")
                            &&collision.getAsJsonArray("grid_position").get(0).getAsInt()==0;}),
                    "Collision editor accepted a decimal position value or overwrote the previous position");
            context.runOnClient(c->{
                for(var child:c.gui.screen().children()) if(child instanceof net.minecraft.client.gui.components.EditBox box) {
                    String key=box.getMessage().getString();
                    if(key.equals("Position X"))box.setValue("1");
                    else if(key.equals("Position Y")||key.equals("Position Z"))box.setValue("0");
                    else if(key.startsWith("Size "))box.setValue("1");
                }
            });
            studioButton(context,"Apply Changes",false);
            require(context.computeOnClient(c->readEditorDocument(c.gui.screen()).getAsJsonArray("collisions")
                            .get(0).getAsJsonObject().getAsJsonArray("grid_position").get(0).getAsInt()==1),
                    "Integer collision position did not persist");
            String beforePreviewToggle=context.computeOnClient(c->readEditorDocument(c.gui.screen()).toString());
            context.runOnClient(c->{for(int i=0;i<55;i++)c.gui.screen().mouseScrolled(c.gui.screen().width-5,110,0,-1);});
            studioButton(context,"Preview Visible",false);
            studioButton(context,"Preview Hidden",false);
            require(context.computeOnClient(c->readEditorDocument(c.gui.screen()).toString().equals(beforePreviewToggle)),
                    "Preview visibility toggles changed collision data");
            studioButton(context,"Duplicate",false);
            context.runOnClient(c->{for(var child:c.gui.screen().children())if(child instanceof net.minecraft.client.gui.components.EditBox box
                    &&box.getMessage().getString().equals("Position X")){box.setValue("0");return;}
                throw new AssertionError("Duplicated collision position input missing");});
            studioButton(context,"Apply Changes",false);
            require(context.computeOnClient(c->{var collisions=readEditorDocument(c.gui.screen()).getAsJsonArray("collisions");
                        return collisions.size()==2&&collisions.get(0).getAsJsonObject().getAsJsonArray("grid_position").get(0).getAsInt()==1
                                &&collisions.get(1).getAsJsonObject().getAsJsonArray("grid_position").get(0).getAsInt()==0;}),
                    "Duplicating/editing a collision changed the original collision");
            context.runOnClient(c->{for(int i=0;i<65;i++)c.gui.screen().mouseScrolled(c.gui.screen().width-5,110,0,-1);});
            studioButton(context,"Can Sit On Here · Off",false);
            context.runOnClient(c->{for(int i=0;i<45;i++)c.gui.screen().mouseScrolled(c.gui.screen().width-5,110,0,-1);});
            studioButton(context,"Lock Body · On",false);
            assertResponsive(context);
            for(int i=0;i<35;i++)studioButtonAny(context,"Add Collision","+ Add");
            context.runOnClient(c->{
                var screen=c.gui.screen();
                screen.mouseScrolled(10,110,0,-1);
            });
            require(context.computeOnClient(c->readInt(c.gui.screen(),"first"))>0,
                    "Collision list mouse-wheel scrolling did not advance");
            context.runOnClient(c->{for(int i=0;i<94;i++)c.gui.screen().mouseScrolled(c.gui.screen().width-5,110,0,-1);});
            studioButton(context,"Remove Collision",false);
            context.takeScreenshot("10_collision_preset_editor_scrolled");
            studioButton(context,"Apply & Close",false);
            var multiCollisions=context.computeOnClient(c->readEditorDocument(c.gui.screen()).getAsJsonArray("collisions").deepCopy());
            require(multiCollisions.size()>=35,"Collision manager did not preserve independent preset definitions");
            var collisionIds=new java.util.HashSet<String>();
            for(var value:multiCollisions)require(collisionIds.add(value.getAsJsonObject().get("id").getAsString()),
                    "Collision IDs were duplicated");
            studioButton(context,"Save",false);
            var project=store.list().stream().filter(p->p.id().equals("studio_test")).findFirst().orElseThrow();
            var saved=store.open(project);
            require(saved.getAsJsonArray("collisions").size()>=35,
                    "Studio did not save the independent collision definitions");
            require(saved.getAsJsonArray("collisions").get(0).getAsJsonObject().get("preset").getAsString().equals("STAIR"),
                    "Collision preset did not survive saving");
            var parsed=dev.formz.core.content.DefinitionParser.block(saved);
            require(parsed.sitting().enabled()&&parsed.sitting().points().size()==1,
                    "Per-collision sitting did not survive saving and reloading");
            require(!parsed.sitting().points().getFirst().lockBody(),"Per-collision Lock Body did not persist");
            context.runOnClient(c->c.gui.setScreen(null));
            store.delete(project);
        } catch(Exception e) {throw new AssertionError("Studio workflow failed",e);}
    }
    private static void studioPath(ClientGameTestContext context,java.nio.file.Path path) {
        context.runOnClient(c->{
            for(var child:c.gui.screen().children()) if(child instanceof net.minecraft.client.gui.components.EditBox box
                    && box.getMessage().getString().equals("Folder path")){box.setValue(path.toString());return;}
            throw new AssertionError("File browser path field missing");
        });
        studioButton(context,"Go",false);
    }
    /** Walks into the registered 2x3 runtime collision with W from eight compass directions. */
    private static void directionalCollisionMovement(ClientGameTestContext context,TestSingleplayerContext world) {
        world.getServer().runCommand("fill 4 -61 4 18 -61 18 minecraft:stone");
        String runtimeId=context.computeOnClient(c->{var entry=FormzContent.entries().stream()
                .filter(e->e.packId().equals("live_pack")&&e.id().equals("z_collision_2x3")).findFirst().orElseThrow();
            return BuiltInRegistries.ITEM.getKey(entry.item()).toString();});
        world.getServer().runCommand("gamemode survival @a");
        world.getServer().runCommand("item replace entity @a weapon.mainhand with "+runtimeId);
        world.getServer().runCommand("tp @a 10.5 -60 9.5 0 58");
        context.waitTicks(10);
        context.getInput().pressKey(options->options.keyUse);
        context.waitTicks(20);
        double[] bounds=context.computeOnClient(c->{
            var entry=FormzContent.entries().stream().filter(e->e.packId().equals("live_pack")&&e.id().equals("z_collision_2x3"))
                    .findFirst().orElseThrow();
            var block=((BlockItem)entry.item()).getBlock();int populated=0;double maxX=0,maxZ=0;
            for(int y=0;y<2;y++)for(int z=10;z<13;z++)for(int x=10;x<12;x++) {
                var pos=new BlockPos(x,-60+y,z);var state=c.level.getBlockState(pos);
                if(!state.is(block))throw new AssertionError("2x3x2 test structure cell missing at "+pos+": "+state);
                var shape=state.getCollisionShape(c.level,pos,CollisionContext.empty());
                if(shape.isEmpty())throw new AssertionError("2x3x2 test structure cell has empty runtime collision at "+pos);
                populated++;maxX=Math.max(maxX,shape.bounds().maxX);maxZ=Math.max(maxZ,shape.bounds().maxZ);
            }
            return new double[]{populated,maxX,maxZ};
        });
        require(bounds[0]==12&&bounds[1]==1&&bounds[2]==1,
                "2x3x2 runtime structure or its per-cell collisions are incomplete: "+java.util.Arrays.toString(bounds));
        String[] directions={"north","northeast","east","southeast","south","southwest","west","northwest"};
        double[][] starts={{11,7,0},{14,8.5,45},{15,11.5,90},{14,14.5,135},
                {11,16,180},{8,14.5,-135},{7,11.5,-90},{8,8.5,-45}};
        double[][] alternateStarts={{10.5,6.5,0},{14.5,8,45},{15.5,10.5,90},{14.5,15,135},
                {10.5,16.5,180},{7.5,15,-135},{6.5,10.5,-90},{7.5,8,-45}};
        for(int pass=0;pass<2;pass++)for(int i=0;i<directions.length;i++) {
            double[] start=(pass==0?starts:alternateStarts)[i];
            world.getServer().runCommand("tp @a "+start[0]+" -60 "+start[1]+" "+start[2]+" 0");
            context.waitTicks(5);
            context.getInput().holdKey(options->options.keyUp);
            context.waitTicks(pass==0?25:30);
            context.getInput().releaseKey(options->options.keyUp);
            context.waitTicks(5);
            double[] player=context.computeOnClient(c->{var p=c.player;return new double[]{p.getX(),p.getY(),p.getZ(),p.getBbHeight()};});
            boolean intersects=player[0]+.3>10&&player[0]-.3<12&&player[2]+.3>10&&player[2]-.3<13
                    &&player[1]+player[3]>-60&&player[1]<-58;
            double dx=player[0]<10?10-player[0]:player[0]>12?player[0]-12:0;
            double dz=player[2]<10?10-player[2]:player[2]>13?player[2]-13:0;
            require(!intersects,"Player passed through the 2x3 collision from "+directions[i]+" (start "+(pass+1)+"): "+java.util.Arrays.toString(player));
            require(Math.sqrt(dx*dx+dz*dz)<.8,"W did not reach the collision from "+directions[i]+" (start "+(pass+1)+"): "+java.util.Arrays.toString(player));
            require(Math.abs(player[1]+60)<.05,"Player left the floor during the "+directions[i]+" collision approach");
        }
        world.getServer().runCommand("fill 10 -60 10 11 -59 12 air");
        world.getServer().runCommand("fill 4 -61 4 18 -61 18 air");
    }
    private static void studioButton(ClientGameTestContext context,String label,boolean prefix) {
        context.runOnClient(c->{
            for(var child:c.gui.screen().children()) if(child instanceof Button b) {
                String text=b.getMessage().getString();
                if(prefix?text.startsWith(label):text.equals(label)) {
                    b.onPress(new KeyEvent(0,0,0)); return;
                }
            }
            String buttons=c.gui.screen().children().stream().filter(child->child instanceof Button).map(child->((Button)child).getMessage().getString()).toList().toString();
            throw new AssertionError("Missing Studio button: "+label+" on "+c.gui.screen().getTitle().getString()+"; buttons="+buttons);
        });
    }
    private static void studioButtonAny(ClientGameTestContext context,String... labels) {
        context.runOnClient(c->{for(var child:c.gui.screen().children())if(child instanceof Button b) {
            String text=b.getMessage().getString();
            for(String label:labels)if(text.equals(label)){b.onPress(new KeyEvent(0,0,0));return;}
        }
        String buttons=c.gui.screen().children().stream().filter(child->child instanceof Button)
                .map(child->((Button)child).getMessage().getString()).toList().toString();
        throw new AssertionError("Missing Studio button from "+java.util.Arrays.toString(labels)+"; buttons="+buttons);});
    }
    private static void assertResponsive(ClientGameTestContext context) {
        context.runOnClient(c->{
            var screen=c.gui.screen();
            int oldWidth=screen.width,oldHeight=screen.height;
            // Minecraft picks a GUI scale that leaves at least 320x240.
            int[][] sizes={{320,240},{427,240},{640,360},{960,540},{1920,1080}};
            for(int[] size:sizes) {
                screen.resize(size[0],size[1]);
                var widgets=screen.children().stream().filter(child->child instanceof net.minecraft.client.gui.components.AbstractWidget)
                        .map(child->(net.minecraft.client.gui.components.AbstractWidget)child).toList();
                for(var widget:widgets) {
                    require(widget.getX()>=0 && widget.getY()>=0
                                    && widget.getRight()<=size[0] && widget.getBottom()<=size[1],
                            screen.getTitle().getString()+" control outside "+size[0]+"x"+size[1]);
                }
                for(int i=0;i<widgets.size();i++)for(int j=i+1;j<widgets.size();j++) {
                    var a=widgets.get(i);var b=widgets.get(j);
                    boolean overlap=a.getX()<b.getRight() && a.getRight()>b.getX()
                            && a.getY()<b.getBottom() && a.getBottom()>b.getY();
                    require(!overlap,screen.getTitle().getString()+" controls overlap at "+size[0]+"x"+size[1]+": "
                            +a.getMessage().getString()+" ("+a.getX()+","+a.getY()+") and "
                            +b.getMessage().getString()+" ("+b.getX()+","+b.getY()+")");
                }
            }
            screen.resize(oldWidth,oldHeight);
        });
    }

    /** Plays the new features with real key presses: items, an interactive block, sitting and Body Lock. */
    private static void gameplay(ClientGameTestContext context, TestSingleplayerContext world) {
        AtomicInteger used = new AtomicInteger();
        FormzApi.onUse("fantasy_items:magic_wand", (player, key) -> used.incrementAndGet());
        FormzApi.onUse("decoration_blocks:chime_block", (player, key) -> used.incrementAndGet());
        world.getServer().runCommand("gamemode survival @a");
        world.getServer().runCommand("clear @a");
        context.runOnClient(client -> client.player.getInventory().setSelectedSlot(0));

        // Item: held in the main hand and used into the air.
        world.getServer().runCommand("tp @a 0.5 -60 0.5 0 -60");
        world.getServer().runCommand("item replace entity @a weapon.mainhand with formz:fantasy_items.magic_wand");
        context.waitTicks(20);
        context.takeScreenshot("4_wand");
        context.getInput().pressKey(options -> options.keyUse);
        context.waitTicks(10);
        require(used.get() == 1, "using the wand did not reach the API callback: " + used.get());
        require(onServer(world, p -> p.hasEffect(MobEffects.SPEED)), "the wand gave no effect");
        require(onServer(world, p -> p.getCooldowns().isOnCooldown(p.getMainHandItem())), "the wand has no cooldown");
        context.getInput().pressKey(options -> options.keyUse);
        context.waitTicks(10);
        require(used.get() == 1, "the wand was usable during its cooldown");
        require(onServer(world, p -> p.getMainHandItem().getMaxStackSize() == 1), "the wand stacks");

        world.getServer().runCommand("item replace entity @a weapon.mainhand with formz:fantasy_items.crystal_pick");
        context.waitTicks(10);
        require(onServer(world, p -> p.getMainHandItem().getMaxDamage() == 500), "the pick has no durability");

        // Interactive block, two blocks ahead at eye height.
        world.getServer().runCommand("clear @a");
        world.getServer().runCommand("setblock 0 -59 2 formz:decoration_blocks.chime_block");
        world.getServer().runCommand("tp @a 0.5 -60 0.5 0 0");
        context.waitTicks(20);
        context.getInput().pressKey(options -> options.keyUse);
        context.waitTicks(10);
        require(used.get() == 2, "right clicking the chime block did nothing");
        world.getServer().runCommand("setblock 0 -59 2 air");

        // Sitting: the chair faces the player, who looks down at it and right clicks.
        world.getServer().runCommand("setblock 0 -60 2 formz:modern_furniture.wooden_chair[facing=north]");
        world.getServer().runCommand("tp @a 0.5 -60 0.5 0 45");
        context.waitTicks(20);
        sit(context, world);
        context.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_FRONT));
        // Level the view so the camera is not pushed into the chair.
        turn(context, 0, -300);
        context.waitTicks(100);
        context.takeScreenshot("5_sitting");

        // The chair faces north, so the body faces yaw 180 and the camera stops 90 degrees each side.
        turn(context, 1000, 1000);
        require(Math.abs(yawOffset(context) - 90) < 0.5, "right limit: " + yawOffset(context));
        require(Math.abs(context.computeOnClient(c -> c.player.getXRot()) - 45) < 0.5, "pitch limit");
        turn(context, 0, -300);
        context.takeScreenshot("6_look_right");
        turn(context, -1000, -1000);
        turn(context, -1000, 0);
        require(Math.abs(yawOffset(context) + 90) < 0.5, "left limit: " + yawOffset(context));
        // Body rotation is not sent over the network: each client derives it from the seat.
        double body = context.computeOnClient(c -> Mth.wrapDegrees(c.player.yBodyRot - 180f));
        require(Math.abs(body) < 0.5, "the body turned with the camera: " + body);
        float serverYaw = world.getServer().computeOnServer(server ->
                Mth.wrapDegrees(server.getPlayerList().getPlayers().get(0).getYRot() - 180));
        require(Math.abs(serverYaw) <= 90.5, "the server accepted a yaw past the limit: " + serverYaw);

        // Stand up with the sneak key.
        context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
        context.getInput().holdKey(options -> options.keyShift);
        context.waitTicks(10);
        context.getInput().releaseKey(options -> options.keyShift);
        context.waitTicks(10);
        require(!onServer(world, p -> p.isPassenger()), "sneaking did not stand the player up");
        require(seats(world) == 0, "the empty seat was left behind");

        // Breaking the furniture stands the player up too.
        world.getServer().runCommand("tp @a 0.5 -60 0.5 0 45");
        context.waitTicks(20);
        sit(context, world);
        world.getServer().runCommand("setblock 0 -60 2 air");
        context.waitTicks(10);
        require(!onServer(world, p -> p.isPassenger()), "the player stayed on broken furniture");
        require(seats(world) == 0, "the seat of broken furniture was left behind");

        // The sofa is one block wide, so its one seat is in the middle.
        world.getServer().runCommand("setblock 0 -60 2 formz:modern_furniture.sofa[facing=north]");
        world.getServer().runCommand("tp @a 0.5 -60 0.5 0 45");
        context.waitTicks(20);
        sit(context, world);
        double x = world.getServer().computeOnServer(server ->
                server.getPlayerList().getPlayers().get(0).getVehicle().getX());
        require(Math.abs(x - 0.5) < 0.001, "not in the middle of the sofa: " + x);
        context.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_FRONT));
        turn(context, 0, -300);
        context.waitTicks(100);
        context.takeScreenshot("7_sofa");
    }

    private static void sit(ClientGameTestContext context, TestSingleplayerContext world) {
        context.getInput().pressKey(options -> options.keyUse);
        context.waitTicks(15);
        require(onServer(world, p -> p.getVehicle() instanceof FormzSeat), "right clicking the chair did not seat");
        require(context.computeOnClient(c -> c.player.getVehicle() instanceof FormzSeat), "the client is not seated");
    }

    private static void turn(ClientGameTestContext context, double yaw, double pitch) {
        context.runOnClient(client -> client.player.turn(yaw, pitch));
        context.waitTicks(10);
    }

    private static double yawOffset(ClientGameTestContext context) {
        return context.computeOnClient(c -> Mth.wrapDegrees(c.player.getYRot() - 180f));
    }

    private static int seats(TestSingleplayerContext world) {
        return world.getServer().computeOnServer(server -> {
            int[] count = {0};
            server.overworld().getAllEntities().forEach(e -> { if (e instanceof FormzSeat) count[0]++; });
            return count[0];
        });
    }

    private static boolean onServer(TestSingleplayerContext world, Predicate<ServerPlayer> test) {
        return world.getServer().computeOnServer(server -> test.test(server.getPlayerList().getPlayers().get(0)));
    }

    private static int readInt(Object target,String methodName) {
        try {
            try {
                var method=target.getClass().getDeclaredMethod(methodName);method.setAccessible(true);
                return ((Number)method.invoke(target)).intValue();
            } catch(NoSuchMethodException missingMethod) {
                var field=target.getClass().getDeclaredField(methodName);field.setAccessible(true);
                return ((Number)field.get(target)).intValue();
            }
        } catch(ReflectiveOperationException e) {throw new AssertionError("Could not read editor scroll state",e);}
    }

    private static String readStringField(Object target,String fieldName) {
        try{var field=target.getClass().getDeclaredField(fieldName);field.setAccessible(true);return String.valueOf(field.get(target));}
        catch(ReflectiveOperationException e){throw new AssertionError("Could not read UI field "+fieldName,e);}
    }

    private static void clickPackTab(ClientGameTestContext context,int index) {
        context.runOnClient(c->{var screen=c.gui.screen();int x=(screen.width-290)/2,y=(screen.height-234)/2;
            int cx=x+8+index*46+22,cy=y+35;
            screen.mouseClicked(new MouseButtonEvent(cx,cy,new MouseButtonInfo(
                    com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT,0)),false);
        });
    }

    private static com.google.gson.JsonObject readEditorDocument(Object target) {
        try {
            var field=target.getClass().getDeclaredField("history");field.setAccessible(true);
            return ((dev.formz.core.studio.ProjectHistory)field.get(target)).current();
        } catch(ReflectiveOperationException e) {throw new AssertionError("Could not read editor document",e);}
    }

    private static void click(ClientGameTestContext context, int cell) {
        context.runOnClient(client -> {
            FormzScreen screen = (FormzScreen) client.gui.screen();
            int[] at = screen.cellCenter(cell);
            screen.mouseClicked(new MouseButtonEvent(at[0], at[1], new MouseButtonInfo(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT, 0)), false);
            screen.mouseClicked(new MouseButtonEvent(at[0], at[1], new MouseButtonInfo(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT, 0)), true);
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
            for (String folder : new String[]{"furniture", "blocks", "models", "textures"}) {
                Files.createDirectories(pack.resolve(folder));
            }
            Files.writeString(pack.resolve("pack.json"), "{\"id\":\"live_pack\",\"name\":\"Live Pack\","
                    + "\"author\":\"test\",\"version\":\"1\",\"minecraft\":\"26.3\",\"formz\":\"0.1\"}");
            Files.writeString(pack.resolve("furniture/gold_sofa.json"), "{\"id\":\"gold_sofa\",\"name\":\"Gold Sofa\","
                    + "\"model\":\"models/sofa.json\",\"texture\":\"textures/gold.png\"}");
            StringBuilder block=new StringBuilder("{\"id\":\"z_collision_test\",\"name\":\"Collision Test\",\"model\":\"models/sofa.json\",\"texture\":\"textures/gold.png\",\"collisions\":[");
            for(int i=0;i<10;i++) {
                if(i>0)block.append(',');double x=i==0?-.25:i==4?.93:.04+(i%5)*.19,z=.05+(i/5)*.48;
                block.append("{\"id\":\"shape_").append(i).append("\",\"box\":[")
                        .append(x).append(",0.1,").append(z).append(',').append(x+.12).append(",0.3,").append(z+.12)
                        .append("],\"enabled\":").append(i!=3).append('}');
            }
            block.append("]}");Files.writeString(pack.resolve("blocks/z_collision_test.json"),block.toString());
            Files.writeString(pack.resolve("blocks/z_collision_2x3.json"),"""
                    {"id":"z_collision_2x3","name":"2x3 Collision Test","dimensions":{"width":2,"height":2,"depth":3},
                     "model":"models/sofa.json","texture":"textures/gold.png",
                     "collisions":[{"id":"ground","box":[0,0,0,2,1,3]},
                                   {"id":"raised","box":[0,1,0,2,2,3]}]}
                    """);
            for(String[] preset:new String[][]{{"z_stair_test","STAIR","1"},{"z_slab_test","SLAB","2"},{"z_full_test","FULL_BLOCK","1"}}) {
                String json="{\"id\":\""+preset[0]+"\",\"name\":\"Preset Test\",\"model\":\"models/sofa.json\",\"texture\":\"textures/gold.png\",\"collisions\":[{\"id\":\"preset_1\",\"preset\":\""+preset[1]+"\",\"position\":"+preset[2]+"}]}";
                Files.writeString(pack.resolve("blocks/"+preset[0]+".json"),json);
            }
            Files.copy(packs.resolve("modern_furniture/models/sofa.json"), pack.resolve("models/sofa.json"));
            Files.copy(packs.resolve("decoration_blocks/textures/lantern_post.png"), pack.resolve("textures/gold.png"));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
    private static int presetShapeBoxes(String packId,String id,net.minecraft.client.Minecraft context) {
        var entry=FormzContent.entries().stream().filter(e->e.packId().equals(packId)&&e.id().equals(id)).findFirst().orElseThrow();
        var block=((BlockItem)entry.item()).getBlock();
        return block.defaultBlockState().getCollisionShape(context.level,BlockPos.ZERO,CollisionContext.empty()).toAabbs().size();
    }
}
