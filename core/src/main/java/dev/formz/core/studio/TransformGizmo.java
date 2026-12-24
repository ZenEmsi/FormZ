package dev.formz.core.studio;

/** Screen-space handles projected from world axes. Dragging follows the displayed axis. */
public final class TransformGizmo {
    private final PreviewRenderer.View view;
    private final double[] center;
    private final double radius;
    public TransformGizmo(PreviewRenderer.View view,double x,double y,double z,double pixels) {
        this.view=view;center=new double[]{x,y,z};radius=pixels/Math.max(1e-6,view.scale());
    }
    public PreviewRenderer.Point center(){return view.project(center[0],center[1],center[2]);}
    private PreviewRenderer.Point point(int a,double av,int b,double bv) {
        double[] p=center.clone();p[a]+=av;p[b]+=bv;return view.project(p[0],p[1],p[2]);
    }
    public PreviewRenderer.Point axis(int axis) {return point(axis,radius,axis,0);}
    public PreviewRenderer.Point ring(int axis,double angle) {
        return point((axis+1)%3,radius*Math.cos(angle),(axis+2)%3,radius*Math.sin(angle));
    }
    private static double distance(double x,double y,PreviewRenderer.Point a,PreviewRenderer.Point b) {
        double dx=b.x()-a.x(),dy=b.y()-a.y(),l=dx*dx+dy*dy;
        double t=l<1e-9?0:Math.max(0,Math.min(1,((x-a.x())*dx+(y-a.y())*dy)/l));
        return Math.hypot(x-a.x()-t*dx,y-a.y()-t*dy);
    }
    public int pick(double x,double y,boolean rings,double tolerance) {
        int best=-1;double d=tolerance;
        for(int a=0;a<3;a++) {
            if(rings) {
                var prev=ring(a,0);
                for(int i=1;i<=64;i++) {var next=ring(a,i*Math.PI/32);double n=distance(x,y,prev,next);
                    if(n<d){d=n;best=a;}prev=next;}
            } else {
                var start=center();var end=axis(a);
                var inset=new PreviewRenderer.Point(start.x()+(end.x()-start.x())*.22,start.y()+(end.y()-start.y())*.22,0);
                double n=distance(x,y,inset,end);if(n<d){d=n;best=a;}
            }
        }
        return best;
    }
    public boolean pickRing(int axis,double x,double y,double tolerance) {
        var prev=ring(axis,0);
        for(int i=1;i<=64;i++) {
            var next=ring(axis,i*Math.PI/32);
            if(distance(x,y,prev,next)<tolerance)return true;
            prev=next;
        }
        return false;
    }
    /** World units corresponding to the pointer delta projected onto an axis. */
    public double move(int axis,double dx,double dy) {
        var o=center();var p=axis(axis);double x=p.x()-o.x(),y=p.y()-o.y(),len=x*x+y*y;
        return len<1e-8?0:(dx*x+dy*y)/len*radius;
    }
    private double angle(int axis,double x,double y) {
        var o=center();var a=ring(axis,0);var b=ring(axis,Math.PI/2);
        double ax=a.x()-o.x(),ay=a.y()-o.y(),bx=b.x()-o.x(),by=b.y()-o.y();
        double det=ax*by-ay*bx,dx=x-o.x(),dy=y-o.y();
        if(Math.abs(det)<1e-5)return Math.atan2(dy,dx);
        return Math.atan2((ax*dy-ay*dx)/det,(dx*by-dy*bx)/det);
    }
    public double rotation(int axis,double startX,double startY,double x,double y) {
        double d=angle(axis,x,y)-angle(axis,startX,startY);
        return Math.toDegrees(Math.atan2(Math.sin(d),Math.cos(d)));
    }
}
