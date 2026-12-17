/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.gui.widgets.input;

import it.unimi.dsi.fastutil.doubles.DoubleArrayList;
import it.unimi.dsi.fastutil.doubles.DoubleList;
import meteordevelopment.meteorclient.gui.GuiKeyEvents;
import meteordevelopment.meteorclient.gui.renderer.GuiRenderer;
import meteordevelopment.meteorclient.gui.utils.Cell;
import meteordevelopment.meteorclient.gui.utils.CharFilter;
import meteordevelopment.meteorclient.gui.widgets.WWidget;
import meteordevelopment.meteorclient.gui.widgets.containers.WContainer;
import meteordevelopment.meteorclient.utils.misc.input.Input;
import meteordevelopment.meteorclient.utils.render.color.Color;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.util.Mth;
import org.apache.commons.lang3.SystemUtils;

import java.lang.reflect.InvocationTargetException;
import java.util.List;

import static com.mojang.blaze3d.platform.InputConstants.*;
import static meteordevelopment.meteorclient.MeteorClient.mc;

public abstract class WTextBox extends WWidget {
    private static final Renderer DEFAULT_RENDERER = (renderer, x, y, text, color) -> renderer.text(text, x, y, color, false);

    public Runnable action;
    public Runnable actionOnUnfocused;

    protected String text;
    protected String placeholder;
    protected CharFilter filter;

    protected final Renderer renderer;

    protected DoubleList textWidths = new DoubleArrayList();

    protected int cursor;
    protected double textStart;

    protected boolean selecting, doubleClick;
    protected int selectionStart, selectionEnd;
    private int preSelectionCursor;

    private List<String> completions;
    private int completionsStart;
    private WContainer completionsW;

    public WTextBox(String text, CharFilter filter, Class<? extends Renderer> renderer) {
        this(text, null, filter, renderer);
    }

    public WTextBox(String text, String placeholder, CharFilter filter, Class<? extends Renderer> renderer) {
        this.text = text;
        this.placeholder = placeholder;
        this.filter = filter;

        try {
            this.renderer = renderer != null ? renderer.getDeclaredConstructor().newInstance() : DEFAULT_RENDERER;
        } catch (InstantiationException | IllegalAccessException | InvocationTargetException |
                 NoSuchMethodException e) {
            throw new RuntimeException(e);
        }
    }

    protected abstract WContainer createCompletionsRootWidget();

    protected abstract <T extends WWidget & ICompletionItem> T createCompletionsValueWidth(String completion, boolean selected);

    @Override
    protected void onCalculateSize() {
        double pad = pad();
        double s = theme.textHeight();

        width = pad + s + pad;
        height = pad + s + pad;

        calculateTextWidths();

        if (completionsW != null) completionsW.calculateSize();
    }

    @Override
    public void calculateWidgetPositions() {
        super.calculateWidgetPositions();

        if (completionsW != null) {
            completionsW.x = x;
            completionsW.y = y + height;
            completionsW.calculateWidgetPositions();
        }
    }

    @Override
    public void move(double deltaX, double deltaY) {
        super.move(deltaX, deltaY);
        if (completionsW != null) completionsW.move(deltaX, deltaY);
    }

    protected double maxTextWidth() {
        return width - pad() * 2;
    }

