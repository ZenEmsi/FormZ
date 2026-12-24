package dev.formz.core.studio;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import dev.formz.core.FormzException;
import dev.formz.core.content.DefinitionParser;
import dev.formz.core.io.Json;
import dev.formz.core.io.SafePaths;
import dev.formz.core.model.ModelLoader;
import dev.formz.core.pack.PackLoader;
import dev.formz.core.pack.PackMetadata;
import dev.formz.core.texture.TextureInspector;

import java.io.IOException;
import java.nio.file.*;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Edits the same pack files consumed by the runtime. Unknown fields are preserved. */
public final class ProjectStore {
    public enum Kind {
        ITEM("items"), BLOCK("blocks"), FURNITURE("furniture");
        public final String directory;
        Kind(String directory) { this.directory = directory; }
    }
    public record Project(String namespace, Kind kind, String id, String name, Instant modified, Path file) {
        public String key() { return namespace + ":" + id; }
    }
    private static final Gson JSON = new GsonBuilder().setPrettyPrinting().create();
    private final Path root;

    public ProjectStore(Path root) { this.root = root.toAbsolutePath().normalize(); }

    public List<Project> list() throws FormzException {
        List<Project> projects = new ArrayList<>();
        if (!Files.isDirectory(root)) return List.of();
        try (var folders = Files.list(root)) {
            for (Path pack : folders.filter(Files::isDirectory).filter(p -> !Files.isSymbolicLink(p))
                    .filter(p -> !p.getFileName().toString().startsWith(".")).toList()) {
                if (!Files.isRegularFile(pack.resolve("pack.json"))) continue;
                String namespace;
                try { namespace = PackMetadata.parse(Json.readObject(SafePaths.resolve(pack, "pack.json"))).id(); }
                catch (FormzException invalid) { continue; }
                for (Kind kind : Kind.values()) {
                    Path dir = SafePaths.resolve(pack, kind.directory);
                    if (!Files.isDirectory(dir)) continue;
                    try (var files = Files.list(dir)) {
                        for (Path file : files.filter(p -> p.toString().endsWith(".json"))
                                .filter(p -> !Files.isSymbolicLink(p) && Files.isRegularFile(p)).toList()) {
                            try {
                                JsonObject o = Json.readObject(file);
                                projects.add(new Project(namespace, kind, DefinitionParser.requireId(Json.string(o, "id")),
                                        Json.string(o, "name"), Files.getLastModifiedTime(file).toInstant(), file));
                            } catch (FormzException invalid) { /* Invalid files are reported by the pack loader. */ }
                        }
                    }
                }
            }
        } catch (IOException e) { throw new FormzException("Cannot list projects: " + e.getMessage(), e); }
        projects.sort(Comparator.comparing(Project::modified).reversed().thenComparing(Project::key));
        return List.copyOf(projects);
    }

    public JsonObject open(Project project) throws FormzException {
        return Json.readObject(checked(project));
    }

    private Path checked(Project p) throws FormzException {
        Path file = p.file().toAbsolutePath().normalize();
        if (!file.startsWith(root) || !Files.isRegularFile(file) || Files.isSymbolicLink(file))
            throw new FormzException("Project is outside the pack directory or missing");
        try {
            if (!file.toRealPath().startsWith(root.toRealPath())) throw new FormzException("Unsafe project path");
        } catch (IOException e) { throw new FormzException("Cannot resolve project", e); }
        return file;
    }

