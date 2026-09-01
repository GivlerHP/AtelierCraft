package ru.givler.ateliercraft.editor.rip.export;

import ru.givler.ateliercraft.editor.rip.capture.TextureCapture;
import ru.givler.ateliercraft.editor.rip.debug.RipDebug;
import ru.givler.ateliercraft.editor.rip.direct.DirectModelScene;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.util.Base64;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Writes live ModelRenderer/ModelBox data as real Blockbench groups + cubes. */
public final class DirectBbModelExporter {
    private static final String[] DIR = {"west","east","down","up","north","south"};
    private static final double EPS=1.0e-4;
    private DirectBbModelExporter() {}

    public static File write(File file, DirectModelScene scene,
                             Map<Integer,TextureCapture.TextureInfo> textures,
                             String modelName) throws Exception {
        int primaryId=choosePrimary(scene,textures);
        TextureCapture.TextureInfo primary=textures.get(Integer.valueOf(primaryId));
        if(primary==null&&!textures.isEmpty())primary=textures.values().iterator().next();
        int rw=primary==null?16:primary.width,rh=primary==null?16:primary.height;

        Map<Integer,String> textureUuid=new LinkedHashMap<Integer,String>();
        for(Map.Entry<Integer,TextureCapture.TextureInfo> e:textures.entrySet())textureUuid.put(e.getKey(),UUID.randomUUID().toString());

        IdentityHashMap<DirectModelScene.Part,String> groupUuid=new IdentityHashMap<DirectModelScene.Part,String>();
        for(DirectModelScene.Part p:scene.parts)groupUuid.put(p,UUID.randomUUID().toString());

        StringBuilder elements=new StringBuilder(Math.max(16384,scene.boxCount*900));
        StringBuilder outliner=new StringBuilder(Math.max(4096,scene.parts.size()*220));
        Counter counter=new Counter();
        boolean[] firstElement={true};
        boolean[] firstRoot={true};
        for(DirectModelScene.Part root:scene.roots){
            if(!firstRoot[0])outliner.append(',');firstRoot[0]=false;
            writePart(root,0,24,0,elements,outliner,firstElement,counter,groupUuid,textures,textureUuid,primaryId);
        }

        StringBuilder out=new StringBuilder(elements.length()+outliner.length()+32768);
        out.append("{\n");
        out.append("  \"meta\": {\"format_version\": \"4.10\", \"model_format\": \"free\", \"box_uv\": false},\n");
        out.append("  \"name\": \"").append(esc(modelName)).append("\",\n");
        out.append("  \"resolution\": {\"width\": ").append(rw).append(", \"height\": ").append(rh).append("},\n");
        out.append("  \"textures\": [\n");
        int ti=0;
        for(Map.Entry<Integer,TextureCapture.TextureInfo> e:textures.entrySet()){
            if(ti>0)out.append(",\n");
            TextureCapture.TextureInfo info=e.getValue();String uuid=textureUuid.get(e.getKey());String src=pngDataUrl(info.file);
            out.append("    {\"path\": \"textures/").append(esc(info.fileName)).append("\", \"relative_path\": \"textures/").append(esc(info.fileName)).append("\", ")
               .append("\"name\": \"").append(esc(info.fileName)).append("\", \"folder\": \"textures\", \"namespace\": \"\", ")
               .append("\"id\": \"").append(ti).append("\", \"uuid\": \"").append(uuid).append("\", ")
               .append("\"width\": ").append(info.width).append(", \"height\": ").append(info.height).append(", \"uv_width\": ").append(info.width).append(", \"uv_height\": ").append(info.height).append(", ")
               .append("\"internal\": true, \"saved\": false, \"mode\": \"bitmap\", \"visible\": true, \"source\": \"").append(src).append("\"}");
            ti++;
        }
        out.append("\n  ],\n");
        out.append("  \"elements\": [\n").append(elements).append("\n  ],\n");
        out.append("  \"outliner\": [").append(outliner).append("],\n");
        out.append("  \"groups\": []\n");
        out.append("}\n");
        Writer w=new OutputStreamWriter(new FileOutputStream(file),"UTF-8");try{w.write(out.toString());}finally{w.close();}
        RipDebug.log("direct.export.parts",Integer.valueOf(scene.parts.size()));
        RipDebug.log("direct.export.cubes",Integer.valueOf(counter.cubes));
        RipDebug.log("direct.export.uvExact",Integer.valueOf(counter.uvExact));
        RipDebug.log("direct.export.uvFallback",Integer.valueOf(counter.uvFallback));
        RipDebug.log("direct.export.primaryTextureId",Integer.valueOf(primaryId));
        RipDebug.log("direct.export.bbmodelBytes",Long.valueOf(file.length()));
        return file;
    }

