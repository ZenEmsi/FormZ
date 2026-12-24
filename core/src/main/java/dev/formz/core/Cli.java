package dev.formz.core;

import dev.formz.core.pack.FormzArchive;
import dev.formz.core.pack.PackLoader;

import java.nio.file.Path;

/** Lets pack authors check and package packs without Minecraft. */
public final class Cli {
    private Cli() {}

    public static void main(String[] args) {
        try {
            if (args.length == 2 && args[0].equals("validate")) {
                PackLoader.Result result = new PackLoader().load(Path.of(args[1]));
                result.packs().forEach(p -> System.out.println(
                        "OK " + p.metadata().id() + " " + p.metadata().version() + " (" + p.content().size() + " entries)"));
                result.warnings().forEach(w -> System.out.println("WARNING " + w));
                result.errors().forEach(e -> System.out.println("ERROR " + e));
                if (!result.errors().isEmpty()) System.exit(1);
            } else if (args.length == 3 && args[0].equals("export")) {
                FormzArchive.export(Path.of(args[1]), Path.of(args[2]));
            } else if (args.length == 3 && args[0].equals("import")) {
                System.out.println("Installed " + FormzArchive.install(Path.of(args[1]), Path.of(args[2])));
            } else {
                System.out.println("""
                        validate <packDirectory>
                        export <packFolder> <file.formz>
                        import <file.formz> <packDirectory>""");
                System.exit(2);
            }
        } catch (FormzException e) {
            System.out.println("ERROR " + e.getMessage());
            System.exit(1);
        }
    }
}
