/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.gui.widgets.pressable;

import meteordevelopment.meteorclient.gui.renderer.packer.GuiTexture;
import net.minecraft.client.input.MouseButtonEvent;

/** A button that needs two clicks: the first shows the confirm text, the second runs the action. */
public abstract class WConfirmedButton extends WButton {

    protected boolean pressedOnce = false;
    protected String confirmText;

    public WConfirmedButton(String text, String confirmText, GuiTexture texture) {
        super(text, texture);
        this.confirmText = confirmText;
    }

    @Override
    protected void onCalculateSize() {
        super.onCalculateSize();

        // Fit both labels, so asking for confirmation never moves buttons under the mouse
        if (text != null) width = pad() * 2 + Math.max(theme.textWidth(text), theme.textWidth(confirmText));
    }

    @Override
    public boolean onMouseClicked(MouseButtonEvent click, boolean doubled) {
        boolean handled = super.onMouseClicked(click, doubled);
        if (!handled) setPressedOnce(false); // clicked somewhere else
        return handled;
    }

    @Override
    public boolean onMouseReleased(MouseButtonEvent click) {
        boolean firstClick = pressed && !pressedOnce;
        boolean secondClick = pressed && pressedOnce;

        if (secondClick) super.onMouseReleased(click); // runs the action
        setPressedOnce(firstClick); // only a first click leaves the button asking to confirm

        pressed = false;
        return false;
    }

    private void setPressedOnce(boolean pressedOnce) {
        this.pressedOnce = pressedOnce;

        // The button keeps its size, only the width of the label to center changes
        if (text != null) textWidth = theme.textWidth(getText());
    }

    @Override
    public String getText() {
        return pressedOnce ? confirmText : text;
    }

    public void set(String text, String confirmText) {
        if (!java.util.Objects.equals(confirmText, this.confirmText)) invalidate();

        super.set(text);
        this.confirmText = confirmText;
    }
}
