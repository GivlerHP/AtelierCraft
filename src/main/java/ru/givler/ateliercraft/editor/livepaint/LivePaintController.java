package ru.givler.ateliercraft.editor.livepaint;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import cpw.mods.fml.client.FMLClientHandler;
import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.renderer.texture.TextureUtil;
import net.minecraft.client.resources.I18n;
import net.minecraft.client.resources.FolderResourcePack;
import net.minecraft.client.resources.IResourcePack;
import net.minecraft.client.resources.ResourcePackRepository;
import net.minecraft.util.IIcon;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import ru.givler.ateliercraft.editor.rip.client.RipFeedback;
import ru.givler.ateliercraft.editor.util.TextureClipboard;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.IntBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

public final class LivePaintController {
    private static final int MAX_PACKET = 2_000_000;
    private final Path directory = Paths.get(System.getProperty("user.home"), ".minecraft-livepaint");
    private TextureMap atlas;
    private TextureAtlasSprite sprite;
    private int atlasId;
    private BufferedImage original;
    private ResourceLocation textureLocation;
    private String session;
    private long revision;
    private long nextPoll, lastError;
    private byte[] lastPacket;

    public void pick(Minecraft mc) {
        MovingObjectPosition hit = mc.objectMouseOver;
        if (hit == null || hit.typeOfHit != MovingObjectPosition.MovingObjectType.BLOCK) {
            feedback("ateliercraft.block.no_target");
            return;
        }
        try {
            Block block = mc.theWorld.getBlock(hit.blockX, hit.blockY, hit.blockZ);
            IIcon icon = block.getIcon(mc.theWorld, hit.blockX, hit.blockY, hit.blockZ, hit.sideHit);
            TextureMap targetAtlas = mc.getTextureMapBlocks();
            if (!(icon instanceof TextureAtlasSprite)) throw new IOException("Not an atlas sprite");
            TextureAtlasSprite target = (TextureAtlasSprite) icon;
            int size = target.getIconWidth();
            if (size < 1 || size > 512 || size != target.getIconHeight() || target.hasAnimationMetadata()
                    || "missingno".equals(target.getIconName())
                    || targetAtlas.getAtlasSprite(target.getIconName()) != target) {
                throw new IOException("Only static square block atlas sprites up to 512 px are supported");
            }
            ResourceLocation location = TextureClipboard.iconTextureLocation(target.getIconName(), true);
            BufferedImage image = TextureClipboard.readTexture(location).image;
            if (image.getWidth() != size || image.getHeight() != size) {
                throw new IOException("Source PNG dimensions differ from the atlas sprite");
            }
            String id = UUID.randomUUID().toString();
            String texturePath = "assets/" + location.getResourceDomain() + "/" + location.getResourcePath();
            JsonObject pick = new JsonObject();
            pick.addProperty("session", id);
            pick.addProperty("name", target.getIconName());
            pick.addProperty("texturePath", texturePath);
            BufferedImage seed = image;
            ResourcePackRepository repository = mc.getResourcePackRepository();
            List<?> enabled = repository.getRepositoryEntries();
            if (!enabled.isEmpty()) {
                ResourcePackRepository.Entry top = (ResourcePackRepository.Entry) enabled.get(enabled.size() - 1);
                IResourcePack pack = top.getResourcePack();
                pick.addProperty("packName", pack.getPackName());
                if (pack instanceof FolderResourcePack) {
                    Path root = repository.getDirResourcepacks().getCanonicalFile().toPath();
                    Path folder = root.resolve(pack.getPackName()).normalize();
                    if (root.equals(folder.getParent()) && Files.isDirectory(folder)) {
                        pick.addProperty("packFolder", folder.toString());
                        if (!pack.resourceExists(location)) {
                            seed = readBaseTexture(repository, location, image);
                        }
                    }
                }
            }
            pick.addProperty("width", size);
            pick.addProperty("height", size);
            ByteArrayOutputStream png = new ByteArrayOutputStream();
            ImageIO.write(seed, "PNG", png);
            pick.addProperty("png", Base64.getEncoder().encodeToString(png.toByteArray()));

            if (valid()) uploadRestoreImage();
            clear();
            writePick(pick);
            atlas = targetAtlas;
            atlasId = atlas.getGlTextureId();
            sprite = target;
            original = image;
            textureLocation = location;
            session = id;
            RipFeedback.show(I18n.format("ateliercraft.livepaint.selected", target.getIconName()));
        } catch (Exception error) {
            report(error);
        }
    }

    private BufferedImage readBaseTexture(ResourcePackRepository repository, ResourceLocation location, BufferedImage active) {
        IResourcePack source = "minecraft".equals(location.getResourceDomain())
                ? repository.rprDefaultResourcePack
                : FMLClientHandler.instance().getResourcePackFor(location.getResourceDomain());
        if (source == null || !source.resourceExists(location)) return active;
        try (InputStream input = source.getInputStream(location)) {
            BufferedImage base = ImageIO.read(input);
            if (base != null && base.getWidth() == active.getWidth() && base.getHeight() == active.getHeight()) {
                return base;
            }
        } catch (IOException error) {
            cpw.mods.fml.common.FMLLog.warning("AtelierCraft LivePaint base texture: %s", error.toString());
        }
        return active;
    }

