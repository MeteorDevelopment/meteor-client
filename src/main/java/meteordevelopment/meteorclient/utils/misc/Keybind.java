/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.utils.misc;

import com.mojang.blaze3d.platform.InputConstants;
import it.unimi.dsi.fastutil.ints.Int2IntMap;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import meteordevelopment.meteorclient.utils.misc.input.Input;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import org.lwjgl.sdl.SDLScancode;

import java.util.*;

public class Keybind implements ISerializable<Keybind>, ICopyable<Keybind> {
    public enum Modifier {
        SHIFT(InputConstants.MOD_SHIFT),
        CONTROL(InputConstants.MOD_CONTROL),
        ALT(InputConstants.MOD_ALT),
        SUPER(InputConstants.MOD_SUPER),
        CAPS_LOCK(InputConstants.MOD_CAPS_LOCK),
        NUM_LOCK(InputConstants.MOD_NUM_LOCK),
        ;

        private static final Modifier[] VALUES = values();

        public final int mask;

        Modifier(int mask) {
            this.mask = mask;
        }

        public boolean isKeyPressed() {
            return switch (this) {
                case CONTROL -> Input.isKeyPressed(InputConstants.KEY_LCONTROL) || Input.isKeyPressed(InputConstants.KEY_RCONTROL);
                case SUPER -> Input.isKeyPressed(InputConstants.KEY_LGUI) || Input.isKeyPressed(InputConstants.KEY_RGUI);
                case ALT -> Input.isKeyPressed(InputConstants.KEY_LALT) || Input.isKeyPressed(InputConstants.KEY_RALT);
                case SHIFT -> Input.isKeyPressed(InputConstants.KEY_LSHIFT) || Input.isKeyPressed(InputConstants.KEY_RSHIFT);
                case CAPS_LOCK -> Input.isKeyPressed(InputConstants.KEY_CAPSLOCK);
                case NUM_LOCK -> Input.isKeyPressed(InputConstants.KEY_NUMLOCK);
            };
        }

        private static EnumSet<Modifier> fromRawValue(int modifiers) {
            var result = EnumSet.noneOf(Modifier.class);
            for (var mod : VALUES) {
                if ((mod.mask & modifiers) != 0) result.add(mod);
            }
            return result;
        }
    }

    public InputConstants.Key key;
    private final EnumSet<Modifier> modifiers = EnumSet.noneOf(Modifier.class);

    private Keybind(InputConstants.Key key, Collection<Modifier> modifiers) {
        this.key = key;
        this.modifiers.addAll(modifiers);
    }

    public static Keybind none() {
        return new Keybind(InputConstants.UNKNOWN, Set.of());
    }

    public static Keybind fromKey(InputConstants.Key key) {
        return new Keybind(key, Set.of());
    }

    public static Keybind fromKey(int key) {
        return fromKey(keyboard(key));
    }

    public static Keybind fromKeys(InputConstants.Key key, Collection<Modifier> modifiers) {
        return new Keybind(key, modifiers);
    }

    public static Keybind fromKeys(InputConstants.Key key, Modifier... modifiers) {
        return fromKeys(key, Arrays.asList(modifiers));
    }

    public static Keybind fromKeys(int key, int modifiers) {
        return fromKeys(keyboard(key), Modifier.fromRawValue(modifiers));
    }

    public static Keybind fromButton(int button) {
        return fromKey(mouse(button));
    }

    public boolean isSet() {
        return !key.equals(InputConstants.UNKNOWN);
    }

    public boolean isKey() {
        return key.getType() != InputConstants.Type.MOUSE;
    }

    public boolean hasMods() {
        return !modifiers.isEmpty();
    }

    public int getValue() {
        return key.getValue();
    }

    public void set(InputConstants.Key key, Collection<Modifier> modifiers) {
        this.key = key;
        this.modifiers.clear();
        this.modifiers.addAll(modifiers);
    }

