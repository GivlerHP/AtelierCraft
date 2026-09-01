package ru.givler.ateliercraft.editor.rip.export;

import ru.givler.ateliercraft.editor.rip.capture.CapturedGeometry;
import ru.givler.ateliercraft.editor.rip.capture.TextureCapture;
import ru.givler.ateliercraft.editor.rip.debug.RipDebug;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Blockbench generic-model exporter.
 *
 * v2.2 reconstructs independent axis-aligned cuboids from the captured face
 * stream instead of requiring the WHOLE model to contain exactly six faces.
 * Everything that cannot be represented losslessly as a Cube falls back to a
 * compact Mesh, preserving exact per-vertex UVs.
 */
public final class BbModelExporter {
    private static final double EPS = 1.0e-4;
    private static final double UV_EPS_PIXELS = 0.08;
    private static final double CORNER_EPS = 1.0e-3;
    private static final String[] DIR_NAMES = {"west", "east", "down", "up", "north", "south"};

    private BbModelExporter() {}

    private static final class Face {
        final int id;
        final long sourceGroup;
        final String sourceTag;
        final int batchIndex;
        final List<CapturedGeometry.Vertex> v = new ArrayList<CapturedGeometry.Vertex>();
        boolean used;
        Face(int id, long sourceGroup, String sourceTag, int batchIndex) {
            this.id = id;
            this.sourceGroup = sourceGroup;
            this.sourceTag = sourceTag == null ? "runtime" : sourceTag;
            this.batchIndex = batchIndex;
        }
    }

    /** Rectangle on a cardinal plane. axis=0:X, 1:Y, 2:Z. */
    private static final class AxisRect {
        final Face face;
        final int axis;
        final double plane;
        final double a0, a1, b0, b1;
        AxisRect(Face face, int axis, double plane, double a0, double a1, double b0, double b1) {
            this.face=face; this.axis=axis; this.plane=plane;
            this.a0=a0; this.a1=a1; this.b0=b0; this.b1=b1;
        }
    }

    private static final class Cuboid {
        double minX, minY, minZ, maxX, maxY, maxZ;
        final Face[] sides = new Face[6];
        final FaceUv[] uv = new FaceUv[6];
    }

    private static final class FaceUv {
        double u1, v1, u2, v2;
        int rotation;
        int textureId;
        double error;
    }

