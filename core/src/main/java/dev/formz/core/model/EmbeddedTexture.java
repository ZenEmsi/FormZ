package dev.formz.core.model;

import com.google.gson.JsonObject;
import dev.formz.core.FormzException;
import dev.formz.core.io.Json;
import dev.formz.core.texture.TextureInspector;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Base64;

/** Reads the first embedded Blockbench texture without following external paths. */
public final class EmbeddedTexture {
    private EmbeddedTexture() {}
    public static BufferedImage read(JsonObject root) throws FormzException {
        for(var entry:Json.array(root,"textures")) {
            if(!entry.isJsonObject())continue;
            String source=Json.string(entry.getAsJsonObject(),"source","");
            if(!source.startsWith("data:image/"))continue;
            int comma=source.indexOf(',');
            if(comma<0 || !source.substring(0,comma).endsWith(";base64"))throw new FormzException("Invalid embedded texture");
            try {
                byte[] bytes=Base64.getDecoder().decode(source.substring(comma+1));
                try(var in=ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
                    var readers=ImageIO.getImageReaders(in);
                    if(!readers.hasNext())throw new FormzException("Unsupported embedded texture");
                    var reader=readers.next();
                    try {
                        reader.setInput(in);
                        if(reader.getWidth(0)>TextureInspector.MAX_SIZE || reader.getHeight(0)>TextureInspector.MAX_SIZE)
                            throw new FormzException("Embedded texture exceeds size limit");
                        return reader.read(0);
                    } finally {reader.dispose();}
                }
            } catch(IOException | IllegalArgumentException e) {throw new FormzException("Invalid embedded texture",e);}
        }
        return null;
    }
}
