package dev.formz.core.pack;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.formz.core.FormzException;
import dev.formz.core.content.DefinitionParser;
import dev.formz.core.io.Json;

import java.util.ArrayList;
import java.util.List;

/** Contents of pack.json. */
public record PackMetadata(String id, String name, String author, String description, Version version,
                           String minecraft, Version formz, List<Dependency> dependencies) {
    public record Dependency(String id, Version minimum) {}

    public static PackMetadata parse(JsonObject o) throws FormzException {
        List<Dependency> dependencies = new ArrayList<>();
        for (JsonElement e : Json.array(o, "dependencies")) {
            if (!e.isJsonObject()) throw new FormzException("Each dependency must be an object");
            JsonObject d = e.getAsJsonObject();
            dependencies.add(new Dependency(DefinitionParser.requireId(Json.string(d, "id")),
                    Version.parse(Json.string(d, "min_version", "0"))));
        }
        return new PackMetadata(DefinitionParser.requireId(Json.string(o, "id")), Json.string(o, "name"),
                Json.string(o, "author"), Json.string(o, "description", ""),
                Version.parse(Json.string(o, "version")), Json.string(o, "minecraft"),
                Version.parse(Json.string(o, "formz")), List.copyOf(dependencies));
    }
}