    public static File write(File file, CapturedGeometry geometry,
                             Map<Integer, TextureCapture.TextureInfo> textures) throws Exception {
        List<Face> faces = deduplicateFaces(collectFaces(geometry));
        int primaryTextureId = choosePrimaryTexture(faces, textures);
        TextureCapture.TextureInfo primary = textures.get(Integer.valueOf(primaryTextureId));
        if (primary == null && !textures.isEmpty()) primary = textures.values().iterator().next();
        int resolutionW = primary == null ? 16 : primary.width;
        int resolutionH = primary == null ? 16 : primary.height;

        List<Cuboid> cuboids = reconstructCuboids(faces, textures, primaryTextureId);
        List<Face> meshFaces = new ArrayList<Face>();
        int rejectedUvFaces = 0;

        // Cuboid geometry is retained even if one UV cannot be represented by a
        // CubeFace. Such a face is disabled on the cube and emitted exactly in
        // the mesh fallback.
        for (Cuboid cube : cuboids) {
            for (int side = 0; side < 6; side++) {
                Face f = cube.sides[side];
                FaceUv uv = fitCubeUv(f, side, cube, textures, primaryTextureId);
                cube.uv[side] = uv;
                if (uv == null || uv.error > UV_EPS_PIXELS) {
                    rejectedUvFaces++;
                    if (f != null) meshFaces.add(f);
                }
            }
        }
        for (Face f : faces) if (!f.used) meshFaces.add(f);

        RipDebug.log("export.faces", Integer.valueOf(faces.size()));
        RipDebug.log("export.cubes", Integer.valueOf(cuboids.size()));
        RipDebug.log("export.meshFaces", Integer.valueOf(meshFaces.size()));
        RipDebug.log("export.cubeRejectedUvFaces", Integer.valueOf(rejectedUvFaces));
        RipDebug.log("export.primaryTextureId", Integer.valueOf(primaryTextureId));
        RipDebug.log("export.primaryResolution", resolutionW + "x" + resolutionH);

        Map<Integer, String> textureUuid = new LinkedHashMap<Integer, String>();
        for (Map.Entry<Integer, TextureCapture.TextureInfo> e : textures.entrySet()) {
            textureUuid.put(e.getKey(), UUID.randomUUID().toString());
        }

        StringBuilder out = new StringBuilder(Math.max(32768, faces.size() * 260));
        out.append("{\n");
        out.append("  \"meta\": {\"format_version\": \"4.10\", \"model_format\": \"free\", \"box_uv\": false},\n");
        out.append("  \"name\": \"").append(esc(geometry.sourceName)).append("\",\n");
        out.append("  \"resolution\": {\"width\": ").append(resolutionW).append(", \"height\": ").append(resolutionH).append("},\n");
        out.append("  \"textures\": [\n");
        int n = 0;
        for (TextureCapture.TextureInfo info : textures.values()) {
            if (n++ > 0) out.append(",\n");
            String uuid = textureUuid.get(Integer.valueOf(info.glId));
            String source = pngDataUrl(info.file);
            out.append("    {\"path\": \"textures/").append(esc(info.fileName)).append("\", ")
                    .append("\"relative_path\": \"textures/").append(esc(info.fileName)).append("\", ")
                    .append("\"name\": \"").append(esc(info.fileName)).append("\", ")
                    .append("\"folder\": \"textures\", \"namespace\": \"\", ")
                    .append("\"id\": \"").append(n - 1).append("\", ")
                    .append("\"uuid\": \"").append(uuid).append("\", ")
                    .append("\"width\": ").append(info.width).append(", \"height\": ").append(info.height).append(", ")
                    .append("\"uv_width\": ").append(info.width).append(", \"uv_height\": ").append(info.height).append(", ")
                    .append("\"internal\": true, \"saved\": false, \"mode\": \"bitmap\", \"visible\": true, ")
                    .append("\"source\": \"").append(source).append("\"}");
        }
        out.append("\n  ],\n");

        List<String> elementUuids = new ArrayList<String>();
        out.append("  \"elements\": [\n");
        boolean firstElement = true;
        int ci = 0;
        for (Cuboid cube : cuboids) {
            String uuid = UUID.randomUUID().toString();
            elementUuids.add(uuid);
            if (!firstElement) out.append(",\n");
            firstElement = false;
            writeCube(out, uuid, "ripped_cube_" + ci++, cube, textures, textureUuid, primaryTextureId);
        }
        if (!meshFaces.isEmpty()) {
            String uuid = UUID.randomUUID().toString();
            elementUuids.add(uuid);
            if (!firstElement) out.append(",\n");
            writeMesh(out, uuid, meshFaces, textures, textureUuid, primaryTextureId);
        }
        out.append("\n  ],\n");
        out.append("  \"outliner\": [");
        for (int i = 0; i < elementUuids.size(); i++) {
            if (i > 0) out.append(',');
            out.append('"').append(elementUuids.get(i)).append('"');
        }
        out.append("],\n");
        out.append("  \"groups\": []\n");
        out.append("}\n");

        Writer writer = new OutputStreamWriter(new FileOutputStream(file), "UTF-8");
        try { writer.write(out.toString()); } finally { writer.close(); }
        RipDebug.log("export.bbmodelBytes", Long.valueOf(file.length()));
        return file;
    }

    /** Remove literal duplicate render passes while preserving intentional overlays
     * that use another texture or another UV mapping. Fingerprint is independent
     * of face winding so front/back replay of the exact same quad collapses. */
    private static List<Face> deduplicateFaces(List<Face> input) {
        Map<String, Face> unique = new LinkedHashMap<String, Face>();
        for (Face f : input) {
            List<String> verts = new ArrayList<String>();
            int tex = 0;
            Map<Integer,Integer> tc = new LinkedHashMap<Integer,Integer>();
            for (CapturedGeometry.Vertex v : f.v) {
                Integer k=Integer.valueOf(v.textureId), old=tc.get(k);
                tc.put(k,Integer.valueOf(old==null?1:old.intValue()+1));
                verts.add(quant(v.x)+":"+quant(v.y)+":"+quant(v.z)+":"+Math.round(v.u*100000.0)+":"+Math.round(v.v*100000.0));
            }
            int best=-1; for(Map.Entry<Integer,Integer> e:tc.entrySet()) if(e.getValue().intValue()>best){best=e.getValue().intValue();tex=e.getKey().intValue();}
            Collections.sort(verts);
            StringBuilder key=new StringBuilder();key.append(tex).append('|').append(f.v.size()).append('|');
            for(String v:verts)key.append(v).append(';');
            if(!unique.containsKey(key.toString())) unique.put(key.toString(),f);
        }
        int removed=input.size()-unique.size();
        RipDebug.log("export.duplicateFacesRemoved", Integer.valueOf(removed));
        return new ArrayList<Face>(unique.values());
    }

