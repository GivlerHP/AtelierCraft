package ru.givler.ateliercraft.editor.core;

import ru.givler.ateliercraft.editor.rip.capture.CaptureSession;
import ru.givler.ateliercraft.editor.rip.debug.RipDebug;
import org.lwjgl.opengl.GL11;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.LinkedHashSet;
import java.util.WeakHashMap;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;

/**
 * Runtime side of the pre-load GL hook.
 *
 * Outside RIP it is intended to be transparent: commands are forwarded to GL11.
 * The only extra work is recording display-list commands created by transformed
 * mod classes. During RIP, direct immediate-mode vertices and recorded display
 * lists are mirrored into CaptureSession.
 */
public final class DeepGlHook {
    private static final int OP_BEGIN = 1;
    private static final int OP_END = 2;
    private static final int OP_VERTEX = 3;
    private static final int OP_TEX = 4;
    private static final int OP_NORMAL = 5;
    private static final int OP_BIND = 6;
    private static final int OP_PUSH = 7;
    private static final int OP_POP = 8;
    private static final int OP_TRANSLATE = 9;
    private static final int OP_ROTATE = 10;
    private static final int OP_SCALE = 11;
    private static final int OP_IDENTITY = 12;
    private static final int OP_CALL_LIST = 13;

    private static final int MAX_COMMANDS_GLOBAL = 500000;
    private static final int MAX_COMMANDS_PER_LIST = 100000;

    private static final ThreadLocal<CaptureSession> ACTIVE = new ThreadLocal<CaptureSession>();
    private static final ThreadLocal<ListBuilder> BUILDING = new ThreadLocal<ListBuilder>();
    private static final ThreadLocal<Boolean> REPLAYING = new ThreadLocal<Boolean>();
    private static final ThreadLocal<LinkedHashSet<Integer>> CALLED_LISTS = new ThreadLocal<LinkedHashSet<Integer>>() {
        @Override protected LinkedHashSet<Integer> initialValue() { return new LinkedHashSet<Integer>(); }
    };
    private static final ThreadLocal<LinkedHashMap<Integer,Integer>> CALLED_LIST_TEXTURES = new ThreadLocal<LinkedHashMap<Integer,Integer>>() {
        @Override protected LinkedHashMap<Integer,Integer> initialValue() { return new LinkedHashMap<Integer,Integer>(); }
    };
    private static final ThreadLocal<Set<Object>> ACTIVE_MODEL_RENDERERS = new ThreadLocal<Set<Object>>() {
        @Override protected Set<Object> initialValue() { return Collections.newSetFromMap(new IdentityHashMap<Object, Boolean>()); }
    };
    private static final ThreadLocal<IdentityHashMap<Object,Integer>> ACTIVE_MODEL_TEXTURES = new ThreadLocal<IdentityHashMap<Object,Integer>>() {
        @Override protected IdentityHashMap<Object,Integer> initialValue() { return new IdentityHashMap<Object,Integer>(); }
    };
    private static final ThreadLocal<Integer> REPLAY_DEPTH = new ThreadLocal<Integer>() {
        @Override protected Integer initialValue() { return Integer.valueOf(0); }
    };
    private static final ThreadLocal<IdentityHashMap<Object, TessState>> TESS_STATES = new ThreadLocal<IdentityHashMap<Object, TessState>>() {
        @Override protected IdentityHashMap<Object, TessState> initialValue() { return new IdentityHashMap<Object, TessState>(); }
    };
    private static final Map<Integer, RecordedList> LISTS = Collections.synchronizedMap(new LinkedHashMap<Integer, RecordedList>());

    /**
     * Long-lived association created when a vanilla/derived ModelRenderer compiles
     * its display list.  Old 1.7.10 renderers often call the integer list directly
     * from TESR/ISBRH wrappers instead of calling ModelRenderer.render(), so the
     * list id is a more reliable identity than the call site.
     */
    private static final Map<Integer, WeakReference<Object>> MODEL_RENDERER_BY_LIST =
            Collections.synchronizedMap(new LinkedHashMap<Integer, WeakReference<Object>>());
    private static final Map<Object, Float> MODEL_RENDERER_SCALE =
            Collections.synchronizedMap(new WeakHashMap<Object, Float>());
    private static final ThreadLocal<IdentityHashMap<Object,Float>> ACTIVE_MODEL_SCALES =
            new ThreadLocal<IdentityHashMap<Object,Float>>() {
                @Override protected IdentityHashMap<Object,Float> initialValue() { return new IdentityHashMap<Object,Float>(); }
            };

