package dev.formz.fabric.client;

import com.google.gson.JsonObject;
import dev.formz.core.FormzException;
import dev.formz.core.content.StructureSize;
import dev.formz.core.io.Json;
import dev.formz.core.studio.PreviewRenderer;
import dev.formz.core.studio.ShapeDocument;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Shape overlays for inspecting model edits against the runtime definition. */
final class ShapeGuides {
    private ShapeGuides() {}
    private static void edge(GuiGraphicsExtractor g,PreviewRenderer.View view,int x,int y,
                             double[] a,double[] b,int color) {
        var p=view.project(a[0],a[1],a[2]);var q=view.project(b[0],b[1],b[2]);
        int n=Math.min(1024,Math.max(1,(int)Math.ceil(Math.max(Math.abs(q.x()-p.x()),Math.abs(q.y()-p.y()))/2)));
        for(int i=0;i<=n;i++) {
            int sx=x+(int)Math.round(p.x()+(q.x()-p.x())*i/n),sy=y+(int)Math.round(p.y()+(q.y()-p.y())*i/n);
            g.fill(sx,sy,sx+2,sy+2,color);
        }
    }
    private static void box(GuiGraphicsExtractor g,PreviewRenderer.View view,int x,int y,double[] t,double angle,int color) {
        double c=Math.cos(Math.toRadians(angle)),s=Math.sin(Math.toRadians(angle));
        double[][] corners=new double[8][3];
        for(int i=0;i<8;i++) {
            double dx=((i&1)==0?-.5:.5)*t[3],dz=((i&4)==0?-.5:.5)*t[5];
            corners[i]=new double[]{t[0]+t[3]/2+dx*c+dz*s,t[1]+((i&2)==0?0:t[4]),t[2]+t[5]/2-dx*s+dz*c};
        }
        for(int i=0;i<8;i++)for(int bit:new int[]{1,2,4})if((i&bit)==0)
            edge(g,view,x,y,corners[i],corners[i|bit],color);
    }
    static void draw(GuiGraphicsExtractor g,PreviewRenderer.View view,int x,int y,JsonObject root,StructureSize size) {
        if(view==null)return;
        try {
            var cells=size.cells(0);
            for(var e:root.getAsJsonArray("hitboxes")) {
                var b=e.getAsJsonObject();if(b.has("enabled") && !b.get("enabled").getAsBoolean())continue;
                double[] t=ShapeDocument.boxTransform(b);
                int color=switch(b.get("type").getAsString()) {
                    case "COLLISION"->0xFF70B9F0;case "SELECTION"->0xFFFFAD68;
                    case "INTERACTION"->0xFF6BCB9A;default->0xFFBB91F0;
                };
                int count=0;for(var cell:cells) {
                    if(count++>=64)break;
                    box(g,view,x,y,new double[]{t[0]+cell.x(),t[1]+cell.y(),t[2]+cell.z(),t[3],t[4],t[5]},t[6],color);
                }
            }
            var sitting=root.getAsJsonObject("sitting");
            if(sitting.has("enabled") && sitting.get("enabled").getAsBoolean())
                for(var e:sitting.getAsJsonArray("points")) {
                    var p=e.getAsJsonObject();if(p.has("enabled") && !p.get("enabled").getAsBoolean())continue;
                    double[] v=Json.vector(p.get("position"),3,"position");
                    box(g,view,x,y,new double[]{v[0]-.09,v[1]-.04,v[2]-.09,.18,.08,.18},0,0xFFEA82C8);
                    if(p.has("interaction_box")) {
                        double[] b=Json.vector(p.get("interaction_box"),6,"interaction_box");
                        box(g,view,x,y,new double[]{b[0],b[1],b[2],b[3]-b[0],b[4]-b[1],b[5]-b[2]},0,0xFFAA8555);
                    }
                }
        } catch(FormzException | RuntimeException ignored) {}
    }
}
