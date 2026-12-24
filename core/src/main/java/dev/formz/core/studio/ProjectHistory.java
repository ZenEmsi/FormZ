package dev.formz.core.studio;

import com.google.gson.JsonObject;
import java.util.ArrayDeque;
import java.util.Deque;

/** Bounded snapshots, isolated from callers' mutable JSON objects. */
public final class ProjectHistory {
    private final Deque<JsonObject> undo = new ArrayDeque<>();
    private final Deque<JsonObject> redo = new ArrayDeque<>();
    private JsonObject current;
    private JsonObject saved;
    private JsonObject gesture;

    public ProjectHistory(JsonObject initial) { current = initial.deepCopy(); saved = initial.deepCopy(); }
    public JsonObject current() { return current.deepCopy(); }
    public boolean dirty() { return !current.equals(saved); }
    public boolean canUndo() { return !undo.isEmpty(); }
    public boolean canRedo() { return !redo.isEmpty(); }
    public void markSaved() { saved = current.deepCopy(); }
    public void replace(JsonObject next) {
        if (current.equals(next)) return;
        undo.push(current);
        if (undo.size() > 100) undo.removeLast();
        current = next.deepCopy();
        redo.clear();
    }
    /** Coalesce a drag into one undo step. */
    public void beginGesture() { if(gesture==null) gesture=current.deepCopy(); }
    public void updateGesture(JsonObject next) {
        if(gesture==null) throw new IllegalStateException("No active gesture");
        current=next.deepCopy();
    }
    public void endGesture() {
        if(gesture==null) return;
        if(!gesture.equals(current)) {
            undo.push(gesture);
            if(undo.size()>100) undo.removeLast();
            redo.clear();
        }
        gesture=null;
    }
    public void undo() { if (canUndo()) { redo.push(current); current = undo.pop(); } }
    public void redo() { if (canRedo()) { undo.push(current); current = redo.pop(); } }
}
