package ru.givler.ateliercraft.editor.rip.capture;

import net.minecraft.client.renderer.Tessellator;
import ru.givler.ateliercraft.editor.core.DeepGlHook;

/**
 * Drop-in Tessellator used only while a RIP is running. It forwards to vanilla
 * Tessellator behavior while mirroring UV/normal/vertex calls to CaptureSession.
 */
public class CapturingTessellator extends Tessellator {
    private final CaptureSession capture;

    public CapturingTessellator(CaptureSession capture) {
        super();
        this.capture = capture;
    }

    @Override
    public void startDrawing(int mode) {
        if (!DeepGlHook.isCompilingDisplayList()) capture.start(mode);
        super.startDrawing(mode);
    }

    @Override
    public void setTextureUV(double u, double v) {
        if (!DeepGlHook.isCompilingDisplayList()) capture.texture(u, v);
        super.setTextureUV(u, v);
    }

    @Override
    public void setNormal(float x, float y, float z) {
        if (!DeepGlHook.isCompilingDisplayList()) capture.normal(x, y, z);
        super.setNormal(x, y, z);
    }

    @Override
    public void setTranslation(double x, double y, double z) {
        if (!DeepGlHook.isCompilingDisplayList()) capture.setTranslation(x, y, z);
        super.setTranslation(x, y, z);
    }

    @Override
    public void addTranslation(float x, float y, float z) {
        if (!DeepGlHook.isCompilingDisplayList()) capture.addTranslation(x, y, z);
        super.addTranslation(x, y, z);
    }

    @Override
    public void addVertex(double x, double y, double z) {
        if (!DeepGlHook.isCompilingDisplayList()) capture.vertex(x, y, z);
        super.addVertex(x, y, z);
    }

    @Override
    public int draw() {
        if (!DeepGlHook.isCompilingDisplayList()) capture.end();
        return super.draw();
    }
}