    private static int storedCommands;
    private static long listsBuilt;
    private static long listHits;
    private static long listMisses;
    private static long immediateVertices;
    private static long unsupportedDrawArrays;
    private static long truncatedLists;

    private DeepGlHook() {}

    public static void beginCapture(CaptureSession session) {
        ACTIVE.set(session);
        CALLED_LISTS.get().clear();
        CALLED_LIST_TEXTURES.get().clear();
        ACTIVE_MODEL_RENDERERS.get().clear();
        ACTIVE_MODEL_TEXTURES.get().clear();
        ACTIVE_MODEL_SCALES.get().clear();
        RipDebug.log("deephook.enabled", Boolean.TRUE);
        RipDebug.log("deephook.recordedLists", Integer.valueOf(LISTS.size()));
        RipDebug.log("deephook.storedCommands", Integer.valueOf(storedCommands));
    }

    public static void endCapture() {
        RipDebug.log("deephook.listHits", Long.valueOf(listHits));
        RipDebug.log("deephook.listMisses", Long.valueOf(listMisses));
        RipDebug.log("deephook.immediateVertices", Long.valueOf(immediateVertices));
        RipDebug.log("deephook.unsupportedDrawArrays", Long.valueOf(unsupportedDrawArrays));
        RipDebug.log("deephook.listsBuilt", Long.valueOf(listsBuilt));
        RipDebug.log("deephook.truncatedLists", Long.valueOf(truncatedLists));
        ACTIVE.remove();
        CALLED_LISTS.remove();
        CALLED_LIST_TEXTURES.remove();
        ACTIVE_MODEL_RENDERERS.remove();
        ACTIVE_MODEL_TEXTURES.remove();
        ACTIVE_MODEL_SCALES.remove();
        // Capture Tessellators are short-lived. Do not let their translation state
        // bleed into a later RIP on the same client thread.
        TESS_STATES.remove();
    }

    private static boolean isReplaying() { return Boolean.TRUE.equals(REPLAYING.get()); }
    private static boolean shouldMirrorRuntime() { return ACTIVE.get()!=null && !isCompilingDisplayList(); }

    public static Set<Integer> snapshotCalledLists() {
        return new LinkedHashSet<Integer>(CALLED_LISTS.get());
    }

    public static Map<Integer,Integer> snapshotCalledListTextures() {
        return new LinkedHashMap<Integer,Integer>(CALLED_LIST_TEXTURES.get());
    }

    public static Set<Object> snapshotActiveModelRenderers() {
        Set<Object> copy=Collections.newSetFromMap(new IdentityHashMap<Object,Boolean>());
        copy.addAll(ACTIVE_MODEL_RENDERERS.get());
        return copy;
    }
    public static Map<Object,Integer> snapshotActiveModelTextures() {
        IdentityHashMap<Object,Integer> copy=new IdentityHashMap<Object,Integer>();
        copy.putAll(ACTIVE_MODEL_TEXTURES.get());
        return copy;
    }
    public static Map<Object,Float> snapshotActiveModelScales() {
        IdentityHashMap<Object,Float> copy=new IdentityHashMap<Object,Float>();
        copy.putAll(ACTIVE_MODEL_SCALES.get());
        return copy;
    }

    /** Called immediately before a ModelRenderer-owned glNewList. */
    public static void observeModelRendererList(Object renderer) {
        if (!isModelRendererInstance(renderer)) return;
        int list = rendererDisplayList(renderer);
        if (list > 0) {
            MODEL_RENDERER_BY_LIST.put(Integer.valueOf(list), new WeakReference<Object>(renderer));
        }
    }

    /** Called at ModelRenderer display-list compilation with the actual scale arg. */
    public static void observeModelRendererCompile(Object renderer, float scale) {
        if (!isModelRendererInstance(renderer)) return;
        if (Float.isNaN(scale) || Float.isInfinite(scale) || Math.abs(scale) < 1.0e-9F) return;
        MODEL_RENDERER_SCALE.put(renderer, Float.valueOf(scale));
        observeModelRendererList(renderer);
    }

    public static float modelRendererScale(Object renderer) {
        if (renderer == null) return 0.0625F;
        Float active = ACTIVE_MODEL_SCALES.get().get(renderer);
        if (active != null && active.floatValue() > 1.0e-9F) return active.floatValue();
        Float remembered = MODEL_RENDERER_SCALE.get(renderer);
        return remembered == null || remembered.floatValue() <= 1.0e-9F ? 0.0625F : remembered.floatValue();
    }

