package ru.givler.ateliercraft.editor.util;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.IResourcePack;
import net.minecraft.client.resources.IResourceManager;
import net.minecraft.util.ResourceLocation;
import ru.givler.ateliercraft.editor.rip.util.Reflect;

import java.awt.Desktop;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Locates the highest priority pack that actually supplies a loaded resource. */
public final class TextureSource {
    public final ResourceLocation location;
    public final String packName;
    public final String insidePath;
    public final File packFile;
    public final File textureFile;

    private TextureSource(ResourceLocation location, IResourcePack pack, File packFile) {
        this.location = location;
        this.packName = pack.getPackName();
        this.insidePath = "assets/" + location.getResourceDomain() + "/" + location.getResourcePath();
        this.packFile = packFile;
        this.textureFile = packFile != null && packFile.isDirectory()
                ? new File(packFile, insidePath) : null;
    }

    public static TextureSource find(ResourceLocation location) throws Exception {
        if (location == null) throw new IOException("Texture has no resource location");
        IResourceManager manager = Minecraft.getMinecraft().getResourceManager();
        Object domains = Reflect.get(manager, "domainResourceManagers", "field_110548_a");
        if (!(domains instanceof Map)) throw new IOException("Cannot inspect active resource packs");
        Object domain = ((Map) domains).get(location.getResourceDomain());
        if (domain == null) throw new IOException("No resource pack for " + location);
        Object packs = Reflect.get(domain, "resourcePacks", "field_110540_a");
        if (!(packs instanceof List)) throw new IOException("Cannot inspect active resource packs");
        List list = (List) packs;
        for (int i = list.size() - 1; i >= 0; i--) {
            Object value = list.get(i);
            if (!(value instanceof IResourcePack)) continue;
            IResourcePack pack = (IResourcePack) value;
            if (!pack.resourceExists(location)) continue;
            File file = null;
            try {
                Object path = Reflect.get(pack, "resourcePackFile", "field_110597_b");
                if (path instanceof File) file = ((File) path).getCanonicalFile();
            } catch (NoSuchFieldException ignored) {
                // Minecraft's built-in pack does not have a separate file.
            }
            return new TextureSource(location, pack, file);
        }
        throw new IOException("Texture is not present in any active pack: " + location);
    }

    public void copyPath() {
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(insidePath), null);
    }

    public boolean open() throws Exception {
        if (textureFile != null && textureFile.isFile()) {
            reveal(textureFile);
            return false;
        }
        if (packFile != null && packFile.isFile()) {
            Path preview = Files.createTempDirectory("ateliercraft-texture-");
            Path target = preview.resolve(insidePath).normalize();
            if (!target.startsWith(preview)) throw new IOException("Invalid texture path: " + insidePath);
            try (ZipFile zip = new ZipFile(packFile)) {
                ZipEntry entry = zip.getEntry(insidePath);
                if (entry == null || entry.isDirectory()) throw new IOException("Texture not found in pack: " + insidePath);
                Files.createDirectories(target.getParent());
                try (InputStream input = zip.getInputStream(entry)) {
                    Files.copy(input, target, StandardCopyOption.REPLACE_EXISTING);
                }
            }
            reveal(target.toFile());
            return true;
        }
        throw new IOException("Built-in resource has no separate pack file: " + insidePath);
    }

    private static void reveal(File file) throws IOException {
        if (isWindows()) {
            new ProcessBuilder("explorer.exe", "/select,", file.getAbsolutePath()).start();
        } else if (Desktop.isDesktopSupported()) {
            Desktop.getDesktop().open(file.getParentFile());
        } else {
            throw new IOException("Desktop folder opening is not supported");
        }
    }

    private static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(java.util.Locale.ENGLISH).contains("win");
    }
}
