package ru.givler.ateliercraft.editor.rip.capture;

import ru.givler.ateliercraft.editor.rip.debug.RipDebug;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Inventory capture cleanup.
 *
 * v2.7 fitted every result whose longest span exceeded two blocks into one block.
 * That hid presentation-transform mistakes but also destroyed real scale.  v2.8
 * keeps block-space scale and only removes large, integer-like presentation
 * offsets that split display-list islands into obviously different coordinate
 * frames (common with old TESR/IItemRenderer wrappers).
 */
public final class GeometryNormalizer {
    private GeometryNormalizer() {}

    private static final double ISLAND_GAP = 6.0;
    private static final double LARGE_OFFSET = 8.0;

    private static final class Stat {
        long id;
        int count;
        double minX=Double.POSITIVE_INFINITY,minY=Double.POSITIVE_INFINITY,minZ=Double.POSITIVE_INFINITY;
        double maxX=Double.NEGATIVE_INFINITY,maxY=Double.NEGATIVE_INFINITY,maxZ=Double.NEGATIVE_INFINITY;
        double cx,cy,cz;
        double shiftX,shiftY,shiftZ;
        final List<CapturedGeometry.Batch> batches=new ArrayList<CapturedGeometry.Batch>();
        void finish(){cx=(minX+maxX)*0.5;cy=(minY+maxY)*0.5;cz=(minZ+maxZ)*0.5;}
        double center(int a){return a==0?cx:a==1?cy:cz;}
        void setShift(int a,double v){if(a==0)shiftX=v;else if(a==1)shiftY=v;else shiftZ=v;}
    }

    private static final class Cluster {
        final List<Stat> stats=new ArrayList<Stat>();
        double center;
        int weight;
    }

    public static void normalizeInventory(CapturedGeometry g) {
        if (g==null || g.isEmpty()) return;
        Map<Long,Stat> byGroup=stats(g);
        RipDebug.log("normalize.groups", Integer.valueOf(byGroup.size()));

        // Only display-list provenance (>0) is trusted for island detection.
        // Runtime primitives receive the nearest detected island shift later.
        for(int axis=0;axis<3;axis++) sanitizeAxis(byGroup,axis);

        int shiftedGroups=0;
        for(Stat st:byGroup.values()){
            if(Math.abs(st.shiftX)>1e-9||Math.abs(st.shiftY)>1e-9||Math.abs(st.shiftZ)>1e-9)shiftedGroups++;
            for(CapturedGeometry.Batch b:st.batches)for(CapturedGeometry.Vertex v:b.vertices){
                v.x-=st.shiftX;v.y-=st.shiftY;v.z-=st.shiftZ;
            }
        }
        RipDebug.log("normalize.presentationShiftedGroups", Integer.valueOf(shiftedGroups));

        // Preserve source block-space scale.  ModelRenderer's scale is handled by
        // DirectModel extraction; render-capture is already in GL block units.
        double[] bounds=bounds(g);
        double sx=bounds[3]-bounds[0],sy=bounds[4]-bounds[1],sz=bounds[5]-bounds[2];
        RipDebug.log("normalize.rawSpanAfterIslands", fmt(sx)+","+fmt(sy)+","+fmt(sz));
        for(CapturedGeometry.Batch b:g.batches)for(CapturedGeometry.Vertex v:b.vertices){
            v.x-=bounds[0];v.y-=bounds[1];v.z-=bounds[2];
        }
        RipDebug.log("normalize.scale", "1.0 (block-space preserved)");
    }

    private static Map<Long,Stat> stats(CapturedGeometry g){
        Map<Long,Stat> out=new LinkedHashMap<Long,Stat>();
        for(CapturedGeometry.Batch b:g.batches){
            Long k=Long.valueOf(b.sourceGroup);Stat st=out.get(k);if(st==null){st=new Stat();st.id=b.sourceGroup;out.put(k,st);}st.batches.add(b);
            for(CapturedGeometry.Vertex v:b.vertices){
                st.count++;st.minX=Math.min(st.minX,v.x);st.minY=Math.min(st.minY,v.y);st.minZ=Math.min(st.minZ,v.z);
                st.maxX=Math.max(st.maxX,v.x);st.maxY=Math.max(st.maxY,v.y);st.maxZ=Math.max(st.maxZ,v.z);
            }
        }
        for(Stat st:out.values())if(st.count>0)st.finish();
        return out;
    }

