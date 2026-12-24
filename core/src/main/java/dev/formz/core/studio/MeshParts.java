package dev.formz.core.studio;

import dev.formz.core.model.Mesh;
import java.util.*;

/** Connected geometry groups used for viewport picking. Models retain their original data. */
public final class MeshParts {
    public record Part(int id,String name,double[] bounds) {}
    private record Vertex(long x,long y,long z) {
        Vertex(Mesh.Vertex v) {this(Math.round(v.x()*1e6),Math.round(v.y()*1e6),Math.round(v.z()*1e6));}
    }
    private final int[] triangleParts;
    private final List<Part> parts;
    public MeshParts(Mesh mesh) {
        int n=mesh.triangles().size();
        int[] parent=new int[n];
        Map<Vertex,Integer> vertices=new HashMap<>();
        for(int i=0;i<n;i++) {
            parent[i]=i;
            var t=mesh.triangles().get(i);
            for(var v:List.of(t.a(),t.b(),t.c())) {
                Integer previous=vertices.putIfAbsent(new Vertex(v),i);
                if(previous!=null) parent[find(parent,i)]=find(parent,previous);
            }
        }
        Map<Integer,Integer> ids=new LinkedHashMap<>();
        triangleParts=new int[n];
        List<double[]> bounds=new ArrayList<>();
        for(int i=0;i<n;i++) {
            int root=find(parent,i);
            int id=ids.computeIfAbsent(root,k->{bounds.add(new double[]{Double.POSITIVE_INFINITY,Double.POSITIVE_INFINITY,
                    Double.POSITIVE_INFINITY,Double.NEGATIVE_INFINITY,Double.NEGATIVE_INFINITY,Double.NEGATIVE_INFINITY});return bounds.size()-1;});
            triangleParts[i]=id;
            var t=mesh.triangles().get(i);double[] b=bounds.get(id);
            for(var v:List.of(t.a(),t.b(),t.c())) {
                double[] p={v.x(),v.y(),v.z()};
                for(int j=0;j<3;j++) {b[j]=Math.min(b[j],p[j]);b[j+3]=Math.max(b[j+3],p[j]);}
            }
        }
        var result=new ArrayList<Part>();
        for(int i=0;i<bounds.size();i++) result.add(new Part(i,"Part "+(i+1),bounds.get(i)));
        parts=List.copyOf(result);
    }
    private static int find(int[] p,int i) {
        while(p[i]!=i) {p[i]=p[p[i]];i=p[i];} return i;
    }
    public int[] triangleParts(){return triangleParts;}
    public List<Part> parts(){return parts;}
}
