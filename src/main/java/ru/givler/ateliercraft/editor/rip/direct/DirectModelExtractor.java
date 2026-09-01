package ru.givler.ateliercraft.editor.rip.direct;

import ru.givler.ateliercraft.editor.rip.debug.RipDebug;
import ru.givler.ateliercraft.editor.core.DeepGlHook;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Reads classic 1.7.10 ModelRenderer -> ModelBox data directly from a live renderer.
 * Only ModelRenderers whose display lists were actually called by Minecraft are exported.
 */
public final class DirectModelExtractor {
    private DirectModelExtractor() {}

    public static DirectModelScene extract(Object renderer, Set<Integer> calledLists,
                                           Map<Integer,Integer> listTextures, String role) {
        if (renderer == null) return null;
        try {
            IdentityHashMap<Object,String> paths = new IdentityHashMap<Object,String>();
            Set<Object> seen = Collections.newSetFromMap(new IdentityHashMap<Object,Boolean>());
            collect(renderer, role == null ? "renderer" : role, paths, seen, 0, new int[]{0});
            Set<Object> activeRenderers = DeepGlHook.snapshotActiveModelRenderers();
            Map<Object,Integer> activeTextures = DeepGlHook.snapshotActiveModelTextures();
            Map<Object,Float> activeScales = DeepGlHook.snapshotActiveModelScales();
            // Active ModelRenderers may live behind a TESR/dispatcher that is not
            // reachable from the ISBRH object graph. Keep them anyway; the hook
            // observed their real render call.
            int ai=0;
            for(Object mr:activeRenderers) if(isModelRenderer(mr) && !paths.containsKey(mr)) paths.put(mr, "activeModel["+(ai++)+"]");
            RipDebug.log("direct.activeModelRenderers", Integer.valueOf(activeRenderers.size()));

            IdentityHashMap<Object,DirectModelScene.Part> partByRenderer = new IdentityHashMap<Object,DirectModelScene.Part>();
            Set<Object> activeObjects = Collections.newSetFromMap(new IdentityHashMap<Object,Boolean>());
            for (Map.Entry<Object,String> e : paths.entrySet()) {
                Object mr = e.getKey();
                if (!isModelRenderer(mr)) continue;
                int dl = intField(mr, "displayList", "field_78811_r");
                boolean called = activeRenderers.contains(mr);
                // Display-list ids are globally unique while alive. Even when at
                // least one renderer was resolved through the new registry, keep
                // accepting other reachable ModelRenderers whose own list was
                // really called. This is important for mixed legacy/new model
                // graphs where only part of the hierarchy was compiled through
                // vanilla ModelRenderer.
                if (!called) called = calledLists != null && dl > 0 && calledLists.contains(Integer.valueOf(dl));
                if (!called && (calledLists == null || calledLists.isEmpty())) called = dl > 0 && boolField(mr, true, "compiled", "field_78812_q");
                if (!called) continue;
                activeObjects.add(mr);
                DirectModelScene.Part p = new DirectModelScene.Part();
                p.path = e.getValue();
                p.name = shortName(p.path);
                p.displayList = dl;
                Integer tex = activeTextures.get(mr);
                if (tex == null && listTextures != null) tex = listTextures.get(Integer.valueOf(dl));
                p.textureId = tex == null ? 0 : tex.intValue();
                p.pivotX = number(mr, "rotationPointX", "field_78800_c");
                p.pivotY = number(mr, "rotationPointY", "field_78797_d");
                p.pivotZ = number(mr, "rotationPointZ", "field_78798_e");
                p.rotX = number(mr, "rotateAngleX", "field_78795_f");
                p.rotY = number(mr, "rotateAngleY", "field_78796_g");
                p.rotZ = number(mr, "rotateAngleZ", "field_78808_h");
                p.texWidth = positive(number(mr, "textureWidth", "field_78801_a"), 64.0);
                p.texHeight = positive(number(mr, "textureHeight", "field_78799_b"), 32.0);
                Float activeScale = activeScales.get(mr);
                p.renderScale = activeScale == null ? DeepGlHook.modelRendererScale(mr) : activeScale.floatValue();
                if (!(p.renderScale > 1.0e-9) || Double.isNaN(p.renderScale) || Double.isInfinite(p.renderScale)) p.renderScale = 0.0625;
                p.bbUnitScale = p.renderScale * 16.0;
                extractBoxes(mr, p);
                partByRenderer.put(mr, p);
            }
            if (partByRenderer.isEmpty()) {
                RipDebug.log("direct.parts", Integer.valueOf(0));
                return null;
            }

            // Preserve the real ModelRenderer child hierarchy, but only among active parts.
            for (Object mr : activeObjects) {
                DirectModelScene.Part parent = partByRenderer.get(mr);
                Object children = field(mr, "childModels", "field_78805_m");
                if (children instanceof Iterable) {
                    for (Object child : (Iterable) children) {
                        DirectModelScene.Part cp = partByRenderer.get(child);
                        if (cp != null && cp != parent && cp.parent == null) {
                            cp.parent = parent;
                            parent.children.add(cp);
                        }
                    }
                }
            }

            DirectModelScene scene = new DirectModelScene();
            scene.sourceRole = role;
            scene.activeDisplayLists = partByRenderer.size();
            for (DirectModelScene.Part p : partByRenderer.values()) {
                scene.parts.add(p);
                scene.boxCount += p.boxes.size();
                if (p.parent == null) scene.roots.add(p);
            }
            RipDebug.log("direct.parts", Integer.valueOf(scene.parts.size()));
            RipDebug.log("direct.roots", Integer.valueOf(scene.roots.size()));
            RipDebug.log("direct.boxes", Integer.valueOf(scene.boxCount));
            int shown = 0;
            for (DirectModelScene.Part p : scene.parts) {
                if (shown++ >= 48) break;
                RipDebug.log("direct.part", p.name + " dl=" + p.displayList + " boxes=" + p.boxes.size()
                        + " children=" + p.children.size() + " pivot=" + p.pivotX + "," + p.pivotY + "," + p.pivotZ
                        + " rot=" + p.rotX + "," + p.rotY + "," + p.rotZ + " scale=" + p.renderScale + " bbScale=" + p.bbUnitScale + " texId=" + p.textureId);
            }
            return scene.isEmpty() ? null : scene;
        } catch (Throwable t) {
            RipDebug d = RipDebug.current();
            if (d != null) d.throwable("DirectModelExtractor", t);
            return null;
        }
    }