    public void set(InputConstants.Key key, Modifier... modifiers) {
        set(key, Arrays.asList(modifiers));
    }

    public void set(boolean isKey, int value, int modifiers) {
        set(isKey ? keyboard(value) : mouse(value), isKey ? Modifier.fromRawValue(modifiers) : Set.of());
    }

    @Override
    public Keybind set(Keybind value) {
        set(value.key, value.modifiers);

        return this;
    }

    public void reset() {
        set(InputConstants.UNKNOWN, Set.of());
    }

    public boolean canBindTo(InputConstants.Key key, Collection<Modifier> modifiers) {
        if (key.getType() != InputConstants.Type.MOUSE) {
            if (!modifiers.isEmpty() && isKeyMod(key)) return false;
            return !key.equals(InputConstants.UNKNOWN) && !key.equals(keyboard(InputConstants.KEY_ESCAPE));
        }

        return !key.equals(mouse(InputConstants.MOUSE_BUTTON_LEFT)) && !key.equals(mouse(InputConstants.MOUSE_BUTTON_RIGHT));
    }

    public boolean canBindTo(boolean isKey, int value, int modifiers) {
        return canBindTo(isKey ? keyboard(value) : mouse(value), isKey ? Modifier.fromRawValue(modifiers) : Set.of());
    }

    public boolean matches(InputConstants.Key key, Set<Modifier> modifiers) {
        if (!isSet() || !this.key.equals(key)) return false;
        // Modifiers held for other reasons (sneaking, sprinting, or the bound key being a modifier
        // itself, which sets its own bit on press) must not stop a bind without modifiers from
        // matching. Binds that do have modifiers take precedence, see Modules#onAction.
        return !hasMods() || this.modifiers.equals(modifiers);
    }

    public boolean matches(boolean isKey, int value, int modifiers) {
        return matches(isKey ? keyboard(value) : mouse(value), isKey ? Modifier.fromRawValue(modifiers) : Set.of());
    }

    public boolean matches(KeyEvent input) {
        return matches(InputConstants.getKey(input), Modifier.fromRawValue(input.modifiers()));
    }

    public boolean matches(MouseButtonInfo input) {
        return matches(mouse(input.button()), Set.of());
    }

    public boolean isPressed() {
        if (key.getType() == InputConstants.Type.MOUSE) return Input.isButtonPressed(key.getValue());

        return modifiersPressed() && Input.isKeyPressed(key.getValue());
    }

    private boolean modifiersPressed() {
        if (!hasMods()) return true;

        for (Modifier modifier : modifiers) {
            if (!modifier.isKeyPressed()) return false;
        }

        return true;
    }

    private boolean isKeyMod(InputConstants.Key key) {
        return key.getValue() >= InputConstants.KEY_LALT && key.getValue() <= InputConstants.KEY_RGUI;
    }

    @Override
    public Keybind copy() {
        return new Keybind(key, modifiers);
    }

    @Override
    public String toString() {
        if (!isSet()) return "None";
        if (key.getType() == InputConstants.Type.MOUSE) return key.getDisplayName().getString();
        if (modifiers.isEmpty()) return key.getDisplayName().getString();

        StringBuilder label = new StringBuilder();
        if (modifiers.contains(Modifier.CONTROL)) label.append("Ctrl + ");
        if (modifiers.contains(Modifier.SUPER)) label.append("Cmd + ");
        if (modifiers.contains(Modifier.ALT)) label.append("Alt + ");
        if (modifiers.contains(Modifier.SHIFT)) label.append("Shift + ");
        if (modifiers.contains(Modifier.CAPS_LOCK)) label.append("Caps Lock + ");
        if (modifiers.contains(Modifier.NUM_LOCK)) label.append("Num Lock + ");
        label.append(key.getDisplayName().getString());

        return label.toString();
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        Keybind keybind = (Keybind) o;
        return key.equals(keybind.key) && modifiers.equals(keybind.modifiers);
    }

