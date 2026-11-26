package ru.givler.ateliercraft.handler;

import net.minecraft.client.settings.KeyBinding;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import cpw.mods.fml.client.registry.ClientRegistry;

public class KeyBindings {

    public static KeyBinding addToFavorites;
    public static KeyBinding removeFromFavorites;
    public static KeyBinding toggleGrayscale;
    public static KeyBinding ripMenu, ripWand, livePaintPick, livePaintRestore, modifier;

    public static void init() {
        addToFavorites = new KeyBinding(
                "key.ateliercraft.add",
                Keyboard.KEY_COMMA,
                "key.categories.ateliercraft"
        );
        removeFromFavorites = new KeyBinding(
                "key.ateliercraft.remove",
                Keyboard.KEY_PERIOD,
                "key.categories.ateliercraft"
        );
        toggleGrayscale = new KeyBinding(
                "key.ateliercraft.grayscale",
                Keyboard.KEY_G,
                "key.categories.ateliercraft"
        );
        ClientRegistry.registerKeyBinding(addToFavorites);
        ClientRegistry.registerKeyBinding(removeFromFavorites);
        ClientRegistry.registerKeyBinding(toggleGrayscale);
        ripMenu = register("ateliercraft.key.entity_menu", Keyboard.KEY_Y);
        ripWand = register("ateliercraft.key.rip_wand", Keyboard.KEY_R);
        livePaintPick = register("ateliercraft.key.livepaint_pick", Keyboard.KEY_P);
        livePaintRestore = register("ateliercraft.key.livepaint_restore", Keyboard.KEY_O);
        modifier = register("ateliercraft.key.modifier", Keyboard.KEY_LMENU);
    }

    private static KeyBinding register(String name, int code) {
        KeyBinding binding = new KeyBinding(name, code, "key.categories.ateliercraft");
        ClientRegistry.registerKeyBinding(binding);
        return binding;
    }

    public static boolean down(KeyBinding binding) {
        int code = binding.getKeyCode();
        if (code < 0) {
            int button = code + 100;
            return Mouse.isCreated() && button >= 0 && button < Mouse.getButtonCount() && Mouse.isButtonDown(button);
        }
        return Keyboard.isCreated() && code > 0 && code < Keyboard.KEYBOARD_SIZE && Keyboard.isKeyDown(code);
    }

    public static boolean modifierDown() {
        return down(modifier) || (modifier.getKeyCode() == Keyboard.KEY_LMENU
                && Keyboard.isCreated() && Keyboard.isKeyDown(Keyboard.KEY_RMENU));
    }
}
