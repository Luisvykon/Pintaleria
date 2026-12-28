import net.pintaleria.app.core.*;
import java.util.*;
public class CoreTest {
  static int n; static void ok(boolean b,String m){ if(!b) throw new AssertionError(m); n++; }
  public static void main(String[] a){
    // simetría
    for(int m=0;m<6;m++){ float[][] t=Symmetry.transforms(m,100,80);
      for(float[] q:t){ float x=Symmetry.mapX(q,100,80),y=Symmetry.mapY(q,100,80); ok(Math.hypot(x-100,y-80)<1e-3,"centro fijo "+m);
        float u=Symmetry.mapX(q,130,95),v=Symmetry.mapY(q,130,95); ok(Math.abs(Math.hypot(u-100,v-80)-Math.hypot(30,15))<1e-3,"distancia "+m);} 
      Set<String> s=new HashSet<>(); for(float[] q:t) s.add(Math.round(Symmetry.mapX(q,130,95))+","+Math.round(Symmetry.mapY(q,130,95))); ok(s.size()==t.length,"distintas "+m);}
    // trazo: separación regular y llega al final
    for(float st: new float[]{0,.5f,1}){ List<float[]> d=new ArrayList<>();
      StrokeSmoother sm=new StrokeSmoother(st,(p,t)->3f,(x,y,p,t)->d.add(new float[]{x,y,p}));
      for(int i=0;i<=60;i++) sm.add(i*10,(float)(200+100*Math.sin(i/8.0)),i/60f,0); sm.finish();
      for(int i=1;i<d.size();i++){ double g=Math.hypot(d.get(i)[0]-d.get(i-1)[0],d.get(i)[1]-d.get(i-1)[1]); ok(g<3.05,"hueco "+g);} 
      float[] e=d.get(d.size()-1); ok(Math.hypot(e[0]-600,e[1]-(200+100*Math.sin(7.5)))<3.5,"final estab="+st); }
    { int[] c={0}; StrokeSmoother sm=new StrokeSmoother(0,(p,t)->3f,(x,y,p,t)->c[0]++); sm.add(5,5,1,0); sm.finish(); ok(c[0]==1,"punto"); }
    // relleno
    int w=2560,h=1600; int[] ref=new int[w*h],lay=new int[w*h]; Arrays.fill(ref,-1);
    for(int y=0;y<h;y++)for(int x=0;x<w;x++){double r=Math.abs(Math.hypot(x-1000,y-800)-400); if(r<4) ref[y*w+x]=0xff000000; else if(r<5) ref[y*w+x]=0xff808080;}
    long t0=System.nanoTime(); int[] r=FloodFill.fill(ref,lay,w,h,1000,800,0xffff0000,48,3); long ms=(System.nanoTime()-t0)/1000000;
    ok(lay[800*w+1000]==0xffff0000,"dentro"); ok(lay[10*w+10]==0,"afuera"); ok(lay[800*w+1000+396]==0xffff0000,"bajo la línea"); ok(lay[800*w+1000+406]==0,"no se sale");
    ok(r[0]>=1000-400&&r[2]<=1000+401,"zona");
    // recolorear no deja anillo del color anterior
    int[] ref2=ref.clone(); for(int i=0;i<ref2.length;i++) if(lay[i]!=0&&ref[i]==-1) ref2[i]=lay[i];
    FloodFill.fill(ref2,lay,w,h,1000,800,0xff00ff00,48,3); int red=0; for(int v:lay) if(v==0xffff0000) red++; ok(red==0,"anillo "+red);
    ok(FloodFill.fill(ref,lay,w,h,-1,5,0,0,0)==null,"fuera del lienzo");
    // ajustes
    float[] q=ShapeSnap.line(0,0,100,2); ok(Math.abs(q[1])<1e-3,"horizontal"); q=ShapeSnap.line(0,0,100,10); ok(q[1]==10,"libre");
    q=ShapeSnap.box(0,0,100,-97); ok(q[0]==100&&q[1]==-100,"cuadrado"); q=ShapeSnap.project(10,5,0,0,0); ok(q[0]==10&&q[1]==0,"regla");
    System.out.println(n+" comprobaciones correctas; relleno de lienzo completo: "+ms+" ms");
  }
}
