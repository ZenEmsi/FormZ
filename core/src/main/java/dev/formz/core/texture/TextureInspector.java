package dev.formz.core.texture;

import dev.formz.core.FormzException;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Iterator;

/** Validates PNG and JPEG files from their headers, before anything decodes the pixels. */
public final class TextureInspector {
    public static final int MAX_SIZE = 4096;

    public record Info(String format, int width, int height) {}

    private TextureInspector() {}

    public static Info inspect(Path file) throws FormzException {
        if (!Files.isRegularFile(file)) throw new FormzException("Missing texture: " + file.getFileName());
        try (ImageInputStream in = ImageIO.createImageInputStream(file.toFile())) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
            if (!readers.hasNext()) throw new FormzException("Not a PNG or JPEG image: " + file.getFileName());
            ImageReader reader = readers.next();
            try {
                reader.setInput(in);
                String format = reader.getFormatName().toLowerCase();
                if (!format.equals("png") && !format.equals("jpeg")) {
                    throw new FormzException("Only PNG and JPEG are supported: " + file.getFileName());
                }
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width > MAX_SIZE || height > MAX_SIZE) {
                    throw new FormzException("Texture is larger than " + MAX_SIZE + " px: " + file.getFileName());
                }
                return new Info(format, width, height);
            } finally {
                reader.dispose();
            }
        } catch (IOException | RuntimeException e) {
            throw new FormzException("Broken texture " + file.getFileName() + ": " + e.getMessage(), e);
        }
    }
}
