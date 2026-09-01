package ru.givler.ateliercraft.editor.rip.capture;

import ru.givler.ateliercraft.editor.rip.util.Reflect;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.Map;

public final class TextureCapture {
    public static final class LoadedTexture {
        public ResourceLocation location;
        public Object texture;
    }

    public static final class TextureInfo {
        public int glId;
        public ResourceLocation location;
        public int width;
        public int height;
        public File file;
        public String fileName;
    }

    private TextureCapture() {}

    public static Map<Integer, LoadedTexture> resolveLoadedTextures() {
        Map<Integer, LoadedTexture> result = new LinkedHashMap<Integer, LoadedTexture>();
        try {
            Minecraft mc = Minecraft.getMinecraft();
            TextureManager manager = mc.getTextureManager();
            Object value = Reflect.get(manager, "mapTextureObjects", "field_110585_a");
            if (!(value instanceof Map)) return result;
            Map map = (Map) value;
            for (Object entryObj : map.entrySet()) {
                Map.Entry entry = (Map.Entry) entryObj;
                if (!(entry.getKey() instanceof ResourceLocation) || entry.getValue() == null) continue;
                Object texture = entry.getValue();
                Method m = Reflect.method(texture.getClass(), new Class[0], "getGlTextureId", "func_110552_b");
                Object id = m.invoke(texture);
                if (id instanceof Number) {
                    LoadedTexture loaded = new LoadedTexture();
                    loaded.location = (ResourceLocation) entry.getKey();
                    loaded.texture = texture;
                    result.put(Integer.valueOf(((Number) id).intValue()), loaded);
                }
            }
        } catch (Throwable ignored) {
        }
        return result;
    }

    /** Writes one real atlas sprite already resolved through the active resource pack. */
    public static TextureInfo dumpSprite(int syntheticId, TextureMap atlas,
                                         TextureAtlasSprite sprite, File dir, int index) throws Exception {
        TextureInfo info = new TextureInfo();
        info.glId = syntheticId;
        ResourceLocation icon = new ResourceLocation(sprite.getIconName());
        String basePath = String.valueOf(Reflect.get(atlas, "basePath", "field_94254_c"));
        info.location = new ResourceLocation(icon.getResourceDomain(),
                basePath + "/" + icon.getResourcePath() + ".png");
        info.width = sprite.getIconWidth();
        info.height = sprite.getIconHeight();
        info.fileName = originalFileName(dir, info.location.toString(), index);
        info.file = new File(dir, info.fileName);

        BufferedImage source = null;
        InputStream input = null;
        try {
            input = Minecraft.getMinecraft().getResourceManager().getResource(info.location).getInputStream();
            source = ImageIO.read(input);
        } catch (Throwable ignored) {
            source = null;
        } finally {
            if (input != null) input.close();
        }
        if (source != null && source.getWidth() >= info.width && source.getHeight() >= info.height) {
            BufferedImage image = new BufferedImage(info.width, info.height, BufferedImage.TYPE_INT_ARGB);
            java.awt.Graphics graphics = image.getGraphics();
            try { graphics.drawImage(source, 0, 0, info.width, info.height,
                    0, 0, info.width, info.height, null); }
            finally { graphics.dispose(); }
            ImageIO.write(image, "PNG", info.file);
            return info;
        }

        int[][] frame = sprite.getFrameCount() > 0 ? sprite.getFrameTextureData(0) : null;
        int[] pixels = frame != null && frame.length > 0 ? frame[0] : null;
        if (pixels == null || pixels.length < info.width * info.height) {
            throw new IllegalStateException("Sprite has no readable base frame: " + sprite.getIconName());
        }

        BufferedImage image = new BufferedImage(info.width, info.height, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0, 0, info.width, info.height, pixels, 0, info.width);
        ImageIO.write(image, "PNG", info.file);
        return info;
    }

    public static TextureInfo dump(int textureId, ResourceLocation location, File dir, int index) throws Exception {
        TextureInfo info = new TextureInfo();
        info.glId = textureId;
        info.location = location;
        info.fileName = location == null
                ? uniqueFileName(dir, "gl_texture_" + textureId + ".png", index)
                : originalFileName(dir, location.toString(), index);
        info.file = new File(dir, info.fileName);

        int previous = GL11.glGetInteger(0x8069);
        GL11.glBindTexture(0x0DE1, textureId);
        int width = GL11.glGetTexLevelParameteri(0x0DE1, 0, 0x1000);
        int height = GL11.glGetTexLevelParameteri(0x0DE1, 0, 0x1001);
        if (width <= 0 || height <= 0 || width > 16384 || height > 16384) {
            GL11.glBindTexture(0x0DE1, previous);
            throw new IllegalStateException("Invalid GL texture size " + width + "x" + height);
        }

        ByteBuffer pixels = BufferUtils.createByteBuffer(width * height * 4);
        GL11.glGetTexImage(0x0DE1, 0, 0x1908, 0x1401, pixels);
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int p = (y * width + x) * 4;
                int r = pixels.get(p) & 255;
                int g = pixels.get(p + 1) & 255;
                int b = pixels.get(p + 2) & 255;
                int a = pixels.get(p + 3) & 255;
                image.setRGB(x, y, (a << 24) | (r << 16) | (g << 8) | b);
            }
        }
        ImageIO.write(image, "PNG", info.file);
        info.width = width;
        info.height = height;
        GL11.glBindTexture(0x0DE1, previous);
        return info;
    }

    private static String sanitize(String s) {
        return s.replace(':', '_').replace('/', '_').replace('\\', '_').replaceAll("[^a-zA-Z0-9._-]", "_");
    }

    /** Keeps the source resource's actual leaf filename whenever possible. */
    public static String originalFileName(File dir, String resourceName, int index) {
        String path = resourceName == null ? "texture" : resourceName;
        int colon = path.indexOf(':');
        if (colon >= 0) path = path.substring(colon + 1);
        path = path.replace('\\', '/');
        int slash = path.lastIndexOf('/');
        String leaf = slash >= 0 ? path.substring(slash + 1) : path;
        if (!leaf.toLowerCase(java.util.Locale.ROOT).endsWith(".png")) leaf += ".png";
        return uniqueFileName(dir, sanitize(leaf), index);
    }

    private static String uniqueFileName(File dir, String preferred, int index) {
        if (!new File(dir, preferred).exists()) return preferred;
        int dot = preferred.lastIndexOf('.');
        String stem = dot < 0 ? preferred : preferred.substring(0, dot);
        String extension = dot < 0 ? "" : preferred.substring(dot);
        String candidate = stem + "_" + index + extension;
        int suffix = 2;
        while (new File(dir, candidate).exists()) candidate = stem + "_" + index + "_" + suffix++ + extension;
        return candidate;
    }
}
