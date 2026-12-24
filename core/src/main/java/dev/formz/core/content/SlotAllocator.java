package dev.formz.core.content;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.formz.core.FormzException;
import dev.formz.core.io.Json;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;

/**
 * Minecraft cannot register blocks while running, so content added later borrows one of a fixed set
 * of spare blocks. An assignment is permanent: worlds keep referring to the spare block by number.
 */
public final class SlotAllocator {
    private final Path file;
    private final int capacity;
    private final List<String> slots = new ArrayList<>();

    private final String prefix;

    public SlotAllocator(Path file, int capacity) throws FormzException {
        this(file, capacity, "slot_");
    }

    /** Blocks and items need different prefixes: a block's item form shares the item registry. */
    public SlotAllocator(Path file, int capacity, String prefix) throws FormzException {
        this.prefix = prefix;
        this.file = file;
        this.capacity = capacity;
        if (!Files.exists(file)) return;
        for (JsonElement e : Json.array(Json.readObject(file), "slots")) {
            if (!e.isJsonPrimitive()) throw new FormzException(file.getFileName() + " is damaged");
            slots.add(e.getAsString());
        }
    }

    public String slotName(int index) {
        return prefix + String.format("%03d", index);
    }

    /** The registry path that shows this content: its spare slot if it has one, else its own name. */
    public String registryPath(String name) {
        int index = slots.indexOf(name);
        return index < 0 ? name : slotName(index);
    }

    public boolean hasSlot(String name) {
        return slots.contains(name);
    }

    /**
     * Gives a slot to every name that is neither registered under its own name nor already in a slot.
     * Returns the names that did not fit.
     */
    public List<String> assign(Collection<String> names, Set<String> registered) throws FormzException {
        List<String> rejected = new ArrayList<>();
        boolean changed = false;
        for (String name : names) {
            if (registered.contains(name) || slots.contains(name)) continue;
            if (slots.size() >= capacity) {
                rejected.add(name);
            } else {
                slots.add(name);
                changed = true;
            }
        }
        if (changed) save();
        return rejected;
    }

    private void save() throws FormzException {
        JsonArray array = new JsonArray();
        slots.forEach(array::add);
        JsonObject out = new JsonObject();
        out.add("slots", array);
        try {
            Files.writeString(file, out.toString());
        } catch (IOException e) {
            throw new FormzException("Cannot save " + file.getFileName() + ": " + e.getMessage(), e);
        }
    }
}
