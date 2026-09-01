package ru.givler.ateliercraft.editor.rip.capture;

import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureMap;
import ru.givler.ateliercraft.editor.rip.debug.RipDebug;
import ru.givler.ateliercraft.editor.rip.direct.DirectModelScene;
import ru.givler.ateliercraft.editor.rip.util.Reflect;

import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Resolves atlas UVs to actual TextureAtlasSprites and rewrites UVs locally. */
public final class AtlasSpriteResolver {
    private static final double EPSILON = 0.00002D;
    private static final int FIRST_SYNTHETIC_ID = 0x60000000;

    private AtlasSpriteResolver() {
    }

    public static Map<Integer, TextureCapture.TextureInfo> resolve(
            CapturedGeometry geometry,
            DirectModelScene directScene,
            Map<Integer, TextureCapture.LoadedTexture> loaded,
            File texturesDir,
            RipDebug debug) {

        Map<Integer, Atlas> atlases = findAtlases(loaded);
        Map<String, ResolvedSprite> resolved = new LinkedHashMap<String, ResolvedSprite>();
        int[] nextId = new int[] { FIRST_SYNTHETIC_ID };

        remapCapturedGeometry(geometry, atlases, resolved, nextId, debug);
        remapDirectScene(directScene, atlases, resolved, nextId, debug);

        Map<Integer, TextureCapture.TextureInfo> result =
                new LinkedHashMap<Integer, TextureCapture.TextureInfo>();
        int index = 0;
        for (ResolvedSprite entry : resolved.values()) {
            try {
                TextureCapture.TextureInfo info = TextureCapture.dumpSprite(
                        entry.syntheticId, entry.atlas.map, entry.sprite,
                        texturesDir, index++);
                result.put(Integer.valueOf(entry.syntheticId), info);
                debug.line("texture.sprite " + entry.sprite.getIconName()
                        + " atlas=" + entry.atlas.glId + " -> " + info.fileName);
            } catch (Throwable failure) {
                debug.throwable("SPRITE DUMP " + entry.sprite.getIconName(), failure);
            }
        }
        return result;
    }

    public static Set<Integer> atlasTextureIds(
            Map<Integer, TextureCapture.LoadedTexture> loaded) {
        return new LinkedHashSet<Integer>(findAtlases(loaded).keySet());
    }