    private static void writePart(DirectModelScene.Part p,double parentX,double parentY,double parentZ,
                                  StringBuilder elements,StringBuilder groupOut,boolean[] firstElement,Counter counter,
                                  IdentityHashMap<DirectModelScene.Part,String> groupUuid,
                                  Map<Integer,TextureCapture.TextureInfo> textures,Map<Integer,String> textureUuid,int primaryId){
        double unit=p.bbUnitScale>1.0e-9?p.bbUnitScale:1.0;
        double ox=parentX+p.pivotX*unit, oy=parentY-p.pivotY*unit, oz=parentZ+p.pivotZ*unit;
        String gu=groupUuid.get(p);
        groupOut.append("{\"name\":\"").append(esc(p.name)).append("\",\"origin\":[")
                .append(num(ox)).append(',').append(num(oy)).append(',').append(num(oz)).append("],\"rotation\":[")
                .append(num(-deg(p.rotX))).append(',').append(num(deg(p.rotY))).append(',').append(num(-deg(p.rotZ)))
                .append("],\"uuid\":\"").append(gu).append("\",\"isOpen\":true,\"children\":[");
        boolean firstChild=true;
        int boxIndex=0;
        for(DirectModelScene.Box b:p.boxes){
            String cu=UUID.randomUUID().toString();
            if(!firstElement[0])elements.append(",\n");firstElement[0]=false;
            writeCube(elements,cu,b,p,ox,oy,oz,textures,textureUuid,primaryId,counter);
            if(!firstChild)groupOut.append(',');firstChild=false;groupOut.append('"').append(cu).append('"');
            boxIndex++;counter.cubes++;
        }
        for(DirectModelScene.Part child:p.children){
            if(!firstChild)groupOut.append(',');firstChild=false;
            writePart(child,ox,oy,oz,elements,groupOut,firstElement,counter,groupUuid,textures,textureUuid,primaryId);
        }
        groupOut.append("]}");
    }

    private static void writeCube(StringBuilder out,String uuid,DirectModelScene.Box b,DirectModelScene.Part p,
                                  double ox,double oy,double oz,Map<Integer,TextureCapture.TextureInfo> textures,
                                  Map<Integer,String> textureUuid,int primaryId,Counter counter){
        double unit=p.bbUnitScale>1.0e-9?p.bbUnitScale:1.0;
        double minX=ox+b.minX*unit,maxX=ox+b.maxX*unit;
        double minY=oy-b.maxY*unit,maxY=oy-b.minY*unit;
        double minZ=oz+b.minZ*unit,maxZ=oz+b.maxZ*unit;
        out.append("    {\"name\":\"").append(esc(b.name)).append("\",\"type\":\"cube\",\"uuid\":\"").append(uuid).append("\",")
           .append("\"from\":[").append(num(minX)).append(',').append(num(minY)).append(',').append(num(minZ)).append("],")
           .append("\"to\":[").append(num(maxX)).append(',').append(num(maxY)).append(',').append(num(maxZ)).append("],")
           .append("\"origin\":[").append(num(ox)).append(',').append(num(oy)).append(',').append(num(oz)).append("],\"rotation\":[0,0,0],\"faces\":{");
        for(int side=0;side<6;side++){
            if(side>0)out.append(',');out.append('"').append(DIR[side]).append("\":{");
            DirectModelScene.Face face=b.faces[side];
            int tid=face!=null&&face.textureId>0&&textures.containsKey(Integer.valueOf(face.textureId))?face.textureId:
                    (p.textureId>0&&textures.containsKey(Integer.valueOf(p.textureId))?p.textureId:primaryId);
            TextureCapture.TextureInfo tex=textures.get(Integer.valueOf(tid));
            int tw=tex==null?(int)Math.round(p.texWidth):tex.width,th=tex==null?(int)Math.round(p.texHeight):tex.height;
            String tu=textureUuid.get(Integer.valueOf(tid));if(tu==null)tu=textureUuid.get(Integer.valueOf(primaryId));
            UvFit fit=fitUv(face,side,b,tw,th);
            if(fit==null){counter.uvFallback++;out.append("\"uv\":[0,0,0,0],\"texture\":null,\"enabled\":false");}
            else{
                counter.uvExact++;
                out.append("\"uv\":[").append(num(fit.u1)).append(',').append(num(fit.v1)).append(',').append(num(fit.u2)).append(',').append(num(fit.v2)).append(']');
                if(fit.rotation!=0)out.append(",\"rotation\":").append(fit.rotation);
                out.append(",\"texture\":");if(tu==null)out.append("null");else out.append('"').append(tu).append('"');
            }
            out.append('}');
        }
        out.append("}}");
    }