    /** Create a new independent pack, or add a definition to an existing namespace. */
    public Project save(String namespace, Kind kind, JsonObject data, Project original) throws FormzException {
        DefinitionParser.requireId(namespace);
        if (original != null && (!original.namespace().equals(namespace) || original.kind() != kind))
            throw new FormzException("Use Save As to change namespace or content type");
        String id = DefinitionParser.requireId(Json.string(data, "id"));
        validate(kind, data);
        List<Project> all = list();
        Path previous = original == null ? null : checked(original);
        Path pack = null;
        for (Project p : all) {
            if (p.namespace().equals(namespace)) {
                if (pack != null && !pack.equals(p.file().getParent().getParent()))
                    throw new FormzException("Duplicate namespace: " + namespace);
                pack = p.file().getParent().getParent();
                if (p.id().equals(id) && !p.file().equals(previous))
                    throw new FormzException("Content ID already exists: " + namespace + ":" + id);
            }
        }
        try {
            // An explicitly created pack may have no definitions yet, or its folder
            // may have a different name from its namespace.
            if (pack == null) pack = ensurePack(namespace);
            checkAssets(pack, data);
            Path dir = SafePaths.resolve(pack, kind.directory);
            Files.createDirectories(dir);
            Path target = previous != null && previous.getParent().equals(dir)
                    ? previous : SafePaths.resolve(pack, kind.directory + "/" + id + ".json");
            if (Files.exists(target) && !target.equals(previous)) throw new FormzException("Project file already exists");
            atomic(target, JSON.toJson(data));
            if (previous != null && !target.equals(previous)) Files.delete(previous);
            return new Project(namespace, kind, id, Json.string(data, "name"),
                    Files.getLastModifiedTime(target).toInstant(), target);
        } catch (IOException e) { throw new FormzException("Cannot save project: " + e.getMessage(), e); }
    }

    private Path ensurePack(String namespace) throws FormzException, IOException {
        DefinitionParser.requireId(namespace);
        Files.createDirectories(root);
        try (var folders = Files.list(root)) {
            Path found = null;
            for (Path p : folders.filter(Files::isDirectory).filter(p -> !Files.isSymbolicLink(p)).toList()) {
                if (p.getFileName().toString().startsWith(".") || !Files.isRegularFile(p.resolve("pack.json"))) continue;
                String id;
                try { id = PackMetadata.parse(Json.readObject(SafePaths.resolve(p, "pack.json"))).id(); }
                catch (FormzException invalid) { continue; }
                if (id.equals(namespace)) {
                    if (found != null) throw new FormzException("Duplicate namespace: " + namespace);
                    found = p;
                }
            }
            if (found != null) return found;
        }
        Path candidate = SafePaths.resolve(root, namespace);
        if (Files.exists(candidate)) throw new FormzException("Pack folder already exists: " + namespace);
        Files.createDirectory(candidate);
        JsonObject meta = new JsonObject();
        meta.addProperty("id", namespace);
        meta.addProperty("name", namespace);
        meta.addProperty("author", "FormZ Studio");
        meta.addProperty("description", "Studio content");
        meta.addProperty("version", "1.0.0");
        meta.addProperty("minecraft", PackLoader.MINECRAFT_VERSION);
        meta.addProperty("formz", PackLoader.FORMZ_VERSION.toString());
        meta.add("dependencies", new com.google.gson.JsonArray());
        atomic(candidate.resolve("pack.json"), JSON.toJson(meta));
        return candidate;
    }

    /** Import a self-contained asset. Existing assets are never overwritten. */
    public String importAsset(String namespace, Path source, boolean texture) throws FormzException {
        String filename = source.getFileName().toString();
        String lower = filename.toLowerCase(java.util.Locale.ROOT);
        if (texture ? !lower.endsWith(".png") : !(lower.endsWith(".json") || lower.endsWith(".bbmodel")
                || lower.endsWith(".obj") || lower.endsWith(".glb") || lower.endsWith(".gltf")))
            throw new FormzException("Unsupported asset format");
        String safe = filename.replaceAll("[^a-zA-Z0-9_.-]", "_");
        try {
            if (Files.size(source) > 32L * 1024 * 1024) throw new FormzException("Asset exceeds 32 MB");
            Path pack = ensurePack(namespace);
            String relative = (texture ? "textures/" : "models/") + safe;
            Path target = SafePaths.resolve(pack, relative);
            Files.createDirectories(target.getParent());
            if (Files.exists(target)) throw new FormzException("Asset already exists: " + relative);
            Files.copy(source, target);
            try {
                if (texture) TextureInspector.inspect(target);
                else ModelLoader.load(target, pack);
            } catch (FormzException invalid) {
                Files.deleteIfExists(target);
                throw invalid;
            }
            return relative;
        } catch (IOException e) { throw new FormzException("Asset import failed: " + e.getMessage(), e); }
    }

