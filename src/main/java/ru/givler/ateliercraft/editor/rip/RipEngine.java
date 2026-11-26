package ru.givler.ateliercraft.editor.rip;

import ru.givler.ateliercraft.editor.rip.capture.CaptureSession;
import ru.givler.ateliercraft.editor.rip.capture.CapturedGeometry;
import ru.givler.ateliercraft.editor.rip.capture.GeometryNormalizer;
import ru.givler.ateliercraft.editor.rip.capture.CapturingTessellator;
import ru.givler.ateliercraft.editor.rip.capture.ModelDisplayListInvalidator;
import ru.givler.ateliercraft.editor.rip.capture.TessellatorSwap;
import ru.givler.ateliercraft.editor.rip.capture.TextureCapture;
import ru.givler.ateliercraft.editor.rip.capture.AtlasSpriteResolver;
import ru.givler.ateliercraft.editor.core.DeepGlHook;
import ru.givler.ateliercraft.editor.rip.debug.ClassModelProbe;
import ru.givler.ateliercraft.editor.rip.debug.ForgeRenderProbe;
import ru.givler.ateliercraft.editor.rip.debug.RipDebug;
import ru.givler.ateliercraft.editor.rip.direct.DirectModelExtractor;
import ru.givler.ateliercraft.editor.rip.direct.DirectModelScene;
import ru.givler.ateliercraft.editor.rip.export.BbModelExporter;
import ru.givler.ateliercraft.editor.rip.export.DirectBbModelExporter;
import ru.givler.ateliercraft.editor.rip.export.RipArchive;
import ru.givler.ateliercraft.editor.util.TextureClipboard;
import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderBlocks;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.renderer.entity.RenderItem;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.renderer.tileentity.TileEntityRendererDispatcher;
import net.minecraft.client.renderer.tileentity.TileEntitySpecialRenderer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ResourceLocation;
import net.minecraft.world.World;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityList;
import net.minecraft.client.renderer.entity.Render;
import net.minecraft.client.renderer.entity.RenderManager;
import org.lwjgl.opengl.GL11;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.LinkedHashSet;
import java.util.Set;

public final class RipEngine {
    private RipEngine() {}