    private static void collect(Object obj, String path, IdentityHashMap<Object,String> paths,
                                Set<Object> seen, int depth, int[] count) {
        if (obj == null || depth > 8 || seen.contains(obj) || count[0] > 5000) return;
        seen.add(obj); count[0]++;
        Class<?> cls = obj.getClass();
        if (isModelRenderer(obj)) {
            if (!paths.containsKey(obj)) paths.put(obj, path);
            // ModelRenderer internals are handled explicitly; still follow children.
            Object children = field(obj, "childModels", "field_78805_m");
            if (children instanceof Iterable) {
                int i=0; for(Object x:(Iterable)children) collect(x,path+".child["+(i++)+"]",paths,seen,depth+1,count);
            }
            return;
        }
        if (cls.isArray()) {
            if (!cls.getComponentType().isPrimitive()) {
                int n=Math.min(Array.getLength(obj),128); for(int i=0;i<n;i++) collect(Array.get(obj,i),path+"["+i+"]",paths,seen,depth+1,count);
            }
            return;
        }
        if (obj instanceof Iterable) {
            int i=0; for(Object x:(Iterable)obj){if(i>=128)break;collect(x,path+"["+(i++)+"]",paths,seen,depth+1,count);} return;
        }
        String cn=cls.getName();
        if(cn.startsWith("java.")||cn.startsWith("javax.")||cn.startsWith("sun.")||cn.startsWith("org.lwjgl."))return;
        Class<?> c=cls;
        while(c!=null&&c!=Object.class){
            Field[] fs;try{fs=c.getDeclaredFields();}catch(Throwable ex){break;}
            for(Field f:fs){
                if(f.getType().isPrimitive()||f.getType()==String.class)continue;
                boolean stat=Modifier.isStatic(f.getModifiers());
                try{
                    f.setAccessible(true);
                    Object v=f.get(stat?null:obj);
                    if(v==null||!shouldWalk(v.getClass()))continue;
                    // Old 1.7.10 block handlers very often keep their inventory/TESR
                    // renderer in a static singleton field (invModel, renderer, model, etc).
                    // v2.5 skipped every static field, which is why wrappers such as
                    // MineFantasy RenderCarpenter never reached TileEntityCarpenterRenderer.
                    // Only follow static values that are themselves clearly model/render-ish
                    // so we do not crawl global Minecraft registries.
                    if(stat&&!isStaticModelishField(f,v))continue;
                    collect(v,path+(stat?".<static>.":".")+f.getName(),paths,seen,depth+1,count);
                }catch(Throwable ignored){}
            }
            c=c.getSuperclass();
        }
    }