    private static List<Face> collectFaces(CapturedGeometry geometry) {
        List<Face> faces = new ArrayList<Face>();
        int id = 0;
        int batchIndex = 0;
        for (CapturedGeometry.Batch batch : geometry.batches) {
            List<CapturedGeometry.Vertex> v = batch.vertices;
            if (batch.mode == 7) { // GL_QUADS
                for (int i = 0; i + 3 < v.size(); i += 4) {
                    Face f = new Face(id++, batch.sourceGroup, batch.sourceTag, batchIndex);
                    f.v.add(v.get(i)); f.v.add(v.get(i+1)); f.v.add(v.get(i+2)); f.v.add(v.get(i+3));
                    if (!degenerate(f)) faces.add(f);
                }
            } else if (batch.mode == 4) { // GL_TRIANGLES
                for (int i = 0; i + 2 < v.size(); i += 3) {
                    Face f = new Face(id++, batch.sourceGroup, batch.sourceTag, batchIndex);
                    f.v.add(v.get(i)); f.v.add(v.get(i+1)); f.v.add(v.get(i+2));
                    if (!degenerate(f)) faces.add(f);
                }
            } else if (batch.mode == 5) { // triangle strip
                for (int i = 2; i < v.size(); i++) {
                    Face f = new Face(id++, batch.sourceGroup, batch.sourceTag, batchIndex);
                    if ((i & 1) == 0) { f.v.add(v.get(i-2)); f.v.add(v.get(i-1)); f.v.add(v.get(i)); }
                    else { f.v.add(v.get(i-1)); f.v.add(v.get(i-2)); f.v.add(v.get(i)); }
                    if (!degenerate(f)) faces.add(f);
                }
            } else if (batch.mode == 6 && v.size() >= 3) { // triangle fan
                for (int i = 2; i < v.size(); i++) {
                    Face f = new Face(id++, batch.sourceGroup, batch.sourceTag, batchIndex);
                    f.v.add(v.get(0)); f.v.add(v.get(i-1)); f.v.add(v.get(i));
                    if (!degenerate(f)) faces.add(f);
                }
            } else {
                for (int i = 0; i < v.size();) {
                    int remain = v.size() - i;
                    int take = remain >= 4 ? 4 : remain >= 3 ? 3 : 0;
                    if (take == 0) break;
                    Face f = new Face(id++, batch.sourceGroup, batch.sourceTag, batchIndex);
                    for (int j = 0; j < take; j++) f.v.add(v.get(i+j));
                    if (!degenerate(f)) faces.add(f);
                    i += take;
                }
            }
            batchIndex++;
        }
        return faces;
    }

    private static boolean degenerate(Face f) {
        if (f.v.size() < 3) return true;
        CapturedGeometry.Vertex a=f.v.get(0), b=f.v.get(1), c=f.v.get(2);
        double abx=b.x-a.x, aby=b.y-a.y, abz=b.z-a.z;
        double acx=c.x-a.x, acy=c.y-a.y, acz=c.z-a.z;
        double cx=aby*acz-abz*acy, cy=abz*acx-abx*acz, cz=abx*acy-aby*acx;
        return cx*cx+cy*cy+cz*cz < 1.0e-14;
    }

    private static int choosePrimaryTexture(List<Face> faces, Map<Integer, TextureCapture.TextureInfo> textures) {
        Map<Integer,Integer> counts = new LinkedHashMap<Integer,Integer>();
        for (Face f : faces) for (CapturedGeometry.Vertex v : f.v) {
            if (!textures.containsKey(Integer.valueOf(v.textureId))) continue;
            Integer key=Integer.valueOf(v.textureId), old=counts.get(key);
            counts.put(key, Integer.valueOf(old==null?1:old.intValue()+1));
        }
        int best = textures.isEmpty() ? 0 : textures.keySet().iterator().next().intValue();
        int bestCount = -1;
        for (Map.Entry<Integer,Integer> e : counts.entrySet()) {
            if (e.getValue().intValue() > bestCount) { best=e.getKey().intValue(); bestCount=e.getValue().intValue(); }
        }
        return best;
    }