    private static Object rendererForList(int list) {
        WeakReference<Object> ref = MODEL_RENDERER_BY_LIST.get(Integer.valueOf(list));
        Object renderer = ref == null ? null : ref.get();
        if (ref != null && renderer == null) MODEL_RENDERER_BY_LIST.remove(Integer.valueOf(list));
        return renderer;
    }

    private static int rendererDisplayList(Object renderer) {
        if (renderer == null) return 0;
        String[] names = {"displayList", "field_78811_r"};
        for (String name : names) {
            Class<?> c = renderer.getClass();
            while (c != null) {
                try {
                    Field f = c.getDeclaredField(name);
                    f.setAccessible(true);
                    Object v = f.get(renderer);
                    if (v instanceof Number) return ((Number)v).intValue();
                } catch (Throwable ignored) {}
                c = c.getSuperclass();
            }
        }
        return 0;
    }
    public static void observeModelRenderer(Object renderer) {
        if (renderer==null || !isModelRendererInstance(renderer)) return;
        observeModelRendererList(renderer);
        if (ACTIVE.get()==null || isCompilingDisplayList()) return;
        ACTIVE_MODEL_RENDERERS.get().add(renderer);
        ACTIVE_MODEL_SCALES.get().put(renderer, Float.valueOf(modelRendererScale(renderer)));
        try { ACTIVE_MODEL_TEXTURES.get().put(renderer, Integer.valueOf(GL11.glGetInteger(0x8069))); } catch(Throwable ignored) {}
    }
    private static boolean isModelRendererInstance(Object o) {
        Class<?> c=o.getClass();
        while(c!=null){ if("net.minecraft.client.model.ModelRenderer".equals(c.getName()))return true; c=c.getSuperclass(); }
        return false;
    }

    /** True while OpenGL is compiling a display list. During this phase vertices are
     * local list data, not final model-space geometry. They must be recorded and
     * transformed only when glCallList is executed. */
    public static boolean isCompilingDisplayList() {
        return BUILDING.get() != null && !isReplaying();
    }

    private static void record(Command c) {
        if (isReplaying()) return;
        ListBuilder b = BUILDING.get();
        if (b == null || b.truncated) return;
        synchronized (DeepGlHook.class) {
            if (storedCommands >= MAX_COMMANDS_GLOBAL || b.commands.size() >= MAX_COMMANDS_PER_LIST) {
                b.truncated = true;
                truncatedLists++;
                return;
            }
            b.commands.add(c);
            storedCommands++;
        }
    }

    public static void glBegin(int mode) {
        record(Command.i(OP_BEGIN, mode, 0));
        CaptureSession s = shouldMirrorRuntime() ? ACTIVE.get() : null;
        if (s != null) s.startImmediate(mode);
        GL11.glBegin(mode);
    }

    public static void glEnd() {
        record(Command.simple(OP_END));
        GL11.glEnd();
        CaptureSession s = shouldMirrorRuntime() ? ACTIVE.get() : null;
        if (s != null) s.end();
    }

    public static void glVertex3d(double x, double y, double z) {
        record(Command.d3(OP_VERTEX, x, y, z));
        GL11.glVertex3d(x, y, z);
        CaptureSession s = shouldMirrorRuntime() ? ACTIVE.get() : null;
        if (s != null) { immediateVertices++; s.immediateVertex(x, y, z); }
    }

    public static void glVertex3f(float x, float y, float z) {
        record(Command.d3(OP_VERTEX, x, y, z));
        GL11.glVertex3f(x, y, z);
        CaptureSession s = shouldMirrorRuntime() ? ACTIVE.get() : null;
        if (s != null) { immediateVertices++; s.immediateVertex(x, y, z); }
    }
    public static void glVertex3i(int x, int y, int z) {
        record(Command.d3(OP_VERTEX, x, y, z));
        GL11.glVertex3i(x, y, z);
        CaptureSession s = shouldMirrorRuntime() ? ACTIVE.get() : null;
        if (s != null) { immediateVertices++; s.immediateVertex(x, y, z); }
    }

    public static void glTexCoord2d(double u, double v) {
        record(Command.d2(OP_TEX, u, v));
        GL11.glTexCoord2d(u, v);
        CaptureSession s = shouldMirrorRuntime() ? ACTIVE.get() : null;
        if (s != null) s.texture(u, v);
    }

