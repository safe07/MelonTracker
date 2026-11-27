package com.example.melonfarm;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;

/** Opened with J. Set the farm corners, goals, and HUD options. */
public class FarmSettingsScreen extends Screen {

    private static final int WHITE = 0xFFFFFFFF;
    private static final int GRAY = 0xFFAAAAAA;
    private static final int GOLD = 0xFFFFAA00;
    private static final int GREEN = 0xFF55FF55;

    private TextFieldWidget goldField, silverField, bronzeField, minutesField, priceField;
    private String status = "";
    private int left, right, top;

    public FarmSettingsScreen() {
        super(Text.literal("Melon Farm Settings"));
    }

    @Override
    protected void init() {
        FarmConfig.ServerData d = MelonFarmClient.data();
        FarmConfig cfg = MelonFarmClient.config;
        int cx = width / 2;
        left = cx - 160;
        right = cx + 10;
        top = 30;
        int row = 22;

        // ---------------- left column: farm area + HUD ----------------
        int y = top + 12;
        addDrawableChild(ButtonWidget.builder(Text.literal("Set Corner 1 (where I stand)"),
                b -> status = MelonFarmClient.setCorner(1)).dimensions(left, y, 150, 20).build());
        y += row;
        addDrawableChild(ButtonWidget.builder(Text.literal("Set Corner 2 (where I stand)"),
                b -> status = MelonFarmClient.setCorner(2)).dimensions(left, y, 150, 20).build());
        y += row;
        addDrawableChild(ButtonWidget.builder(Text.literal("Clear farm area"),
                b -> { MelonFarmClient.clearArea(); status = "Farm area cleared"; }).dimensions(left, y, 150, 20).build());
        y = top + 104;

        addDrawableChild(ButtonWidget.builder(hudLabel(), b -> {
            cfg.hudVisible = !cfg.hudVisible;
            b.setMessage(hudLabel());
        }).dimensions(left, y, 150, 20).build());
        y += row;
        addDrawableChild(ButtonWidget.builder(sideLabel(), b -> {
            cfg.hudOnLeft = !cfg.hudOnLeft;
            b.setMessage(sideLabel());
        }).dimensions(left, y, 150, 20).build());
        y += row;
        addDrawableChild(ButtonWidget.builder(compactLabel(), b -> {
            cfg.compact = !cfg.compact;
            b.setMessage(compactLabel());
        }).dimensions(left, y, 150, 20).build());
        y += row;
        addDrawableChild(ButtonWidget.builder(barLabel(), b -> {
            cfg.goalBarPosition = (cfg.goalBarPosition + 1) % 3;
            b.setMessage(barLabel());
        }).dimensions(left, y, 150, 20).build());
        y += row;
        addDrawableChild(ButtonWidget.builder(soundLabel(), b -> {
            cfg.soundsEnabled = !cfg.soundsEnabled;
            b.setMessage(soundLabel());
        }).dimensions(left, y, 150, 20).build());

        // ---------------- right column: goals + price ----------------
        y = top + 12;
        goldField = numberField(right + 14, y, 28, "0");
        silverField = numberField(right + 62, y, 28, "1");
        bronzeField = numberField(right + 110, y, 28, "0");
        y += row;
        addDrawableChild(ButtonWidget.builder(Text.literal("Start money goal"), b -> {
            long target = num(goldField) * 4096 + num(silverField) * 64 + num(bronzeField);
            if (target <= 0) { status = "Enter an amount first"; return; }
            FarmConfig.Goal g = new FarmConfig.Goal();
            g.target = target;
            d.moneyGoal = g;
            MelonFarmClient.config.save();
            status = "Money goal set: " + MelonFarmClient.formatMoney(target);
        }).dimensions(right, y, 150, 20).build());
        y += row + 14;

        minutesField = numberField(right + 60, y, 40, "60");
        y += row;
        addDrawableChild(ButtonWidget.builder(Text.literal("Start time goal"), b -> {
            long mins = num(minutesField);
            if (mins <= 0) { status = "Enter minutes first"; return; }
            FarmConfig.Goal g = new FarmConfig.Goal();
            g.target = mins;
            d.timeGoal = g;
            MelonFarmClient.config.save();
            status = "Time goal set: " + mins + " minutes at the farm";
        }).dimensions(right, y, 150, 20).build());
        y += row;
        addDrawableChild(ButtonWidget.builder(Text.literal("Clear goals"), b -> {
            d.moneyGoal = null;
            d.timeGoal = null;
            MelonFarmClient.config.save();
            status = "Goals cleared";
        }).dimensions(right, y, 150, 20).build());
        y += row;

        priceField = numberField(right + 120, y, 30, String.valueOf(d.bronzePer64Slices));
        y += row;
        addDrawableChild(ButtonWidget.builder(Text.literal("Reset today"), b -> {
            d.todayMelons = 0;
            d.todaySlices = 0;
            MelonFarmClient.config.save();
            status = "Today's stats reset";
        }).dimensions(right, y, 73, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Reset session"), b -> {
            MelonFarmClient.resetSession();
            status = "Session reset";
        }).dimensions(right + 77, y, 73, 20).build());