    private static int faceTextureId(Face f, Map<Integer, TextureCapture.TextureInfo> textures, int fallback) {
        Map<Integer,Integer> counts = new LinkedHashMap<Integer,Integer>();
        for (CapturedGeometry.Vertex v : f.v) {
            if (!textures.containsKey(Integer.valueOf(v.textureId))) continue;
            Integer key=Integer.valueOf(v.textureId), old=counts.get(key);
            counts.put(key, Integer.valueOf(old==null?1:old.intValue()+1));
        }
        int best=fallback, count=-1;
        for (Map.Entry<Integer,Integer> e : counts.entrySet()) {
            if (e.getValue().intValue()>count) { best=e.getKey().intValue(); count=e.getValue().intValue(); }
        }
        return best;
    }

    private static AxisRect axisRect(Face f) {
        if (f.v.size()!=4) return null;
        for (int axis=0; axis<3; axis++) {
            double plane=coord(f.v.get(0),axis);
            if (!allCoord(f,axis,plane)) continue;
            int a=(axis==0?1:0), b=(axis==2?1:2);
            if (axis==1) { a=0; b=2; }
            double a0=Double.POSITIVE_INFINITY,a1=Double.NEGATIVE_INFINITY,b0=Double.POSITIVE_INFINITY,b1=Double.NEGATIVE_INFINITY;
            Set<String> corners=new LinkedHashSet<String>();
            for(CapturedGeometry.Vertex v:f.v){
                double av=coord(v,a), bv=coord(v,b);
                a0=Math.min(a0,av);a1=Math.max(a1,av);b0=Math.min(b0,bv);b1=Math.max(b1,bv);
            }
            if (a1-a0<EPS || b1-b0<EPS) return null;
            for(CapturedGeometry.Vertex v:f.v){
                double av=coord(v,a), bv=coord(v,b);
                int ai=near(av,a0)?0:near(av,a1)?1:-1;
                int bi=near(bv,b0)?0:near(bv,b1)?1:-1;
                if(ai<0||bi<0)return null;
                corners.add(ai+":"+bi);
            }
            if(corners.size()!=4)return null;
            return new AxisRect(f,axis,plane,a0,a1,b0,b1);
        }
        return null;
    }