    @Override
    public boolean onMouseClicked(MouseButtonEvent click, boolean doubled) {
        if (mouseOver) {
            if (click.button() == MOUSE_BUTTON_RIGHT) {
                if (!text.isEmpty()) {
                    text = "";
                    cursor = 0;
                    selectionStart = 0;
                    selectionEnd = 0;

                    runAction();
                }
            } else if (click.button() == MOUSE_BUTTON_LEFT) {
                selecting = true;

                double overflowWidth = getOverflowWidthForRender();
                double relativeMouseX = click.x() - x + overflowWidth;
                double pad = pad();

                double smallestDifference = Double.MAX_VALUE;

                cursor = text.length();

                for (int i = 0; i < textWidths.size(); i++) {
                    double difference = Math.abs(textWidths.getDouble(i) + pad - relativeMouseX);

                    if (difference < smallestDifference) {
                        smallestDifference = difference;
                        cursor = i;
                    }
                }

                if (doubled && cursor == preSelectionCursor) {
                    doubleClick = true;
                    resetSelection();

                    selectionStart = (cursor - countToNextSpace(true));
                    selectionEnd = cursor = (cursor + countToNextSpace(false));

                    return true;
                }

                preSelectionCursor = cursor;
                resetSelection();
                cursorChanged();
            }

            setFocused(true);
            return true;
        }

        if (focused) setFocused(false);

        return false;
    }

    @Override
    public void onMouseMoved(double mouseX, double mouseY, double lastMouseX, double lastMouseY) {
        if (!selecting) return;

        double overflowWidth = getOverflowWidthForRender();
        double relativeMouseX = mouseX - x + overflowWidth;
        double pad = pad();

        double smallestDifference = Double.MAX_VALUE;

        int best = 0;
        for (int i = 0; i < textWidths.size(); i++) {
            double difference = Math.abs(textWidths.getDouble(i) + pad - relativeMouseX);

            if (difference < smallestDifference) {
                best = i;
                smallestDifference = difference;
                if (!doubleClick) {
                    if (i < preSelectionCursor) {
                        selectionStart = i;
                        cursor = i;
                    } else if (i > preSelectionCursor) {
                        selectionEnd = i;
                        cursor = i;
                    } else {
                        cursor = preSelectionCursor;
                        resetSelection();
                    }
                }
            }
        }

        // double click selection will select by whole words
        if (doubleClick) {
            if (best < selectionStart) {
                selectionStart = best - countToNextSpace(true, best);
                cursor = selectionStart;
            } else if (best > selectionEnd) {
                selectionEnd = best + countToNextSpace(false, best);
                cursor = selectionEnd;
            } else {
                if (cursor == selectionStart) {
                    int nextRight = countToNextSpace(false);
                    if (best > cursor + nextRight) {
                        selectionStart = cursor = cursor + nextRight + 1;
                        if (selectionStart <= preSelectionCursor && selectionStart + countToNextSpace(false) >= preSelectionCursor) {
                            cursor = selectionEnd;
                        }
                    }
                } else if (cursor == selectionEnd) {
                    int nextLeft = countToNextSpace(true);
                    if (best < cursor - nextLeft) {
                        selectionEnd = cursor = cursor - nextLeft - 1;
                    }
                }
            }
        }
    }

    @Override
    public boolean onMouseReleased(MouseButtonEvent click) {
        selecting = false;
        doubleClick = false;

        if (selectionStart < preSelectionCursor && preSelectionCursor == selectionEnd) {
            cursor = selectionStart;
        } else if (selectionEnd > preSelectionCursor && preSelectionCursor == selectionStart) {
            cursor = selectionEnd;
        }

        return false;
    }