    public static void glTexCoord2f(float u, float v) {
        record(Command.d2(OP_TEX, u, v));
        GL11.glTexCoord2f(u, v);
        CaptureSession s = shouldMirrorRuntime() ? ACTIVE.get() : null; if (s != null) s.texture(u, v);
    }
    public static void glTexCoord2i(int u, int v) {
        record(Command.d2(OP_TEX, u, v));
        // LWJGL 2 bundled with Minecraft 1.7.10 does not expose glTexCoord2i.
        // Integer texture coordinates are represented exactly as floats here.
        GL11.glTexCoord2f((float) u, (float) v);
        CaptureSession s = shouldMirrorRuntime() ? ACTIVE.get() : null; if (s != null) s.texture(u, v);
    }

    public static void glNormal3f(float x, float y, float z) {
        record(Command.d3(OP_NORMAL, x, y, z));
        GL11.glNormal3f(x, y, z);
        CaptureSession s = shouldMirrorRuntime() ? ACTIVE.get() : null;
        if (s != null) s.normal(x, y, z);
    }

    public static void glNormal3d(double x, double y, double z) {
        record(Command.d3(OP_NORMAL, x, y, z));
        GL11.glNormal3d(x, y, z);
        CaptureSession s = shouldMirrorRuntime() ? ACTIVE.get() : null;
        if (s != null) s.normal((float)x, (float)y, (float)z);
    }

    public static void glBindTexture(int target, int texture) {
        record(Command.i(OP_BIND, target, texture));
        GL11.glBindTexture(target, texture);
    }

    public static void glPushMatrix() { record(Command.simple(OP_PUSH)); CaptureSession s=shouldMirrorRuntime()?ACTIVE.get():null; if(s!=null)s.pushMatrix(); GL11.glPushMatrix(); }
    public static void glPopMatrix() { record(Command.simple(OP_POP)); CaptureSession s=shouldMirrorRuntime()?ACTIVE.get():null; if(s!=null)s.popMatrix(); GL11.glPopMatrix(); }

    public static void glTranslatef(float x, float y, float z) {
        record(Command.d3(OP_TRANSLATE, x, y, z)); CaptureSession s=shouldMirrorRuntime()?ACTIVE.get():null; if(s!=null)s.translate(x,y,z);
        GL11.glTranslatef(x, y, z);
    }
    public static void glTranslated(double x, double y, double z) {
        record(Command.d3(OP_TRANSLATE, x, y, z)); CaptureSession s=shouldMirrorRuntime()?ACTIVE.get():null; if(s!=null)s.translate(x,y,z);
        GL11.glTranslated(x, y, z);
    }

    public static void glRotatef(float angle, float x, float y, float z) {
        record(Command.d4(OP_ROTATE, angle, x, y, z)); CaptureSession s=shouldMirrorRuntime()?ACTIVE.get():null; if(s!=null)s.rotate(angle,x,y,z);
        GL11.glRotatef(angle, x, y, z);
    }
    public static void glRotated(double angle, double x, double y, double z) {
        record(Command.d4(OP_ROTATE, angle, x, y, z)); CaptureSession s=shouldMirrorRuntime()?ACTIVE.get():null; if(s!=null)s.rotate(angle,x,y,z);
        GL11.glRotated(angle, x, y, z);
    }

    public static void glScalef(float x, float y, float z) {
        record(Command.d3(OP_SCALE, x, y, z)); CaptureSession s=shouldMirrorRuntime()?ACTIVE.get():null; if(s!=null)s.scale(x,y,z);
        GL11.glScalef(x, y, z);
    }
    public static void glScaled(double x, double y, double z) {
        record(Command.d3(OP_SCALE, x, y, z)); CaptureSession s=shouldMirrorRuntime()?ACTIVE.get():null; if(s!=null)s.scale(x,y,z);
        GL11.glScaled(x, y, z);
    }

    public static void glLoadIdentity() { record(Command.simple(OP_IDENTITY)); CaptureSession s=shouldMirrorRuntime()?ACTIVE.get():null; if(s!=null)s.loadIdentity(); GL11.glLoadIdentity(); }

    public static void glNewList(int list, int mode) {
        GL11.glNewList(list, mode);
        if (!isReplaying()) BUILDING.set(new ListBuilder(list, mode));
    }