    private static List<Cuboid> reconstructCuboids(List<Face> faces,
                                                    Map<Integer, TextureCapture.TextureInfo> textures,
                                                    int primaryTextureId) {
        /*
         * v2.3: provenance-first reconstruction.
         *
         * The old v2.2 matcher searched the whole model for opposite rectangles
         * with matching spans. That is mathematically tempting but disastrous for
         * furniture/machines containing many equal panels: a west face from one
         * leg could be paired with an east face from another leg and the remaining
         * four rectangles could come from still other parts. The result is the
         * classic "exploded model" seen in Blockbench.
         *
         * ModelRenderer/ModelBox emits its six TexturedQuad faces consecutively
         * into one display-list invocation. RenderBlocks also tends to emit each
         * render-bounds cuboid as six consecutive quads. We therefore reconstruct
         * ONLY strict six-face windows from one provenance group. Anything less
         * certain remains an exact mesh instead of becoming a guessed cube.
         */
        Map<Long, List<Face>> groups = new LinkedHashMap<Long, List<Face>>();
        for (Face f : faces) {
            Long key = Long.valueOf(f.sourceGroup);
            List<Face> list = groups.get(key);
            if (list == null) { list = new ArrayList<Face>(); groups.put(key, list); }
            list.add(f);
        }

        List<Cuboid> result = new ArrayList<Cuboid>();
        int strictWindows = 0;
        int cornerWindows = 0;
        int rejectedWindows = 0;
        for (Map.Entry<Long, List<Face>> entry : groups.entrySet()) {
            List<Face> list = entry.getValue();
            Collections.sort(list, new Comparator<Face>() {
                public int compare(Face a, Face b) { return a.id - b.id; }
            });

            int i = 0;
            while (i < list.size()) {
                while (i < list.size() && list.get(i).used) i++;
                if (i + 5 >= list.size()) break;

                List<Face> six = new ArrayList<Face>(6);
                boolean clean = true;
                int firstId = list.get(i).id;
                for (int j = 0; j < 6; j++) {
                    Face f = list.get(i + j);
                    if (f.used || f.sourceGroup != entry.getKey().longValue()) { clean = false; break; }
                    // No hidden leap across unrelated geometry. Small id gaps are
                    // accepted only for degenerate faces filtered during collection.
                    if (f.id - firstId > 7) { clean = false; break; }
                    six.add(f);
                }
                if (!clean) { i++; continue; }

                Cuboid cube = cuboidFromExactlySix(six);
                boolean cornerRecovered = false;
                if (cube == null) {
                    // Some old renderers produce a mathematically perfect axis-aligned
                    // ModelBox but the six quads differ by tiny matrix/float noise in
                    // their span bookkeeping. Reconstruct the box from its eight corner
                    // positions instead of throwing the whole display list into Mesh.
                    cube = cuboidFromEightCorners(six);
                    cornerRecovered = cube != null;
                }
                if (cube != null) {
                    if (cornerRecovered) cornerWindows++; else strictWindows++;
                    for (Face f : cube.sides) f.used = true;
                    result.add(cube);
                    i += 6;
                } else {
                    rejectedWindows++;
                    i++;
                }
            }
        }
        RipDebug.log("export.provenanceGroups", Integer.valueOf(groups.size()));
        RipDebug.log("export.strictCubeWindows", Integer.valueOf(strictWindows));
        RipDebug.log("export.cornerCubeWindows", Integer.valueOf(cornerWindows));
        RipDebug.log("export.rejectedCubeWindows", Integer.valueOf(rejectedWindows));
        return result;
    }

    private static Cuboid cuboidFromEightCorners(List<Face> six) {
        if (six == null || six.size() != 6) return null;
        double x0=Double.POSITIVE_INFINITY,y0=Double.POSITIVE_INFINITY,z0=Double.POSITIVE_INFINITY;
        double x1=Double.NEGATIVE_INFINITY,y1=Double.NEGATIVE_INFINITY,z1=Double.NEGATIVE_INFINITY;
        for(Face f:six){
            if(f==null||f.v.size()!=4)return null;
            for(CapturedGeometry.Vertex v:f.v){
                x0=Math.min(x0,v.x);x1=Math.max(x1,v.x);
                y0=Math.min(y0,v.y);y1=Math.max(y1,v.y);
                z0=Math.min(z0,v.z);z1=Math.max(z1,v.z);
            }
        }
        if(x1-x0<CORNER_EPS||y1-y0<CORNER_EPS||z1-z0<CORNER_EPS)return null;
        Set<Integer> corners=new LinkedHashSet<Integer>();
        for(Face f:six)for(CapturedGeometry.Vertex v:f.v){
            int xb=nearCorner(v.x,x0)?0:nearCorner(v.x,x1)?1:-1;
            int yb=nearCorner(v.y,y0)?0:nearCorner(v.y,y1)?1:-1;
            int zb=nearCorner(v.z,z0)?0:nearCorner(v.z,z1)?1:-1;
            if(xb<0||yb<0||zb<0)return null;
            corners.add(Integer.valueOf(xb|(yb<<1)|(zb<<2)));
        }
        if(corners.size()!=8)return null;
        Cuboid c=new Cuboid();c.minX=x0;c.maxX=x1;c.minY=y0;c.maxY=y1;c.minZ=z0;c.maxZ=z1;
        for(Face f:six){
            int side=-1;
            if(allCoordLoose(f,0,x0))side=0;else if(allCoordLoose(f,0,x1))side=1;
            else if(allCoordLoose(f,1,y0))side=2;else if(allCoordLoose(f,1,y1))side=3;
            else if(allCoordLoose(f,2,z0))side=4;else if(allCoordLoose(f,2,z1))side=5;
            if(side<0||c.sides[side]!=null)return null;
            c.sides[side]=f;
        }
        for(Face f:c.sides)if(f==null)return null;
        return c;
    }

    private static boolean nearCorner(double a,double b){return Math.abs(a-b)<=CORNER_EPS;}
    private static boolean allCoordLoose(Face f,int axis,double val){for(CapturedGeometry.Vertex v:f.v)if(!nearCorner(coord(v,axis),val))return false;return true;}