    public Path packRoot(String namespace) throws FormzException {
        DefinitionParser.requireId(namespace);
        if (!Files.isDirectory(root)) throw new FormzException("Pack directory does not exist");
        try (var folders = Files.list(root)) {
            for (Path p : folders.filter(Files::isDirectory).filter(p -> !Files.isSymbolicLink(p)).toList()) {
                if (!Files.isRegularFile(p.resolve("pack.json"))) continue;
                try {
                    if (PackMetadata.parse(Json.readObject(SafePaths.resolve(p, "pack.json"))).id().equals(namespace)) return p;
                } catch (FormzException invalid) { /* Ignore invalid packs. */ }
            }
        } catch (IOException e) { throw new FormzException("Cannot locate pack", e); }
        throw new FormzException("Unknown namespace: " + namespace);
    }

    public List<String> assets(String namespace, boolean textures) throws FormzException {
        Path pack=packRoot(namespace);
        String dir=textures?"textures":"models";
        Path folder=SafePaths.resolve(pack,dir);
        if(!Files.isDirectory(folder)) return List.of();
        try(var files=Files.list(folder)) {
            return files.filter(p->Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS))
                    .map(p->dir+"/"+p.getFileName()).sorted().toList();
        } catch(IOException e) { throw new FormzException("Cannot list assets",e); }
    }
    public void replaceAsset(String namespace,String relative,Path source,boolean texture) throws FormzException {
        Path pack=packRoot(namespace);
        String prefix=texture?"textures/":"models/";
        if(!relative.startsWith(prefix)) throw new FormzException("Wrong asset type");
        Path target=SafePaths.resolve(pack,relative);
        if(!Files.isRegularFile(target,LinkOption.NOFOLLOW_LINKS)) throw new FormzException("Asset missing");
        String name=target.getFileName().toString();
        String suffix=name.substring(name.lastIndexOf('.'));
        Path temp=null;
        try {
            if(Files.size(source)>32L*1024*1024) throw new FormzException("Asset exceeds 32 MB");
            temp=Files.createTempFile(target.getParent(),".studio-",suffix);
            Files.copy(source,temp,StandardCopyOption.REPLACE_EXISTING);
            if(texture) TextureInspector.inspect(temp); else ModelLoader.load(temp,pack);
            try { Files.move(temp,target,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING); }
            catch(AtomicMoveNotSupportedException e) { Files.move(temp,target,StandardCopyOption.REPLACE_EXISTING); }
        } catch(IOException e) { throw new FormzException("Cannot replace asset",e); }
        finally { if(temp!=null) try { Files.deleteIfExists(temp); } catch(IOException ignored) {} }
    }
    public void removeAsset(String namespace,String relative) throws FormzException {
        Path pack=packRoot(namespace);
        if(!relative.startsWith("textures/") && !relative.startsWith("models/")) throw new FormzException("Invalid asset path");
        Path target=SafePaths.resolve(pack,relative);
        for(Project p:list()) if(p.namespace().equals(namespace)) {
            JsonObject o=open(p);
            if(relative.equals(Json.string(o,"texture",null)) || relative.equals(Json.string(o,"model",null)))
                throw new FormzException("Asset is used by "+p.key());
        }
        try { Files.delete(target); }
        catch(IOException e) { throw new FormzException("Cannot remove asset",e); }
    }

    public void validateAsset(String namespace,String relative,boolean texture) throws FormzException {
        Path pack=packRoot(namespace);
        if(!relative.startsWith(texture?"textures/":"models/")) throw new FormzException("Wrong asset type");
        Path file=SafePaths.resolve(pack,relative);
        if(texture) TextureInspector.inspect(file); else ModelLoader.load(file,pack);
    }

    /** Copy or rename within the same pack and update direct content references on rename. */
    public String transferAsset(String namespace,String relative,String filename,boolean texture,boolean rename)
            throws FormzException {
        Path pack=packRoot(namespace);
        String prefix=texture?"textures/":"models/";
        if(!relative.startsWith(prefix) || !filename.matches("[a-zA-Z0-9_-]+\\.[a-zA-Z0-9]+"))
            throw new FormzException("Use a file name with its original extension");
        String next=prefix+filename;
        Path from=SafePaths.resolve(pack,relative), to=SafePaths.resolve(pack,next);
        if(!Files.isRegularFile(from,LinkOption.NOFOLLOW_LINKS) || Files.exists(to,LinkOption.NOFOLLOW_LINKS))
            throw new FormzException("Source missing or destination already exists");
        String oldName=from.getFileName().toString();
        if(!filename.substring(filename.lastIndexOf('.')).equalsIgnoreCase(oldName.substring(oldName.lastIndexOf('.'))))
            throw new FormzException("Keep the original file extension");
        // Models can reference other files. Refuse a rename when a model may
        // depend on this filename, so external references cannot silently break.
        if(rename) {
            try(var files=Files.walk(pack.resolve("models"))) {
                for(Path p:files.filter(f->Files.isRegularFile(f,LinkOption.NOFOLLOW_LINKS)).toList()) {
                    if(p.equals(from) || Files.size(p)>32L*1024*1024) continue;
                    String n=p.getFileName().toString().toLowerCase(java.util.Locale.ROOT);
                    if((n.endsWith(".gltf") || n.endsWith(".obj") || n.endsWith(".mtl") || n.endsWith(".json"))
                            && Files.readString(p).contains(oldName))
                        throw new FormzException("Another model references "+oldName+"; update its references first");
                }
            } catch(NoSuchFileException ignored) { /* No model folder. */ }
            catch(IOException e) { throw new FormzException("Cannot check model references",e); }
        }
        var originals=new java.util.LinkedHashMap<Path,String>();
        boolean copied=false;
        try {
            Files.copy(from,to);
            copied=true;
            validateAsset(namespace,next,texture);
            if(rename) {
                String key=texture?"texture":"model";
                for(Project p:list()) if(p.namespace().equals(namespace)) {
                    JsonObject data=open(p);
                    if(relative.equals(Json.string(data,key,null))) {
                        originals.put(p.file(),data.toString());
                        data.addProperty(key,next);
                        atomic(p.file(),JSON.toJson(data));
                    }
                }
                Files.delete(from);
            }
            return next;
        } catch(IOException | FormzException e) {
            for(var entry:originals.entrySet()) try {atomic(entry.getKey(),entry.getValue());} catch(IOException ignored) {}
            if(copied) try {Files.deleteIfExists(to);} catch(IOException ignored) {}
            throw new FormzException("Asset operation failed: "+e.getMessage(),e);
        }
    }

    public static void validate(Kind kind, JsonObject o) throws FormzException {
        switch (kind) {
            case ITEM -> DefinitionParser.item(o);
            case BLOCK -> DefinitionParser.block(o);
            case FURNITURE -> DefinitionParser.furniture(o);
        }
    }

    private static void checkAssets(Path pack, JsonObject data) throws FormzException {
        String texture = Json.string(data, "texture", null);
        String model = Json.string(data, "model", null);
        if (texture != null) TextureInspector.inspect(SafePaths.resolve(pack, texture));
        if (model != null) ModelLoader.load(SafePaths.resolve(pack, model), pack);
        if (texture == null && model == null) throw new FormzException("A model or texture is required");
    }

    public void delete(Project project) throws FormzException {
        try { Files.delete(checked(project)); }
        catch (IOException e) { throw new FormzException("Cannot delete project", e); }
    }

    /** Writes in the destination directory so replacement stays on the same filesystem. */
    private static void atomic(Path file, String text) throws IOException {
        Path temp = Files.createTempFile(file.getParent(), ".studio-", ".tmp");
        try {
            Files.writeString(temp, text);
            try { Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
            catch (AtomicMoveNotSupportedException e) { Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING); }
        } finally { Files.deleteIfExists(temp); }
    }
}