    public static RipResult ripItem(ItemStack stack, String sourceKind) throws Exception {
        if (stack == null || stack.getItem() == null) throw new IllegalArgumentException("No item");
        Minecraft mc = Minecraft.getMinecraft();
        String name = itemName(stack);
        RipDebug debug = RipDebug.begin(mc.mcDataDir, sourceKind, name);
        try {
            debug.section("TARGET");
            debug.kv("item.registry", name);
            debug.kv("item.meta", Integer.valueOf(stack.getItemDamage()));
            ClassModelProbe.inspect(stack.getItem(), "Item");

            Block block = Block.getBlockFromItem(stack.getItem());
            boolean isBlock = block != null && block != net.minecraft.init.Blocks.air;
            Object blockHandler = null;
            if (isBlock) {
                debug.kv("block.class", block.getClass().getName());
                int renderType = block.getRenderType();
                debug.kv("block.renderType", Integer.valueOf(renderType));
                debug.kv("block.renderAsNormal", Boolean.valueOf(block.renderAsNormalBlock()));
                ClassModelProbe.inspect(block, "Block");
                blockHandler = ForgeRenderProbe.findBlockHandler(renderType);
            } else {
                debug.kv("block", "<not an ItemBlock>");
            }

            // Crucial for 1.7.10: an ItemBlock can still have a custom IItemRenderer.
            // If present, it is the authoritative inventory model and must win over RenderBlocks.
            Object customItemRenderer = ForgeRenderProbe.getInventoryItemRenderer(stack);
            if (customItemRenderer != null) {
                debug.line("render.path = CUSTOM_IITEMRENDERER");
                ModelDisplayListInvalidator.invalidate(customItemRenderer);
            } else if (isBlock) {
                debug.line("render.path = RENDER_BLOCK_AS_ITEM");
            } else {
                debug.line("render.path = VANILLA_RENDER_ITEM");
            }

            CaptureSession session = new CaptureSession(sourceKind, name, 0, 0, 0, true);
            CapturingTessellator captureTess = new CapturingTessellator(session);
            DirectModelScene directScene = null;

            debug.section("GL BEFORE CAPTURE");
            debug.kv("gl.error.before", Integer.valueOf(GL11.glGetError()));
            int oldMatrixMode = GL11.glGetInteger(0x0BA0);
            debug.kv("gl.matrixMode.before", Integer.valueOf(oldMatrixMode));
            debug.kv("gl.textureBinding.before", Integer.valueOf(GL11.glGetInteger(0x8069)));

            GL11.glPushAttrib(0x000FFFFF);
            GL11.glMatrixMode(0x1700);
            GL11.glPushMatrix();
            GL11.glLoadIdentity();
            DeepGlHook.beginCapture(session);
            try (TessellatorSwap ignored = TessellatorSwap.install(captureTess)) {
                debug.line("tessellator.swap = installed");
                GL11.glColorMask(false, false, false, false);
                GL11.glDepthMask(false);

                if (customItemRenderer != null) {
                    // Let Forge route into the exact registered IItemRenderer.
                    RenderItem render = new RenderItem();
                    RenderHelper.enableGUIStandardItemLighting();
                    try {
                        render.renderItemAndEffectIntoGUI(mc.fontRenderer, mc.getTextureManager(), stack, 0, 0);
                    } finally {
                        RenderHelper.disableStandardItemLighting();
                    }
                } else if (isBlock) {
                    mc.getTextureManager().bindTexture(TextureMap.locationBlocksTexture);
                    block.setBlockBoundsForItemRender();
                    RenderBlocks rb = new RenderBlocks();
                    rb.renderBlockAsItem(block, stack.getItemDamage(), 1.0F);
                } else {
                    RenderItem render = new RenderItem();
                    RenderHelper.enableGUIStandardItemLighting();
                    try {
                        render.renderItemAndEffectIntoGUI(mc.fontRenderer, mc.getTextureManager(), stack, 0, 0);
                    } finally {
                        RenderHelper.disableStandardItemLighting();
                    }
                }

                Object directRoot = customItemRenderer != null ? customItemRenderer : blockHandler;
                if (directRoot != null) {
                    directScene = DirectModelExtractor.extract(directRoot, DeepGlHook.snapshotCalledLists(),
                            DeepGlHook.snapshotCalledListTextures(), customItemRenderer != null ? "IItemRenderer" : "ISBRH");
                    addDirectTextureIds(session.getGeometry(), directScene);
                }
            } catch (Throwable t) {
                debug.throwable("ITEM RENDER", t);
                throw t;
            } finally {
                DeepGlHook.endCapture();
                GL11.glColorMask(true, true, true, true);
                GL11.glDepthMask(true);
                GL11.glPopMatrix();
                GL11.glMatrixMode(oldMatrixMode);
                GL11.glPopAttrib();
            }

            session.debugSummary();
            debug.section("GL AFTER CAPTURE");
            debug.kv("gl.error.after", Integer.valueOf(GL11.glGetError()));
            debug.kv("raw.vertices", Integer.valueOf(session.getGeometry().vertexCount()));
            normalizeInventoryGeometry(session.getGeometry());
            debug.kv("normalized.vertices", Integer.valueOf(session.getGeometry().vertexCount()));
            RipResult result = finish(session.getGeometry(), directScene, stack, null, 0, 0, 0, debug);
            debug.kv("result.quality", result.quality);
            debug.kv("result.zip", result.zipFile);
            return result;
        } catch (Throwable t) {
            debug.throwable("ripItem FAILED", t);
            if (t instanceof Exception) throw (Exception)t;
            if (t instanceof Error) throw (Error)t;
            throw new RuntimeException(t);
        } finally {
            debug.close();
        }
    }

