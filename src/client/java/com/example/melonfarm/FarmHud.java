package com.example.melonfarm;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.RenderTickCounter;
import net.minecraft.item.ItemStack;
import net.minecraft.text.MutableText;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class FarmHud {

    // Text colors (RGB, used inside Text styles)
    private static final int T_WHITE = 0xFFFFFF;
    private static final int T_GRAY = 0xA8A8A8;
    private static final int T_DARK = 0x707070;
    private static final int T_GREEN = 0x6EE06E;
    private static final int T_LIME = 0xA4E05A;
    private static final int T_GOLD = 0xFFAA00;
    private static final int T_AQUA = 0x6ED8F0;
    private static final int T_YELLOW = 0xFFE066;

    // Drawing colors (ARGB, the leading byte is opacity)
    private static final int WHITE = 0xFFFFFFFF;

    private enum Kind { TEXT, SEPARATOR, LAYERS }

    private record Line(Kind kind, Text text) {
        static Line text(Text t) { return new Line(Kind.TEXT, t); }
        static Line sep() { return new Line(Kind.SEPARATOR, Text.empty()); }
        static Line layers() { return new Line(Kind.LAYERS, Text.empty()); }
    }

    public static void render(DrawContext ctx, RenderTickCounter tickCounter) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null || client.options.hudHidden) return;
        if (MelonFarmClient.config == null || !MelonFarmClient.config.hudVisible) return;
        FarmConfig.ServerData d = MelonFarmClient.data();
        if (d == null) return;

        renderGoalBars(ctx, client, d);
        renderPanel(ctx, client, d);
    }

    private static MutableText t(String s, int color) { return Text.literal(s).withColor(color); }

    // ------------------------------------------------------------------ panel

    private static void renderPanel(DrawContext ctx, MinecraftClient client, FarmConfig.ServerData d) {
        boolean compact = MelonFarmClient.config.compact;
        List<Line> lines = new ArrayList<>();
        double slicesPerMelon = MelonFarmClient.slicesPerMelon();

        // Header
        MutableText header = Text.empty().append(MelonFarmClient.icon(MelonFarmClient.MELON_ICON)).append(t(" Melon Farm", T_GOLD));
        if (MelonFarmClient.hasArea()) {
            header.append(MelonFarmClient.inArea ? t("  ● at farm", T_GREEN) : t("  ○ away", T_DARK));
        }
        lines.add(Line.text(header));
        lines.add(Line.sep());

        // Farm
        if (!MelonFarmClient.hasArea()) {
            lines.add(Line.text(t("No farm area set", 0xFF7070)));
            lines.add(Line.text(t("Press J to set the corners", T_GRAY)));
        } else if (!MelonFarmClient.scanReady) {
            lines.add(Line.text(t("Scanning farm...", T_GRAY)));
        } else {
            long readySlices = Math.round(MelonFarmClient.readyMelons * slicesPerMelon);
            lines.add(Line.text(t("Ready ", T_GRAY).append(t(n(MelonFarmClient.readyMelons), T_LIME))
                    .append(t("  ≈ ", T_DARK)).append(MelonFarmClient.moneyText(MelonFarmClient.slicesToBronze(readySlices)))));
            if (!compact && !MelonFarmClient.layerMelons.isEmpty() && MelonFarmClient.layerMelons.size() <= 16) {
                lines.add(Line.layers());
            }
            int missing = d.bestStemCount - MelonFarmClient.stemCount;
            if (missing > 0) lines.add(Line.text(t("Missing stems ", T_GRAY).append(t(n(missing), T_YELLOW))));
        }
        lines.add(Line.sep());

        // Session
        double slicesPerMin = 0;
        if (MelonFarmClient.sessionStart == 0) {
            lines.add(Line.text(t("Break a melon to start a session", T_DARK)));
        } else {
            long ms = System.currentTimeMillis() - MelonFarmClient.sessionStart;
            boolean ready = MelonFarmClient.ratesReady();
            double minutes = MelonFarmClient.sessionMinutes();
            double melonsPerMin = MelonFarmClient.sessionMelons / minutes;
            if (ready) slicesPerMin = MelonFarmClient.sessionSlices / minutes;

            lines.add(Line.text(t("Session ", T_AQUA).append(t(duration(ms / 1000), T_WHITE))));
            MutableText melons = t("Melons ", T_GRAY).append(t(n(MelonFarmClient.sessionMelons), T_WHITE));
            if (ready) melons.append(t("  " + dec(melonsPerMin) + "/min", T_DARK));
            lines.add(Line.text(melons));
            if (!compact) {
                MutableText slices = t("Slices ", T_GRAY).append(t(n(MelonFarmClient.sessionSlices), T_WHITE));
                if (ready) slices.append(t("  " + dec(slicesPerMin) + "/min", T_DARK));
                lines.add(Line.text(slices));
            }
            if (ready) {
                long bronzePerMin = MelonFarmClient.slicesToBronze(Math.round(slicesPerMin));
                lines.add(Line.text(t("Earning ", T_GRAY).append(MelonFarmClient.moneyText(bronzePerMin)).append(t(" /min", T_DARK))));
            } else {
                long left = Math.max(0, (MelonFarmClient.RATE_WARMUP_MS - ms + 999) / 1000);
                String dots = ".".repeat((int) ((System.currentTimeMillis() / 400) % 4));
                lines.add(Line.text(t("Gathering data" + dots, T_DARK).append(t("  averages in " + left + "s", T_GRAY))));
            }
        }
        lines.add(Line.sep());

        // Today + next coins
        long todayBronze = MelonFarmClient.slicesToBronze(d.todaySlices);
        lines.add(Line.text(t("Today ", T_AQUA).append(MelonFarmClient.moneyText(todayBronze))
                .append(t("  " + n(d.todayMelons) + " melons", T_DARK))));
        lines.add(Line.text(nextCoin(MelonFarmClient.SILVER_ICON, MelonFarmClient.SILVER_COLOR, todayBronze, 64, slicesPerMelon, slicesPerMin)));
        if (!compact) {
            lines.add(Line.text(nextCoin(MelonFarmClient.GOLD_ICON, MelonFarmClient.GOLD_COLOR, todayBronze, 4096, slicesPerMelon, slicesPerMin)));
            lines.add(Line.text(t("Carrying ", T_GRAY).append(t(n(MelonFarmClient.slicesInInventory) + " slices  ", T_WHITE))
                    .append(MelonFarmClient.moneyText(MelonFarmClient.slicesToBronze(MelonFarmClient.slicesInInventory)))));
        }
        lines.add(Line.sep());

        // Tool
        ItemStack tool = client.player.getMainHandStack();
        lines.add(Line.text(t("Tool ", T_GRAY).append(tool.isEmpty() ? t("empty hand", T_DARK)
                : tool.getName().copy().withColor(T_WHITE))
                .append(compact ? Text.empty() : t("  " + dec(slicesPerMelon) + " slices/melon"
                        + (MelonFarmClient.slicesPerMelonMeasured() ? "" : "*"), T_DARK))));

        drawPanel(ctx, client, lines, d);
    }

    private static Text nextCoin(char coinIcon, int coinColor, long bronze, long coinSize, double slicesPerMelon, double slicesPerMin) {
        long needBronze = coinSize - (bronze % coinSize);
        long needSlices = MelonFarmClient.bronzeToSlices(needBronze);
        long needMelons = (long) Math.ceil(needSlices / slicesPerMelon);
        MutableText line = t("Next ", coinColor).append(MelonFarmClient.icon(coinIcon))
                .append(t("  " + n(needMelons) + " melons", T_WHITE));
        if (slicesPerMin > 0.1) line.append(t("  ~" + duration((long) (needSlices / slicesPerMin * 60)), T_DARK));
        return line;
    }

    // ------------------------------------------------------------ drawing

    private static final int LINE_H = 10;
    private static final int SEP_H = 5;
    private static final int BAR_W = 6, BAR_GAP = 2, BAR_H = 8;

    private static int layersWidth(TextRenderer tr) {
        int count = MelonFarmClient.layerMelons.size();
        return tr.getWidth("Layers ") + count * (BAR_W + BAR_GAP);
    }

    private static void drawPanel(DrawContext ctx, MinecraftClient client, List<Line> lines, FarmConfig.ServerData d) {
        TextRenderer tr = client.textRenderer;
        int w = 0, h = 0;
        for (Line l : lines) {
            switch (l.kind()) {
                case TEXT -> { w = Math.max(w, tr.getWidth(l.text())); h += LINE_H; }
                case SEPARATOR -> h += SEP_H;
                case LAYERS -> { w = Math.max(w, layersWidth(tr)); h += LINE_H; }
            }
        }
        h -= 1;

        int screenW = ctx.getScaledWindowWidth();
        int screenH = ctx.getScaledWindowHeight();
        int x = MelonFarmClient.config.hudOnLeft ? 8 : screenW - w - 8;
        int y = Math.max(8, (screenH - h) / 2);

        drawTooltipBox(ctx, x, y, w, h);

        int ty = y;
        for (Line l : lines) {
            switch (l.kind()) {
                case TEXT -> {
                    ctx.drawTextWithShadow(tr, l.text(), x, ty, WHITE);
                    ty += LINE_H;
                }
                case SEPARATOR -> {
                    ctx.fill(x, ty + 1, x + w, ty + 2, 0x30FFFFFF);
                    ty += SEP_H;
                }
                case LAYERS -> {
                    drawLayerBars(ctx, client, tr, x, ty, d);
                    ty += LINE_H;
                }
            }
        }
    }

    /** Vanilla-style tooltip background: dark purple-black with a purple gradient frame. */
    private static void drawTooltipBox(DrawContext ctx, int x, int y, int w, int h) {
        int bg = 0xF0100010;
        int borderTop = 0x505000FF;
        int borderBottom = 0x5028007F;
        int x1 = x - 3, y1 = y - 3, x2 = x + w + 3, y2 = y + h + 3;

        ctx.fill(x1, y1 - 1, x2, y1, bg);       // top edge
        ctx.fill(x1, y2, x2, y2 + 1, bg);       // bottom edge
        ctx.fill(x1, y1, x2, y2, bg);           // body
        ctx.fill(x1 - 1, y1, x1, y2, bg);       // left edge
        ctx.fill(x2, y1, x2 + 1, y2, bg);       // right edge

        ctx.fillGradient(x1, y1 + 1, x1 + 1, y2 - 1, borderTop, borderBottom); // left frame
        ctx.fillGradient(x2 - 1, y1 + 1, x2, y2 - 1, borderTop, borderBottom); // right frame
        ctx.fill(x1, y1, x2, y1 + 1, borderTop);                               // top frame
        ctx.fill(x1, y2 - 1, x2, y2, borderBottom);                            // bottom frame
    }

    /** One small bar per layer, filled by how ready that layer is. Your current layer gets a white outline. */
    private static void drawLayerBars(DrawContext ctx, MinecraftClient client, TextRenderer tr, int x, int y, FarmConfig.ServerData d) {
        ctx.drawTextWithShadow(tr, t("Layers ", T_GRAY), x, y, WHITE);
        int bx = x + tr.getWidth("Layers ");
        int by = y;

        int playerY = client.player.getBlockPos().getY();
        Integer currentLayer = null;
        int bestDist = 3;
        for (Integer ly : MelonFarmClient.layerMelons.keySet()) {
            int dist = Math.abs(ly - playerY);
            if (dist < bestDist) { bestDist = dist; currentLayer = ly; }
        }

        for (Map.Entry<Integer, Integer> e : MelonFarmClient.layerMelons.entrySet()) {
            int max = Math.max(1, d.layerMax.getOrDefault(String.valueOf(e.getKey()), e.getValue()));
            double pct = Math.min(1.0, (double) e.getValue() / max);
            int color = pct >= 0.9 ? 0xFF6EE06E : pct >= 0.5 ? 0xFFFFE066 : 0xFFFF6E6E;

            if (e.getKey().equals(currentLayer)) {
                ctx.fill(bx - 1, by - 1, bx + BAR_W + 1, by + BAR_H + 1, 0xFFFFFFFF);
            }
            ctx.fill(bx, by, bx + BAR_W, by + BAR_H, 0xFF2A2A2A);
            int fillH = (int) Math.round(BAR_H * pct);
            if (fillH > 0) ctx.fill(bx, by + BAR_H - fillH, bx + BAR_W, by + BAR_H, color);
            bx += BAR_W + BAR_GAP;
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
            Text title = d.moneyGoal.completed
                    ? t("Money goal complete: ", T_GOLD).append(MelonFarmClient.moneyText(target))
                    : t("Money goal  ", T_WHITE).append(MelonFarmClient.moneyText(Math.min(have, target)))
                      .append(t(" / ", T_GRAY)).append(MelonFarmClient.moneyText(target))
                      .append(t("  " + (int) (frac * 100) + "%" + moneyEta(have, target), T_GRAY));
            drawBar(ctx, client.textRenderer, y, title, frac, d.moneyGoal.completed, 0xFF7CD33A, 0xFF3E8A1A);
            y += 20;
        }
        if (d.timeGoal != null) {
            long targetTicks = Math.max(1, d.timeGoal.target * 60 * 20);
            double frac = Math.min(1.0, (double) d.timeGoal.progress / targetTicks);
            long secsDone = d.timeGoal.progress / 20;
            Text title = d.timeGoal.completed
                    ? t("Time goal complete: " + d.timeGoal.target + " min", T_GOLD)
                    : t("Time goal  ", T_WHITE).append(t(duration(secsDone) + " / " + duration(d.timeGoal.target * 60), T_WHITE))
                      .append(t("  " + (int) (frac * 100) + "%", T_GRAY));
            drawBar(ctx, client.textRenderer, y, title, frac, d.timeGoal.completed, 0xFF55C8FF, 0xFF1F6FA8);
        }
    }

    private static String moneyEta(long have, long target) {
        if (!MelonFarmClient.ratesReady()) return "";
        double slicesPerMin = MelonFarmClient.sessionSlices / MelonFarmClient.sessionMinutes();
        if (slicesPerMin < 0.1) return "";
        long needSlices = MelonFarmClient.bronzeToSlices(target - have);
        return "  ~" + duration((long) (needSlices / slicesPerMin * 60)) + " left";
    }

    /** Boss-bar style: title above a 182px bar, centered at the top. */
    private static void drawBar(DrawContext ctx, TextRenderer tr, int y, Text title, double frac,
                                boolean done, int topColor, int bottomColor) {
        int w = 182, h = 5;
        int cx = ctx.getScaledWindowWidth() / 2;
        int x = cx - w / 2;
        ctx.drawCenteredTextWithShadow(tr, title, cx, y, WHITE);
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
}
