package dev.formz.fabric.client;

import java.nio.file.Path;
import javax.swing.JFileChooser;

/** Desktop file selection for local Studio projects. */
final class StudioFiles {
    private StudioFiles() {}
    static Path chooseFolder() {
        try {
            JFileChooser chooser=new JFileChooser();
            chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
            return chooser.showOpenDialog(null)==JFileChooser.APPROVE_OPTION?chooser.getSelectedFile().toPath():null;
        } catch(RuntimeException e) {return null;}
    }
    static Path choose(boolean save, String suggested) {
        try {
            JFileChooser chooser = new JFileChooser();
            if (suggested != null) chooser.setSelectedFile(new java.io.File(suggested));
            int result = save ? chooser.showSaveDialog(null) : chooser.showOpenDialog(null);
            return result == JFileChooser.APPROVE_OPTION ? chooser.getSelectedFile().toPath() : null;
        } catch (RuntimeException e) { return null; }
    }
}