    public static void glEndList() {
        GL11.glEndList();
        if (isReplaying()) return;
        ListBuilder b = BUILDING.get();
        BUILDING.remove();
        if (b == null) return;
        RecordedList previous = LISTS.put(Integer.valueOf(b.id), new RecordedList(b.commands, b.truncated));
        if (previous != null) {
            synchronized (DeepGlHook.class) { storedCommands -= previous.commands.size(); if (storedCommands < 0) storedCommands = 0; }
        }
        listsBuilt++;
    }

    public static void glCallList(int list) {
        record(Command.i(OP_CALL_LIST, list, 0));
        // During GL_COMPILE this call belongs to the parent list definition. It is
        // not a real draw yet, so never mirror/replay it into the final RIP.
        if (isCompilingDisplayList()) { GL11.glCallList(list); return; }
        CaptureSession s = ACTIVE.get();
        if (s != null) {
            CALLED_LISTS.get().add(Integer.valueOf(list));
            int currentTexture = 0;
            try {
                currentTexture = GL11.glGetInteger(0x8069);
                CALLED_LIST_TEXTURES.get().put(Integer.valueOf(list), Integer.valueOf(currentTexture));
            } catch (Throwable ignored) {}
            Object mappedRenderer = rendererForList(list);
            if (mappedRenderer != null && isModelRendererInstance(mappedRenderer)) {
                ACTIVE_MODEL_RENDERERS.get().add(mappedRenderer);
                ACTIVE_MODEL_TEXTURES.get().put(mappedRenderer, Integer.valueOf(currentTexture));
                ACTIVE_MODEL_SCALES.get().put(mappedRenderer, Float.valueOf(modelRendererScale(mappedRenderer)));
                RipDebug.log("deephook.modelListHit", "list=" + list + " renderer=" + mappedRenderer.getClass().getName() + " scale=" + modelRendererScale(mappedRenderer));
            }
        }
        if (s == null) {
            GL11.glCallList(list);
            return;
        }

        RecordedList recorded = LISTS.get(Integer.valueOf(list));
        if (recorded == null || recorded.commands.isEmpty() || recorded.truncated) {
            listMisses++;
            RipDebug.log("deephook.listMiss", Integer.valueOf(list));
            GL11.glCallList(list);
            return;
        }

        int depth = REPLAY_DEPTH.get().intValue();
        if (depth >= 32) {
            RipDebug.log("deephook.listReplayDepthAbort", "id=" + list + " depth=" + depth);
            GL11.glCallList(list);
            return;
        }

        listHits++;
        RipDebug.log("deephook.listReplay", "id=" + list + " commands=" + recorded.commands.size() + " truncated=" + recorded.truncated + " depth=" + depth);
        long sourceId = s.pushSource("display_list:" + list);
        boolean wasReplaying = isReplaying();
        REPLAYING.set(Boolean.TRUE);
        REPLAY_DEPTH.set(Integer.valueOf(depth + 1));
        try {
            for (Command c : recorded.commands) c.play();
        } finally {
            REPLAY_DEPTH.set(Integer.valueOf(depth));
            if (wasReplaying) REPLAYING.set(Boolean.TRUE); else REPLAYING.remove();
            s.popSource(sourceId);
        }
    }

    // -------- Global Tessellator observer injected by DeepRenderTransformer --------

    private static boolean isOwnCaptureTessellator(Object tess) {
        return tess != null && "ru.givler.ateliercraft.editor.rip.capture.CapturingTessellator".equals(tess.getClass().getName());
    }

    private static TessState tessState(Object tess) {
        IdentityHashMap<Object, TessState> map = TESS_STATES.get();
        TessState st = map.get(tess);
        if (st == null) { st = new TessState(); map.put(tess, st); }
        return st;
    }

    public static void observeTessStart(Object tess, int mode) {
        boolean own = isOwnCaptureTessellator(tess);
        // Always record list compilation, including our temporary capture Tessellator.
        // But do not mirror it into final CaptureSession: local list coordinates are
        // transformed later at glCallList under the real ModelRenderer matrix.
        record(Command.i(OP_BEGIN, mode, 0));
        CaptureSession s = ACTIVE.get();
        if (s != null && !own && !isCompilingDisplayList()) s.start(mode);
    }

    public static void observeTessTexture(Object tess, double u, double v) {
        boolean own = isOwnCaptureTessellator(tess);
        record(Command.d2(OP_TEX, u, v));
        CaptureSession s = ACTIVE.get();
        if (s != null && !own && !isCompilingDisplayList()) s.texture(u, v);
    }

