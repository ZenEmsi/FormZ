package dev.formz.core.studio;

import dev.formz.core.content.StructureSize;
import dev.formz.core.model.Mesh;
import java.awt.image.BufferedImage;
import java.util.Arrays;

/** Orthographic, depth-tested textured preview. Coordinates use the model's block units. */
public final class PreviewRenderer {
    public record Camera(double yaw,double pitch,double zoom,double panX,double panY) {}
    public record Point(double x,double y,double depth) {}
    public record Position(double x,double y,double z) {}
    public record View(int width,int height,double cx,double cy,double cz,double scale,Camera camera,
                       double cosYaw,double sinYaw,double cosPitch,double sinPitch) {
        public View(int width,int height,double cx,double cy,double cz,double scale,Camera camera) {
            this(width,height,cx,cy,cz,scale,camera,Math.cos(Math.toRadians(camera.yaw)),Math.sin(Math.toRadians(camera.yaw)),
                    Math.cos(Math.toRadians(camera.pitch)),Math.sin(Math.toRadians(camera.pitch)));
        }
        public Point project(double x,double y,double z) {
            x-=cx; y-=cy; z-=cz;
            double u=x*cosYaw-z*sinYaw, v=x*sinYaw+z*cosYaw;
            return new Point(width*.5+camera.panX+u*scale,
                    height*.5+camera.panY-(y*cosPitch-v*sinPitch)*scale,
                    y*sinPitch+v*cosPitch);
        }
        /** Intersects the camera ray with a horizontal plane at worldY. */
        public Position onPlane(double screenX,double screenY,double worldY) {
            double a=Math.toRadians(camera.yaw), b=Math.toRadians(camera.pitch);
            double sin=Math.sin(b);
            if(Math.abs(sin)<.08) sin=Math.copySign(.08,sin==0?1:sin);
            double u=(screenX-width*.5-camera.panX)/scale;
            double w=-(screenY-height*.5-camera.panY)/scale;
            double y=worldY-cy, v=(y*Math.cos(b)-w)/sin;
            return new Position(cx+u*Math.cos(a)+v*Math.sin(a),worldY,cz-u*Math.sin(a)+v*Math.cos(a));
        }
    }
    public static View view(int width,int height,double[] bounds,Camera camera) {
        double dx=Math.max(0,bounds[3]-bounds[0]),dy=Math.max(0,bounds[4]-bounds[1]),dz=Math.max(0,bounds[5]-bounds[2]);
        double a=Math.toRadians(camera.yaw),b=Math.toRadians(camera.pitch);
        double projectedWidth=Math.abs(Math.cos(a))*dx+Math.abs(Math.sin(a))*dz;
        double projectedHeight=Math.abs(Math.cos(b))*dy+Math.abs(Math.sin(b))*(Math.abs(Math.sin(a))*dx+Math.abs(Math.cos(a))*dz);
        double scale=Math.min(width*.80/Math.max(1e-6,projectedWidth),height*.80/Math.max(1e-6,projectedHeight));
        return new View(width,height,(bounds[0]+bounds[3])/2,(bounds[1]+bounds[4])/2,(bounds[2]+bounds[5])/2,
                scale*camera.zoom,camera);
    }
    private final int width,height;
    private final int[] pixels;
    private final double[] depth;
    private final int[] partIds;
    public PreviewRenderer(int width,int height) {
        this.width=width; this.height=height; pixels=new int[width*height]; depth=new double[width*height];
        partIds=new int[width*height];
    }
    public int[] pixels() { return pixels; }
    public int pick(int x,int y) {return x<0 || y<0 || x>=width || y>=height?-1:partIds[y*width+x];}
    public void render(View view,Mesh mesh,BufferedImage texture,StructureSize size) {
        render(view,mesh,texture,size,null,-1);
    }
    public void render(View view,Mesh mesh,BufferedImage texture,StructureSize size,MeshParts parts,int selected) {
        render(view,mesh,texture,size,parts==null?null:parts.triangleParts(),selected,false);
    }
    /** Render with explicit element IDs when the source model has its own outliner. */
    public void render(View view,Mesh mesh,BufferedImage texture,StructureSize size,int[] ids,int selected,boolean grid) {
        Arrays.fill(pixels,0); Arrays.fill(depth,Double.NEGATIVE_INFINITY);
        if(grid) backdrop(view);
        Arrays.fill(partIds,-1);
        int count=mesh.triangles().size();
        if(count==0) return;
        // Sampling individual triangles leaves holes in otherwise solid models.
        for(var cell:size.cells(0)) for(int i=0;i<count;i++)
            triangle(view,mesh.triangles().get(i),cell.x(),cell.y(),cell.z(),texture,
                    ids==null?0:ids[i],selected);
        if(selected>=0) outline(selected);
    }
    private void outline(int selected) {
        for(int y=0;y<height;y++)for(int x=0;x<width;x++) {
            int i=y*width+x;
            if(partIds[i]==selected && (x==0 || y==0 || x==width-1 || y==height-1
                    || partIds[i-1]!=selected || partIds[i+1]!=selected
                    || partIds[i-width]!=selected || partIds[i+width]!=selected)) pixels[i]=0xFFFFD474;
        }
    }
    private void backdrop(View view) {
        for(int y=0;y<height;y++) for(int x=0;x<width;x++)
            pixels[y*width+x]=((x/16+y/16)&1)==0?0xFF191D22:0xFF1B2025;
        double step=view.scale()>120?1.0/16:view.scale()>42?.25:1;
        double cx=Math.floor(view.cx()/step)*step,cz=Math.floor(view.cz()/step)*step;
        int radius=32;
        for(int i=-radius;i<=radius;i++) {
            double x=cx+i*step,z=cz+i*step,loX=cx-radius*step,hiX=cx+radius*step;
            double loZ=cz-radius*step,hiZ=cz+radius*step;
            int col=i%4==0?0xFF353D46:0xFF282F37;
            gridLine(view.project(x,0,loZ),view.project(x,0,hiZ),Math.abs(x)<1e-8?0xFF477AC0:col);
            gridLine(view.project(loX,0,z),view.project(hiX,0,z),Math.abs(z)<1e-8?0xFFB95858:col);
        }
    }
    private void gridLine(Point a,Point b,int color) {
        double dx=b.x-a.x,dy=b.y-a.y;
        double lo=0,hi=1;
        double[] p={-dx,dx,-dy,dy},q={a.x,width-1-a.x,a.y,height-1-a.y};
        for(int i=0;i<4;i++) {
            if(Math.abs(p[i])<1e-9) {if(q[i]<0)return;continue;}
            double t=q[i]/p[i];if(p[i]<0)lo=Math.max(lo,t);else hi=Math.min(hi,t);
            if(lo>hi)return;
        }
        double x=a.x+lo*dx,y=a.y+lo*dy,ex=a.x+hi*dx,ey=a.y+hi*dy;
        int n=Math.max(1,(int)Math.ceil(Math.max(Math.abs(ex-x),Math.abs(ey-y))));
        for(int i=0;i<=n;i++) {
            int px=(int)Math.round(x+(ex-x)*i/n),py=(int)Math.round(y+(ey-y)*i/n);
            if(px>=0 && px<width && py>=0 && py<height)pixels[py*width+px]=color;
        }
    }
    private static double edge(Point a,Point b,double x,double y) {
        return (x-a.x)*(b.y-a.y)-(y-a.y)*(b.x-a.x);
    }
    private void triangle(View view,Mesh.Triangle t,double ox,double oy,double oz,BufferedImage texture,int part,int selected) {
        var va=t.a(); var vb=t.b(); var vc=t.c();
        Point a=view.project(va.x()+ox,va.y()+oy,va.z()+oz);
        Point b=view.project(vb.x()+ox,vb.y()+oy,vb.z()+oz);
        Point c=view.project(vc.x()+ox,vc.y()+oy,vc.z()+oz);
        double area=edge(a,b,c.x,c.y);
        if(Math.abs(area)<1e-8) return;
        int minX=Math.max(0,(int)Math.floor(Math.min(a.x,Math.min(b.x,c.x))));
        int maxX=Math.min(width-1,(int)Math.ceil(Math.max(a.x,Math.max(b.x,c.x))));
        int minY=Math.max(0,(int)Math.floor(Math.min(a.y,Math.min(b.y,c.y))));
        int maxY=Math.min(height-1,(int)Math.ceil(Math.max(a.y,Math.max(b.y,c.y))));
        double ux=vb.x()-va.x(),uy=vb.y()-va.y(),uz=vb.z()-va.z();
        double vx=vc.x()-va.x(),vy=vc.y()-va.y(),vz=vc.z()-va.z();
        double nx=uy*vz-uz*vy,ny=uz*vx-ux*vz,nz=ux*vy-uy*vx;
        double norm=Math.sqrt(nx*nx+ny*ny+nz*nz);
        double light=norm<1e-9?.8:.58+.42*Math.max(0,(nx*.35+ny*.85+nz*.4)/norm);
        light=Math.min(1,light);
        for(int y=minY;y<=maxY;y++) for(int x=minX;x<=maxX;x++) {
            double px=x+.5,py=y+.5;
            double wa=edge(b,c,px,py)/area, wb=edge(c,a,px,py)/area, wc=1-wa-wb;
            if(wa< -1e-7 || wb< -1e-7 || wc< -1e-7) continue;
            double z=wa*a.depth+wb*b.depth+wc*c.depth;
            int index=y*width+x;
            if(z<depth[index]) continue;
            int color=0xFFB6C4CB;
            if(texture!=null) {
                double u=wa*va.u()+wb*vb.u()+wc*vc.u(), v=wa*va.v()+wb*vb.v()+wc*vc.v();
                int tx=Math.max(0,Math.min(texture.getWidth()-1,(int)(u*texture.getWidth())));
                int ty=Math.max(0,Math.min(texture.getHeight()-1,(int)(v*texture.getHeight())));
                color=texture.getRGB(tx,ty);
                if((color>>>24)<128) continue;
            }
            int r=(int)(((color>>16)&255)*light),g=(int)(((color>>8)&255)*light),bl=(int)((color&255)*light);
            if(part==selected && selected>=0) {
                r=(r*4+255)/5;g=(g*4+210)/5;bl=bl*4/5;
            }
            pixels[index]=0xFF000000|(r<<16)|(g<<8)|bl; depth[index]=z;partIds[index]=part;
        }
    }
    /** A texture-only block is a cube; an item uses a thin, double-sided sprite. */
    public static Mesh cube(boolean item) {
        double z0=item?.47:0,z1=item?.53:1;
        double[][][] faces={
            {{0,0,z0},{1,0,z0},{1,1,z0},{0,1,z0}},
            {{1,0,z1},{0,0,z1},{0,1,z1},{1,1,z1}},
            {{0,0,z1},{0,0,z0},{0,1,z0},{0,1,z1}},
            {{1,0,z0},{1,0,z1},{1,1,z1},{1,1,z0}},
            {{0,1,z0},{1,1,z0},{1,1,z1},{0,1,z1}},
            {{0,0,z1},{1,0,z1},{1,0,z0},{0,0,z0}}
        };
        var triangles=new java.util.ArrayList<Mesh.Triangle>();
        for(var face:faces) {
            var a=new Mesh.Vertex(face[0][0],face[0][1],face[0][2],0,1);
            var b=new Mesh.Vertex(face[1][0],face[1][1],face[1][2],1,1);
            var c=new Mesh.Vertex(face[2][0],face[2][1],face[2][2],1,0);
            var d=new Mesh.Vertex(face[3][0],face[3][1],face[3][2],0,0);
            triangles.add(new Mesh.Triangle(a,b,c,"")); triangles.add(new Mesh.Triangle(a,c,d,""));
        }
        return new Mesh(triangles,java.util.List.of());
    }
}