        addDrawableChild(ButtonWidget.builder(Text.literal("Done"), b -> close())
                .dimensions(cx - 50, height - 26, 100, 20).build());
    }

    private TextFieldWidget numberField(int x, int y, int w, String value) {
        TextFieldWidget f = new TextFieldWidget(textRenderer, x, y, w, 18, Text.empty());
        f.setMaxLength(6);
        f.setText(value);
        f.setTextPredicate(s -> s.matches("\\d{0,6}"));
        addDrawableChild(f);
        return f;
    }

    private static long num(TextFieldWidget f) {
        String s = f.getText();
        return s.isEmpty() ? 0 : Long.parseLong(s);
    }

    private Text hudLabel() { return Text.literal("HUD: " + (MelonFarmClient.config.hudVisible ? "On" : "Off")); }
    private Text sideLabel() { return Text.literal("HUD side: " + (MelonFarmClient.config.hudOnLeft ? "Left" : "Right")); }
    private Text compactLabel() { return Text.literal("Compact HUD: " + (MelonFarmClient.config.compact ? "On" : "Off")); }
    private Text soundLabel() { return Text.literal("Sounds: " + (MelonFarmClient.config.soundsEnabled ? "On" : "Off")); }
    private Text barLabel() {
        String[] names = {"Top", "Lower", "Lowest"};
        return Text.literal("Goal bar: " + names[MelonFarmClient.config.goalBarPosition % 3]);
    }

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        super.render(ctx, mouseX, mouseY, delta);
        ctx.drawCenteredTextWithShadow(textRenderer, title.getString(), width / 2, 6, GOLD);

        // left labels
        ctx.drawTextWithShadow(textRenderer, "Farm area", left, top, WHITE);
        FarmConfig.ServerData d = MelonFarmClient.data();
        if (d != null) {
            ctx.drawTextWithShadow(textRenderer, "C1: " + corner(d.corner1) + "   C2: " + corner(d.corner2),
                    left, top + 80, GRAY);
        }
        ctx.drawTextWithShadow(textRenderer, "HUD", left, top + 92, WHITE);

        // right labels
        ctx.drawTextWithShadow(textRenderer, "Money goal", right, top, WHITE);
        ctx.drawTextWithShadow(textRenderer, "G", right + 4, top + 17, 0xFFFFD84A);
        ctx.drawTextWithShadow(textRenderer, "S", right + 52, top + 17, 0xFFDDDDDD);
        ctx.drawTextWithShadow(textRenderer, "B", right + 100, top + 17, 0xFFCD7F32);
        ctx.drawTextWithShadow(textRenderer, "Time goal", right, top + 58, WHITE);
        ctx.drawTextWithShadow(textRenderer, "Minutes:", right, top + 75, GRAY);
        ctx.drawTextWithShadow(textRenderer, "Bronze per 64 slices:", right, top + 141, GRAY);

        if (!status.isEmpty()) {
            ctx.drawCenteredTextWithShadow(textRenderer, status, width / 2, 18, GREEN);
        }
    }

    private static String corner(int[] c) {
        return c == null ? "not set" : c[0] + " " + c[1] + " " + c[2];
    }

    @Override
    public void close() {
        FarmConfig.ServerData d = MelonFarmClient.data();
        if (d != null && priceField != null && !priceField.getText().isEmpty()) {
            int p = (int) num(priceField);
            if (p > 0) d.bronzePer64Slices = p;
        }
        MelonFarmClient.config.save();
        super.close();
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