    private static Cuboid cuboidFromExactlySix(List<Face> six) {
        if (six == null || six.size() != 6) return null;
        AxisRect[] rects = new AxisRect[6];
        int[] axisCount = new int[3];
        double[] minPlane = {Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY};
        double[] maxPlane = {Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY};
        for (int i = 0; i < 6; i++) {
            AxisRect r = axisRect(six.get(i));
            if (r == null) return null;
            rects[i] = r;
            axisCount[r.axis]++;
            minPlane[r.axis] = Math.min(minPlane[r.axis], r.plane);
            maxPlane[r.axis] = Math.max(maxPlane[r.axis], r.plane);
        }
        if (axisCount[0] != 2 || axisCount[1] != 2 || axisCount[2] != 2) return null;
        if (near(minPlane[0], maxPlane[0]) || near(minPlane[1], maxPlane[1]) || near(minPlane[2], maxPlane[2])) return null;

        double x0=minPlane[0], x1=maxPlane[0], y0=minPlane[1], y1=maxPlane[1], z0=minPlane[2], z1=maxPlane[2];
        Cuboid c = new Cuboid();
        c.minX=x0; c.maxX=x1; c.minY=y0; c.maxY=y1; c.minZ=z0; c.maxZ=z1;

        for (AxisRect r : rects) {
            if (r.axis == 0) {
                if (!sameSpan(r.a0,r.a1,y0,y1) || !sameSpan(r.b0,r.b1,z0,z1)) return null;
                int side = near(r.plane,x0) ? 0 : near(r.plane,x1) ? 1 : -1;
                if (side < 0 || c.sides[side] != null) return null;
                c.sides[side] = r.face;
            } else if (r.axis == 1) {
                if (!sameSpan(r.a0,r.a1,x0,x1) || !sameSpan(r.b0,r.b1,z0,z1)) return null;
                int side = near(r.plane,y0) ? 2 : near(r.plane,y1) ? 3 : -1;
                if (side < 0 || c.sides[side] != null) return null;
                c.sides[side] = r.face;
            } else {
                if (!sameSpan(r.a0,r.a1,x0,x1) || !sameSpan(r.b0,r.b1,y0,y1)) return null;
                int side = near(r.plane,z0) ? 4 : near(r.plane,z1) ? 5 : -1;
                if (side < 0 || c.sides[side] != null) return null;
                c.sides[side] = r.face;
            }
        }
        for (Face f : c.sides) if (f == null) return null;
        return c;
    }

    private static AxisRect findRect(List<AxisRect> rects,int axis,double plane,double a0,double a1,double b0,double b1){
        for(AxisRect r:rects){if(r.axis!=axis||r.face.used)continue;if(!near(r.plane,plane))continue;if(sameSpan(r.a0,r.a1,a0,a1)&&sameSpan(r.b0,r.b1,b0,b1))return r;}return null;
    }
    private static boolean sameSpan(double a0,double a1,double b0,double b1){return near(a0,b0)&&near(a1,b1);}
    private static boolean near(double a,double b){return Math.abs(a-b)<=EPS;}
    private static double coord(CapturedGeometry.Vertex v,int axis){return axis==0?v.x:axis==1?v.y:v.z;}
    private static boolean allCoord(Face f,int axis,double val){for(CapturedGeometry.Vertex v:f.v)if(!near(coord(v,axis),val))return false;return true;}

