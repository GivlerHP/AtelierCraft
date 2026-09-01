package ru.givler.ateliercraft.editor.core;

import net.minecraft.launchwrapper.IClassTransformer;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * Pre-load renderer transformer for Minecraft 1.7.10.
 *
 * 1) Mod GL11 calls are redirected to DeepGlHook with identical descriptors.
 * 2) Vanilla Tessellator is observed at its public mutation points. This makes
 *    cached/original Tessellator references visible even when instance swapping
 *    cannot reach them, and lets us record Tessellator-built display lists.
 */
public final class DeepRenderTransformer implements IClassTransformer {
    private static final String GL11 = "org/lwjgl/opengl/GL11";
    private static final String HOOK = "ru/givler/ateliercraft/editor/core/DeepGlHook";
    private static final String TESSELLATOR = "net.minecraft.client.renderer.Tessellator";
    private static final String MODEL_RENDERER = "net.minecraft.client.model.ModelRenderer";
    private static final Set<String> HOOKED;

    static {
        Set<String> s = new HashSet<String>();
        add(s, "glBegin", "(I)V"); add(s, "glEnd", "()V");
        add(s, "glVertex3d", "(DDD)V"); add(s, "glVertex3f", "(FFF)V"); add(s, "glVertex3i", "(III)V");
        add(s, "glTexCoord2d", "(DD)V"); add(s, "glTexCoord2f", "(FF)V"); add(s, "glTexCoord2i", "(II)V");
        add(s, "glNormal3f", "(FFF)V"); add(s, "glNormal3d", "(DDD)V");
        add(s, "glBindTexture", "(II)V");
        add(s, "glPushMatrix", "()V"); add(s, "glPopMatrix", "()V");
        add(s, "glTranslatef", "(FFF)V"); add(s, "glTranslated", "(DDD)V");
        add(s, "glRotatef", "(FFFF)V"); add(s, "glRotated", "(DDDD)V");
        add(s, "glScalef", "(FFF)V"); add(s, "glScaled", "(DDD)V"); add(s, "glLoadIdentity", "()V");
        add(s, "glNewList", "(II)V"); add(s, "glEndList", "()V"); add(s, "glCallList", "(I)V");
        add(s, "glDrawArrays", "(III)V");
        HOOKED = Collections.unmodifiableSet(s);
    }

    private static void add(Set<String> s, String name, String desc) { s.add(name + desc); }

    @Override
    public byte[] transform(String name, String transformedName, byte[] basicClass) {
        if (basicClass == null) return null;
        String n = transformedName != null ? transformedName : name;
        try {
            if (TESSELLATOR.equals(n)) return transformTessellator(basicClass);
            if (!shouldTransform(n)) return basicClass;
            return transformGlCalls(n, basicClass);
        } catch (Throwable t) {
            System.err.println("[AtelierCraft DeepHook] Transformer failed for " + n + ": " + t);
            return basicClass;
        }
    }

    private static byte[] transformGlCalls(final String transformedClassName, byte[] basicClass) {
        final boolean[] changed = new boolean[] { false };
        ClassReader reader = new ClassReader(basicClass);
        ClassWriter writer = new ClassWriter(reader, ClassWriter.COMPUTE_MAXS);
        ClassVisitor cv = new ClassVisitor(Opcodes.ASM5, writer) {
            @Override
            public MethodVisitor visitMethod(int access, String methodName, String desc,
                                             String signature, String[] exceptions) {
                MethodVisitor base = super.visitMethod(access, methodName, desc, signature, exceptions);
                return new MethodVisitor(Opcodes.ASM5, base) {
                    @Override
                    public void visitMethodInsn(int opcode, String owner, String calledName,
                                                String calledDesc, boolean itf) {
                        if (opcode == Opcodes.INVOKESTATIC && GL11.equals(owner)
                                && HOOKED.contains(calledName + calledDesc)) {
                            changed[0] = true;
                            if ((access & Opcodes.ACC_STATIC) == 0) {
                                // Safe for every transformed mod class: the hook verifies
                                // at runtime that `this` really is a ModelRenderer. This also
                                // catches subclasses overriding vanilla render/compile code.
                                if ("glCallList".equals(calledName) && "(I)V".equals(calledDesc)) {
                                    super.visitVarInsn(Opcodes.ALOAD, 0);
                                    super.visitMethodInsn(Opcodes.INVOKESTATIC, HOOK,
                                            "observeModelRenderer", "(Ljava/lang/Object;)V", false);
                                } else if ("glNewList".equals(calledName) && "(II)V".equals(calledDesc)) {
                                    // At this point the ModelRenderer has already assigned its
                                    // private displayList field.  Register the object<->id map
                                    // before GL compilation begins.
                                    if (desc != null && desc.startsWith("(F")) {
                                        super.visitVarInsn(Opcodes.ALOAD, 0);
                                        super.visitVarInsn(Opcodes.FLOAD, 1);
                                        super.visitMethodInsn(Opcodes.INVOKESTATIC, HOOK,
                                                "observeModelRendererCompile", "(Ljava/lang/Object;F)V", false);
                                    }
                                    super.visitVarInsn(Opcodes.ALOAD, 0);
                                    super.visitMethodInsn(Opcodes.INVOKESTATIC, HOOK,
                                            "observeModelRendererList", "(Ljava/lang/Object;)V", false);
                                }
                            }
                            super.visitMethodInsn(Opcodes.INVOKESTATIC, HOOK, calledName, calledDesc, false);
                        } else {
                            super.visitMethodInsn(opcode, owner, calledName, calledDesc, itf);
                        }
                    }
                };
            }
        };
        reader.accept(cv, 0);
        return changed[0] ? writer.toByteArray() : basicClass;
    }