    @Override
    public int hashCode() {
        return Objects.hash(key, modifiers);
    }

    // Serialization

    @Override
    public CompoundTag toTag() {
        CompoundTag tag = new CompoundTag();

        tag.putString("key", key.getName());

        // Keep the modern modifier names separate so the legacy "modifiers" integer
        // remains readable by 1.21.11 and older clients.
        ListTag modifierNamesTag = new ListTag();
        for (Modifier modifier : modifiers) {
            modifierNamesTag.add(StringTag.valueOf(modifier.name()));
        }
        tag.put("modifierNames", modifierNamesTag);

        // Write the legacy GLFW fields as well as the current key name.
        boolean isKeyboard = isKey();
        tag.putBoolean("isKey", isKeyboard);
        tag.putInt("value", isKeyboard
            ? LegacyInputMappings.toGlfwKey(key.getValue())
            : LegacyInputMappings.toGlfwMouseButton(key.getValue()));
        tag.putInt("modifiers", toGlfwModifierMask());

        return tag;
    }

    @Override
    public Keybind fromTag(CompoundTag tag) {
        if (tag.contains("key")) {
            // Current format: key name + modifier enum names.
            try {
                key = InputConstants.getKey(tag.getStringOr("key", ""));
            } catch (IllegalArgumentException e) {
                key = InputConstants.UNKNOWN;
            }

            modifiers.clear();
            if (tag.get("modifiers") instanceof ListTag modifiersTag) {
                // Original 26.3 format.
                readModifierNames(modifiersTag);
            } else if (tag.get("modifierNames") instanceof ListTag modifierNamesTag) {
                // Bidirectional migration format.
                readModifierNames(modifierNamesTag);
            } else {
                // Legacy format: modifier bitmask stored as an integer.
                modifiers.addAll(fromGlfwModifierMask(tag.getIntOr("modifiers", 0)));
            }
        } else {
            // Legacy format: raw GLFW keycodes, mouse buttons and modifier bitmask.
            Optional<Boolean> isKeyOpt = tag.getBoolean("isKey");
            Optional<Integer> valueOpt = tag.getInt("value");

            if (isKeyOpt.isEmpty() || valueOpt.isEmpty() || (!isKeyOpt.get() && valueOpt.get() == 0)) {
                reset();
            } else {
                boolean isKeyboard = isKeyOpt.get();
                int glfwKeyOrButton = valueOpt.get();
                int sdlKeyOrButton = isKeyboard
                    ? LegacyInputMappings.toSdlKey(glfwKeyOrButton)
                    : LegacyInputMappings.toSdlMouseButton(glfwKeyOrButton);

                InputConstants.Key currentKey = isKeyboard
                    ? (sdlKeyOrButton == InputConstants.UNKNOWN.getValue() ? InputConstants.UNKNOWN : keyboard(sdlKeyOrButton))
                    : mouse(sdlKeyOrButton);

                int glfwModifierMask = tag.getIntOr("modifiers", 0);
                set(currentKey, isKeyboard ? fromGlfwModifierMask(glfwModifierMask) : Set.of());
            }
        }

        return this;
    }

    private void readModifierNames(ListTag modifierNamesTag) {
        for (int i = 0; i < modifierNamesTag.size(); i++) {
            try {
                modifiers.add(Modifier.valueOf(modifierNamesTag.getStringOr(i, "")));
            } catch (IllegalArgumentException _) {
                // Ignore modifier names introduced by newer versions.
            }
        }
    }

