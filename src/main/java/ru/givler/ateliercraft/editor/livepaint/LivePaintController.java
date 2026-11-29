package ru.givler.ateliercraft.editor.livepaint;

import com.google.gson.JsonObject;
import com.google.gson.JsonArray;
import com.google.gson.JsonParser;
import cpw.mods.fml.client.FMLClientHandler;
import net.minecraft.block.Block;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.item.ItemStack;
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
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

public final class LivePaintController {
    private static final int MAX_PACKET = 2_000_000;
    private final Path directory = Paths.get(System.getProperty("user.home"), ".minecraft-livepaint");
    private final Map<ResourceLocation, Session> sessions = new LinkedHashMap<>();
    private long nextPoll, lastError;

    private static final class Session {
        final String id = UUID.randomUUID().toString();
        final TextureMap atlas;
        final TextureAtlasSprite sprite;
        final int atlasId;
        final BufferedImage original;
        final ResourceLocation location;
        long revision;
        byte[] lastPacket;

        Session(TextureMap atlas, TextureAtlasSprite sprite, BufferedImage original, ResourceLocation location) {
            this.atlas = atlas;
            this.sprite = sprite;
            this.atlasId = atlas.getGlTextureId();
            this.original = original;
            this.location = location;
        }
    }

    public void pick(Minecraft mc, boolean reference) {
        MovingObjectPosition hit = mc.objectMouseOver;
        if (hit != null && hit.entityHit instanceof EntityItem) {
            pickItem(mc, ((EntityItem) hit.entityHit).getEntityItem(), reference);
            return;
        }
        if (hit == null || hit.typeOfHit != MovingObjectPosition.MovingObjectType.BLOCK) {
            feedback("ateliercraft.block.no_target");
            return;
        }
        try {
            Block block = mc.theWorld.getBlock(hit.blockX, hit.blockY, hit.blockZ);
            IIcon icon = block.getIcon(mc.theWorld, hit.blockX, hit.blockY, hit.blockZ, hit.sideHit);
            pickSprite(mc, icon, true, reference);
        } catch (Exception error) {
            report(error);
        }
    }

    public void pickItem(Minecraft mc, ItemStack stack, boolean reference) {
        try {
            if (stack == null || stack.getItem() == null) return;
            IIcon icon = stack.getItem().getIcon(stack, 0);
            if (icon == null) icon = stack.getIconIndex();
            pickSprite(mc, icon, stack.getItemSpriteNumber() == 0, reference);
        } catch (Exception error) {
            report(error);
        }
    }

    private void pickSprite(Minecraft mc, IIcon icon, boolean blocks, boolean reference) throws IOException {
        TextureMap targetAtlas = blocks ? mc.getTextureMapBlocks()
                : (TextureMap) mc.getTextureManager().getTexture(TextureMap.locationItemsTexture);
        if (!(icon instanceof TextureAtlasSprite)) throw new IOException("Not an atlas sprite");
        TextureAtlasSprite target = (TextureAtlasSprite) icon;
        int size = target.getIconWidth();
        if (size < 1 || size > 512 || size != target.getIconHeight() || target.hasAnimationMetadata()
                || "missingno".equals(target.getIconName())
                || targetAtlas.getAtlasSprite(target.getIconName()) != target) {
            throw new IOException("Only static square atlas sprites up to 512 px are supported");
        }
        ResourceLocation location = TextureClipboard.iconTextureLocation(target.getIconName(), blocks);
        if (reference) {
            BufferedImage image = TextureClipboard.readTexture(location).image;
            JsonObject copy = texturePacket(UUID.randomUUID().toString(), target, blocks, image);
            copy.addProperty("reference", true);
            publishSessions(null, copy);
            RipFeedback.show(I18n.format("ateliercraft.livepaint.selected", target.getIconName()));
            return;
        }
        Session existing = sessions.get(location);
        if (existing != null && valid(existing)) {
            publishSessions(existing.id);
            return;
        }
        if (existing != null) close(existing);
        if (sessions.size() >= 16) throw new IOException("Close a LivePaint session before opening another texture");
        BufferedImage image = TextureClipboard.readTexture(location).image;
        if (image.getWidth() != size || image.getHeight() != size) {
            throw new IOException("Source PNG dimensions differ from the atlas sprite");
        }
        Session opened = new Session(targetAtlas, target, image, location);
        String texturePath = "assets/" + location.getResourceDomain() + "/" + location.getResourcePath();
        JsonObject pick = new JsonObject();
        pick.addProperty("session", opened.id);
        pick.addProperty("item", !blocks);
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

        writePacket("pick-" + opened.id + ".json", pick);
        sessions.put(location, opened);
        publishSessions(opened.id);
        RipFeedback.show(I18n.format("ateliercraft.livepaint.selected", target.getIconName()));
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
        for (Session session : new ArrayList<>(sessions.values())) {
            try {
                restore(session);
            } catch (Exception error) {
                report(error);
            }
        }
    }

    private void restore(Session session) throws IOException {
        if (valid(session)) uploadRestoreImage(session);
        close(session);
        feedback("ateliercraft.livepaint.restored");
    }