    private static FaceUv fitCubeUv(Face f,int side,Cuboid cube,
                                    Map<Integer,TextureCapture.TextureInfo> textures,int primaryTextureId){
        if(f==null||f.v.size()!=4)return null;
        int textureId=faceTextureId(f,textures,primaryTextureId);
        TextureCapture.TextureInfo tex=textures.get(Integer.valueOf(textureId));
        int tw=tex==null?16:tex.width, th=tex==null?16:tex.height;
        double[][] actual=new double[4][2];
        boolean[] occupied=new boolean[4];
        for(CapturedGeometry.Vertex v:f.v){
            int corner=cornerIndex(side,v,cube);
            if(corner<0||occupied[corner])return null;
            occupied[corner]=true;actual[corner][0]=v.u*tw;actual[corner][1]=v.v*th;
        }
        double minU=Double.POSITIVE_INFINITY,maxU=Double.NEGATIVE_INFINITY,minV=Double.POSITIVE_INFINITY,maxV=Double.NEGATIVE_INFINITY;
        for(int i=0;i<4;i++){minU=Math.min(minU,actual[i][0]);maxU=Math.max(maxU,actual[i][0]);minV=Math.min(minV,actual[i][1]);maxV=Math.max(maxV,actual[i][1]);}
        if(maxU-minU<1e-8||maxV-minV<1e-8)return null;

        FaceUv best=null;
        for(int flipU=0;flipU<2;flipU++)for(int flipV=0;flipV<2;flipV++)for(int rot=0;rot<4;rot++){
            double u1=flipU==0?minU:maxU,u2=flipU==0?maxU:minU;
            double v1=flipV==0?minV:maxV,v2=flipV==0?maxV:minV;
            double[][] base={{u1,v1},{u2,v1},{u2,v2},{u1,v2}};
            double error=0;
            for(int i=0;i<4;i++){
                // Blockbench rotates CubeFace UVs in 90 degree steps. A cyclic
                // shift represents the four rectangle rotations; endpoint order
                // handles the two mirrors.
                int bi=(i-rot+8)%4;
                double du=actual[i][0]-base[bi][0],dv=actual[i][1]-base[bi][1];
                error+=du*du+dv*dv;
            }
            error=Math.sqrt(error/4.0);
            if(best==null||error<best.error){best=new FaceUv();best.u1=u1;best.v1=v1;best.u2=u2;best.v2=v2;best.rotation=rot*90;best.textureId=textureId;best.error=error;}
        }
        return best;
    }

    /** Canonical TL,TR,BR,BL corner when looking at the outside of a face. */
    private static int cornerIndex(int side,CapturedGeometry.Vertex v,Cuboid c){
        boolean left,right,top,bottom;
        switch(side){
            case 0: // west: horizontal is Z reversed
                left=near(v.z,c.maxZ);right=near(v.z,c.minZ);top=near(v.y,c.maxY);bottom=near(v.y,c.minY);break;
            case 1: // east
                left=near(v.z,c.minZ);right=near(v.z,c.maxZ);top=near(v.y,c.maxY);bottom=near(v.y,c.minY);break;
            case 2: // down
                left=near(v.x,c.minX);right=near(v.x,c.maxX);top=near(v.z,c.maxZ);bottom=near(v.z,c.minZ);break;
            case 3: // up
                left=near(v.x,c.minX);right=near(v.x,c.maxX);top=near(v.z,c.minZ);bottom=near(v.z,c.maxZ);break;
            case 4: // north
                left=near(v.x,c.minX);right=near(v.x,c.maxX);top=near(v.y,c.maxY);bottom=near(v.y,c.minY);break;
            case 5: // south
                left=near(v.x,c.maxX);right=near(v.x,c.minX);top=near(v.y,c.maxY);bottom=near(v.y,c.minY);break;
            default:return -1;
        }
        if(left&&top)return 0;if(right&&top)return 1;if(right&&bottom)return 2;if(left&&bottom)return 3;return -1;
    }

    private static void writeCube(StringBuilder out,String uuid,String name,Cuboid c,
                                  Map<Integer,TextureCapture.TextureInfo> textures,
                                  Map<Integer,String> textureUuid,int primaryTextureId){
        double cx=(c.minX+c.maxX)*8.0,cy=(c.minY+c.maxY)*8.0,cz=(c.minZ+c.maxZ)*8.0;
        out.append("    {\"name\": \"").append(name).append("\", \"type\": \"cube\", \"uuid\": \"").append(uuid).append("\", ")
                .append("\"from\": [").append(num(c.minX*16)).append(',').append(num(c.minY*16)).append(',').append(num(c.minZ*16)).append("], ")
                .append("\"to\": [").append(num(c.maxX*16)).append(',').append(num(c.maxY*16)).append(',').append(num(c.maxZ*16)).append("], ")
                .append("\"origin\": [").append(num(cx)).append(',').append(num(cy)).append(',').append(num(cz)).append("], \"rotation\": [0,0,0], \"faces\": {");
        for(int side=0;side<6;side++){
            if(side>0)out.append(',');
            FaceUv uv=c.uv[side];
            out.append('"').append(DIR_NAMES[side]).append("\": {");
            if(uv==null||uv.error>UV_EPS_PIXELS){
                out.append("\"uv\": [0,0,0,0], \"texture\": null, \"enabled\": false");
            }else{
                String texUuid=textureUuid.get(Integer.valueOf(uv.textureId));
                if(texUuid==null)texUuid=textureUuid.get(Integer.valueOf(primaryTextureId));
                out.append("\"uv\": [").append(num(uv.u1)).append(',').append(num(uv.v1)).append(',').append(num(uv.u2)).append(',').append(num(uv.v2)).append(']');
                if(uv.rotation!=0)out.append(", \"rotation\": ").append(uv.rotation);
                out.append(", \"texture\": ");if(texUuid==null)out.append("null");else out.append('"').append(texUuid).append('"');
            }
            out.append('}');
        }
        out.append("}}");
    }