    private static EnumSet<Modifier> fromGlfwModifierMask(int glfwModifierMask) {
        EnumSet<Modifier> modifiers = EnumSet.noneOf(Modifier.class);
        if ((glfwModifierMask & 0x01) != 0) modifiers.add(Modifier.SHIFT);
        if ((glfwModifierMask & 0x02) != 0) modifiers.add(Modifier.CONTROL);
        if ((glfwModifierMask & 0x04) != 0) modifiers.add(Modifier.ALT);
        if ((glfwModifierMask & 0x08) != 0) modifiers.add(Modifier.SUPER);
        if ((glfwModifierMask & 0x10) != 0) modifiers.add(Modifier.CAPS_LOCK);
        if ((glfwModifierMask & 0x20) != 0) modifiers.add(Modifier.NUM_LOCK);
        return modifiers;
    }

    private int toGlfwModifierMask() {
        int glfwModifierMask = 0;
        if (modifiers.contains(Modifier.SHIFT)) glfwModifierMask |= 0x01;
        if (modifiers.contains(Modifier.CONTROL)) glfwModifierMask |= 0x02;
        if (modifiers.contains(Modifier.ALT)) glfwModifierMask |= 0x04;
        if (modifiers.contains(Modifier.SUPER)) glfwModifierMask |= 0x08;
        if (modifiers.contains(Modifier.CAPS_LOCK)) glfwModifierMask |= 0x10;
        if (modifiers.contains(Modifier.NUM_LOCK)) glfwModifierMask |= 0x20;
        return glfwModifierMask;
    }

    private static InputConstants.Key keyboard(int key) {
        return InputConstants.Type.KEYBOARD.getOrCreate(key);
    }

    private static InputConstants.Key mouse(int button) {
        return InputConstants.Type.MOUSE.getOrCreate(button);
    }

    private static class LegacyInputMappings {
        private static final Int2IntMap GLFW_TO_SDL_KEYS = new Int2IntOpenHashMap();

