package ru.givler.ateliercraft.handler;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.shader.ShaderGroup;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.ResourceLocation;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.lwjgl.opengl.GL11;

/** Controls Minecraft's built-in full-frame desaturation post-processing shader. */
public final class GrayscaleShaderController {

    private static final Logger LOGGER = LogManager.getLogger("AtelierCraft");
    private static final ResourceLocation GRAYSCALE_SHADER =
            new ResourceLocation("ateliercraft", "shaders/post/grayscale.json");

    private static boolean enabled;
    private static ShaderGroup grayscaleGroup;

    private GrayscaleShaderController() {
    }

    public static void toggle(Minecraft mc) {
        enabled = !enabled;

        if (enabled) {
            apply(mc);
        } else {
            remove(mc);
        }

        if (mc.thePlayer != null) {
            mc.thePlayer.addChatMessage(new ChatComponentTranslation(
                    enabled ? "message.ateliercraft.grayscale.on" : "message.ateliercraft.grayscale.off"));
        }
    }

    /** Re-applies the effect after a resource reload, which clears post shaders. */
    public static void ensureEnabled(Minecraft mc) {
        if (enabled && mc.entityRenderer.getShaderGroup() != grayscaleGroup) {
            apply(mc);
        }
    }

    /**
     * Runs once more after Minecraft has drawn its HUD or current GuiScreen.
     * EntityRenderer's normal shader pass happens before GUI rendering, so this
     * final pass is what also desaturates slots, item icons, text and menus.
     */
    public static void renderFinalFrame(Minecraft mc, float partialTicks) {
        if (!enabled || grayscaleGroup == null
                || mc.entityRenderer.getShaderGroup() != grayscaleGroup) {
            return;
        }

        GL11.glMatrixMode(GL11.GL_TEXTURE);
        GL11.glPushMatrix();
        GL11.glLoadIdentity();

        try {
            grayscaleGroup.loadShaderGroup(partialTicks);
        } finally {
            GL11.glPopMatrix();
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
            mc.getFramebuffer().bindFramebuffer(true);
        }
    }

    private static void apply(Minecraft mc) {
        if (!OpenGlHelper.shadersSupported || mc.getFramebuffer() == null) {
            enabled = false;
            LOGGER.warn("Grayscale mode is unavailable because framebuffer shaders are not supported");
            return;
        }

        try {
            mc.entityRenderer.deactivateShader();
            grayscaleGroup = new ShaderGroup(
                    mc.getTextureManager(),
                    mc.getResourceManager(),
                    mc.getFramebuffer(),
                    GRAYSCALE_SHADER);
            grayscaleGroup.createBindFramebuffers(mc.displayWidth, mc.displayHeight);
            mc.entityRenderer.theShaderGroup = grayscaleGroup;
        } catch (Exception exception) {
            enabled = false;
            grayscaleGroup = null;
            LOGGER.error("Could not enable the grayscale shader", exception);
        }
    }

    private static void remove(Minecraft mc) {
        if (mc.entityRenderer.getShaderGroup() == grayscaleGroup) {
            mc.entityRenderer.deactivateShader();
        }
        grayscaleGroup = null;
    }
}
