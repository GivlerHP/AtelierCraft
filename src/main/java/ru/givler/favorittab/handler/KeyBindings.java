package ru.givler.favorittab.handler;

import net.minecraft.client.settings.KeyBinding;
import org.lwjgl.input.Keyboard;
import cpw.mods.fml.client.registry.ClientRegistry;

public class KeyBindings {

    public static KeyBinding addToFavorites;
    public static KeyBinding removeFromFavorites;
    public static KeyBinding toggleGrayscale;

    public static void init() {
        addToFavorites = new KeyBinding(
                "key.favorittab.add",
                Keyboard.KEY_F,
                "key.categories.favorittab"
        );
        removeFromFavorites = new KeyBinding(
                "key.favorittab.remove",
                Keyboard.KEY_G,
                "key.categories.favorittab"
        );
        toggleGrayscale = new KeyBinding(
                "key.favorittab.grayscale",
                Keyboard.KEY_G,
                "key.categories.favorittab"
        );
        ClientRegistry.registerKeyBinding(addToFavorites);
        ClientRegistry.registerKeyBinding(removeFromFavorites);
        ClientRegistry.registerKeyBinding(toggleGrayscale);
    }
}