    private static boolean isStaticModelishField(Field f,Object v){
        if(v==null)return false;
        String fn=f.getName().toLowerCase();
        String tn=v.getClass().getName().toLowerCase();
        if(isModelRenderer(v))return true;
        if(fn.contains("model")||fn.contains("render")||fn.contains("tesr")||fn.contains("renderer"))return true;
        return tn.contains("model")||tn.contains("render");
    }

    private static boolean shouldWalk(Class<?> c){
        String n=c.getName();
        return c.isArray()||Iterable.class.isAssignableFrom(c)||n.equals("net.minecraft.client.model.ModelRenderer")
                ||n.toLowerCase().contains("model")||n.toLowerCase().contains("render")
                ||(!n.startsWith("net.minecraft.")&&!n.startsWith("cpw.mods.")&&!n.startsWith("java.")&&!n.startsWith("javax.")&&!n.startsWith("org.lwjgl."));
    }

    private static void extractBoxes(Object mr, DirectModelScene.Part p) {
        Object cubes=field(mr,"cubeList","field_78804_l");
        if(!(cubes instanceof Iterable))return;
        int bi=0;
        for(Object boxObj:(Iterable)cubes){
            DirectModelScene.Box b=extractBox(boxObj,p,bi++);
            if(b!=null)p.boxes.add(b);
        }
    }

    private static DirectModelScene.Box extractBox(Object box, DirectModelScene.Part part, int index) {
        if(box==null)return null;
        Object vertsObj=field(box,"vertexPositions","field_78253_h");
        if(vertsObj==null||!vertsObj.getClass().isArray()||Array.getLength(vertsObj)<8)return null;
        DirectModelScene.Box b=new DirectModelScene.Box();
        b.name=part.name+"_box_"+index;
        b.minX=b.minY=b.minZ=Double.POSITIVE_INFINITY;
        b.maxX=b.maxY=b.maxZ=Double.NEGATIVE_INFINITY;
        for(int i=0;i<Array.getLength(vertsObj);i++){
            double[] xyz=xyz(Array.get(vertsObj,i));if(xyz==null)continue;
            b.minX=Math.min(b.minX,xyz[0]);b.minY=Math.min(b.minY,xyz[1]);b.minZ=Math.min(b.minZ,xyz[2]);
            b.maxX=Math.max(b.maxX,xyz[0]);b.maxY=Math.max(b.maxY,xyz[1]);b.maxZ=Math.max(b.maxZ,xyz[2]);
        }
        if(!finite(b.minX)||!finite(b.maxX))return null;
        Object quads=field(box,"quadList","field_78254_i");
        if(quads!=null&&quads.getClass().isArray()){
            int n=Math.min(6,Array.getLength(quads));
            for(int i=0;i<n;i++){
                Object q=Array.get(quads,i);Object qv=field(q,"vertexPositions","field_78239_a");
                if(qv==null||!qv.getClass().isArray()||Array.getLength(qv)<4)continue;
                DirectModelScene.Face face=new DirectModelScene.Face();
                boolean ok=true;
                for(int j=0;j<4;j++){
                    Object pv=Array.get(qv,j);double[] xyz=xyz(pv);double[] uv=uv(pv);if(xyz==null||uv==null){ok=false;break;}
                    DirectModelScene.UvVertex v=new DirectModelScene.UvVertex();v.x=xyz[0];v.y=xyz[1];v.z=xyz[2];v.u=uv[0];v.v=uv[1];face.vertices[j]=v;
                }
                if(ok){
                    boolean flat = Math.abs(b.maxX-b.minX)<1e-6 || Math.abs(b.maxY-b.minY)<1e-6 || Math.abs(b.maxZ-b.minZ)<1e-6;
                    // ModelBox quadList already uses west/east/down/up/north/south order.
                    // For zero-thickness membranes classification cannot distinguish the
                    // two coincident sides, so retaining the original side is essential.
                    int side = flat ? i : classifyFace(face,b);
                    if(side>=0)b.faces[side]=face;
                }
            }
        }
        return b;
    }

