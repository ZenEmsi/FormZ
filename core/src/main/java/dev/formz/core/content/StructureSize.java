package dev.formz.core.content;

import java.util.ArrayList;
import java.util.List;

/** A rectangular structure anchored at its north-west bottom cell. */
public record StructureSize(int width, int height, int depth) {
    public static final StructureSize SINGLE = new StructureSize(1,1,1);
    /**
     * How far, in blocks, collision may reach past the footprint sideways so it can follow a model
     * that does. Minecraft only looks one block beyond a shape's own cell.
     */
    public static final double OVERHANG = 1;
    public record Cell(int x, int y, int z) {}
    public StructureSize {
        if (width<1 || width>6 || height<1 || height>6 || depth<1 || depth>6)
            throw new IllegalArgumentException("Structure dimensions must be between 1 and 6");
    }
    public boolean multi() { return width!=1 || height!=1 || depth!=1; }
    public List<Cell> cells(int turns) {
        List<Cell> cells=new ArrayList<>(width*height*depth);
        for(int y=0;y<height;y++) for(int z=0;z<depth;z++) for(int x=0;x<width;x++) {
            int rx=x, rz=z;
            for(int i=0;i<Math.floorMod(turns,4);i++) { int old=rx; rx=-rz; rz=old; }
            cells.add(new Cell(rx,y,rz));
        }
        return List.copyOf(cells);
    }
}