    public void restore() {
        try {
            if (!valid()) {
                clear();
                return;
            }
            uploadRestoreImage();
            clear();
            feedback("ateliercraft.livepaint.restored");
        } catch (Exception error) {
            report(error);
        }
    }

    public void tick(Minecraft mc) {
        if (session == null) return;
        if (!valid()) {
            clear();
            return;
        }
        if (mc.theWorld == null) {
            restore();
            return;
        }
        long now = System.nanoTime();
        if (nextPoll != 0 && now - nextPoll < 0) return;
        nextPoll = now + 100_000_000L;
        Path update = directory.resolve("update.json");
        try {
            if (!Files.isRegularFile(update) || Files.size(update) > MAX_PACKET) return;
            byte[] packet = Files.readAllBytes(update);
            if (packet.length > MAX_PACKET || java.util.Arrays.equals(packet, lastPacket)) return;
            lastPacket = packet;
            JsonObject data = new JsonParser().parse(new String(packet, StandardCharsets.UTF_8)).getAsJsonObject();
            if (!session.equals(data.get("session").getAsString())) return;
            long incoming = data.get("revision").getAsLong();
            if (incoming <= revision) return;
            if (data.has("restore") && data.get("restore").getAsBoolean()) {
                restore();
                return;
            }
            byte[] png = Base64.getDecoder().decode(data.get("png").getAsString());
            BufferedImage image;
            try (javax.imageio.stream.ImageInputStream input =
                         new javax.imageio.stream.MemoryCacheImageInputStream(new ByteArrayInputStream(png))) {
                javax.imageio.ImageReader reader = ImageIO.getImageReadersByFormatName("png").next();
                try {
                    reader.setInput(input);
                    if (reader.getWidth(0) != original.getWidth() || reader.getHeight(0) != original.getHeight()) {
                        throw new IOException("LivePaint texture dimensions changed");
                    }
                    image = reader.read(0);
                } finally {
                    reader.dispose();
                }
            }
            upload(image);
            revision = incoming;
        } catch (Exception error) {
            report(error);
        }
    }

    public void clear() {
        String ended = session;
        session = null;
        sprite = null;
        atlas = null;
        original = null;
        textureLocation = null;
        revision = 0;
        nextPoll = 0;
        lastPacket = null;
        if (ended != null) {
            JsonObject closed = new JsonObject();
            closed.addProperty("session", ended);
            closed.addProperty("closed", true);
            try {
                writePick(closed);
            } catch (IOException error) {
                report(error);
            }
        }
    }

    private boolean valid() {
        return sprite != null && atlas.getGlTextureId() == atlasId
                && atlas.getAtlasSprite(sprite.getIconName()) == sprite;
    }

    private void uploadRestoreImage() {
        BufferedImage image = original;
        try {
            BufferedImage current = TextureClipboard.readTexture(textureLocation).image;
            if (current.getWidth() == original.getWidth() && current.getHeight() == original.getHeight()) {
                image = current;
            }
        } catch (IOException error) {
            cpw.mods.fml.common.FMLLog.warning("AtelierCraft LivePaint restore: %s", error.toString());
        }
        upload(image);
    }

    private void writePick(JsonObject pick) throws IOException {
        Files.createDirectories(directory);
        Path temporary = Files.createTempFile(directory, "pick-", ".tmp");
        Path target = directory.resolve("pick.json");
        try {
            Files.write(temporary, pick.toString().getBytes(StandardCharsets.UTF_8));
            try {
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private void upload(BufferedImage image) {
        int width = image.getWidth(), height = image.getHeight();
        int previous = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        try {
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, atlasId);
            int levels = 0;
            while ((width >> (levels + 1)) > 0
                    && GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, levels + 1, GL11.GL_TEXTURE_WIDTH) > 0) {
                levels++;
            }
            int[][] source = new int[levels + 1][];
            source[0] = image.getRGB(0, 0, width, height, null, 0, width);
            int[][] pixels = TextureUtil.generateMipmapData(levels, width, source);
            for (int level = 0; level <= levels; level++) {
                IntBuffer buffer = BufferUtils.createIntBuffer(pixels[level].length);
                buffer.put(pixels[level]).flip();
                GL11.glTexSubImage2D(GL11.GL_TEXTURE_2D, level, sprite.getOriginX() >> level,
                        sprite.getOriginY() >> level, width >> level, height >> level,
                        GL12.GL_BGRA, GL12.GL_UNSIGNED_INT_8_8_8_8_REV, buffer);
            }
        } finally {
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, previous);
        }
    }

    private void report(Exception error) {
        long now = System.nanoTime();
        if (lastError != 0 && now - lastError < 2_000_000_000L) return;
        lastError = now;
        feedback("ateliercraft.livepaint.failed");
        cpw.mods.fml.common.FMLLog.warning("AtelierCraft LivePaint: %s", error.toString());
    }

    private static void feedback(String key) {
        RipFeedback.show(I18n.format(key));
    }
}