    private static Map<Integer, Atlas> findAtlases(
            Map<Integer, TextureCapture.LoadedTexture> loaded) {
        Map<Integer, Atlas> result = new LinkedHashMap<Integer, Atlas>();
        for (Map.Entry<Integer, TextureCapture.LoadedTexture> entry : loaded.entrySet()) {
            if (!(entry.getValue().texture instanceof TextureMap)) continue;
            TextureMap map = (TextureMap) entry.getValue().texture;
            Atlas atlas = new Atlas();
            atlas.glId = entry.getKey().intValue();
            atlas.map = map;
            try {
                Object value = Reflect.get(map, "mapUploadedSprites", "field_94252_e");
                if (value instanceof Map) {
                    for (Object sprite : ((Map) value).values()) {
                        if (sprite instanceof TextureAtlasSprite) {
                            TextureAtlasSprite texture = (TextureAtlasSprite) sprite;
                            if (!"missingno".equals(texture.getIconName())) atlas.sprites.add(texture);
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
            if (!atlas.sprites.isEmpty()) result.put(entry.getKey(), atlas);
        }
        return result;
    }

    private static void remapCapturedGeometry(
            CapturedGeometry geometry,
            Map<Integer, Atlas> atlases,
            Map<String, ResolvedSprite> resolved,
            int[] nextId,
            RipDebug debug) {
        if (geometry == null) return;

        for (CapturedGeometry.Batch batch : geometry.batches) {
            int primitiveSize = batch.mode == 7 ? 4 : batch.mode == 4 ? 3 : 0;
            if (primitiveSize > 0) {
                for (int start = 0; start + primitiveSize <= batch.vertices.size(); start += primitiveSize) {
                    remapVertices(batch.vertices.subList(start, start + primitiveSize),
                            atlases, resolved, nextId);
                }
            } else {
                remapVertices(batch.vertices, atlases, resolved, nextId);
            }
        }

        geometry.textureIds.clear();
        for (CapturedGeometry.Batch batch : geometry.batches) {
            for (CapturedGeometry.Vertex vertex : batch.vertices) {
                geometry.textureIds.add(Integer.valueOf(vertex.textureId));
            }
        }
        debug.kv("texture.spriteRemap.count", Integer.valueOf(resolved.size()));
    }

    private static void remapVertices(
            List<CapturedGeometry.Vertex> vertices,
            Map<Integer, Atlas> atlases,
            Map<String, ResolvedSprite> resolved,
            int[] nextId) {
        if (vertices == null || vertices.isEmpty()) return;
        int textureId = vertices.get(0).textureId;
        for (CapturedGeometry.Vertex vertex : vertices) {
            if (vertex.textureId != textureId) return;
        }
        Atlas atlas = atlases.get(Integer.valueOf(textureId));
        if (atlas == null) return;

        double[] u = new double[vertices.size()];
        double[] v = new double[vertices.size()];
        for (int i = 0; i < vertices.size(); i++) {
            u[i] = vertices.get(i).u;
            v[i] = vertices.get(i).v;
        }
        TextureAtlasSprite sprite = findSprite(atlas.sprites, u, v);
        if (sprite == null) return;
        ResolvedSprite target = getResolved(atlas, sprite, resolved, nextId);
        for (CapturedGeometry.Vertex vertex : vertices) {
            vertex.u = local(vertex.u, sprite.getMinU(), sprite.getMaxU());
            vertex.v = local(vertex.v, sprite.getMinV(), sprite.getMaxV());
            vertex.textureId = target.syntheticId;
        }
    }

    private static void remapDirectScene(
            DirectModelScene scene,
            Map<Integer, Atlas> atlases,
            Map<String, ResolvedSprite> resolved,
            int[] nextId,
            RipDebug debug) {
        if (scene == null) return;
        for (DirectModelScene.Part part : scene.parts) {
            Atlas atlas = atlases.get(Integer.valueOf(part.textureId));
            for (DirectModelScene.Box box : part.boxes) {
                for (DirectModelScene.Face face : box.faces) {
                    if (face == null) continue;
                    face.textureId = part.textureId;
                    if (atlas == null) continue;
                    double[] u = new double[4];
                    double[] v = new double[4];
                    boolean complete = true;
                    for (int i = 0; i < 4; i++) {
                        if (face.vertices[i] == null) {
                            complete = false;
                            break;
                        }
                        u[i] = face.vertices[i].u;
                        v[i] = face.vertices[i].v;
                    }
                    if (!complete) continue;
                    TextureAtlasSprite sprite = findSprite(atlas.sprites, u, v);
                    if (sprite == null) continue;
                    ResolvedSprite target = getResolved(atlas, sprite, resolved, nextId);
                    face.textureId = target.syntheticId;
                    for (DirectModelScene.UvVertex vertex : face.vertices) {
                        vertex.u = local(vertex.u, sprite.getMinU(), sprite.getMaxU());
                        vertex.v = local(vertex.v, sprite.getMinV(), sprite.getMaxV());
                    }
                }
            }
        }
        debug.kv("texture.directSpriteRemap.count", Integer.valueOf(resolved.size()));
    }

    private static TextureAtlasSprite findSprite(
            Collection<TextureAtlasSprite> sprites, double[] u, double[] v) {
        double centerU = average(u);
        double centerV = average(v);
        TextureAtlasSprite best = null;
        double bestArea = Double.MAX_VALUE;
        for (TextureAtlasSprite sprite : sprites) {
            if (!contains(sprite, centerU, centerV, 0.0D)) continue;
            boolean allInside = true;
            for (int i = 0; i < u.length; i++) {
                if (!contains(sprite, u[i], v[i], EPSILON)) {
                    allInside = false;
                    break;
                }
            }
            if (!allInside) continue;
            double area = (sprite.getMaxU() - sprite.getMinU())
                    * (sprite.getMaxV() - sprite.getMinV());
            if (area < bestArea) {
                best = sprite;
                bestArea = area;
            }
        }
        return best;
    }

    private static boolean contains(TextureAtlasSprite sprite, double u, double v, double epsilon) {
        return u >= sprite.getMinU() - epsilon && u <= sprite.getMaxU() + epsilon
                && v >= sprite.getMinV() - epsilon && v <= sprite.getMaxV() + epsilon;
    }

    private static double average(double[] values) {
        double total = 0.0D;
        for (double value : values) total += value;
        return total / values.length;
    }

    private static double local(double value, double min, double max) {
        double size = max - min;
        if (size <= 0.0D) return 0.0D;
        double result = (value - min) / size;
        if (result < 0.0D && result > -EPSILON * 4.0D) return 0.0D;
        if (result > 1.0D && result < 1.0D + EPSILON * 4.0D) return 1.0D;
        return result;
    }

    private static ResolvedSprite getResolved(
            Atlas atlas,
            TextureAtlasSprite sprite,
            Map<String, ResolvedSprite> resolved,
            int[] nextId) {
        String key = atlas.glId + "|" + sprite.getIconName();
        ResolvedSprite result = resolved.get(key);
        if (result == null) {
            result = new ResolvedSprite();
            result.atlas = atlas;
            result.sprite = sprite;
            result.syntheticId = nextId[0]++;
            resolved.put(key, result);
        }
        return result;
    }

    private static final class Atlas {
        int glId;
        TextureMap map;
        final List<TextureAtlasSprite> sprites = new ArrayList<TextureAtlasSprite>();
    }

    private static final class ResolvedSprite {
        int syntheticId;
        Atlas atlas;
        TextureAtlasSprite sprite;
    }
}
