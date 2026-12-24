package dev.formz.core.content;

/** A named local box. Rotation is yaw about the box centre, in degrees. */
public record HitboxConfig(String id, Kind kind, Box box, double rotation,
                           double offsetX, double offsetY, double offsetZ, boolean enabled) {
    public enum Kind { COLLISION, INTERACTION, SELECTION, CUSTOM }
    /** Minecraft voxel shapes are axis aligned, so rotated boxes use their enclosing bounds. */
    public Box bounds() {
        double a=Math.toRadians(rotation), c=Math.abs(Math.cos(a)), s=Math.abs(Math.sin(a));
        double x=(box.minX()+box.maxX())/2+offsetX, z=(box.minZ()+box.maxZ())/2+offsetZ;
        double dx=(box.maxX()-box.minX())/2, dz=(box.maxZ()-box.minZ())/2;
        double ex=c*dx+s*dz, ez=s*dx+c*dz;
        return new Box(x-ex,box.minY()+offsetY,z-ez,x+ex,box.maxY()+offsetY,z+ez);
    }
}