    private static void sanitizeAxis(Map<Long,Stat> byGroup,int axis){
        List<Stat> positive=new ArrayList<Stat>();
        for(Stat st:byGroup.values())if(st.id>0&&st.count>0)positive.add(st);
        if(positive.size()<2)return;
        Collections.sort(positive,new Comparator<Stat>(){public int compare(Stat a,Stat b){return Double.compare(a.center(axis),b.center(axis));}});
        double range=positive.get(positive.size()-1).center(axis)-positive.get(0).center(axis);
        if(range<LARGE_OFFSET)return;

        List<Cluster> clusters=new ArrayList<Cluster>();
        Cluster cur=null;double last=0;
        for(Stat st:positive){double c=st.center(axis);if(cur==null||c-last>ISLAND_GAP){cur=new Cluster();clusters.add(cur);}cur.stats.add(st);cur.weight+=Math.max(1,st.count);last=c;}
        if(clusters.size()<2)return;
        for(Cluster c:clusters)c.center=weightedCenter(c.stats,axis);

        // Target phase is taken from the most populated island.  Large integer
        // translations are presentation coordinates; their fractional part is
        // normally the actual model-space offset.
        Cluster anchor=clusters.get(0);for(Cluster c:clusters)if(c.weight>anchor.weight)anchor=c;
        double target=anchor.center-Math.rint(anchor.center);
        int shifted=0;
        for(Cluster c:clusters){
            double delta=c.center-target;
            double integer=Math.rint(delta);
            if(Math.abs(integer)<LARGE_OFFSET)integer=0.0;
            if(integer!=0.0){for(Stat st:c.stats)st.setShift(axis,integer);shifted+=c.stats.size();}
        }

        // Runtime groups do not have stable provenance. Attach them to the nearest
        // display-list island and reuse its shift only when the match is clear.
        for(Stat st:byGroup.values())if(st.id<=0&&st.count>0){
            Cluster best=null;double bd=Double.POSITIVE_INFINITY;
            for(Cluster c:clusters){double d=Math.abs(st.center(axis)-c.center);if(d<bd){bd=d;best=c;}}
            if(best!=null&&bd<=ISLAND_GAP){double delta=best.center-target;double integer=Math.rint(delta);if(Math.abs(integer)>=LARGE_OFFSET)st.setShift(axis,integer);}
        }
        if(shifted>0)RipDebug.log("normalize.axis"+axis+".islands", "range="+fmt(range)+" clusters="+clusters.size()+" shifted="+shifted+" target="+fmt(target));
    }

    private static double weightedCenter(List<Stat> list,int axis){double s=0,w=0;for(Stat st:list){double ww=Math.max(1,st.count);s+=st.center(axis)*ww;w+=ww;}return w==0?0:s/w;}
    private static double[] bounds(CapturedGeometry g){
        double[] a={Double.POSITIVE_INFINITY,Double.POSITIVE_INFINITY,Double.POSITIVE_INFINITY,Double.NEGATIVE_INFINITY,Double.NEGATIVE_INFINITY,Double.NEGATIVE_INFINITY};
        for(CapturedGeometry.Batch b:g.batches)for(CapturedGeometry.Vertex v:b.vertices){a[0]=Math.min(a[0],v.x);a[1]=Math.min(a[1],v.y);a[2]=Math.min(a[2],v.z);a[3]=Math.max(a[3],v.x);a[4]=Math.max(a[4],v.y);a[5]=Math.max(a[5],v.z);}return a;
    }
    private static String fmt(double v){return String.format(java.util.Locale.US,"%.4f",v);}
}
