package dev.formz.core.studio;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.formz.core.FormzException;
import dev.formz.core.content.DefinitionParser;
import dev.formz.core.io.Json;
import dev.formz.core.io.SafePaths;
import dev.formz.core.pack.FormzArchive;
import dev.formz.core.pack.PackLoader;
import dev.formz.core.pack.PackMetadata;
import dev.formz.core.texture.TextureInspector;

import java.io.IOException;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;

/** Pack management over the same directories read by PackLoader. */
public final class PackWorkspaceStore {
    public record Pack(PackMetadata metadata, Path folder, Instant modified) {
        public String id() { return metadata.id(); }
    }
    private final Path root;
    private final ProjectStore projects;
    public PackWorkspaceStore(Path root) {
        this.root=root.toAbsolutePath().normalize();
        projects=new ProjectStore(root);
    }
    public ProjectStore projects() { return projects; }

    public List<Pack> list() throws FormzException {
        if(!Files.isDirectory(root)) return List.of();
        var result=new ArrayList<Pack>();
        try(var dirs=Files.list(root)) {
            for(Path dir:dirs.filter(p->Files.isDirectory(p,LinkOption.NOFOLLOW_LINKS))
                    .filter(p->!p.getFileName().toString().startsWith(".")).sorted().toList()) {
                try {
                    Path file=SafePaths.resolve(dir,"pack.json");
                    if(!Files.isRegularFile(file)) continue;
                    var meta=PackMetadata.parse(Json.readObject(file));
                    Instant modified=Files.getLastModifiedTime(file).toInstant();
                    try(var walk=Files.walk(dir)) {
                        for(Path p:walk.filter(f->Files.isRegularFile(f,LinkOption.NOFOLLOW_LINKS)).toList()) {
                            var time=Files.getLastModifiedTime(p).toInstant();
                            if(time.isAfter(modified)) modified=time;
                        }
                    }
                    result.add(new Pack(meta,dir,modified));
                } catch(FormzException invalid) { /* Invalid folders are reported by the runtime loader. */ }
            }
        } catch(IOException e) { throw new FormzException("Cannot list packs",e); }
        result.sort(Comparator.comparing(p->p.metadata().name(),String.CASE_INSENSITIVE_ORDER));
        return List.copyOf(result);
    }
    public Pack get(String id) throws FormzException {
        var matches=list().stream().filter(p->p.id().equals(id)).toList();
        if(matches.size()!=1) throw new FormzException(matches.isEmpty()?"Pack not found":"Duplicate pack namespace: "+id);
        return matches.getFirst();
    }
    public static String suggestedId(String name) {
        String id=name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+","_").replaceAll("^_+|_+$","");
        return id.isEmpty()?"my_pack":id.substring(0,Math.min(60,id.length()));
    }
    public Pack create(String name,String id,String description,String author,String version,Path icon)
            throws FormzException {
        DefinitionParser.requireId(id);
        if(list().stream().anyMatch(p->p.id().equals(id))) throw new FormzException("Namespace already exists: "+id);
        var json=new JsonObject();
        json.addProperty("id",id); json.addProperty("name",name);
        json.addProperty("description",description); json.addProperty("author",author.isBlank()?"Unknown":author);
        json.addProperty("version",version); json.addProperty("minecraft",PackLoader.MINECRAFT_VERSION);
        json.addProperty("formz",PackLoader.FORMZ_VERSION.toString()); json.add("dependencies",new JsonArray());
        PackMetadata.parse(json);
        Path target=SafePaths.resolve(root,id), staging=null;
        try {
            Files.createDirectories(root);
            if(Files.exists(target,LinkOption.NOFOLLOW_LINKS)) throw new FormzException("Pack folder already exists");
            staging=Files.createTempDirectory(root,".create-");
            write(staging.resolve("pack.json"),json);
            if(icon!=null) copyIcon(icon,staging);
            Files.move(staging,target);
            staging=null;
        } catch(IOException e) { throw new FormzException("Cannot create pack",e); }
        finally { if(staging!=null) cleanup(staging); }
        return get(id);
    }
    public void settings(String id,String name,String description,String author,String version,Path icon)
            throws FormzException {
        Pack p=get(id);
        Path file=SafePaths.resolve(p.folder(),"pack.json");
        JsonObject json=Json.readObject(file);
        json.addProperty("name",name); json.addProperty("description",description);
        json.addProperty("author",author.isBlank()?"Unknown":author); json.addProperty("version",version);
        PackMetadata.parse(json);
        try {
            if(icon!=null) copyIcon(icon,p.folder());
            write(file,json);
        } catch(IOException e) { throw new FormzException("Cannot save pack settings",e); }
    }
    private static void copyIcon(Path icon,Path folder) throws FormzException,IOException {
        TextureInspector.inspect(icon);
        if(Files.size(icon)>32L*1024*1024) throw new FormzException("Icon exceeds 32 MB");
        Path dest=SafePaths.resolve(folder,"pack.png");
        if(!Files.exists(dest) || !Files.isSameFile(icon,dest))
            Files.copy(icon,dest,StandardCopyOption.REPLACE_EXISTING);
    }
    private static void write(Path file,JsonObject json) throws IOException {
        Path temp=Files.createTempFile(file.getParent(),".pack-",".tmp");
        try {
            Files.writeString(temp,new GsonBuilder().setPrettyPrinting().create().toJson(json));
            try { Files.move(temp,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING); }
            catch(AtomicMoveNotSupportedException e) { Files.move(temp,file,StandardCopyOption.REPLACE_EXISTING); }
        } finally { Files.deleteIfExists(temp); }
    }
    private static void cleanup(Path dir) {
        try(var walk=Files.walk(dir)) {
            for(Path p:walk.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(p);
        } catch(IOException ignored) {}
    }
    public List<ProjectStore.Project> content(String id) throws FormzException {
        get(id);
        return projects.list().stream().filter(p->p.namespace().equals(id)).toList();
    }
    public List<String> validate(String id) throws FormzException {
        Pack p=get(id);
        var errors=new ArrayList<String>(); var warnings=new ArrayList<String>();
        new PackLoader().read(p.folder(),errors,warnings);
        for(var d:p.metadata().dependencies()) {
            try {
                if(get(d.id()).metadata().version().compareTo(d.minimum())<0)
                    errors.add("Dependency "+d.id()+" needs "+d.minimum());
            } catch(FormzException e) { errors.add("Missing dependency: "+d.id()); }
        }
        return List.copyOf(errors);
    }
    public void export(String id,Path target) throws FormzException {
        var errors=validate(id);
        if(!errors.isEmpty()) throw new FormzException("Cannot export: "+errors.getFirst());
        FormzArchive.export(get(id).folder(),target);
    }
    public void save(String id) throws FormzException {
        Path file=SafePaths.resolve(get(id).folder(),"pack.json");
        JsonObject data=Json.readObject(file);
        PackMetadata.parse(data);
        try {write(file,data);} catch(IOException e) {throw new FormzException("Cannot save pack",e);}
    }
    public Pack install(Path archive) throws FormzException {
        // Install into a temporary parent first so namespace conflicts are checked
        // against metadata IDs even when existing folder names differ.
        Path staging=null;
        try {
            Files.createDirectories(root);
            staging=Files.createTempDirectory(root,".workspace-import-");
            Path imported=FormzArchive.install(archive,staging);
            String id=PackMetadata.parse(Json.readObject(imported.resolve("pack.json"))).id();
            if(list().stream().anyMatch(p->p.id().equals(id))) throw new FormzException("Namespace already exists: "+id);
            Path target=SafePaths.resolve(root,id);
            if(Files.exists(target,LinkOption.NOFOLLOW_LINKS)) throw new FormzException("Pack folder already exists");
            Files.move(imported,target);
            return get(id);
        } catch(IOException e) { throw new FormzException("Cannot import pack",e); }
        finally { if(staging!=null) cleanup(staging); }
    }
    public Pack openFolder(Path source) throws FormzException {
        Path staging=null;
        try {
            Path folder=source.toRealPath();
            String id=PackMetadata.parse(Json.readObject(SafePaths.resolve(folder,"pack.json"))).id();
            var existing=list().stream().filter(p->p.id().equals(id)).toList();
            if(existing.size()==1 && existing.getFirst().folder().toRealPath().equals(folder)) return existing.getFirst();
            if(!existing.isEmpty()) throw new FormzException("Namespace already exists: "+id);
            Files.createDirectories(root);
            if(root.toRealPath().startsWith(folder)) throw new FormzException("Choose a pack folder outside the workspace root");
            Path target=SafePaths.resolve(root,id);
            if(Files.exists(target,LinkOption.NOFOLLOW_LINKS)) throw new FormzException("Pack folder already exists");
            staging=Files.createTempDirectory(root,".open-");
            long total=0; int count=0;
            try(var walk=Files.walk(folder)) {
                for(Path p:walk.toList()) {
                    if(Files.isSymbolicLink(p)) throw new FormzException("Pack contains a symbolic link");
                    if(p.equals(folder)) continue;
                    String rel=folder.relativize(p).toString().replace('\\','/');
                    Path dest=SafePaths.resolve(staging,rel);
                    if(Files.isDirectory(p)) Files.createDirectories(dest);
                    else if(Files.isRegularFile(p)) {
                        long size=Files.size(p); total+=size;
                        if(++count>4096 || size>32L*1024*1024 || total>256L*1024*1024)
                            throw new FormzException("Pack exceeds import limits");
                        Files.createDirectories(dest.getParent()); Files.copy(p,dest);
                    }
                }
            }
            Files.move(staging,target); staging=null;
            return get(id);
        } catch(IOException e) { throw new FormzException("Cannot open pack folder",e); }
        finally { if(staging!=null) cleanup(staging); }
    }
    public List<String> recent() {
        try {
            Path file=root.resolve(".studio-recents.json");
            if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)) return List.of();
            return Json.array(Json.readObject(file),"packs").asList().stream().map(e->e.getAsString()).toList();
        } catch(Exception e) { return List.of(); }
    }
    public void opened(String id) throws FormzException {
        get(id);
        var ids=new LinkedHashSet<String>(); ids.add(id); ids.addAll(recent());
        var arr=new JsonArray(); ids.stream().limit(8).forEach(arr::add);
        var json=new JsonObject(); json.add("packs",arr);
        try { write(root.resolve(".studio-recents.json"),json); }
        catch(IOException e) { throw new FormzException("Cannot remember recent pack",e); }
    }
}
