package com.example.melonfarm;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.RenderTickCounter;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.ItemEnchantmentsComponent;
import net.minecraft.enchantment.Enchantments;
import net.minecraft.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class FarmHud {

    // Colors are ARGB (the leading FF is opacity).
    private static final int WHITE = 0xFFFFFFFF;
    private static final int GRAY = 0xFFAAAAAA;
    private static final int GREEN = 0xFF55FF55;
    private static final int LIME = 0xFFA4E05A;
    private static final int GOLD = 0xFFFFAA00;
    private static final int YELLOW = 0xFFFFFF55;
    private static final int RED = 0xFFFF5555;
    private static final int AQUA = 0xFF55FFFF;
    private static final int PANEL = 0x90000000;

    private record Line(String text, int color) {}

    public static void render(DrawContext ctx, RenderTickCounter tickCounter) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null || client.options.hudHidden) return;
        if (MelonFarmClient.config == null || !MelonFarmClient.config.hudVisible) return;
        FarmConfig.ServerData d = MelonFarmClient.data();
        if (d == null) return;

        renderGoalBars(ctx, client, d);
        renderPanel(ctx, client, d);
    }

    // ------------------------------------------------------------------ panel

    private static void renderPanel(DrawContext ctx, MinecraftClient client, FarmConfig.ServerData d) {
        boolean compact = MelonFarmClient.config.compact;
        List<Line> lines = new ArrayList<>();

        double slicesPerMelon = d.lifetimeMelons >= 5 ? (double) d.lifetimeSlices / d.lifetimeMelons : 5.0;

        lines.add(new Line("Melon Farm", GOLD));

        if (!MelonFarmClient.hasArea()) {
            lines.add(new Line("No farm area set", RED));
            lines.add(new Line("Press J to set the corners", GRAY));
        } else {
            lines.add(MelonFarmClient.inArea ? new Line("At farm", GREEN) : new Line("Away from farm", GRAY));

            // Ready melons
            if (MelonFarmClient.scanReady) {
                long readySlices = Math.round(MelonFarmClient.readyMelons * slicesPerMelon);
                lines.add(new Line("Ready: " + n(MelonFarmClient.readyMelons) + " melons (~"
                        + MelonFarmClient.formatMoney(MelonFarmClient.slicesToBronze(readySlices)) + ")", LIME));
                if (!compact && !MelonFarmClient.layerMelons.isEmpty() && MelonFarmClient.layerMelons.size() <= 8) {
                    StringBuilder sb = new StringBuilder();
                    int i = 1;
                    for (Map.Entry<Integer, Integer> e : MelonFarmClient.layerMelons.entrySet()) {
                        if (sb.length() > 0) sb.append("  ");
                        sb.append("L").append(i++).append(": ").append(n(e.getValue()));
                    }
                    lines.add(new Line(sb.toString(), GRAY));
                }
                int missing = d.bestStemCount - MelonFarmClient.stemCount;
                if (missing > 0) lines.add(new Line("Missing stems: " + n(missing), YELLOW));
            } else {
                lines.add(new Line("Scanning farm...", GRAY));
            }
        }

        // Session
        lines.add(new Line("", WHITE));
        if (MelonFarmClient.sessionStart == 0) {
            lines.add(new Line("Session: break a melon to start", GRAY));
        } else {
            long ms = System.currentTimeMillis() - MelonFarmClient.sessionStart;
            double minutes = Math.max(ms / 60000.0, 0.5); // avoid silly numbers in the first seconds
            double melonsPerMin = MelonFarmClient.sessionMelons / minutes;
            double slicesPerMin = MelonFarmClient.sessionSlices / minutes;
            long bronzePerHour = MelonFarmClient.slicesToBronze(Math.round(slicesPerMin * 60));

            lines.add(new Line("Session " + duration(ms / 1000), AQUA));
            lines.add(new Line("Melons: " + n(MelonFarmClient.sessionMelons)
                    + "  (" + dec(melonsPerMin) + "/min, " + n(Math.round(melonsPerMin * 60)) + "/hr)", WHITE));
            if (!compact) {
                lines.add(new Line("Slices: " + n(MelonFarmClient.sessionSlices)
                        + "  (" + dec(slicesPerMin) + "/min, " + n(Math.round(slicesPerMin * 60)) + "/hr)", WHITE));
            }
            lines.add(new Line("Earning: " + MelonFarmClient.formatMoney(bronzePerHour) + " /hr", GOLD));
        }

        // Today
        lines.add(new Line("", WHITE));
        long todayBronze = MelonFarmClient.slicesToBronze(d.todaySlices);
        lines.add(new Line("Today: " + MelonFarmClient.formatMoney(todayBronze)
                + "  (" + n(d.todayMelons) + " melons)", AQUA));

        // Next silver / gold, based on today's total
        double slicesPerMinNow = 0;
        if (MelonFarmClient.sessionStart != 0) {
            double minutes = Math.max((System.currentTimeMillis() - MelonFarmClient.sessionStart) / 60000.0, 0.5);
            slicesPerMinNow = MelonFarmClient.sessionSlices / minutes;
        }
        lines.add(nextCoinLine("Next Silver", todayBronze, 64, slicesPerMelon, slicesPerMinNow));
        if (!compact) lines.add(nextCoinLine("Next Gold", todayBronze, 4096, slicesPerMelon, slicesPerMinNow));

        if (!compact) {
            lines.add(new Line("Carrying: " + n(MelonFarmClient.slicesInInventory) + " slices = "
                    + MelonFarmClient.formatMoney(MelonFarmClient.slicesToBronze(MelonFarmClient.slicesInInventory)), GRAY));
            lines.add(new Line(dec(slicesPerMelon) + " slices per melon"
                    + (d.lifetimeMelons >= 5 ? "" : " (estimate)"), GRAY));
        }

        // Tool
        lines.add(new Line("", WHITE));
        addToolLines(lines, client.player.getMainHandStack());

        if (MelonFarmClient.inventoryFull) {
            boolean flash = (System.currentTimeMillis() / 500) % 2 == 0;
            lines.add(new Line("! INVENTORY FULL !", flash ? RED : YELLOW));
        }

        drawPanel(ctx, client.textRenderer, lines);
    }

    private static Line nextCoinLine(String label, long bronze, long coinSize, double slicesPerMelon, double slicesPerMin) {
        long needBronze = coinSize - (bronze % coinSize);
        long needSlices = MelonFarmClient.bronzeToSlices(needBronze);
        long needMelons = (long) Math.ceil(needSlices / slicesPerMelon);
        String eta = slicesPerMin > 0.1 ? ", ~" + duration((long) (needSlices / slicesPerMin * 60)) : "";
        return new Line(label + ": " + n(needMelons) + " melons" + eta, WHITE);
    }

    private static void addToolLines(List<Line> lines, ItemStack stack) {
        if (stack.isEmpty()) {
            lines.add(new Line("Tool: empty hand", GRAY));
            return;
        }
        lines.add(new Line("Tool: " + stack.getName().getString(), WHITE));

        int fortune = 0, efficiency = 0;
        ItemEnchantmentsComponent ench = stack.getOrDefault(DataComponentTypes.ENCHANTMENTS, ItemEnchantmentsComponent.DEFAULT);
        for (var e : ench.getEnchantmentEntries()) {
            if (e.getKey().matchesKey(Enchantments.FORTUNE)) fortune = e.getIntValue();
            if (e.getKey().matchesKey(Enchantments.EFFICIENCY)) efficiency = e.getIntValue();
        }
        lines.add(new Line("Efficiency: " + (efficiency > 0 ? roman(efficiency) : "none")
                + "   Fortune: " + (fortune > 0 ? roman(fortune) : "none"),
                fortune > 0 ? GREEN : GRAY));

        if (stack.isDamageable()) {
            int max = stack.getMaxDamage();
            int left = max - stack.getDamage();
            double pct = (double) left / max;
            int color = pct < 0.1 ? RED : pct < 0.25 ? YELLOW : GRAY;
            lines.add(new Line("Durability: " + n(left) + " / " + n(max) + (pct < 0.1 ? "  REPAIR SOON" : ""), color));
        }
    }

    private static void drawPanel(DrawContext ctx, TextRenderer tr, List<Line> lines) {
        int lineH = 10;
        int pad = 4;
        int width = 0;
        for (Line l : lines) width = Math.max(width, tr.getWidth(l.text()));
        int panelW = width + pad * 2;
        int panelH = lines.size() * lineH + pad * 2 - 2;

        int screenW = ctx.getScaledWindowWidth();
        int screenH = ctx.getScaledWindowHeight();
        int x = MelonFarmClient.config.hudOnLeft ? 4 : screenW - panelW - 4;
        int y = Math.max(4, (screenH - panelH) / 2);

        ctx.fill(x, y, x + panelW, y + panelH, PANEL);
        int ty = y + pad;
        for (Line l : lines) {
            if (!l.text().isEmpty()) ctx.drawTextWithShadow(tr, l.text(), x + pad, ty, l.color());
            ty += lineH;
        }
    }

    // ------------------------------------------------------------- goal bars

    private static void renderGoalBars(DrawContext ctx, MinecraftClient client, FarmConfig.ServerData d) {
        int y = switch (MelonFarmClient.config.goalBarPosition) {
            case 1 -> 32;
            case 2 -> 60;
            default -> 3;
        };
        if (d.moneyGoal != null) {
            long have = MelonFarmClient.slicesToBronze(d.moneyGoal.progress);
            long target = Math.max(1, d.moneyGoal.target);
            double frac = Math.min(1.0, (double) have / target);
            String title = d.moneyGoal.completed
                    ? "Money goal complete: " + MelonFarmClient.formatMoney(target) + "!"
                    : "Money goal: " + MelonFarmClient.formatMoney(Math.min(have, target)) + " / "
                      + MelonFarmClient.formatMoney(target) + "  (" + (int) (frac * 100) + "%)" + moneyEta(have, target);
            drawBar(ctx, client.textRenderer, y, title, frac, d.moneyGoal.completed, 0xFF7CD33A, 0xFF3E8A1A);
            y += 20;
        }
        if (d.timeGoal != null) {
            long targetTicks = Math.max(1, d.timeGoal.target * 60 * 20);
            double frac = Math.min(1.0, (double) d.timeGoal.progress / targetTicks);
            long secsDone = d.timeGoal.progress / 20;
            String title = d.timeGoal.completed
                    ? "Time goal complete: " + d.timeGoal.target + " min!"
                    : "Time goal: " + duration(secsDone) + " / " + duration(d.timeGoal.target * 60)
                      + "  (" + (int) (frac * 100) + "%)";
            drawBar(ctx, client.textRenderer, y, title, frac, d.timeGoal.completed, 0xFF55C8FF, 0xFF1F6FA8);
        }
    }

    private static String moneyEta(long have, long target) {
        if (MelonFarmClient.sessionStart == 0) return "";
        double minutes = Math.max((System.currentTimeMillis() - MelonFarmClient.sessionStart) / 60000.0, 0.5);
        double slicesPerMin = MelonFarmClient.sessionSlices / minutes;
        if (slicesPerMin < 0.1) return "";
        long needSlices = MelonFarmClient.bronzeToSlices(target - have);
        return "  ~" + duration((long) (needSlices / slicesPerMin * 60)) + " left";
    }

    /** Boss-bar style: title above a 182px bar, centered at the top. */
    private static void drawBar(DrawContext ctx, TextRenderer tr, int y, String title, double frac,
                                boolean done, int topColor, int bottomColor) {
        int w = 182, h = 5;
        int cx = ctx.getScaledWindowWidth() / 2;
        int x = cx - w / 2;
        ctx.drawCenteredTextWithShadow(tr, title, cx, y, done ? GOLD : WHITE);
        int by = y + 10;
        ctx.fill(x - 1, by - 1, x + w + 1, by + h + 1, 0xFF000000);
        ctx.fill(x, by, x + w, by + h, 0xFF3A3A3A);
        int filled = (int) Math.round(w * frac);
        if (done) {
            ctx.fillGradient(x, by, x + w, by + h, 0xFFFFD84A, 0xFFC08A00);
        } else if (filled > 0) {
            ctx.fillGradient(x, by, x + filled, by + h, topColor, bottomColor);
        }
    }

    // ---------------------------------------------------------------- format

    private static String n(long v) { return String.format("%,d", v); }

    private static String dec(double v) { return String.format("%.1f", v); }

    static String duration(long seconds) {
        if (seconds < 0) seconds = 0;
        long h = seconds / 3600, m = (seconds % 3600) / 60, s = seconds % 60;
        if (h > 0) return h + "h " + m + "m";
        if (m > 0) return m + "m " + s + "s";
        return s + "s";
    }

    private static String roman(int v) {
        String[] r = {"", "I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X"};
        return v >= 0 && v < r.length ? r[v] : String.valueOf(v);
    }
}