    public static RipResult ripWorldBlock(World world, int x, int y, int z) throws Exception {
        if (world == null) throw new IllegalArgumentException("No world");
        Block block = world.getBlock(x, y, z);
        if (block == null || block == net.minecraft.init.Blocks.air) throw new IllegalArgumentException("Air block");
        int meta = world.getBlockMetadata(x, y, z);
        Item item = Item.getItemFromBlock(block);
        ItemStack stack = item == null ? null : new ItemStack(item, 1, meta);
        String name = blockName(block, meta);
        Minecraft mc = Minecraft.getMinecraft();
        RipDebug debug = RipDebug.begin(mc.mcDataDir, "world", name);
        try {
            debug.section("TARGET");
            debug.kv("world.xyz", x + "," + y + "," + z);
            debug.kv("block.class", block.getClass().getName());
            debug.kv("block.meta", Integer.valueOf(meta));
            int renderType = block.getRenderType();
            debug.kv("block.renderType", Integer.valueOf(renderType));
            debug.kv("block.renderAsNormal", Boolean.valueOf(block.renderAsNormalBlock()));
            ClassModelProbe.inspect(block, "Block");
            Object blockHandler = ForgeRenderProbe.findBlockHandler(renderType);

            TileEntity te = world.getTileEntity(x, y, z);
            TileEntitySpecialRenderer teRenderer = null;
            if (te != null) {
                debug.kv("tileEntity.class", te.getClass().getName());
                ClassModelProbe.inspect(te, "TileEntity");
                try {
                    TileEntityRendererDispatcher dispatcher = TileEntityRendererDispatcher.instance;
                    teRenderer = dispatcher.getSpecialRenderer(te);
                    debug.kv("tesr", teRenderer == null ? "<none>" : teRenderer.getClass().getName());
                    if (teRenderer != null) {
                        ClassModelProbe.inspect(teRenderer, "TESR");
                        ModelDisplayListInvalidator.invalidate(teRenderer);
                    }
                } catch (Throwable t) { debug.throwable("TESR discovery", t); }
            } else debug.kv("tileEntity", "<none>");

            CaptureSession session = new CaptureSession("world", name, x, y, z, true);
            CapturingTessellator captureTess = new CapturingTessellator(session);
            DirectModelScene directScene = null;
            int oldMatrixMode = GL11.glGetInteger(0x0BA0);
            GL11.glPushAttrib(0x000FFFFF);
            GL11.glMatrixMode(0x1700);
            GL11.glPushMatrix();
            GL11.glLoadIdentity();
            DeepGlHook.beginCapture(session);
            try (TessellatorSwap ignored = TessellatorSwap.install(captureTess)) {
                debug.line("tessellator.swap = installed");
                GL11.glColorMask(false, false, false, false);
                GL11.glDepthMask(false);
                mc.getTextureManager().bindTexture(TextureMap.locationBlocksTexture);

                try {
                    debug.line("world.block.render = begin");
                    block.setBlockBoundsBasedOnState(world, x, y, z);
                    RenderBlocks rb = new RenderBlocks(world);
                    captureTess.startDrawingQuads();
                    boolean rendered = rb.renderBlockByRenderType(block, x, y, z);
                    debug.kv("world.block.render.return", Boolean.valueOf(rendered));
                    captureTess.draw();
                    debug.line("world.block.render = end");
                } catch (Throwable blockRenderFailure) {
                    debug.throwable("WORLD BLOCK RENDER", blockRenderFailure);
                    safeResetTessellator(captureTess);
                }

                if (te != null && teRenderer != null) {
                    try {
                        debug.line("tesr.render = begin");
                        GL11.glPushMatrix();
                        GL11.glLoadIdentity();
                        teRenderer.renderTileEntityAt(te, 0.0D, 0.0D, 0.0D, 0.0F);
                        GL11.glPopMatrix();
                        debug.line("tesr.render = end");
                    } catch (Throwable teFailure) {
                        debug.throwable("TESR RENDER", teFailure);
                    }
                }
                Object directRoot = teRenderer != null ? teRenderer : blockHandler;
                if (directRoot != null) {
                    directScene = DirectModelExtractor.extract(directRoot, DeepGlHook.snapshotCalledLists(),
                            DeepGlHook.snapshotCalledListTextures(), teRenderer != null ? "TESR" : "ISBRH");
                    addDirectTextureIds(session.getGeometry(), directScene);
                }
            } finally {
                DeepGlHook.endCapture();
                GL11.glColorMask(true, true, true, true);
                GL11.glDepthMask(true);
                GL11.glPopMatrix();
                GL11.glMatrixMode(oldMatrixMode);
                GL11.glPopAttrib();
            }

            session.debugSummary();
            debug.kv("gl.error.after", Integer.valueOf(GL11.glGetError()));
            RipResult result = finish(session.getGeometry(), directScene, stack, block, x, y, z, debug);
            debug.kv("result.quality", result.quality);
            debug.kv("result.zip", result.zipFile);
            return result;
        } catch (Throwable t) {
            debug.throwable("ripWorldBlock FAILED", t);
            if (t instanceof Exception) throw (Exception)t;
            if (t instanceof Error) throw (Error)t;
            throw new RuntimeException(t);
        } finally {
            debug.close();
        }
    }

