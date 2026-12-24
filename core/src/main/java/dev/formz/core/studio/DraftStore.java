package dev.formz.core.studio;

import com.google.gson.JsonObject;
import dev.formz.core.FormzException;
import dev.formz.core.io.Json;
import java.io.IOException;
import java.nio.file.*;

/** A single recovery journal for the active editor. PackLoader ignores this file. */
public final class DraftStore {
    private final Path file;
    public DraftStore(Path packDirectory) { file=packDirectory.resolve(".studio-draft.json"); }
    public boolean exists() { return Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS); }
    public JsonObject read() throws FormzException {
        if (!exists()) throw new FormzException("No recovery draft");
        JsonObject draft=Json.readObject(file);
        if (Json.integer(draft,"version",0,0,1000)!=1) throw new FormzException("Unsupported draft version");
        return draft;
    }
    public void write(String namespace, ProjectStore.Kind kind, String originalKey, JsonObject definition)
            throws FormzException {
        JsonObject draft=new JsonObject();
        draft.addProperty("version",1); draft.addProperty("namespace",namespace);
        draft.addProperty("kind",kind.name()); draft.addProperty("original",originalKey);
        draft.add("definition",definition.deepCopy());
        Path temp=null;
        try {
            Files.createDirectories(file.getParent());
            temp=Files.createTempFile(file.getParent(),".studio-draft-",".tmp");
            Files.writeString(temp,draft.toString());
            try { Files.move(temp,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING); }
            catch(AtomicMoveNotSupportedException e) { Files.move(temp,file,StandardCopyOption.REPLACE_EXISTING); }
        } catch(IOException e) { throw new FormzException("Recovery journal could not be saved",e); }
        finally { if(temp!=null) try { Files.deleteIfExists(temp); } catch(IOException ignored) {} }
    }
    public void clear() throws FormzException {
        try { Files.deleteIfExists(file); }
        catch(IOException e) { throw new FormzException("Cannot clear recovery journal",e); }
    }
}
