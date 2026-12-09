/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.utils.player;

import meteordevelopment.meteorclient.MeteorClient;
import meteordevelopment.meteorclient.addons.AddonManager;
import meteordevelopment.meteorclient.addons.GithubRepo;
import meteordevelopment.meteorclient.addons.MeteorAddon;
import meteordevelopment.meteorclient.gui.GuiThemes;
import meteordevelopment.meteorclient.gui.screens.CommitsScreen;
import meteordevelopment.meteorclient.mixininterface.IComponent;
import meteordevelopment.meteorclient.utils.network.Http;
import meteordevelopment.meteorclient.utils.network.MeteorExecutor;
import meteordevelopment.meteorclient.utils.render.MeteorToast;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.item.Items;

import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import static meteordevelopment.meteorclient.MeteorClient.mc;

public class TitleScreenCredits {
    private static final List<Credit> credits = new ArrayList<>();
    // [Meteor-] start
    private static final int FORK_AUTHOR_COLOR = 0x89CFF0;
    private static final int DEFAULT_TOP = 3;
    private static final int DEFAULT_RIGHT_MARGIN = 3;
    // [Meteor-] end

    private TitleScreenCredits() {
    }

    private static void init() {
        // Add addons
        for (MeteorAddon addon : AddonManager.ADDONS) add(addon);

        // Sort by width (Meteor always first)
        credits.sort(Comparator.comparingInt(value -> value.addon == MeteorClient.ADDON ? Integer.MIN_VALUE : -mc.font.width(value.text)));

        // [Meteor-] start
        addForkCredit();
        // [Meteor-] end

        // Check for latest commits
        MeteorExecutor.execute(() -> {
            for (Credit credit : credits) {
                // [Meteor-] start
                if (credit.addon == null) continue;
                // [Meteor-] end
                if (credit.addon.getRepo() == null || credit.addon.getCommit() == null) continue;

                GithubRepo repo = credit.addon.getRepo();
                Http.Request request = Http.get("https://api.github.com/repos/%s/branches/%s".formatted(repo.getOwnerName(), repo.branch()));
                request.exceptionHandler(e -> MeteorClient.LOG.error("Could not fetch repository information for addon '{}'.", credit.addon.name, e));
                repo.authenticate(request);
                HttpResponse<Response> res = request.sendJsonResponse(Response.class);

                switch (res.statusCode()) {
                    case Http.UNAUTHORIZED -> {
                        String message = "Invalid authentication token for repository '%s'".formatted(repo.getOwnerName());
                        MeteorToast toast = new MeteorToast.Builder("GitHub: Unauthorized").icon(Items.BARRIER).text(message).build();
                        mc.gui.toastManager().addToast(toast);
                        MeteorClient.LOG.warn(message);
                        if (System.getenv("meteor.github.authorization") == null) {
                            MeteorClient.LOG.info("Consider setting an authorization " +
                                "token with the 'meteor.github.authorization' environment variable.");
                            MeteorClient.LOG.info("See: https://docs.github.com/en/authentication/keeping-your-account-and-data-secure/managing-your-personal-access-tokens");
                        }
                    }
                    case Http.FORBIDDEN ->
                        MeteorClient.LOG.warn("Could not fetch updates for addon '{}': Rate-limited by GitHub.", credit.addon.name);
                    case Http.NOT_FOUND ->
                        MeteorClient.LOG.warn("Could not fetch updates for addon '{}': GitHub repository '{}' not found.", credit.addon.name, repo.getOwnerName());
                    case Http.SUCCESS -> {
                        if (!credit.addon.getCommit().equals(res.body().commit.sha)) {
                            synchronized (credit.text) {
                                credit.text.append(Component.literal("*").withStyle(ChatFormatting.RED));
                                ((IComponent) ((Component) credit.text)).meteor$invalidateCache(); // ???
                            }
                        }
                    }
                }
            }
        });
    }

    private static void add(MeteorAddon addon) {
        Credit credit = new Credit(addon);

        // [Meteor-] start
        String name = addon == MeteorClient.ADDON ? "Meteor" : addon.name;
        credit.text.append(Component.literal(name).withStyle(style -> style.withColor(addon.color.getPacked())));
        // [Meteor-] end
        credit.text.append(Component.literal(" by ").withStyle(ChatFormatting.GRAY));

        for (int i = 0; i < addon.authors.length; i++) {
            if (i > 0) {
                credit.text.append(Component.literal(i == addon.authors.length - 1 ? " & " : ", ").withStyle(ChatFormatting.GRAY));
            }

            credit.text.append(Component.literal(addon.authors[i]).withStyle(ChatFormatting.WHITE));
        }

        credits.add(credit);
    }

    // [Meteor-] start
    private static void addForkCredit() {
        Credit credit = new Credit(null);

        credit.text.append(Component.literal("Meteor-").withStyle(style -> style.withColor(FORK_AUTHOR_COLOR)));
        credit.text.append(Component.literal(" by ").withStyle(ChatFormatting.GRAY));
        credit.text.append(Component.literal("j1mal").withStyle(style -> style.withColor(FORK_AUTHOR_COLOR)));
        credit.text.append(Component.literal(" & ").withStyle(ChatFormatting.GRAY));
        credit.text.append(Component.literal("Claude").withStyle(style -> style.withColor(0xD97757)));

        // Directly below the Meteor credit, which is always sorted first
        credits.add(1, credit);
    }
    // [Meteor-] end

    public static void render(GuiGraphicsExtractor graphics) {
        // [Meteor-] start
        render(graphics, DEFAULT_TOP, mc.gui.screen().width - DEFAULT_RIGHT_MARGIN);
    }

    public static void render(GuiGraphicsExtractor graphics, int top, int right) {
        // [Meteor-] end
        if (credits.isEmpty()) init();

        int y = top;
        for (Credit credit : credits) {
            synchronized (credit.text) {
                int x = right - mc.font.width(credit.text);

                graphics.text(mc.font, credit.text, x, y, -1);
            }

            y += mc.font.lineHeight + 2;
        }
    }

    public static boolean onClicked(double mouseX, double mouseY) {
        // [Meteor-] start
        return onClicked(mouseX, mouseY, DEFAULT_TOP, mc.gui.screen().width - DEFAULT_RIGHT_MARGIN);
    }

    public static boolean onClicked(double mouseX, double mouseY, int top, int right) {
        // [Meteor-] end
        int y = top;
        for (Credit credit : credits) {
            int width;
            synchronized (credit.text) {
                width = mc.font.width(credit.text);
            }

            int x = right - width;

            if (mouseX >= x && mouseX <= x + width && mouseY >= y && mouseY <= y + mc.font.lineHeight + 2) {
                // [Meteor-] start
                if (credit.addon != null && credit.addon.getRepo() != null && credit.addon.getCommit() != null) {
                // [Meteor-] end
                    mc.gui.setScreen(new CommitsScreen(GuiThemes.get(), credit.addon));
                    return true;
                }
            }

            y += mc.font.lineHeight + 2;
        }

        return false;
    }

    private static class Credit {
        public final MeteorAddon addon;
        public final MutableComponent text = Component.empty();

        public Credit(MeteorAddon addon) {
            this.addon = addon;
        }
    }

    private static class Response {
        public Commit commit;
    }

    private static class Commit {
        public String sha;
    }
}
