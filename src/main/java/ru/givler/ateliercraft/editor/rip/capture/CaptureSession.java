package ru.givler.ateliercraft.editor.rip.capture;

import java.util.ArrayDeque;
import java.util.Deque;
import ru.givler.ateliercraft.editor.rip.debug.RipDebug;
import org.lwjgl.opengl.GL11;

/** Captures every vertex sent through the temporary CapturingTessellator. */
public final class CaptureSession {
    private final CapturedGeometry geometry = new CapturedGeometry();
    private CapturedGeometry.Batch current;
    private double u, v;
    private float nx, ny, nz;
    private double tx, ty, tz;
    private boolean transformModelView;
    private int starts, uvCalls, normalCalls, vertices, matrixReads, textureChanges;
    private int lastTexture = Integer.MIN_VALUE;
    private final double[] immediateMatrix = new double[16];
    private double[] captureMatrix = identityMatrix();
    private final Deque<double[]> matrixStack = new ArrayDeque<double[]>();
    private int immediateTexture;
    private boolean immediateActive;
    private long sourceSequence;
    private long runtimeSequence;
    private final Deque<SourceScope> sourceStack = new ArrayDeque<SourceScope>();

    private static final class SourceScope {
        final long id;
        final String tag;
        SourceScope(long id, String tag) { this.id = id; this.tag = tag; }
    }

    public CaptureSession(String kind, String name, double ox, double oy, double oz, boolean transformModelView) {
        geometry.sourceKind = kind;
        geometry.sourceName = name;
        geometry.originX = ox;
        geometry.originY = oy;
        geometry.originZ = oz;
        geometry.transformedByModelView = transformModelView;
        this.transformModelView = transformModelView;
    }

    public CapturedGeometry getGeometry() { return geometry; }

    public void start(int mode) {
        starts++;
        SourceScope scope = sourceStack.peek();
        long group;
        String tag;
        if (scope != null) {
            group = scope.id;
            tag = scope.tag;
        } else {
            // A raw primitive stream is kept isolated. This deliberately avoids
            // ever pairing faces from unrelated renderer calls into a fake cube.
            group = -(++runtimeSequence);
            tag = "runtime:" + runtimeSequence;
        }
        current = new CapturedGeometry.Batch(mode, group, tag);
        geometry.batches.add(current);
        if (starts <= 24) RipDebug.log("tess.start[" + starts + "]", "mode=" + mode + " group=" + group + " tag=" + tag);
    }

    public long pushSource(String tag) {
        long id = ++sourceSequence;
        sourceStack.push(new SourceScope(id, tag == null ? ("source:" + id) : tag));
        if (id <= 64) RipDebug.log("capture.source.push[" + id + "]", sourceStack.peek().tag);
        return id;
    }

    public void popSource(long id) {
        if (sourceStack.isEmpty()) return;
        SourceScope top = sourceStack.peek();
        if (top.id == id) {
            sourceStack.pop();
        } else {
            // Defensive unwind. A malformed renderer must not poison every later
            // primitive with the wrong provenance token.
            while (!sourceStack.isEmpty()) {
                SourceScope s = sourceStack.pop();
                if (s.id == id) break;
            }
        }
    }

    public void texture(double u, double v) {
        uvCalls++;
        this.u = u;
        this.v = v;
    }

    public void normal(float x, float y, float z) {
        normalCalls++;
        nx = x; ny = y; nz = z;
    }

    public void setTranslation(double x, double y, double z) {
        tx = x; ty = y; tz = z;
    }

    public void addTranslation(double x, double y, double z) {
        tx += x; ty += y; tz += z;
    }

    /**
     * Starts a direct immediate-mode primitive. OpenGL state is snapshotted BEFORE
     * glBegin, because glGet* is illegal between glBegin/glEnd on legacy GL.
     */
    public void startImmediate(int mode) {
        start(mode);
        immediateActive = true;
        if (transformModelView) {
            matrixReads++;
            System.arraycopy(captureMatrix, 0, immediateMatrix, 0, 16);
        } else {
            double[] id = identityMatrix();
            System.arraycopy(id, 0, immediateMatrix, 0, 16);
        }
        try {
            immediateTexture = GL11.glGetInteger(0x8069);
        } catch (Throwable ignored) {
            immediateTexture = 0;
        }
        observeTexture(immediateTexture);
        if (starts <= 24) RipDebug.log("immediate.snapshot[" + starts + "]", "mode=" + mode + " tex=" + immediateTexture);
    }

    /** Direct-GL vertex path: no OpenGL queries are performed here. */
    public void immediateVertex(double x, double y, double z) {
        if (!immediateActive || current == null) startImmediate(0x0007);
        if (transformModelView) {
            double ox = x, oy = y, oz = z;
            x = immediateMatrix[0] * ox + immediateMatrix[4] * oy + immediateMatrix[8] * oz + immediateMatrix[12];
            y = immediateMatrix[1] * ox + immediateMatrix[5] * oy + immediateMatrix[9] * oz + immediateMatrix[13];
            z = immediateMatrix[2] * ox + immediateMatrix[6] * oy + immediateMatrix[10] * oz + immediateMatrix[14];
        }
        recordVertex(x, y, z, immediateTexture);
    }