        static {
            GLFW_TO_SDL_KEYS.defaultReturnValue(InputConstants.UNKNOWN.getValue());

            GLFW_TO_SDL_KEYS.put(32, InputConstants.KEY_SPACE);
            GLFW_TO_SDL_KEYS.put(39, InputConstants.KEY_APOSTROPHE);
            GLFW_TO_SDL_KEYS.put(44, InputConstants.KEY_COMMA);
            GLFW_TO_SDL_KEYS.put(45, InputConstants.KEY_MINUS);
            GLFW_TO_SDL_KEYS.put(46, InputConstants.KEY_PERIOD);
            GLFW_TO_SDL_KEYS.put(47, InputConstants.KEY_SLASH);
            GLFW_TO_SDL_KEYS.put(48, InputConstants.KEY_0);
            GLFW_TO_SDL_KEYS.put(49, InputConstants.KEY_1);
            GLFW_TO_SDL_KEYS.put(50, InputConstants.KEY_2);
            GLFW_TO_SDL_KEYS.put(51, InputConstants.KEY_3);
            GLFW_TO_SDL_KEYS.put(52, InputConstants.KEY_4);
            GLFW_TO_SDL_KEYS.put(53, InputConstants.KEY_5);
            GLFW_TO_SDL_KEYS.put(54, InputConstants.KEY_6);
            GLFW_TO_SDL_KEYS.put(55, InputConstants.KEY_7);
            GLFW_TO_SDL_KEYS.put(56, InputConstants.KEY_8);
            GLFW_TO_SDL_KEYS.put(57, InputConstants.KEY_9);
            GLFW_TO_SDL_KEYS.put(59, InputConstants.KEY_SEMICOLON);
            GLFW_TO_SDL_KEYS.put(61, InputConstants.KEY_EQUALS);
            GLFW_TO_SDL_KEYS.put(65, InputConstants.KEY_A);
            GLFW_TO_SDL_KEYS.put(66, InputConstants.KEY_B);
            GLFW_TO_SDL_KEYS.put(67, InputConstants.KEY_C);
            GLFW_TO_SDL_KEYS.put(68, InputConstants.KEY_D);
            GLFW_TO_SDL_KEYS.put(69, InputConstants.KEY_E);
            GLFW_TO_SDL_KEYS.put(70, InputConstants.KEY_F);
            GLFW_TO_SDL_KEYS.put(71, InputConstants.KEY_G);
            GLFW_TO_SDL_KEYS.put(72, InputConstants.KEY_H);
            GLFW_TO_SDL_KEYS.put(73, InputConstants.KEY_I);
            GLFW_TO_SDL_KEYS.put(74, InputConstants.KEY_J);
            GLFW_TO_SDL_KEYS.put(75, InputConstants.KEY_K);
            GLFW_TO_SDL_KEYS.put(76, InputConstants.KEY_L);
            GLFW_TO_SDL_KEYS.put(77, InputConstants.KEY_M);
            GLFW_TO_SDL_KEYS.put(78, InputConstants.KEY_N);
            GLFW_TO_SDL_KEYS.put(79, InputConstants.KEY_O);
            GLFW_TO_SDL_KEYS.put(80, InputConstants.KEY_P);
            GLFW_TO_SDL_KEYS.put(81, InputConstants.KEY_Q);
            GLFW_TO_SDL_KEYS.put(82, InputConstants.KEY_R);
            GLFW_TO_SDL_KEYS.put(83, InputConstants.KEY_S);
            GLFW_TO_SDL_KEYS.put(84, InputConstants.KEY_T);
            GLFW_TO_SDL_KEYS.put(85, InputConstants.KEY_U);
            GLFW_TO_SDL_KEYS.put(86, InputConstants.KEY_V);
            GLFW_TO_SDL_KEYS.put(87, InputConstants.KEY_W);
            GLFW_TO_SDL_KEYS.put(88, InputConstants.KEY_X);
            GLFW_TO_SDL_KEYS.put(89, InputConstants.KEY_Y);
            GLFW_TO_SDL_KEYS.put(90, InputConstants.KEY_Z);
            GLFW_TO_SDL_KEYS.put(91, InputConstants.KEY_LBRACKET);
            GLFW_TO_SDL_KEYS.put(92, InputConstants.KEY_BACKSLASH);
            GLFW_TO_SDL_KEYS.put(93, InputConstants.KEY_RBRACKET);
            GLFW_TO_SDL_KEYS.put(96, InputConstants.KEY_GRAVE);
            GLFW_TO_SDL_KEYS.put(161, SDLScancode.SDL_SCANCODE_NONUSBACKSLASH); // WORLD_1 -> key.keyboard.world.1
            GLFW_TO_SDL_KEYS.put(162, SDLScancode.SDL_SCANCODE_NONUSHASH);      // WORLD_2 -> key.keyboard.world.2
            GLFW_TO_SDL_KEYS.put(256, InputConstants.KEY_ESCAPE);
            GLFW_TO_SDL_KEYS.put(257, InputConstants.KEY_RETURN);
            GLFW_TO_SDL_KEYS.put(258, InputConstants.KEY_TAB);
            GLFW_TO_SDL_KEYS.put(259, InputConstants.KEY_BACKSPACE);
            GLFW_TO_SDL_KEYS.put(260, InputConstants.KEY_INSERT);
            GLFW_TO_SDL_KEYS.put(261, InputConstants.KEY_DELETE);
            GLFW_TO_SDL_KEYS.put(262, InputConstants.KEY_RIGHT);
            GLFW_TO_SDL_KEYS.put(263, InputConstants.KEY_LEFT);
            GLFW_TO_SDL_KEYS.put(264, InputConstants.KEY_DOWN);
            GLFW_TO_SDL_KEYS.put(265, InputConstants.KEY_UP);
            GLFW_TO_SDL_KEYS.put(266, InputConstants.KEY_PAGEUP);
            GLFW_TO_SDL_KEYS.put(267, InputConstants.KEY_PAGEDOWN);
            GLFW_TO_SDL_KEYS.put(268, InputConstants.KEY_HOME);
            GLFW_TO_SDL_KEYS.put(269, InputConstants.KEY_END);
            GLFW_TO_SDL_KEYS.put(280, InputConstants.KEY_CAPSLOCK);
            GLFW_TO_SDL_KEYS.put(281, InputConstants.KEY_SCROLLLOCK);
            GLFW_TO_SDL_KEYS.put(282, InputConstants.KEY_NUMLOCK);
            GLFW_TO_SDL_KEYS.put(283, InputConstants.KEY_PRINTSCREEN);
            GLFW_TO_SDL_KEYS.put(284, InputConstants.KEY_PAUSE);
            GLFW_TO_SDL_KEYS.put(290, InputConstants.KEY_F1);
            GLFW_TO_SDL_KEYS.put(291, InputConstants.KEY_F2);
            GLFW_TO_SDL_KEYS.put(292, InputConstants.KEY_F3);
            GLFW_TO_SDL_KEYS.put(293, InputConstants.KEY_F4);
            GLFW_TO_SDL_KEYS.put(294, InputConstants.KEY_F5);
            GLFW_TO_SDL_KEYS.put(295, InputConstants.KEY_F6);
            GLFW_TO_SDL_KEYS.put(296, InputConstants.KEY_F7);
            GLFW_TO_SDL_KEYS.put(297, InputConstants.KEY_F8);
            GLFW_TO_SDL_KEYS.put(298, InputConstants.KEY_F9);
            GLFW_TO_SDL_KEYS.put(299, InputConstants.KEY_F10);
            GLFW_TO_SDL_KEYS.put(300, InputConstants.KEY_F11);
            GLFW_TO_SDL_KEYS.put(301, InputConstants.KEY_F12);
            GLFW_TO_SDL_KEYS.put(302, InputConstants.KEY_F13);
            GLFW_TO_SDL_KEYS.put(303, InputConstants.KEY_F14);
            GLFW_TO_SDL_KEYS.put(304, InputConstants.KEY_F15);
            GLFW_TO_SDL_KEYS.put(305, InputConstants.KEY_F16);
            GLFW_TO_SDL_KEYS.put(306, InputConstants.KEY_F17);
            GLFW_TO_SDL_KEYS.put(307, InputConstants.KEY_F18);
            GLFW_TO_SDL_KEYS.put(308, InputConstants.KEY_F19);
            GLFW_TO_SDL_KEYS.put(309, InputConstants.KEY_F20);
            GLFW_TO_SDL_KEYS.put(310, InputConstants.KEY_F21);
            GLFW_TO_SDL_KEYS.put(311, InputConstants.KEY_F22);
            GLFW_TO_SDL_KEYS.put(312, InputConstants.KEY_F23);
            GLFW_TO_SDL_KEYS.put(313, InputConstants.KEY_F24);
            // 314 (F25): no SDL scancode
            GLFW_TO_SDL_KEYS.put(320, InputConstants.KEY_NUMPAD0);
            GLFW_TO_SDL_KEYS.put(321, InputConstants.KEY_NUMPAD1);
            GLFW_TO_SDL_KEYS.put(322, InputConstants.KEY_NUMPAD2);
            GLFW_TO_SDL_KEYS.put(323, InputConstants.KEY_NUMPAD3);
            GLFW_TO_SDL_KEYS.put(324, InputConstants.KEY_NUMPAD4);
            GLFW_TO_SDL_KEYS.put(325, InputConstants.KEY_NUMPAD5);
            GLFW_TO_SDL_KEYS.put(326, InputConstants.KEY_NUMPAD6);
            GLFW_TO_SDL_KEYS.put(327, InputConstants.KEY_NUMPAD7);
            GLFW_TO_SDL_KEYS.put(328, InputConstants.KEY_NUMPAD8);
            GLFW_TO_SDL_KEYS.put(329, InputConstants.KEY_NUMPAD9);
            GLFW_TO_SDL_KEYS.put(330, SDLScancode.SDL_SCANCODE_KP_PERIOD); // KP_DECIMAL is the numpad "." key, not 26.3's keypad.decimal (220)
            GLFW_TO_SDL_KEYS.put(331, SDLScancode.SDL_SCANCODE_KP_DIVIDE);
            GLFW_TO_SDL_KEYS.put(332, InputConstants.KEY_MULTIPLY);
            GLFW_TO_SDL_KEYS.put(333, SDLScancode.SDL_SCANCODE_KP_MINUS);
            GLFW_TO_SDL_KEYS.put(334, InputConstants.KEY_ADD);
            GLFW_TO_SDL_KEYS.put(335, InputConstants.KEY_NUMPADENTER);
            GLFW_TO_SDL_KEYS.put(336, InputConstants.KEY_NUMPADEQUALS);
            GLFW_TO_SDL_KEYS.put(340, InputConstants.KEY_LSHIFT);
            GLFW_TO_SDL_KEYS.put(341, InputConstants.KEY_LCONTROL);
            GLFW_TO_SDL_KEYS.put(342, InputConstants.KEY_LALT);
            GLFW_TO_SDL_KEYS.put(343, InputConstants.KEY_LGUI);
            GLFW_TO_SDL_KEYS.put(344, InputConstants.KEY_RSHIFT);
            GLFW_TO_SDL_KEYS.put(345, InputConstants.KEY_RCONTROL);
            GLFW_TO_SDL_KEYS.put(346, InputConstants.KEY_RALT);
            GLFW_TO_SDL_KEYS.put(347, InputConstants.KEY_RGUI);
            GLFW_TO_SDL_KEYS.put(348, SDLScancode.SDL_SCANCODE_APPLICATION); // MENU is the context-menu key, not 26.3's key.keyboard.menu (118)
        }