    @Override
    public boolean onKeyPressed(KeyEvent input) {
        if (!focused) return false;

        boolean ctrl = SystemUtils.IS_OS_MAC
            ? Input.modsMatch(input.modifiers(), MOD_SUPER)
            : Input.modsMatch(input.modifiers(), MOD_CONTROL);

        boolean ctrlShift = SystemUtils.IS_OS_MAC
            ? Input.modsMatch(input.modifiers(), MOD_SUPER, MOD_SHIFT)
            : Input.modsMatch(input.modifiers(), MOD_CONTROL, MOD_SHIFT);

        if (ctrl && input.key() == KEY_C) {
            if (cursor != selectionStart || cursor != selectionEnd) {
                mc.keyboardHandler.setClipboard(text.substring(selectionStart, selectionEnd));
            }
            return true;
        } else if (ctrl && input.key() == KEY_X) {
            if (cursor != selectionStart || cursor != selectionEnd) {
                mc.keyboardHandler.setClipboard(text.substring(selectionStart, selectionEnd));
                clearSelection();
            }

            return true;
        } else if (ctrl && input.key() == KEY_A) {
            cursor = text.length();
            selectionStart = 0;
            selectionEnd = cursor;
        } else if (ctrlShift && input.key() == KEY_A) {
            resetSelection();
        } else if (input.key() == KEY_RETURN || input.key() == KEY_NUMPADENTER) {
            setFocused(false);

            if (actionOnUnfocused != null) actionOnUnfocused.run();
            return true;
        } else if (input.key() == KEY_TAB && completionsW != null) {
            String completion = ((ICompletionItem) completionsW.cells.get(getSelectedCompletion()).widget()).getCompletion();

            StringBuilder sb = new StringBuilder(text.length() + completion.length() + 1);
            String a = text.substring(0, cursor);
            sb.append(a);

            for (int i = 0; i < completion.length() - 1; i++) {
                if (a.endsWith(completion.substring(0, completion.length() - i - 1))) {
                    completion = completion.substring(completion.length() - i - 1);
                    break;
                }
            }

            sb.append(completion);
            if (completion.endsWith("(")) sb.append(')');

            sb.append(text, cursor, text.length());

            text = sb.toString();
            cursor += completion.length();
            resetSelection();
            runAction();

            return true;
        }

        return onKeyRepeated(input);
    }

