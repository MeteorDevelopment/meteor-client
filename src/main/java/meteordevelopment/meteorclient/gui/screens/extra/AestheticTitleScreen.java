/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.gui.screens.extra;

import meteordevelopment.meteorclient.MeteorClient;
import meteordevelopment.meteorclient.gui.GuiThemes;
import meteordevelopment.meteorclient.gui.tabs.Tabs;
import meteordevelopment.meteorclient.systems.config.Config;
import meteordevelopment.meteorclient.systems.extra.MinusAestheticsConfig;
import meteordevelopment.meteorclient.utils.PostInit;
import meteordevelopment.meteorclient.utils.player.TitleScreenCredits;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.PlayerSkinWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.gui.screens.multiplayer.SafetyScreen;
import net.minecraft.client.gui.screens.options.OptionsScreen;
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;
import net.minecraft.world.entity.player.PlayerSkin;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.function.Supplier;

import static com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT;
import static meteordevelopment.meteorclient.MeteorClient.mc;

public class AestheticTitleScreen extends Screen {
    static final int BABY_BLUE = 0xFF89CFF0;

    private static final int OVERLAY = 0xAA0B0E14;
    private static final int PANEL = 0x8010141C;
    private static final int PANEL_BORDER = 0x30FFFFFF;

    private static final int MARGIN = 6;
    private static final int TOP_BAR_HEIGHT = 20;
    private static final int TOP_BAR_MARGIN = 12;
    private static final int CREDITS_GAP = 10;
    private static final int BUTTON_WIDTH = 150;
    private static final int BUTTON_HEIGHT = 18;
    private static final int BUTTON_GAP = 3;
    private static final int BUTTON_COUNT = 2;
    private static final int DOCK_BUTTON_SIZE = 20;
    private static final int DOCK_GAP = 4;
    private static final int DOCK_HEIGHT = DOCK_BUTTON_SIZE + DOCK_GAP * 2;
    private static final int CARD_WIDTH = 68;
    private static final int CARD_HEIGHT = 96;
    private static final Identifier EMBLEM = MeteorClient.identifier("icon-minus.png");
    private static final int EMBLEM_TEXTURE_SIZE = 128;
    private static final int MAX_EMBLEM_SIZE = 64;
    private static final int EMBLEM_GAP = 8;
    private static final float DEGREES_PER_SECOND = 40;

    private final SnowField snow = new SnowField();

    private @Nullable Supplier<PlayerSkin> skin;
    private @Nullable SpinningSkin preview;

    private int emblemSize;
    private int emblemY;
    private int dockX;
    private int dockY;
    private int dockWidth;
    private long lastFrame = Util.getMillis();

    public AestheticTitleScreen() {
        super(Component.translatable("narrator.screen.title"));
    }

    /** Returns the screen that should be shown in place of the requested one. */
    public static @Nullable Screen replacementFor(@Nullable Screen screen) {
        // Screens can be set before Meteor has initialized its systems
        MinusAestheticsConfig config = MinusAestheticsConfig.get();
        if (config == null) return screen;

        boolean enabled = config.customTitleScreen.get() && !mc.isDemo();

        // Without a level, vanilla turns a null screen into a title screen
        boolean title = screen instanceof TitleScreen || screen == null && mc.level == null;

        if (enabled && title) return new AestheticTitleScreen();
        if (!enabled && screen instanceof AestheticTitleScreen) return new TitleScreen();

        return screen;
    }

    /** Swaps between the two title screens if the one being shown no longer matches the setting. */
    @PostInit
    public static void refresh() {
        if (mc == null || mc.gui == null) return;

        Screen current = mc.gui.screen();
        if (!(current instanceof TitleScreen || current instanceof AestheticTitleScreen)) return;

        if (replacementFor(current) != current) mc.gui.setScreen(new TitleScreen());
    }

