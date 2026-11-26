package ru.givler.ateliercraft.editor.util;

import net.minecraft.client.Minecraft;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;

import javax.imageio.ImageIO;
import java.awt.Image;
import java.awt.Toolkit;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;

public final class TextureClipboard {
    private TextureClipboard() {}

    /**
     * Copies the source PNG currently resolved by Minecraft's resource manager.
     * Resource-pack overrides are therefore respected. Animated sprites keep the
     * full source sprite-sheet instead of being reduced to a screenshot.
     */
    public static final class TextureImage {
        public final ResourceLocation location;
        public final BufferedImage image;

        public TextureImage(ResourceLocation location, BufferedImage image) {
            this.location = location;
            this.image = image;
        }
    }

    public static String copyTexture(ItemStack stack) throws Exception {
        TextureImage result = readTexture(stack);
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new ImageSelection(result.image), null);
        return result.location.toString();
    }

    public static String copyTexture(ResourceLocation location) throws Exception {
        TextureImage texture = readTexture(location);
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new ImageSelection(texture.image), null);
        return location.toString();
    }

    public static TextureImage readTexture(ResourceLocation location) throws IOException {
        if (location == null) throw new IOException("No texture location");
        try (InputStream input = Minecraft.getMinecraft().getResourceManager().getResource(location).getInputStream()) {
            BufferedImage image = ImageIO.read(input);
            if (image == null) throw new IOException("Could not decode " + location);
            return new TextureImage(location, image);
        }
    }

    public static ResourceLocation iconTextureLocation(String iconName, boolean block) {
        ResourceLocation icon = new ResourceLocation(iconName);
        String path = icon.getResourcePath();
        if (!path.startsWith("textures/")) path = (block ? "textures/blocks/" : "textures/items/") + path;
        if (!path.endsWith(".png")) path += ".png";
        return new ResourceLocation(icon.getResourceDomain(), path);
    }

    /** Resolves and decodes the original resource-pack PNG without touching the clipboard. */
    public static TextureImage readTexture(ItemStack stack) throws Exception {
        if (stack == null) throw new IOException("No item stack");

        Object item = invokeAny(stack, new String[] {"getItem", "func_77973_b"}, new Class[0], new Object[0]);
        if (item == null) throw new IOException("Stack has no item");

        Object icon = null;
        try {
            icon = invokeAny(item, new String[] {"getIcon"},
                    new Class[] {ItemStack.class, Integer.TYPE}, new Object[] {stack, Integer.valueOf(0)});
        } catch (Throwable ignored) {
        }
        if (icon == null) {
            icon = invokeAny(stack, new String[] {"getIconIndex", "func_77954_c"},
                    new Class[0], new Object[0]);
        }
        if (icon == null) throw new IOException("Item has no atlas icon");

        Object iconNameObj = invokeAny(icon, new String[] {"getIconName", "func_94215_i"},
                new Class[0], new Object[0]);
        String iconName = iconNameObj == null ? null : iconNameObj.toString();
        if (iconName == null || iconName.length() == 0) throw new IOException("Icon has no resource name");

        int colon = iconName.indexOf(':');
        String domain = colon >= 0 ? iconName.substring(0, colon) : "minecraft";
        String path = colon >= 0 ? iconName.substring(colon + 1) : iconName;

        int spriteNumber = 1;
        try {
            Object spriteObj = invokeAny(item, new String[] {"getSpriteNumber", "func_94901_k"},
                    new Class[0], new Object[0]);
            if (spriteObj instanceof Number) spriteNumber = ((Number) spriteObj).intValue();
        } catch (Throwable ignored) {
        }

        String texturePath;
        if (path.startsWith("textures/") && path.endsWith(".png")) {
            texturePath = path;
        } else {
            texturePath = "textures/" + (spriteNumber == 0 ? "blocks" : "items") + "/" + path;
            if (!texturePath.endsWith(".png")) texturePath += ".png";
        }

        ResourceLocation texture = new ResourceLocation(domain, texturePath);
        Object minecraft = invokeStaticAny(Minecraft.class,
                new String[] {"getMinecraft", "func_71410_x"}, new Class[0], new Object[0]);
        Object resourceManager = invokeAny(minecraft,
                new String[] {"getResourceManager", "func_110442_L"}, new Class[0], new Object[0]);
        Object resource = invokeAny(resourceManager,
                new String[] {"getResource", "func_110536_a"},
                new Class[] {ResourceLocation.class}, new Object[] {texture});
        InputStream input = (InputStream) invokeAny(resource,
                new String[] {"getInputStream", "func_110527_b"}, new Class[0], new Object[0]);

        BufferedImage image;
        try {
            image = ImageIO.read(input);
        } finally {
            if (input != null) input.close();
        }
        if (image == null) throw new IOException("Could not decode " + texture);
        return new TextureImage(texture, image);
    }

    private static Object invokeAny(Object target, String[] names, Class[] parameterTypes, Object[] args) throws Exception {
        if (target == null) throw new IOException("Missing reflection target");
        Class type = target.getClass();
        Exception last = null;
        for (String name : names) {
            try {
                Method method = findMethod(type, name, parameterTypes);
                method.setAccessible(true);
                return method.invoke(target, args);
            } catch (Exception e) {
                last = e;
            }
        }
        throw last == null ? new NoSuchMethodException() : last;
    }

    private static Object invokeStaticAny(Class type, String[] names, Class[] parameterTypes, Object[] args) throws Exception {
        Exception last = null;
        for (String name : names) {
            try {
                Method method = findMethod(type, name, parameterTypes);
                method.setAccessible(true);
                return method.invoke(null, args);
            } catch (Exception e) {
                last = e;
            }
        }
        throw last == null ? new NoSuchMethodException() : last;
    }

    private static Method findMethod(Class type, String name, Class[] parameterTypes) throws NoSuchMethodException {
        Class cursor = type;
        while (cursor != null) {
            try {
                return cursor.getDeclaredMethod(name, parameterTypes);
            } catch (NoSuchMethodException ignored) {
                cursor = cursor.getSuperclass();
            }
        }
        return type.getMethod(name, parameterTypes);
    }

    private static final class ImageSelection implements Transferable {
        private final Image image;

        private ImageSelection(Image image) {
            this.image = image;
        }

        @Override
        public DataFlavor[] getTransferDataFlavors() {
            return new DataFlavor[] { DataFlavor.imageFlavor };
        }

        @Override
        public boolean isDataFlavorSupported(DataFlavor flavor) {
            return DataFlavor.imageFlavor.equals(flavor);
        }

        @Override
        public Object getTransferData(DataFlavor flavor) throws UnsupportedFlavorException {
            if (!isDataFlavorSupported(flavor)) throw new UnsupportedFlavorException(flavor);
            return image;
        }
    }
}