        private static int toSdlMouseButton(int glfwMouseButton) {
            // GLFW: left=0, right=1, middle=2. SDL: left=1, middle=2, right=3.
            return switch (glfwMouseButton) {
                case 1 -> InputConstants.MOUSE_BUTTON_RIGHT;
                case 2 -> InputConstants.MOUSE_BUTTON_MIDDLE;
                default -> glfwMouseButton + 1;
            };
        }

        private static int toGlfwMouseButton(int sdlMouseButton) {
            return switch (sdlMouseButton) {
                case InputConstants.MOUSE_BUTTON_LEFT -> 0;
                case InputConstants.MOUSE_BUTTON_RIGHT -> 1;
                case InputConstants.MOUSE_BUTTON_MIDDLE -> 2;
                // GLFW's empty-key sentinel is (isKey=false, value=0).
                default -> sdlMouseButton >= 4 && sdlMouseButton <= 16 ? sdlMouseButton - 1 : 0;
            };
        }

        private static int toSdlKey(int glfwKey) {
            return GLFW_TO_SDL_KEYS.get(glfwKey);
        }

        private static int toGlfwKey(int sdlKey) {
            return SDL_TO_GLFW_KEYS.get(sdlKey);
        }

        private static final Int2IntMap SDL_TO_GLFW_KEYS = createSdlToGlfwKeyMap();

        private static Int2IntMap createSdlToGlfwKeyMap() {
            Int2IntMap reverse = new Int2IntOpenHashMap();
            reverse.defaultReturnValue(-1); // GLFW's unknown key value.
            IntOpenHashSet ambiguous = new IntOpenHashSet();

            for (Int2IntMap.Entry entry : GLFW_TO_SDL_KEYS.int2IntEntrySet()) {
                int sdlKey = entry.getIntValue();
                if (sdlKey == InputConstants.UNKNOWN.getValue() || ambiguous.contains(sdlKey)) continue;

                if (reverse.containsKey(sdlKey)) {
                    reverse.remove(sdlKey);
                    ambiguous.add(sdlKey);
                } else {
                    reverse.put(sdlKey, entry.getIntKey());
                }
            }

            return reverse;
        }

    }
}