    /** Texture-only path used by the universal GUI overlay. */
    public static String copyItemTexture(ItemStack stack) throws Exception {
        return TextureClipboard.copyTexture(stack);
    }

    public static String copyEntityTexture(Entity entity) throws Exception {
        return TextureClipboard.copyTexture(entityTexture(entity));
    }

    public static ResourceLocation entityTexture(Entity entity) throws Exception {
        Render renderer = RenderManager.instance.getEntityRenderObject(entity);
        if (renderer == null) throw new IllegalArgumentException("Entity has no renderer");
        java.lang.reflect.Method method = ru.givler.ateliercraft.editor.rip.util.Reflect.method(
                renderer.getClass(), new Class[] { Entity.class }, "getEntityTexture", "func_110775_a");
        return (ResourceLocation) method.invoke(renderer, entity);
    }

    public static RipResult ripEntity(Entity entity) throws Exception {
        if (entity == null) throw new IllegalArgumentException("No entity");
        Minecraft mc = Minecraft.getMinecraft();
        String registry = EntityList.getEntityString(entity);
        String name = sanitize(registry == null ? entity.getClass().getSimpleName() : registry);
        RipDebug debug = RipDebug.begin(mc.mcDataDir, "entity", name);
        EntityPoseSnapshot pose = new EntityPoseSnapshot(entity);
        try {
            pose.neutralize();
            Render renderer = RenderManager.instance.getEntityRenderObject(entity);
            if (renderer == null) throw new IllegalArgumentException("Entity has no renderer");
            debug.section("TARGET");
            debug.kv("entity.class", entity.getClass().getName());
            debug.kv("renderer.class", renderer.getClass().getName());
            ModelDisplayListInvalidator.invalidate(renderer);
            CaptureSession session = new CaptureSession("entity", name, 0, 0, 0, true);
            CapturingTessellator tess = new CapturingTessellator(session);
            DirectModelScene direct = null;
            int oldMatrixMode = GL11.glGetInteger(0x0BA0);
            GL11.glPushAttrib(0x000FFFFF);
            GL11.glMatrixMode(0x1700); GL11.glPushMatrix(); GL11.glLoadIdentity();
            DeepGlHook.beginCapture(session);
            try (TessellatorSwap ignored = TessellatorSwap.install(tess)) {
                GL11.glColorMask(false, false, false, false); GL11.glDepthMask(false);
                renderer.doRender(entity, 0.0D, 0.0D, 0.0D, 0.0F, 0.0F);
                direct = DirectModelExtractor.extract(renderer, DeepGlHook.snapshotCalledLists(),
                        DeepGlHook.snapshotCalledListTextures(), "ENTITY_RENDERER");
                addDirectTextureIds(session.getGeometry(), direct);
            } finally {
                DeepGlHook.endCapture(); GL11.glColorMask(true, true, true, true); GL11.glDepthMask(true);
                GL11.glPopMatrix(); GL11.glMatrixMode(oldMatrixMode); GL11.glPopAttrib();
            }
            session.debugSummary();
            return finish(session.getGeometry(), direct, null, null, 0, 0, 0, debug);
        } finally { pose.restore(); debug.close(); }
    }