    public void tick(Minecraft mc) {
        if (sessions.isEmpty()) return;
        if (mc.theWorld == null) {
            restore();
            return;
        }
        long now = System.nanoTime();
        if (nextPoll != 0 && now - nextPoll < 0) return;
        nextPoll = now + 100_000_000L;
        for (Session session : new ArrayList<>(sessions.values())) {
            try {
                if (valid(session)) poll(session);
                else close(session);
            } catch (Exception error) {
                report(error);
            }
        }
    }

    private void poll(Session session) throws IOException {
        Path update = directory.resolve("update-" + session.id + ".json");
        try {
            if (!Files.isRegularFile(update) || Files.size(update) > MAX_PACKET) return;
            byte[] packet = Files.readAllBytes(update);
            if (packet.length > MAX_PACKET || java.util.Arrays.equals(packet, session.lastPacket)) return;
            session.lastPacket = packet;
            JsonObject data = new JsonParser().parse(new String(packet, StandardCharsets.UTF_8)).getAsJsonObject();
            if (!session.id.equals(data.get("session").getAsString())) return;
            long incoming = data.get("revision").getAsLong();
            if (incoming <= session.revision) return;
            if (data.has("restore") && data.get("restore").getAsBoolean()) {
                restore(session);
                return;
            }
            byte[] png = Base64.getDecoder().decode(data.get("png").getAsString());
            BufferedImage image;
            try (javax.imageio.stream.ImageInputStream input =
                         new javax.imageio.stream.MemoryCacheImageInputStream(new ByteArrayInputStream(png))) {
                javax.imageio.ImageReader reader = ImageIO.getImageReadersByFormatName("png").next();
                try {
                    reader.setInput(input);
                    if (reader.getWidth(0) != session.original.getWidth() || reader.getHeight(0) != session.original.getHeight()) {
                        throw new IOException("LivePaint texture dimensions changed");
                    }
                    image = reader.read(0);
                } finally {
                    reader.dispose();
                }
            }
            upload(session, image);
            session.revision = incoming;
        } catch (Exception error) {
            report(error);
        }
    }

    public void clear() {
        if (sessions.isEmpty()) return;
        List<Session> ended = new ArrayList<>(sessions.values());
        sessions.clear();
        nextPoll = 0;
        try {
            publishSessions(null);
            for (Session session : ended) removePackets(session);
        } catch (IOException error) {
            report(error);
        }
    }

    private void close(Session session) throws IOException {
        sessions.remove(session.location);
        publishSessions(null);
        removePackets(session);
    }

    private void removePackets(Session session) throws IOException {
        Files.deleteIfExists(directory.resolve("pick-" + session.id + ".json"));
        Files.deleteIfExists(directory.resolve("update-" + session.id + ".json"));
    }

    private void publishSessions(String focus) throws IOException {
        publishSessions(focus, null);
    }

    private void publishSessions(String focus, JsonObject reference) throws IOException {
        JsonObject index = new JsonObject();
        index.addProperty("event", UUID.randomUUID().toString());
        index.addProperty("focus", focus);
        JsonArray active = new JsonArray();
        for (Session session : sessions.values()) active.add(new com.google.gson.JsonPrimitive(session.id));
        index.add("sessions", active);
        if (reference != null) index.add("reference", reference);
        writePacket("pick.json", index);
    }

    private JsonObject texturePacket(String id, TextureAtlasSprite sprite, boolean blocks, BufferedImage image)
            throws IOException {
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        ImageIO.write(image, "PNG", png);
        JsonObject packet = new JsonObject();
        packet.addProperty("session", id);
        packet.addProperty("name", sprite.getIconName());
        packet.addProperty("item", !blocks);
        packet.addProperty("width", image.getWidth());
        packet.addProperty("height", image.getHeight());
        packet.addProperty("png", Base64.getEncoder().encodeToString(png.toByteArray()));
        return packet;
    }

    private boolean valid(Session session) {
        return session.atlas.getGlTextureId() == session.atlasId
                && session.atlas.getAtlasSprite(session.sprite.getIconName()) == session.sprite;
    }

    private void uploadRestoreImage(Session session) {
        BufferedImage image = session.original;
        try {
            BufferedImage current = TextureClipboard.readTexture(session.location).image;
            if (current.getWidth() == image.getWidth() && current.getHeight() == image.getHeight()) {
                image = current;
            }
        } catch (IOException error) {
            cpw.mods.fml.common.FMLLog.warning("AtelierCraft LivePaint restore: %s", error.toString());
        }
        upload(session, image);
    }

    private void writePacket(String name, JsonObject pick) throws IOException {
        Files.createDirectories(directory);
        Path temporary = Files.createTempFile(directory, "pick-", ".tmp");
        Path target = directory.resolve(name);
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

    private void upload(Session session, BufferedImage image) {
        int width = image.getWidth(), height = image.getHeight();
        int previous = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        try {
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, session.atlasId);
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
                GL11.glTexSubImage2D(GL11.GL_TEXTURE_2D, level, session.sprite.getOriginX() >> level,
                        session.sprite.getOriginY() >> level, width >> level, height >> level,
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
