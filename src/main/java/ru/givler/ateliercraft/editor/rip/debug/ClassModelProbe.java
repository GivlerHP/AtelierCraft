package ru.givler.ateliercraft.editor.rip.debug;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.net.URL;
import java.security.CodeSource;
import java.util.Collections;
import java.util.Enumeration;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Deep, read-only inspection of old 1.7.10 Java model/render objects and their mod jar. */
public final class ClassModelProbe {
    private ClassModelProbe() {}

    public static void inspect(Object root, String role) {
        RipDebug d = RipDebug.current();
        if (d == null) return;
        d.section("OBJECT PROBE: " + role);
        if (root == null) { d.line("<null>"); return; }
        describeClass(d, root.getClass(), role);
        Stats stats = new Stats();
        Set<Object> seen = Collections.newSetFromMap(new IdentityHashMap<Object, Boolean>());
        walk(root, d, seen, stats, 0, role);
        d.kv(role + ".objects_scanned", Integer.valueOf(stats.objects));
        d.kv(role + ".model_renderers", Integer.valueOf(stats.modelRenderers));
        d.kv(role + ".model_boxes", Integer.valueOf(stats.modelBoxes));
        d.kv(role + ".resource_locations", Integer.valueOf(stats.resources));
        d.kv(role + ".modelish_objects", Integer.valueOf(stats.modelish));
        scanClassBytes(d, root.getClass(), role);
        scanJarCandidates(d, root.getClass(), role);
    }

    private static void walk(Object obj, RipDebug d, Set<Object> seen, Stats stats, int depth, String path) {
        if (obj == null || depth > 7 || seen.contains(obj) || stats.objects > 800) return;
        seen.add(obj); stats.objects++;
        Class<?> cls = obj.getClass();
        String cn = cls.getName();

        if (cn.equals("net.minecraft.client.model.ModelRenderer")) {
            stats.modelRenderers++;
            int cubes = listSize(field(obj, "cubeList", "field_78804_l"));
            int children = listSize(field(obj, "childModels", "field_78805_m"));
            stats.modelBoxes += cubes;
            d.line("ModelRenderer " + path + " cubes=" + cubes + " children=" + children
                    + " pivot=" + floats(obj,"rotationPointX","field_78800_c") + "," + floats(obj,"rotationPointY","field_78797_d") + "," + floats(obj,"rotationPointZ","field_78798_e")
                    + " rot=" + floats(obj,"rotateAngleX","field_78795_f") + "," + floats(obj,"rotateAngleY","field_78796_g") + "," + floats(obj,"rotateAngleZ","field_78808_h")
                    + " tex=" + floats(obj,"textureWidth","field_78801_a") + "x" + floats(obj,"textureHeight","field_78799_b"));
        } else if (cn.equals("net.minecraft.util.ResourceLocation")) {
            stats.resources++; d.line("ResourceLocation " + path + " = " + obj);
        } else if (looksModelish(cn)) {
            stats.modelish++;
            if (stats.modelish <= 80) d.line("model/render object " + path + " -> " + cn);
        }

        if (cls.isArray()) {
            if (!cls.getComponentType().isPrimitive()) {
                int n=Math.min(Array.getLength(obj),80);
                for(int i=0;i<n;i++) walk(Array.get(obj,i),d,seen,stats,depth+1,path+"["+i+"]");
            }
            return;
        }
        if (obj instanceof Iterable) {
            int i=0; for(Object x:(Iterable)obj){ if(i>=80)break; walk(x,d,seen,stats,depth+1,path+"["+(i++)+"]"); }
            return;
        }
        if (cn.startsWith("java.") || cn.startsWith("javax.") || cn.startsWith("sun.")) return;

        Class<?> c=cls;
        while(c!=null && c!=Object.class){
            Field[] fs;
            try { fs=c.getDeclaredFields(); } catch(Throwable e){ break; }
            for(Field f:fs){
                if(Modifier.isStatic(f.getModifiers()) || f.getType().isPrimitive()) continue;
                String fn=f.getName();
                try{
                    f.setAccessible(true); Object v=f.get(obj);
                    if(v instanceof String){
                        String s=(String)v;
                        if(isInterestingString(s))d.line("string " + path+"."+fn+" = "+s);
                        continue;
                    }
                    if(v!=null && shouldWalk(v.getClass())) walk(v,d,seen,stats,depth+1,path+"."+fn);
                }catch(Throwable ignored){}
            }
            c=c.getSuperclass();
        }
    }