    // BB side order west,east,down,up,north,south. Java model Y grows downward.
    private static int classifyFace(DirectModelScene.Face f, DirectModelScene.Box b){
        if(all(f,0,b.minX))return 0;if(all(f,0,b.maxX))return 1;
        if(all(f,1,b.maxY))return 2;if(all(f,1,b.minY))return 3;
        if(all(f,2,b.minZ))return 4;if(all(f,2,b.maxZ))return 5;return -1;
    }
    private static boolean all(DirectModelScene.Face f,int axis,double value){for(DirectModelScene.UvVertex v:f.vertices){double x=axis==0?v.x:axis==1?v.y:v.z;if(Math.abs(x-value)>1e-4)return false;}return true;}

    private static double[] xyz(Object ptv){
        Object vec=field(ptv,"vector3D","field_78243_a");if(vec==null)return null;
        return new double[]{number(vec,"xCoord","field_72450_a"),number(vec,"yCoord","field_72448_b"),number(vec,"zCoord","field_72449_c")};
    }
    private static double[] uv(Object ptv){
        Object u=field(ptv,"texturePositionX","field_78241_b");Object v=field(ptv,"texturePositionY","field_78242_c");
        if(!(u instanceof Number)||!(v instanceof Number))return null;return new double[]{((Number)u).doubleValue(),((Number)v).doubleValue()};
    }

    private static boolean isModelRenderer(Object o){if(o==null)return false;Class<?> c=o.getClass();while(c!=null){if("net.minecraft.client.model.ModelRenderer".equals(c.getName()))return true;c=c.getSuperclass();}return false;}
    private static String shortName(String path){if(path==null||path.length()==0)return"part";String s=path;int dot=s.lastIndexOf('.');if(dot>=0)s=s.substring(dot+1);s=s.replaceAll("\\[.*$","");return s.length()==0?"part":s;}
    private static Object field(Object o,String...names){if(o==null)return null;for(String n:names){Class<?> c=o.getClass();while(c!=null){try{Field f=c.getDeclaredField(n);f.setAccessible(true);return f.get(o);}catch(Throwable ignored){}c=c.getSuperclass();}}return null;}
    private static int intField(Object o,String...n){Object v=field(o,n);return v instanceof Number?((Number)v).intValue():0;}
    private static boolean boolField(Object o,boolean def,String...n){Object v=field(o,n);return v instanceof Boolean?((Boolean)v).booleanValue():def;}
    private static double number(Object o,String...n){Object v=field(o,n);return v instanceof Number?((Number)v).doubleValue():0.0;}
    private static double positive(double v,double fallback){return v>0.0001?v:fallback;}
    private static boolean finite(double v){return !Double.isNaN(v)&&!Double.isInfinite(v);}
}
