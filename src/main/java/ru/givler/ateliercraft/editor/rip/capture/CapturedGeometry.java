package ru.givler.ateliercraft.editor.rip.capture;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public final class CapturedGeometry {
    public static final class Vertex {
        public double x, y, z, u, v;
        public float nx, ny, nz;
        public int textureId;
        public Vertex(double x, double y, double z, double u, double v,
                      float nx, float ny, float nz, int textureId) {
            this.x = x; this.y = y; this.z = z;
            this.u = u; this.v = v;
            this.nx = nx; this.ny = ny; this.nz = nz;
            this.textureId = textureId;
        }
    }

    public static final class Batch {
        public int mode;
        /**
         * Provenance token for this primitive stream. All batches emitted while
         * replaying one captured display-list invocation share the same token.
         * Runtime streams outside a display list receive their own token.
         */
        public long sourceGroup;
        public String sourceTag;
        public final List<Vertex> vertices = new ArrayList<Vertex>();
        public Batch(int mode) { this(mode, 0L, "runtime"); }
        public Batch(int mode, long sourceGroup, String sourceTag) {
            this.mode = mode;
            this.sourceGroup = sourceGroup;
            this.sourceTag = sourceTag == null ? "runtime" : sourceTag;
        }
    }

    public final List<Batch> batches = new ArrayList<Batch>();
    public final Set<Integer> textureIds = new LinkedHashSet<Integer>();
    public double originX;
    public double originY;
    public double originZ;
    public String sourceKind = "unknown";
    public String sourceName = "rip";
    public boolean transformedByModelView;

    public int vertexCount() {
        int total = 0;
        for (Batch b : batches) total += b.vertices.size();
        return total;
    }

    public boolean isEmpty() {
        return vertexCount() == 0;
    }
}