    private static boolean shouldWalk(Class<?> c){
        String n=c.getName();
        return c.isArray() || Iterable.class.isAssignableFrom(c) || n.startsWith("net.minecraft.client.model.") || n.startsWith("net.minecraft.util.ResourceLocation") || looksModelish(n) || (!n.startsWith("net.minecraft.") && !n.startsWith("cpw.mods.") && !n.startsWith("java.") && !n.startsWith("javax."));
    }
    private static boolean looksModelish(String n){String l=n.toLowerCase();return l.contains("model")||l.contains("render")||l.contains("tesr")||l.contains("obj");}
    private static boolean isInterestingString(String s){if(s==null)return false;String l=s.toLowerCase();return l.contains("texture")||l.endsWith(".png")||l.endsWith(".obj")||l.endsWith(".tcn")||l.endsWith(".tbl")||l.contains("model");}
    private static int listSize(Object o){return o instanceof java.util.Collection?((java.util.Collection)o).size():0;}
    private static Object field(Object o,String...names){for(String n:names){Class<?> c=o.getClass();while(c!=null){try{Field f=c.getDeclaredField(n);f.setAccessible(true);return f.get(o);}catch(Throwable ignored){}c=c.getSuperclass();}}return null;}
    private static float floats(Object o,String...names){Object v=field(o,names);return v instanceof Number?((Number)v).floatValue():0f;}

    public static void describeClass(RipDebug d, Class<?> cls, String role){
        if(cls==null)return;
        d.kv(role+".class",cls.getName());
        try{CodeSource cs=cls.getProtectionDomain().getCodeSource();d.kv(role+".codeSource",cs==null?"<none>":cs.getLocation());}catch(Throwable e){d.kv(role+".codeSource","<error: "+e+">");}
        Class<?> p=cls.getSuperclass(); if(p!=null)d.kv(role+".super",p.getName());
        Class<?>[] ii=cls.getInterfaces(); StringBuilder b=new StringBuilder();for(int i=0;i<ii.length;i++){if(i>0)b.append(',');b.append(ii[i].getName());}d.kv(role+".interfaces",b.toString());
    }

    private static void scanClassBytes(RipDebug d, Class<?> cls, String role){
        d.section("CLASS CONSTANTS: "+role);
        try{
            String resource="/"+cls.getName().replace('.','/')+".class";
            InputStream in=cls.getResourceAsStream(resource);
            if(in==null){d.line("class bytes unavailable: "+resource);return;}
            ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buf=new byte[8192];int n;while((n=in.read(buf))>0)out.write(buf,0,n);in.close();
            String raw=new String(out.toByteArray(),"ISO-8859-1");
            Pattern p=Pattern.compile("[A-Za-z0-9_.$:/\\\\-]{5,180}"); Matcher m=p.matcher(raw); Set<String> hits=new LinkedHashSet<String>();
            while(m.find()&&hits.size()<120){String s=m.group();String l=s.toLowerCase();if(l.contains("modelrenderer")||l.contains("model")||l.contains("render")||l.contains("texture")||l.endsWith("png")||l.endsWith("obj")||l.contains("addbox"))hits.add(s);}
            for(String s:hits)d.line("cp: "+s);
            d.kv("class_bytes",Integer.valueOf(out.size())); d.kv("interesting_constants",Integer.valueOf(hits.size()));
        }catch(Throwable e){d.throwable("scanClassBytes("+role+")",e);}
    }

    private static void scanJarCandidates(RipDebug d, Class<?> cls, String role){
        d.section("JAR CANDIDATES: "+role);
        JarFile jar=null;
        try{
            CodeSource cs=cls.getProtectionDomain().getCodeSource(); if(cs==null)return; URL u=cs.getLocation(); if(u==null||!"file".equalsIgnoreCase(u.getProtocol()))return;
            File f=new File(u.toURI()); if(!f.isFile()||!f.getName().toLowerCase().endsWith(".jar")){d.line("not a jar: "+f);return;}
            d.kv("jar",f.getAbsolutePath()); jar=new JarFile(f); Enumeration<JarEntry> en=jar.entries(); int count=0;
            String pkg=cls.getName(); int dot=pkg.lastIndexOf('.'); pkg=dot<0?"":pkg.substring(0,dot).replace('.','/');
            while(en.hasMoreElements()&&count<100){JarEntry e=en.nextElement();String n=e.getName();String l=n.toLowerCase();boolean interesting=(l.endsWith(".class")&&(l.contains("model")||l.contains("render")))||l.endsWith(".obj")||l.endsWith(".tcn")||l.endsWith(".tbl")||(l.contains("textures/")&&l.endsWith(".png"));if(interesting&&(pkg.length()==0||n.startsWith(pkg.substring(0,Math.max(0,pkg.indexOf('/')>0?pkg.indexOf('/'):pkg.length())) )||l.contains("model")||l.contains("render"))){d.line("jar: "+n);count++;}}
            d.kv("jar_candidates_shown",Integer.valueOf(count));
        }catch(Throwable e){d.throwable("scanJarCandidates("+role+")",e);}finally{try{if(jar!=null)jar.close();}catch(Throwable ignored){}}
    }

    private static final class Stats {int objects,modelRenderers,modelBoxes,resources,modelish;}
}