    @Override
    protected void init() {
        // Looked up on every init so that switching accounts updates the face and preview
        skin = mc.getSkinManager().createLookup(mc.getGameProfile(), false);
        preview = new SpinningSkin(CARD_WIDTH - 8, CARD_HEIGHT - 12, skin);
        preview.setPosition(MARGIN + 4, height - MARGIN - CARD_HEIGHT + 6);

        initMenu();
        initDock();
        initTopBar();
    }

    private void initMenu() {
        int menuHeight = BUTTON_COUNT * BUTTON_HEIGHT + (BUTTON_COUNT - 1) * BUTTON_GAP;
        int top = TOP_BAR_MARGIN + TOP_BAR_HEIGHT + 2;
        int bottom = height - MARGIN - DOCK_HEIGHT - 4;

        emblemSize = Math.clamp(bottom - top - menuHeight - EMBLEM_GAP, 0, MAX_EMBLEM_SIZE);
        emblemY = Math.max(top, (top + bottom - emblemSize - EMBLEM_GAP - menuHeight) / 2);

        int x = (width - BUTTON_WIDTH) / 2;
        int y = emblemY + emblemSize + EMBLEM_GAP;
        int step = BUTTON_HEIGHT + BUTTON_GAP;

        addMenuButton(x, y, Component.translatable("menu.singleplayer"), this::openSingleplayer);
        restrictMultiplayer(addMenuButton(x, y + step, Component.translatable("menu.multiplayer"), this::openMultiplayer));
    }

    private void initDock() {
        GlassButton.Icon[] icons = GlassButton.Icon.values();

        dockWidth = icons.length * (DOCK_BUTTON_SIZE + DOCK_GAP) + DOCK_GAP;
        dockX = (width - dockWidth) / 2;
        dockY = height - MARGIN - DOCK_HEIGHT;

        for (int i = 0; i < icons.length; i++) {
            GlassButton.Icon icon = icons[i];

            Component label = Component.literal(switch (icon) {
                case ClickGui -> "ClickGUI";
                case Options -> "Options";
            });

            Runnable action = switch (icon) {
                case ClickGui -> this::openClickGui;
                case Options -> this::openOptions;
            };

            int x = dockX + DOCK_GAP + i * (DOCK_BUTTON_SIZE + DOCK_GAP);
            GlassButton button = addRenderableWidget(new GlassButton(x, dockY + DOCK_GAP, DOCK_BUTTON_SIZE, DOCK_BUTTON_SIZE, label, icon, action));
            button.setTooltip(Tooltip.create(label));
        }
    }

    private void initTopBar() {
        TopBarButton account = addRenderableWidget(new TopBarButton.Account(TOP_BAR_MARGIN, TOP_BAR_MARGIN, TOP_BAR_HEIGHT, mc.getUser().getName(), skin,
            () -> mc.gui.setScreen(GuiThemes.get().accountsScreen())));
        account.setTooltip(Tooltip.create(Component.literal("Accounts/Alts")));

        TopBarButton close = addRenderableWidget(new TopBarButton.Close(closeX(), TOP_BAR_MARGIN, TOP_BAR_HEIGHT, mc::stop));
        close.setTooltip(Tooltip.create(Component.literal("Quit")));
    }

    private int closeX() {
        return width - TOP_BAR_HEIGHT - TOP_BAR_MARGIN;
    }

    // Credits sit inline to the left of the close button, vertically centered on the top bar
    private int creditsTop() {
        return TOP_BAR_MARGIN + (TOP_BAR_HEIGHT - font.lineHeight) / 2;
    }

    private int creditsRight() {
        return closeX() - CREDITS_GAP;
    }

    private GlassButton addMenuButton(int x, int y, Component label, Runnable action) {
        return addRenderableWidget(new GlassButton(x, y, BUTTON_WIDTH, BUTTON_HEIGHT, label, null, action));
    }

