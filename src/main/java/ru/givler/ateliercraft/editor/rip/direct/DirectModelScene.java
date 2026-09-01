package ru.givler.ateliercraft.editor.rip.direct;

import java.util.ArrayList;
import java.util.List;

/** Reflection-extracted 1.7.10 ModelRenderer/ModelBox scene. No Minecraft linkage. */
public final class DirectModelScene {
    public final List<Part> roots = new ArrayList<Part>();
    public final List<Part> parts = new ArrayList<Part>();
    public int boxCount;
    public int activeDisplayLists;
    public String sourceRole;

    public boolean isEmpty() { return boxCount <= 0 || roots.isEmpty(); }

    public static final class Part {
        public String name;
        public String path;
        public int displayList;
        public int textureId;
        public double pivotX, pivotY, pivotZ;
        public double rotX, rotY, rotZ;
        public double texWidth = 64, texHeight = 32;
        /** Minecraft render scale in blocks per Java model unit; standard is 1/16. */
        public double renderScale = 0.0625;
        /** Conversion from Java model units to Blockbench units (renderScale * 16). */
        public double bbUnitScale = 1.0;
        public final List<Box> boxes = new ArrayList<Box>();
        public final List<Part> children = new ArrayList<Part>();
        public Part parent;
    }

    public static final class Box {
        public String name;
        public double minX, minY, minZ, maxX, maxY, maxZ;
        public final Face[] faces = new Face[6]; // west,east,down,up,north,south in BB space
    }

    public static final class Face {
        /** Resolved standalone texture id; defaults to the owning Part texture. */
        public int textureId;
        public final UvVertex[] vertices = new UvVertex[4];
    }

    public static final class UvVertex {
        public double x, y, z;
        public double u, v; // normalized GL UV
    }
}