    @Override
    public boolean onKeyRepeated(KeyEvent input) {
        if (!focused) return false;

        boolean ctrl = SystemUtils.IS_OS_MAC
            ? Input.modsMatch(input.modifiers(), MOD_SUPER)
            : Input.modsMatch(input.modifiers(), MOD_CONTROL);

        boolean shift = Input.modsMatch(input.modifiers(), MOD_SHIFT);

        // modifier for jumping to the start/end of the text box, and the one for jumping by word
        int lineMod = SystemUtils.IS_OS_WINDOWS ? MOD_ALT : SystemUtils.IS_OS_MAC ? MOD_SUPER : MOD_CONTROL;
        int wordMod = SystemUtils.IS_OS_WINDOWS ? MOD_CONTROL : MOD_ALT;

        boolean line = Input.modsMatch(input.modifiers(), lineMod);
        boolean word = Input.modsMatch(input.modifiers(), wordMod);
        boolean ctrlShift = Input.modsMatch(input.modifiers(), lineMod, MOD_SHIFT);
        boolean altShift = Input.modsMatch(input.modifiers(), wordMod, MOD_SHIFT);
        boolean noMods = Input.modsMatch(input.modifiers());

        if (ctrl && input.key() == KEY_V) {
            boolean hasSelection = selectionStart != selectionEnd;
            int start = hasSelection ? Math.min(selectionStart, selectionEnd) : cursor;
            int end = hasSelection ? Math.max(selectionStart, selectionEnd) : cursor;

            String newText = text.substring(0, start) + text.substring(end);
            String previousText = text;
            int previousCursor = cursor;

            cursor = start;

            String clipboard = mc.keyboardHandler.getClipboard();

            StringBuilder sb = new StringBuilder(newText.length() + clipboard.length());
            sb.append(newText);

            boolean insertedAny = false;
            for (int i = 0; i < clipboard.length(); i++) {
                char c = clipboard.charAt(i);
                if (filter.filter(sb.toString(), c)) {
                    sb.insert(cursor, c);
                    cursor++;
                    insertedAny = true;
                }
            }

            if (insertedAny) {
                String pastedText = sb.toString();
                if (!filter.isValidPaste(pastedText)) {
                    cursor = previousCursor;
                    return true;
                }

                text = pastedText;
                resetSelection();

                if (!text.equals(previousText)) runAction();
                else cursorChanged();
            } else {
                cursor = previousCursor;
            }

            return true;
        } else if (input.key() == KEY_BACKSPACE) {
            if (cursor > 0 && cursor == selectionStart && cursor == selectionEnd) {
                String preText = text;

                int count = line
                    ? cursor
                    : word
                      ? countToNextSpace(true)
                      : 1;

                text = text.substring(0, cursor - count) + text.substring(cursor);
                cursor -= count;
                resetSelection();

                if (!text.equals(preText)) runAction();
            } else if (cursor != selectionStart || cursor != selectionEnd) {
                clearSelection();
            }

            return true;
        } else if (input.key() == KEY_DELETE) {
            if (cursor == selectionStart && cursor == selectionEnd) {
                if (cursor < text.length()) {
                    String preText = text;

                    int count = line
                        ? text.length() - cursor
                        : word
                          ? countToNextSpace(false)
                          : 1;

                    text = text.substring(0, cursor) + text.substring(cursor + count);

                    if (!text.equals(preText)) runAction();
                }
            } else {
                clearSelection();
            }
            return true;
        } else if (input.key() == KEY_LEFT) {
            if (cursor > 0) {
                // sets the cursor to just after the next leftmost space
                if (word) {
                    cursor -= countToNextSpace(true);
                    resetSelection();
                }
                // sets the cursor to the beginning of the text box
                else if (line) {
                    cursor = 0;
                    resetSelection();
                }
                // sets the selection to just after the next leftmost space
                else if (altShift) {
                    if (cursor == selectionEnd && cursor != selectionStart) {
                        cursor -= countToNextSpace(true);
                        if (cursor >= selectionStart) selectionEnd = cursor;
                        else {
                            selectionEnd = selectionStart;
                            selectionStart = cursor;
                        }
                    } else {
                        cursor -= countToNextSpace(true);
                        selectionStart = cursor;
                    }
                }
                // sets the selection to the beginning of the text box
                else if (ctrlShift) {
                    if (cursor == selectionEnd && cursor != selectionStart) {
                        selectionEnd = selectionStart;
                    }
                    selectionStart = 0;

                    cursor = 0;
                }
                // moves the selection one character to the left
                else if (shift) {
                    if (cursor == selectionEnd && cursor != selectionStart) {
                        selectionEnd = cursor - 1;
                    } else {
                        selectionStart = cursor - 1;
                    }

                    cursor--;
                }
                // moves the cursor one character to the left
                else {
                    if (cursor == selectionEnd && cursor != selectionStart) {
                        cursor = selectionStart;
                    } else if (!(cursor == selectionStart && cursor != selectionEnd)) {
                        cursor--;
                    }

                    resetSelection();
                }

                cursorChanged();
            } else if (selectionStart != selectionEnd && selectionStart == 0 && noMods) {
                cursor = 0;
                resetSelection();
                cursorChanged();
            }

            return true;
        } else if (input.key() == KEY_RIGHT) {
            if (cursor < text.length()) {
                // sets the cursor to just before the next rightmost space
                if (word) {
                    cursor += countToNextSpace(false);
                    resetSelection();
                }
                // sets the cursor to the end of the text box
                else if (line) {
                    cursor = text.length();
                    resetSelection();
                }
                // sets the selection to just before the next rightmost space
                else if (altShift) {
                    if (cursor == selectionStart && cursor != selectionEnd) {
                        cursor += countToNextSpace(false);
                        if (cursor <= selectionEnd) selectionStart = cursor;
                        else {
                            selectionStart = selectionEnd;
                            selectionEnd = cursor;
                        }
                    } else {
                        cursor += countToNextSpace(false);
                        selectionEnd = cursor;
                    }
                }
                // sets the selection to the end of the text box
                else if (ctrlShift) {
                    if (cursor == selectionStart && cursor != selectionEnd) {
                        selectionStart = selectionEnd;
                    }
                    cursor = text.length();
                    selectionEnd = cursor;
                }
                // moves the selection one character to the right
                else if (shift) {
                    if (cursor == selectionStart && cursor != selectionEnd) {
                        selectionStart = cursor + 1;
                    } else {
                        selectionEnd = cursor + 1;
                    }

                    cursor++;
                }
                // moves the cursor one character to the right
                else {
                    if (cursor == selectionStart && cursor != selectionEnd) {
                        cursor = selectionEnd;
                    } else if (!(cursor == selectionEnd && cursor != selectionStart)) {
                        cursor++;
                    }

                    resetSelection();
                }

                cursorChanged();
            } else if (selectionStart != selectionEnd && selectionEnd == text.length() && noMods) {
                cursor = text.length();
                resetSelection();
                cursorChanged();
            }

            return true;
        } else if (input.key() == KEY_DOWN && completionsW != null) {
            int currentI = getSelectedCompletion();

            if (currentI == Math.min(5, completions.size() - 1)) {
                if (completionsStart + 6 < completions.size()) {
                    completionsStart++;
                    createCompletions(completionsStart + currentI);
                }
            } else {
                ((ICompletionItem) completionsW.cells.get(currentI).widget()).setSelected(false);
                ((ICompletionItem) completionsW.cells.get(currentI + 1).widget()).setSelected(true);
            }

            return true;
        } else if (input.key() == KEY_UP && completionsW != null) {
            int currentI = getSelectedCompletion();

            if (currentI == 0) {
                if (completionsStart > 0) {
                    completionsStart--;
                    createCompletions(completionsStart + currentI);
                }
            } else {
                ((ICompletionItem) completionsW.cells.get(currentI).widget()).setSelected(false);
                ((ICompletionItem) completionsW.cells.get(currentI - 1).widget()).setSelected(true);
            }

            return true;
        }

        return false;
    }