    /** Temporarily removes live animation/look state without changing server data. */
    private static final class EntityPoseSnapshot {
        private final Entity entity;
        private final Map<java.lang.reflect.Field, Object> values = new LinkedHashMap<java.lang.reflect.Field, Object>();
        private static final String[][] ZERO_FIELDS = {
                {"rotationYaw","field_70177_z"},{"prevRotationYaw","field_70126_B"},
                {"rotationPitch","field_70125_A"},{"prevRotationPitch","field_70127_C"},
                {"motionX","field_70159_w"},{"motionY","field_70181_x"},{"motionZ","field_70179_y"},
                {"ticksExisted","field_70173_aa"},{"renderYawOffset","field_70761_aq"},
                {"prevRenderYawOffset","field_70760_ar"},{"rotationYawHead","field_70759_as"},
                {"prevRotationYawHead","field_70758_at"},{"limbSwing","field_70754_ba"},
                {"limbSwingAmount","field_70721_aZ"},{"prevLimbSwingAmount","field_70722_aY"},
                {"hurtTime","field_70737_aN"},{"deathTime","field_70725_aQ"}
        };
        EntityPoseSnapshot(Entity entity) { this.entity=entity; }
        void neutralize() {
            for (String[] names : ZERO_FIELDS) try {
                java.lang.reflect.Field field=ru.givler.ateliercraft.editor.rip.util.Reflect.field(entity.getClass(),names);
                values.put(field,field.get(entity));
                Class<?> type=field.getType();
                if(type==Float.TYPE)field.setFloat(entity,0F); else if(type==Double.TYPE)field.setDouble(entity,0D);
                else if(type==Integer.TYPE)field.setInt(entity,0); else if(type==Long.TYPE)field.setLong(entity,0L);
            } catch(Throwable ignored) {}
        }
        void restore() {
            for(Map.Entry<java.lang.reflect.Field,Object> entry:values.entrySet()) try{entry.getKey().set(entity,entry.getValue());}catch(Throwable ignored){}
        }
    }

    private static void safeResetTessellator(CapturingTessellator tess) {
        try { tess.draw(); } catch (Throwable ignored) {}
    }