    private static void writeMesh(StringBuilder out,String uuid,List<Face> faces,
                                  Map<Integer,TextureCapture.TextureInfo> textures,
                                  Map<Integer,String> textureUuid,int primaryTextureId){
        out.append("    {\"name\": \"ripped_mesh_remainder\", \"type\": \"mesh\", \"uuid\": \"").append(uuid)
                .append("\", \"origin\": [0,0,0], \"rotation\": [0,0,0], \"vertices\": {");
        Map<String,String> vertexIds=new LinkedHashMap<String,String>();
        int vi=0;boolean first=true;
        for(Face f:faces)for(CapturedGeometry.Vertex v:f.v){
            String key=positionKey(v);if(vertexIds.containsKey(key))continue;
            String id="v"+(vi++);vertexIds.put(key,id);
            if(!first)out.append(',');first=false;
            out.append('"').append(id).append("\": [").append(num(v.x*16)).append(',').append(num(v.y*16)).append(',').append(num(v.z*16)).append(']');
        }
        out.append("}, \"faces\": {");
        first=true;int fi=0;
        for(Face f:faces){
            if(f.v.size()<3)continue;
            if(!first)out.append(',');first=false;
            int tid=faceTextureId(f,textures,primaryTextureId);TextureCapture.TextureInfo tex=textures.get(Integer.valueOf(tid));int tw=tex==null?16:tex.width,th=tex==null?16:tex.height;
            String texUuid=textureUuid.get(Integer.valueOf(tid));if(texUuid==null)texUuid=textureUuid.get(Integer.valueOf(primaryTextureId));
            out.append('"').append("f").append(fi++).append("\": {\"uv\": {");
            for(int j=0;j<f.v.size();j++){
                if(j>0)out.append(',');CapturedGeometry.Vertex v=f.v.get(j);String id=vertexIds.get(positionKey(v));
                out.append('"').append(id).append("\": [").append(num(v.u*tw)).append(',').append(num(v.v*th)).append(']');
            }
            out.append("}, \"vertices\": [");
            for(int j=0;j<f.v.size();j++){if(j>0)out.append(',');out.append('"').append(vertexIds.get(positionKey(f.v.get(j)))).append('"');}
            out.append("], \"texture\": ");if(texUuid==null)out.append("null");else out.append('"').append(texUuid).append('"');out.append('}');
        }
        out.append("}}");
    }

    private static String positionKey(CapturedGeometry.Vertex v){return quant(v.x)+":"+quant(v.y)+":"+quant(v.z);}
    private static long quant(double v){return Math.round(v/EPS);}

    private static String pngDataUrl(File file) throws Exception {
        FileInputStream in = new FileInputStream(file);
        ByteArrayOutputStream out = new ByteArrayOutputStream((int)Math.min(Integer.MAX_VALUE, Math.max(1024L, file.length())));
        try { byte[] buf=new byte[8192];int n;while((n=in.read(buf))>=0)out.write(buf,0,n); } finally { in.close(); }
        return "data:image/png;base64," + Base64.getEncoder().encodeToString(out.toByteArray());
    }

    private static String num(double d){if(Math.abs(d)<1e-8)d=0;long l=Math.round(d);if(Math.abs(d-l)<1e-7)return Long.toString(l);return String.format(java.util.Locale.US,"%.6f",d).replaceAll("0+$","").replaceAll("\\.$","");}
    private static String esc(String s){if(s==null)return"";return s.replace("\\","\\\\").replace("\"","\\\"").replace("\n","\\n").replace("\r","\\r");}
}