    public static void observeTessNormal(Object tess, float x, float y, float z) {
        boolean own = isOwnCaptureTessellator(tess);
        record(Command.d3(OP_NORMAL, x, y, z));
        CaptureSession s = ACTIVE.get();
        if (s != null && !own && !isCompilingDisplayList()) s.normal(x, y, z);
    }

    public static void observeTessSetTranslation(Object tess, double x, double y, double z) {
        boolean own = isOwnCaptureTessellator(tess);
        TessState st = tessState(tess); st.x=x; st.y=y; st.z=z;
        CaptureSession s = ACTIVE.get();
        if (s != null && !own && !isCompilingDisplayList()) s.setTranslation(x, y, z);
    }

    public static void observeTessAddTranslation(Object tess, float x, float y, float z) {
        boolean own = isOwnCaptureTessellator(tess);
        TessState st = tessState(tess); st.x+=x; st.y+=y; st.z+=z;
        CaptureSession s = ACTIVE.get();
        if (s != null && !own && !isCompilingDisplayList()) s.addTranslation(x, y, z);
    }

    public static void observeTessVertex(Object tess, double x, double y, double z) {
        boolean own = isOwnCaptureTessellator(tess);
        TessState st = tessState(tess);
        // A display list owns local CPU-translated coordinates. The current GL
        // MODELVIEW must NOT be baked here; glCallList applies it later.
        record(Command.d3(OP_VERTEX, x + st.x, y + st.y, z + st.z));
        CaptureSession s = ACTIVE.get();
        if (s != null && !own && !isCompilingDisplayList()) { immediateVertices++; s.vertex(x, y, z); }
    }

    public static void observeTessDraw(Object tess) {
        boolean own = isOwnCaptureTessellator(tess);
        record(Command.simple(OP_END));
        CaptureSession s = ACTIVE.get();
        if (s != null && !own && !isCompilingDisplayList()) s.end();
    }

    /** Diagnostic-only wrapper for a path not yet decoded into vertices. */
    public static void glDrawArrays(int mode, int first, int count) {
        if (ACTIVE.get() != null) {
            unsupportedDrawArrays++;
            RipDebug.log("deephook.UNSUPPORTED_glDrawArrays", "mode=" + mode + " first=" + first + " count=" + count);
        }
        GL11.glDrawArrays(mode, first, count);
    }

    private static final class TessState { double x, y, z; }

    private static final class ListBuilder {
        final int id;
        final int mode;
        final List<Command> commands = new ArrayList<Command>();
        boolean truncated;
        ListBuilder(int id, int mode) { this.id = id; this.mode = mode; }
    }

    private static final class RecordedList {
        final List<Command> commands;
        final boolean truncated;
        RecordedList(List<Command> src, boolean truncated) {
            this.commands = Collections.unmodifiableList(new ArrayList<Command>(src));
            this.truncated = truncated;
        }
    }

    private static final class Command {
        final int op;
        final int i1, i2;
        final double a, b, c, d;
        private Command(int op, int i1, int i2, double a, double b, double c, double d) {
            this.op=op; this.i1=i1; this.i2=i2; this.a=a; this.b=b; this.c=c; this.d=d;
        }
        static Command simple(int op) { return new Command(op,0,0,0,0,0,0); }
        static Command i(int op,int a,int b) { return new Command(op,a,b,0,0,0,0); }
        static Command d2(int op,double a,double b) { return new Command(op,0,0,a,b,0,0); }
        static Command d3(int op,double a,double b,double c) { return new Command(op,0,0,a,b,c,0); }
        static Command d4(int op,double a,double b,double c,double d) { return new Command(op,0,0,a,b,c,d); }
        void play() {
            switch (op) {
                case OP_BEGIN: glBegin(i1); break;
                case OP_END: glEnd(); break;
                case OP_VERTEX: glVertex3d(a,b,c); break;
                case OP_TEX: glTexCoord2d(a,b); break;
                case OP_NORMAL: glNormal3d(a,b,c); break;
                case OP_BIND: glBindTexture(i1,i2); break;
                case OP_PUSH: glPushMatrix(); break;
                case OP_POP: glPopMatrix(); break;
                case OP_TRANSLATE: glTranslated(a,b,c); break;
                case OP_ROTATE: glRotated(a,b,c,d); break;
                case OP_SCALE: glScaled(a,b,c); break;
                case OP_IDENTITY: glLoadIdentity(); break;
                case OP_CALL_LIST: glCallList(i1); break;
                default: break;
            }
        }
    }
}