    private static UvFit fitUv(DirectModelScene.Face f,int side,DirectModelScene.Box b,int tw,int th){
        if(f==null)return null;
        double[][] actual=new double[4][2];boolean[] occupied=new boolean[4];
        for(DirectModelScene.UvVertex v:f.vertices){if(v==null)return null;int c=corner(side,v,b);if(c<0||occupied[c])return null;occupied[c]=true;actual[c][0]=snap(v.u*tw);actual[c][1]=snap(v.v*th);}
        double minU=1e100,maxU=-1e100,minV=1e100,maxV=-1e100;for(int i=0;i<4;i++){minU=Math.min(minU,actual[i][0]);maxU=Math.max(maxU,actual[i][0]);minV=Math.min(minV,actual[i][1]);maxV=Math.max(maxV,actual[i][1]);}
        if(maxU-minU<1e-8||maxV-minV<1e-8)return null;
        UvFit best=null;
        for(int fu=0;fu<2;fu++)for(int fv=0;fv<2;fv++)for(int r=0;r<4;r++){
            double u1=fu==0?minU:maxU,u2=fu==0?maxU:minU,v1=fv==0?minV:maxV,v2=fv==0?maxV:minV;
            double[][] base={{u1,v1},{u2,v1},{u2,v2},{u1,v2}};double err=0;
            for(int i=0;i<4;i++){int bi=(i-r+8)%4;double du=actual[i][0]-base[bi][0],dv=actual[i][1]-base[bi][1];err+=du*du+dv*dv;}
            err=Math.sqrt(err/4.0);if(best==null||err<best.error){best=new UvFit();best.u1=u1;best.v1=v1;best.u2=u2;best.v2=v2;best.rotation=r*90;best.error=err;}
        }
        return best!=null&&best.error<0.15?best:null;
    }

    private static int corner(int side,DirectModelScene.UvVertex v,DirectModelScene.Box b){
        // Convert Java local Y-down coordinates into BB local Y-up for corner tests.
        double x=v.x,y=-v.y,z=v.z,minX=b.minX,maxX=b.maxX,minY=-b.maxY,maxY=-b.minY,minZ=b.minZ,maxZ=b.maxZ;
        boolean left,right,top,bottom;
        switch(side){
            case 0:left=near(z,maxZ);right=near(z,minZ);top=near(y,maxY);bottom=near(y,minY);break;
            case 1:left=near(z,minZ);right=near(z,maxZ);top=near(y,maxY);bottom=near(y,minY);break;
            case 2:left=near(x,minX);right=near(x,maxX);top=near(z,maxZ);bottom=near(z,minZ);break;
            case 3:left=near(x,minX);right=near(x,maxX);top=near(z,minZ);bottom=near(z,maxZ);break;
            case 4:left=near(x,minX);right=near(x,maxX);top=near(y,maxY);bottom=near(y,minY);break;
            case 5:left=near(x,maxX);right=near(x,minX);top=near(y,maxY);bottom=near(y,minY);break;
            default:return-1;
        }
        if(left&&top)return 0;if(right&&top)return 1;if(right&&bottom)return 2;if(left&&bottom)return 3;return-1;
    }

    private static int choosePrimary(DirectModelScene scene,Map<Integer,TextureCapture.TextureInfo> textures){
        Map<Integer,Integer> counts=new LinkedHashMap<Integer,Integer>();
        for(DirectModelScene.Part p:scene.parts)for(DirectModelScene.Box b:p.boxes)for(DirectModelScene.Face f:b.faces){
            int id=f!=null&&f.textureId>0?f.textureId:p.textureId;
            if(id>0&&textures.containsKey(Integer.valueOf(id)))counts.put(Integer.valueOf(id),Integer.valueOf((counts.containsKey(Integer.valueOf(id))?counts.get(Integer.valueOf(id)).intValue():0)+1));
        }
        int best=0,bestN=-1;for(Map.Entry<Integer,Integer> e:counts.entrySet())if(e.getValue().intValue()>bestN){best=e.getKey().intValue();bestN=e.getValue().intValue();}
        if(best==0&&!textures.isEmpty())best=textures.keySet().iterator().next().intValue();return best;
    }
    private static double snap(double v){double r=Math.rint(v);return Math.abs(v-r)<0.03?r:v;}
    private static boolean near(double a,double b){return Math.abs(a-b)<=EPS;}
    private static double deg(double r){return r*180.0/Math.PI;}
    private static String pngDataUrl(File file)throws Exception{FileInputStream in=new FileInputStream(file);ByteArrayOutputStream out=new ByteArrayOutputStream((int)Math.min(Integer.MAX_VALUE,Math.max(1024L,file.length())));try{byte[]buf=new byte[8192];int n;while((n=in.read(buf))>=0)out.write(buf,0,n);}finally{in.close();}return"data:image/png;base64,"+Base64.getEncoder().encodeToString(out.toByteArray());}
    private static String num(double d){if(Math.abs(d)<1e-8)d=0;long l=Math.round(d);if(Math.abs(d-l)<1e-7)return Long.toString(l);return String.format(java.util.Locale.US,"%.6f",d).replaceAll("0+$","").replaceAll("\\.$","");}
    private static String esc(String s){if(s==null)return"";return s.replace("\\","\\\\").replace("\"","\\\"").replace("\n","\\n").replace("\r","\\r");}
    private static final class UvFit{double u1,v1,u2,v2,error;int rotation;}
    private static final class Counter{int cubes,uvExact,uvFallback;}
}