    private static byte[] transformTessellator(byte[] basicClass) {
        final boolean[] changed = new boolean[] { false };
        ClassReader reader = new ClassReader(basicClass);
        // Entry injections need a little extra operand stack but do not change control flow.
        ClassWriter writer = new ClassWriter(reader, 1 /* COMPUTE_MAXS */);
        ClassVisitor cv = new ClassVisitor(Opcodes.ASM5, writer) {
            @Override
            public MethodVisitor visitMethod(int access, final String name, final String desc,
                                             String signature, String[] exceptions) {
                MethodVisitor base = super.visitMethod(access, name, desc, signature, exceptions);
                final int kind = tessMethodKind(name, desc);
                if (kind == 0 || base == null) return base;
                changed[0] = true;
                return new MethodVisitor(Opcodes.ASM5, base) {
                    @Override
                    public void visitCode() {
                        super.visitCode();
                        // All observer descriptors deliberately use Object for `this` so the
                        // core hook does not need Tessellator in its public signature.
                        switch (kind) {
                            case 1: // startDrawing(int)
                                super.visitVarInsn(Opcodes.ALOAD, 0); super.visitVarInsn(Opcodes.ILOAD, 1);
                                call("observeTessStart", "(Ljava/lang/Object;I)V"); break;
                            case 2: // texture(double,double)
                                super.visitVarInsn(Opcodes.ALOAD,0); super.visitVarInsn(Opcodes.DLOAD,1); super.visitVarInsn(Opcodes.DLOAD,3);
                                call("observeTessTexture", "(Ljava/lang/Object;DD)V"); break;
                            case 3: // normal(float,float,float)
                                super.visitVarInsn(Opcodes.ALOAD,0); super.visitVarInsn(Opcodes.FLOAD,1); super.visitVarInsn(Opcodes.FLOAD,2); super.visitVarInsn(Opcodes.FLOAD,3);
                                call("observeTessNormal", "(Ljava/lang/Object;FFF)V"); break;
                            case 4: // addVertex(double,double,double)
                                super.visitVarInsn(Opcodes.ALOAD,0); super.visitVarInsn(Opcodes.DLOAD,1); super.visitVarInsn(Opcodes.DLOAD,3); super.visitVarInsn(Opcodes.DLOAD,5);
                                call("observeTessVertex", "(Ljava/lang/Object;DDD)V"); break;
                            case 5: // draw()
                                super.visitVarInsn(Opcodes.ALOAD,0); call("observeTessDraw", "(Ljava/lang/Object;)V"); break;
                            case 6: // setTranslation(double,double,double)
                                super.visitVarInsn(Opcodes.ALOAD,0); super.visitVarInsn(Opcodes.DLOAD,1); super.visitVarInsn(Opcodes.DLOAD,3); super.visitVarInsn(Opcodes.DLOAD,5);
                                call("observeTessSetTranslation", "(Ljava/lang/Object;DDD)V"); break;
                            case 7: // addTranslation(float,float,float)
                                super.visitVarInsn(Opcodes.ALOAD,0); super.visitVarInsn(Opcodes.FLOAD,1); super.visitVarInsn(Opcodes.FLOAD,2); super.visitVarInsn(Opcodes.FLOAD,3);
                                call("observeTessAddTranslation", "(Ljava/lang/Object;FFF)V"); break;
                            default: break;
                        }
                    }
                    private void call(String method, String descriptor) {
                        super.visitMethodInsn(Opcodes.INVOKESTATIC, HOOK, method, descriptor, false);
                    }
                };
            }
        };
        reader.accept(cv, 0);
        return changed[0] ? writer.toByteArray() : basicClass;
    }

    private static int tessMethodKind(String name, String desc) {
        if ("(I)V".equals(desc) && oneOf(name, "startDrawing", "func_78371_b", "b")) return 1;
        if ("(DD)V".equals(desc) && oneOf(name, "setTextureUV", "func_78385_a", "a")) return 2;
        if ("(FFF)V".equals(desc) && oneOf(name, "setNormal", "func_78375_b", "b")) return 3;
        if ("(DDD)V".equals(desc) && oneOf(name, "addVertex", "func_78377_a", "a")) return 4;
        if ("()I".equals(desc) && oneOf(name, "draw", "func_78381_a", "a")) return 5;
        if ("(DDD)V".equals(desc) && oneOf(name, "setTranslation", "func_78373_b", "b")) return 6;
        if ("(FFF)V".equals(desc) && oneOf(name, "addTranslation", "func_78372_c", "c")) return 7;
        return 0;
    }

    private static boolean oneOf(String n, String a, String b, String c) { return a.equals(n) || b.equals(n) || c.equals(n); }

    private static boolean shouldTransform(String name) {
        if (name == null) return false;
        if (MODEL_RENDERER.equals(name)) return true; // captures vanilla ModelRenderer display lists
        if (name.startsWith("ru.givler.ateliercraft.editor.")) return false;
        if (name.startsWith("java.") || name.startsWith("javax.") || name.startsWith("sun.")) return false;
        if (name.startsWith("org.lwjgl.") || name.startsWith("org.objectweb.asm.")) return false;
        if (name.startsWith("net.minecraft.launchwrapper.")) return false;
        if (name.startsWith("cpw.mods.fml.") || name.startsWith("net.minecraftforge.")) return false;
        if (name.startsWith("net.minecraft.")) return false;
        if (name.startsWith("optifine.") || name.startsWith("shadersmod.")) return false;
        return true;
    }
}