    private int getSelectedCompletion() {
        for (int i = 0; i < completionsW.cells.size(); i++) {
            ICompletionItem item = (ICompletionItem) completionsW.cells.get(i).widget();
            if (!item.isSelected()) continue;

            return i;
        }

        return -1;
    }

    @Override
    public boolean onCharTyped(CharacterEvent input) {
        if (!focused) return false;

        boolean hasSelection = selectionStart != selectionEnd;
        int start = hasSelection ? Math.min(selectionStart, selectionEnd) : cursor;
        int end = hasSelection ? Math.max(selectionStart, selectionEnd) : cursor;

        String newText = text.substring(0, start) + text.substring(end);

        int previousCursor = cursor;
        cursor = start;
        if (!filter.filter(newText, input.codepoint())) {
            cursor = previousCursor;
            return false;
        }

        String inserted = input.codepointAsString();

        text = newText.substring(0, start)
            + inserted
            + newText.substring(start);

        cursor = start + inserted.length();

        resetSelection();
        runAction();

        return true;
    }

    @Override
    public boolean render(GuiRenderer renderer, double mouseX, double mouseY, double delta) {
        if (isFocused()) GuiKeyEvents.canUseKeys = false;

        if (completionsW != null && focused) {
            renderer.absolutePost(() -> {
                renderer.beginRender();
                completionsW.render(renderer, mouseX, mouseY, delta);
                renderer.endRender();
            });
        }

        return super.render(renderer, mouseX, mouseY, delta);
    }

    static String insertAtCursor(String text, int cursor, char c) {
        cursor = Math.clamp(cursor, 0, text.length());
        return text.substring(0, cursor) + c + text.substring(cursor);
    }

    private void clearSelection() {
        if (selectionStart == selectionEnd) return;

        String preText = text;

        text = text.substring(0, selectionStart) + text.substring(selectionEnd);

        cursor = selectionStart;
        selectionEnd = cursor;

        if (!text.equals(preText)) runAction();
    }

    private void resetSelection() {
        selectionStart = cursor;
        selectionEnd = cursor;
    }

    private int countToNextSpace(boolean toLeft) {
        return countToNextSpace(toLeft, cursor);
    }