    /** Tessellator path. This is outside glBegin/glEnd, so state queries are safe. */
    public void vertex(double x, double y, double z) {
        if (current == null) start(0x0007);
        x += tx;
        y += ty;
        z += tz;

        if (transformModelView) {
            matrixReads++;
            double ox = x, oy = y, oz = z;
            x = captureMatrix[0] * ox + captureMatrix[4] * oy + captureMatrix[8] * oz + captureMatrix[12];
            y = captureMatrix[1] * ox + captureMatrix[5] * oy + captureMatrix[9] * oz + captureMatrix[13];
            z = captureMatrix[2] * ox + captureMatrix[6] * oy + captureMatrix[10] * oz + captureMatrix[14];
        }

        int textureId = 0;
        try {
            textureId = GL11.glGetInteger(0x8069);
        } catch (Throwable ignored) {
        }
        observeTexture(textureId);
        recordVertex(x, y, z, textureId);
    }

    private void observeTexture(int textureId) {
        if (textureId != lastTexture) {
            textureChanges++;
            lastTexture = textureId;
            if (textureChanges <= 32) RipDebug.log("texture.bind.observed[" + textureChanges + "]", Integer.valueOf(textureId));
        }
        geometry.textureIds.add(Integer.valueOf(textureId));
    }

    private void recordVertex(double x, double y, double z, int textureId) {
        vertices++;
        if (vertices <= 12) RipDebug.log("vertex[" + vertices + "]", "xyz="+x+","+y+","+z+" uv="+u+","+v+" n="+nx+","+ny+","+nz+" tex="+textureId);
        else if ((vertices % 500) == 0) RipDebug.log("vertex.count", Integer.valueOf(vertices));
        current.vertices.add(new CapturedGeometry.Vertex(
                x - geometry.originX,
                y - geometry.originY,
                z - geometry.originZ,
                u, v, nx, ny, nz, textureId));
    }

    public void end() {
        current = null;
        immediateActive = false;
    }

    // Capture-local OpenGL-style matrix stack.  It deliberately ignores the
    // outer Minecraft GUI/camera MODELVIEW and mirrors only transforms that pass
    // through DeepGlHook while the target renderer executes.
    public void pushMatrix() { matrixStack.push(captureMatrix.clone()); }
    public void popMatrix() { if (!matrixStack.isEmpty()) captureMatrix = matrixStack.pop(); }
    public void loadIdentity() { captureMatrix = identityMatrix(); }
    public void translate(double x,double y,double z) {
        double[] m=identityMatrix(); m[12]=x; m[13]=y; m[14]=z; captureMatrix=multiply(captureMatrix,m);
    }
    public void scale(double x,double y,double z) {
        double[] m=identityMatrix(); m[0]=x; m[5]=y; m[10]=z; captureMatrix=multiply(captureMatrix,m);
    }
    public void rotate(double angleDeg,double x,double y,double z) {
        double len=Math.sqrt(x*x+y*y+z*z); if(len<1.0e-12)return; x/=len;y/=len;z/=len;
        double a=Math.toRadians(angleDeg),c=Math.cos(a),sn=Math.sin(a),ic=1.0-c;
        double[] m=identityMatrix();
        m[0]=x*x*ic+c;     m[4]=x*y*ic-z*sn; m[8]=x*z*ic+y*sn;
        m[1]=y*x*ic+z*sn;  m[5]=y*y*ic+c;    m[9]=y*z*ic-x*sn;
        m[2]=z*x*ic-y*sn;  m[6]=z*y*ic+x*sn; m[10]=z*z*ic+c;
        captureMatrix=multiply(captureMatrix,m);
    }
    private static double[] identityMatrix(){double[]m=new double[16];m[0]=m[5]=m[10]=m[15]=1.0;return m;}
    private static double[] multiply(double[] a,double[] b){
        double[] r=new double[16];
        for(int col=0;col<4;col++)for(int row=0;row<4;row++){
            double v=0;for(int k=0;k<4;k++)v+=a[k*4+row]*b[col*4+k];
            r[col*4+row]=v;
        }
        return r;
    }

    public void debugSummary() {
        RipDebug.log("capture.starts", Integer.valueOf(starts));
        RipDebug.log("capture.uvCalls", Integer.valueOf(uvCalls));
        RipDebug.log("capture.normalCalls", Integer.valueOf(normalCalls));
        RipDebug.log("capture.vertices", Integer.valueOf(vertices));
        RipDebug.log("capture.matrixReads", Integer.valueOf(matrixReads));
        RipDebug.log("capture.textureChanges", Integer.valueOf(textureChanges));
        RipDebug.log("capture.batches", Integer.valueOf(geometry.batches.size()));
        RipDebug.log("capture.textureIds", geometry.textureIds.toString());
    }
}