    private static RipResult finish(CapturedGeometry geometry, DirectModelScene directScene, ItemStack stack, Block block,
                                    int x, int y, int z, RipDebug debug) throws Exception {
        Minecraft mc = Minecraft.getMinecraft();
        File root = new File(mc.mcDataDir, "ateliercraft/rips");
        if (!root.exists() && !root.mkdirs()) throw new IllegalStateException("Cannot create " + root);
        String base = sanitize(geometry.sourceName);
        File outputZip = uniqueFile(root, base, ".zip");
        File work = new File(root, ".work_" + System.nanoTime());
        File texturesDir = new File(work, "textures");
        if (!texturesDir.mkdirs()) throw new IllegalStateException("Cannot create work directory");

        debug.section("EXPORT");
        debug.kv("geometry.vertices", Integer.valueOf(geometry.vertexCount()));
        debug.kv("geometry.batches", Integer.valueOf(geometry.batches.size()));
        debug.kv("geometry.textureIds", geometry.textureIds.toString());

        Map<Integer, TextureCapture.LoadedTexture> loaded = TextureCapture.resolveLoadedTextures();
        debug.kv("loaded.textureIds", Integer.valueOf(loaded.size()));
        Map<Integer, TextureCapture.TextureInfo> dumped = AtlasSpriteResolver.resolve(
                geometry, directScene, loaded, texturesDir, debug);
        Set<Integer> atlasIds = AtlasSpriteResolver.atlasTextureIds(loaded);
        Set<Integer> requestedIds = new LinkedHashSet<Integer>(geometry.textureIds);
        if (directScene != null) {
            for (DirectModelScene.Part part : directScene.parts) {
                if (part.textureId > 0) requestedIds.add(Integer.valueOf(part.textureId));
            }
        }
        int idx = dumped.size();
        for (Integer id : requestedIds) {
            if (id == null || id.intValue() <= 0) continue;
            if (dumped.containsKey(id)) continue;
            if (id.intValue() >= 0x60000000) {
                debug.line("texture.sprite.skip failed synthetic id=" + id);
                continue;
            }
            if (atlasIds.contains(id)) {
                debug.line("texture.atlas.skip unresolved id=" + id);
                continue;
            }
            try {
                TextureCapture.LoadedTexture loadedTexture = loaded.get(id);
                ResourceLocation location = loadedTexture == null ? null : loadedTexture.location;
                debug.line("texture.dump id=" + id + " location=" + location);
                TextureCapture.TextureInfo info = TextureCapture.dump(id.intValue(), location, texturesDir, idx++);
                dumped.put(id, info);
                debug.line("texture.dump OK -> " + info.fileName + " " + info.width + "x" + info.height);
            } catch (Throwable failure) {
                debug.throwable("TEXTURE DUMP id=" + id, failure);
            }
        }

        if (dumped.isEmpty() && stack != null) {
            try {
                debug.line("texture.fallback = item icon source PNG");
                TextureClipboard.TextureImage image = TextureClipboard.readTexture(stack);
                TextureCapture.TextureInfo info = new TextureCapture.TextureInfo();
                info.glId = 0;
                info.location = image.location;
                info.width = image.image.getWidth();
                info.height = image.image.getHeight();
                info.fileName = TextureCapture.originalFileName(texturesDir, image.location.toString(), 0);
                info.file = new File(texturesDir, info.fileName);
                javax.imageio.ImageIO.write(image.image, "PNG", info.file);
                dumped.put(Integer.valueOf(0), info);
                remapMissingTextures(geometry, directScene, dumped);
                debug.line("texture.fallback OK -> " + info.location + " " + info.width + "x" + info.height);
            } catch (Throwable failure) {
                debug.throwable("TEXTURE FALLBACK", failure);
            }
        }

        File model = new File(work, base + ".bbmodel");
        if (directScene != null && !directScene.isEmpty()) {
            debug.line("export.path = DIRECT_MODELRENDERER");
            DirectBbModelExporter.write(model, directScene, dumped, geometry.sourceName);
        } else {
            debug.line("export.path = RENDER_CAPTURE_FALLBACK");
            BbModelExporter.write(model, geometry, dumped);
        }
        debug.kv("bbmodel.bytes", Long.valueOf(model.length()));
        File info = new File(work, "rip_info.json");
        writeInfo(info, geometry, stack, block, x, y, z, dumped);
        debug.kv("info.bytes", Long.valueOf(info.length()));
        debug.snapshotTo(new File(work, "rip_debug.txt"));
        RipArchive.zip(work, model, info, dumped, outputZip);
        debug.kv("zip.bytes", Long.valueOf(outputZip.length()));
        debug.kv("zip.path", outputZip.getAbsolutePath());
        RipArchive.copyToClipboard(outputZip, dumped);
        debug.line("clipboard = OK javaFileListFlavor");
        deleteTree(work);

        RipResult result = new RipResult();
        result.zipFile = outputZip;
        result.bbmodelFile = null;
        result.vertices = geometry.vertexCount();
        result.textures = dumped.size();
        result.targetName = geometry.sourceName;
        result.quality = directScene != null && !directScene.isEmpty() ? "DIRECT_MODEL+TEXTURE" : (geometry.isEmpty() ? (dumped.isEmpty() ? "RENDER_ONLY" : "TEXTURE_ONLY") : "GEOMETRY+TEXTURE");
        return result;
    }