    /** Mirrors the vanilla title screen, which disables multiplayer for restricted and banned accounts. */
    private void restrictMultiplayer(GlassButton button) {
        if (mc.allowsMultiplayer()) return;

        String reason = "title.multiplayer.disabled";
        if (mc.isNameBanned()) reason = "title.multiplayer.disabled.banned.name";
        else if (mc.multiplayerBan() != null) {
            reason = mc.multiplayerBan().expires() != null
                ? "title.multiplayer.disabled.banned.temporary"
                : "title.multiplayer.disabled.banned.permanent";
        }

        button.active = false;
        button.setTooltip(Tooltip.create(Component.translatable(reason)));
    }

    private void openSingleplayer() {
        mc.gui.setScreen(new SelectWorldScreen(this));
    }

    private void openMultiplayer() {
        mc.gui.setScreen(mc.options.skipMultiplayerWarning ? new JoinMultiplayerScreen(this) : new SafetyScreen(this));
    }

    private void openClickGui() {
        Tabs.get().getFirst().openScreen(GuiThemes.get());
    }

    private void openOptions() {
        mc.gui.setScreen(new OptionsScreen(this, mc.options));
    }

    @Override
    public void extractBackground(@NonNull GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a) {
        extractPanorama(graphics, a);
        extractBlurredBackground(graphics);
        graphics.fill(0, 0, width, height, OVERLAY);
    }

    @Override
    public void extractRenderState(@NonNull GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a) {
        long now = Util.getMillis();
        float frameSeconds = (now - lastFrame) / 1000f;
        lastFrame = now;

        snow.render(graphics, width, height, now / 1000.0);
        renderEmblem(graphics);
        renderPlayerCard(graphics, mouseX, mouseY, a, frameSeconds);
        panel(graphics, dockX, dockY, dockWidth, DOCK_HEIGHT, 9);

        super.extractRenderState(graphics, mouseX, mouseY, a);

        if (Config.get().titleScreenCredits.get()) TitleScreenCredits.render(graphics, creditsTop(), creditsRight());
    }

    private void renderEmblem(GuiGraphicsExtractor graphics) {
        // Very small windows have no room left above the menu
        if (emblemSize < 16) return;

        graphics.blit(RenderPipelines.GUI_TEXTURED, EMBLEM, width / 2 - emblemSize / 2, emblemY, 0, 0,
            emblemSize, emblemSize, EMBLEM_TEXTURE_SIZE, EMBLEM_TEXTURE_SIZE, EMBLEM_TEXTURE_SIZE, EMBLEM_TEXTURE_SIZE);
    }

    private void renderPlayerCard(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a, float frameSeconds) {
        if (preview == null) return;

        panel(graphics, MARGIN, height - MARGIN - CARD_HEIGHT, CARD_WIDTH, CARD_HEIGHT, 8);
        preview.spin(frameSeconds * DEGREES_PER_SECOND);
        preview.extractRenderState(graphics, mouseX, mouseY, a);
    }

    private static void panel(GuiGraphicsExtractor graphics, float x, float y, float width, float height, float radius) {
        GlassShapes.roundedRect(graphics, x, y, width, height, radius, PANEL);
        GlassShapes.roundedBorder(graphics, x, y, width, height, radius, 0.5f, PANEL_BORDER);
    }

    @Override
    public boolean mouseClicked(@NonNull MouseButtonEvent event, boolean doubleClick) {
        if (Config.get().titleScreenCredits.get() && event.button() == MOUSE_BUTTON_LEFT) {
            if (TitleScreenCredits.onClicked(event.x(), event.y(), creditsTop(), creditsRight())) return true;
        }

        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return false;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** The vanilla skin preview, rotated continuously instead of only by dragging. */
    private static class SpinningSkin extends PlayerSkinWidget {
        // The vanilla widget turns this many degrees per dragged GUI unit
        private static final float DEGREES_PER_DRAG_UNIT = 2.5f;

        SpinningSkin(int width, int height, Supplier<PlayerSkin> skin) {
            super(width, height, mc.getEntityModels(), skin);
        }

        void spin(float degrees) {
            onDrag(new MouseButtonEvent(0, 0, new MouseButtonInfo(MOUSE_BUTTON_LEFT, 0)), degrees / DEGREES_PER_DRAG_UNIT, 0);
        }
    }
}