    private int countToNextSpace(boolean toLeft, int startPos) {
        int count = 0;
        boolean hadNonSpace = false;

        for (int i = startPos; toLeft ? i >= 0 : i < text.length(); i += toLeft ? -1 : 1) {
            int j = i;
            if (toLeft) j--;

            if (j >= text.length()) continue;
            if (j < 0) break;

            if (hadNonSpace && Character.isWhitespace(text.charAt(j))) break;
            else if (!Character.isWhitespace(text.charAt(j))) hadNonSpace = true;

            count++;
        }

        return count;
    }

    private void calculateTextWidths() {
        textWidths.clear();

        for (int i = 0; i <= text.length(); i++) {
            textWidths.add(theme.textWidth(text, i, false));
        }
    }

    private void runAction() {
        calculateTextWidths();
        cursorChanged();

        if (action != null) action.run();
    }

    private double textWidth() {
        return textWidths.isEmpty() ? 0 : textWidths.getDouble(textWidths.size() - 1);
    }

    private void cursorChanged() {
        double cursor = getCursorTextWidth(-2);
        if (cursor < textStart) {
            textStart -= textStart - cursor;
        }

        cursor = getCursorTextWidth(2);
        if (cursor > textStart + maxTextWidth()) {
            textStart += cursor - (textStart + maxTextWidth());
        }

        textStart = Mth.clamp(textStart, 0, Math.max(textWidth() - maxTextWidth(), 0));

        onCursorChanged();

        // Completions
        completions = renderer.getCompletions(text, this.cursor);
        completionsStart = 0;
        completionsW = null;
        if (completions != null && !completions.isEmpty()) createCompletions(0);
    }

    protected void onCursorChanged() {
    }

    private void createCompletions(int selected) {
        completionsW = createCompletionsRootWidget();
        completionsW.theme = theme;

        int max = Math.min(completions.size(), completionsStart + 6);
        for (int i = completionsStart; i < max; i++) {
            WWidget widget = createCompletionsValueWidth(completions.get(i), i == selected);
            widget.theme = theme;

            Cell<?> cell = completionsW.add(widget).expandX().padHorizontal(4);
            if (i == max - 1) cell.padBottom(4);
        }

        completionsW.calculateSize();
        completionsW.x = Math.clamp(x - pad() * 2 + getTextWidth(cursor) - getOverflowWidthForRender(), x, x + width - completionsW.width);
        completionsW.y = y + height;
        completionsW.calculateWidgetPositions();
    }

    protected double getTextWidth(int pos) {
        if (textWidths.isEmpty()) return 0;

        if (pos < 0) pos = 0;
        else if (pos >= textWidths.size()) pos = textWidths.size() - 1;

        return textWidths.getDouble(pos);
    }

    protected double getCursorTextWidth(int offset) {
        return getTextWidth(cursor + offset);
    }

    protected double getOverflowWidthForRender() {
        return textStart;
    }

    public String get() {
        return text;
    }

    public void set(String text) {
        this.text = text;

        cursor = Mth.clamp(cursor, 0, text.length());
        selectionStart = cursor;
        selectionEnd = cursor;

        calculateTextWidths();
        cursorChanged();
    }

    @Override
    public void setFocused(boolean focused) {
        if (this.focused && !focused && actionOnUnfocused != null) actionOnUnfocused.run();

        boolean wasJustFocused = focused && !this.focused;

        this.focused = focused;

        resetSelection();

        if (wasJustFocused) onCursorChanged();
    }

    public void setCursorMax() {
        cursor = text.length();
    }

    public interface Renderer {
        void render(GuiRenderer renderer, double x, double y, String text, Color color);

        default List<String> getCompletions(String text, int position) {
            return null;
        }
    }

    public interface ICompletionItem {
        boolean isSelected();

        void setSelected(boolean selected);

        String getCompletion();
    }
}