    private static void addDirectTextureIds(CapturedGeometry g, DirectModelScene scene) {
        if (g == null || scene == null) return;
        for (DirectModelScene.Part p : scene.parts) if (p.textureId > 0) g.textureIds.add(Integer.valueOf(p.textureId));
    }

    private static void remapMissingTextures(CapturedGeometry g, DirectModelScene scene,
                                             Map<Integer, TextureCapture.TextureInfo> textures) {
        g.textureIds.add(Integer.valueOf(0));
        for (CapturedGeometry.Batch b : g.batches) for (CapturedGeometry.Vertex v : b.vertices)
            if (!textures.containsKey(Integer.valueOf(v.textureId))) v.textureId = 0;
        if (scene != null) for (DirectModelScene.Part p : scene.parts)
            for (DirectModelScene.Box box : p.boxes) for (DirectModelScene.Face face : box.faces)
                if (face != null && !textures.containsKey(Integer.valueOf(face.textureId))) face.textureId = 0;
    }

    private static void normalizeInventoryGeometry(CapturedGeometry g) {
        GeometryNormalizer.normalizeInventory(g);
    }

    private static String itemName(ItemStack stack) {
        String registry = Item.itemRegistry.getNameForObject(stack.getItem());
        return (registry == null ? "item" : registry.toString()) + "_" + stack.getItemDamage();
    }
    private static String blockName(Block block, int meta) {
        String registry = Block.blockRegistry.getNameForObject(block);
        return (registry == null ? "block" : registry.toString()) + "_" + meta;
    }
    private static String sanitize(String s) { return s.replace(':','_').replace('/','_').replace('\\','_').replaceAll("[^a-zA-Z0-9._-]","_"); }
    private static File uniqueFile(File dir,String base,String ext){File f=new File(dir,base+ext);int i=2;while(f.exists())f=new File(dir,base+"_"+(i++)+ext);return f;}

    private static void writeInfo(File file, CapturedGeometry g, ItemStack stack, Block block,
                                  int x,int y,int z, Map<Integer, TextureCapture.TextureInfo> textures) throws Exception {
        Writer w=new OutputStreamWriter(new FileOutputStream(file),"UTF-8");
        try{
            String itemReg=stack==null||stack.getItem()==null?"":String.valueOf(Item.itemRegistry.getNameForObject(stack.getItem()));
            String blockReg=block==null?"":String.valueOf(Block.blockRegistry.getNameForObject(block));
            w.write("{\n");
            w.write("  \"source\": \""+json(g.sourceKind)+"\",\n");
            w.write("  \"name\": \""+json(g.sourceName)+"\",\n");
            w.write("  \"item_registry\": \""+json(itemReg)+"\",\n");
            w.write("  \"block_registry\": \""+json(blockReg)+"\",\n");
            w.write("  \"metadata\": "+(stack==null?0:stack.getItemDamage())+",\n");
            w.write("  \"world_pos\": ["+x+","+y+","+z+"],\n");
            w.write("  \"vertices\": "+g.vertexCount()+",\n");
            w.write("  \"textures\": "+textures.size()+",\n");
            w.write("  \"capture\": \"tessellator-live+deep-diagnostics\"\n");
            w.write("}\n");
        }finally{w.close();}
    }
    private static String json(String s){return s==null?"":s.replace("\\","\\\\").replace("\"","\\\"");}
    private static void deleteTree(File f){if(f==null||!f.exists())return;if(f.isDirectory()){File[] c=f.listFiles();if(c!=null)for(File x:c)deleteTree(x);}try{f.delete();}catch(Throwable ignored){}}
}
