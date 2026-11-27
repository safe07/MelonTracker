package com.example.melonfarm;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.fabric.api.event.client.player.ClientPlayerBlockBreakEvents;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.network.ServerInfo;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.client.util.InputUtil;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import org.lwjgl.glfw.GLFW;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;

public class MelonFarmClient implements ClientModInitializer {

    public static final long SESSION_TIMEOUT_MS = 5 * 60 * 1000; // reset averages after 5 min away
    public static final int DAILY_RESET_HOUR = 1;                 // "today" resets at 1:00 AM
    public static final int MAX_AREA_WIDTH = 256;
    public static final int MAX_AREA_HEIGHT = 64;

    public static FarmConfig config;
    public static String serverKey = null;

    private static KeyBinding hudKey;
    private static KeyBinding settingsKey;

    // ---- session (resets after 5 min away from the farm) ----
    public static long sessionStart = 0;   // 0 = no session yet
    public static long sessionMelons = 0;
    public static long sessionSlices = 0;
    public static long lastInArea = 0;
    private static long lastMelonBreak = 0;
    public static boolean inArea = false;

    // ---- slice pickup tracking ----
    private static int prevSliceCount = -1;
    public static int slicesInInventory = 0;
    public static boolean inventoryFull = false;

    // ---- area scan results ----
    public static boolean scanReady = false;
    public static int readyMelons = 0;
    public static int stemCount = 0;
    public static TreeMap<Integer, Integer> layerMelons = new TreeMap<>(); // layer Y -> ready melons

    private static int scanX = Integer.MIN_VALUE;
    private static int passMelons, passStems;
    private static final Map<Integer, Integer> passMelonsByY = new HashMap<>();
    private static final Map<Integer, Integer> passFarmlandByY = new HashMap<>();

    private static int saveTimer = 0;
    private static boolean dirty = false;

    @Override
    public void onInitializeClient() {
        config = FarmConfig.load();

        hudKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.melonfarm.toggle_hud", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_H, "category.melonfarm"));
        settingsKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.melonfarm.settings", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_J, "category.melonfarm"));

        ClientTickEvents.END_CLIENT_TICK.register(MelonFarmClient::onTick);

        ClientPlayerBlockBreakEvents.AFTER.register((world, player, pos, state) -> onBlockBroken(pos, state));

        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
            serverKey = computeServerKey(client);
            resetSession();
            resetScan();
            prevSliceCount = -1;
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            config.save();
            serverKey = null;
        });

        HudElementRegistry.attachElementBefore(VanillaHudElements.CHAT,
                Identifier.of("melonfarm", "hud"), FarmHud::render);
    }

    private static String computeServerKey(MinecraftClient client) {
        ServerInfo info = client.getCurrentServerEntry();
        if (info != null && info.address != null) return info.address.toLowerCase();
        return "singleplayer";
    }

    /** Data for the server you're on right now, or null if not in a world. */
    public static FarmConfig.ServerData data() {
        if (serverKey == null) return null;
        return config.server(serverKey);
    }

    public static boolean hasArea() {
        FarmConfig.ServerData d = data();
        return d != null && d.corner1 != null && d.corner2 != null;
    }

    // Area bounds (melon layers are found between the two corners you stood at).
    public static int minX() { FarmConfig.ServerData d = data(); return Math.min(d.corner1[0], d.corner2[0]); }
    public static int maxX() { FarmConfig.ServerData d = data(); return Math.max(d.corner1[0], d.corner2[0]); }
    public static int minZ() { FarmConfig.ServerData d = data(); return Math.min(d.corner1[2], d.corner2[2]); }
    public static int maxZ() { FarmConfig.ServerData d = data(); return Math.max(d.corner1[2], d.corner2[2]); }
    public static int minY() { FarmConfig.ServerData d = data(); return Math.min(d.corner1[1], d.corner2[1]) - 2; }
    public static int maxY() { FarmConfig.ServerData d = data(); return Math.max(d.corner1[1], d.corner2[1]) + 3; }

    public static boolean isInArea(BlockPos p) {
        if (!hasArea()) return false;
        return p.getX() >= minX() && p.getX() <= maxX()
                && p.getZ() >= minZ() && p.getZ() <= maxZ()
                && p.getY() >= minY() && p.getY() <= maxY();
    }

    // ---------------------------------------------------------------------

    private static void onTick(MinecraftClient client) {
        while (hudKey.wasPressed()) {
            config.hudVisible = !config.hudVisible;
            dirty = true;
            if (client.player != null) {
                client.player.sendMessage(Text.literal("Melon Farm HUD: ").append(config.hudVisible
                        ? Text.literal("ON").formatted(Formatting.GREEN)
                        : Text.literal("OFF").formatted(Formatting.RED)), true);
            }
        }
        while (settingsKey.wasPressed()) {
            if (client.player != null) client.setScreen(new FarmSettingsScreen());
        }

        ClientPlayerEntity player = client.player;
        ClientWorld world = client.world;
        if (player == null || world == null) return;
        if (serverKey == null) serverKey = computeServerKey(client);

        FarmConfig.ServerData d = data();
        long now = System.currentTimeMillis();

        // Daily reset at 1:00 AM local time
        String todayKey = LocalDateTime.now().minusHours(DAILY_RESET_HOUR).toLocalDate().toString();
        if (!todayKey.equals(d.todayKey)) {
            d.todayKey = todayKey;
            d.todayMelons = 0;
            d.todaySlices = 0;
            dirty = true;
        }

        // Are we at the farm?
        inArea = isInArea(player.getBlockPos());
        if (inArea) lastInArea = now;
        if (sessionStart != 0 && !inArea && now - lastInArea > SESSION_TIMEOUT_MS) resetSession();

        // Count slices picked up (only right after breaking melons, and not while a chest is open)
        PlayerInventory inv = player.getInventory();
        int count = 0;
        for (int i = 0; i < inv.size(); i++) {
            ItemStack s = inv.getStack(i);
            if (s.isOf(Items.MELON_SLICE)) count += s.getCount();
        }
        slicesInInventory = count;
        if (prevSliceCount >= 0 && count > prevSliceCount
                && client.currentScreen == null && now - lastMelonBreak < 5000) {
            addSlices(count - prevSliceCount);
        }
        prevSliceCount = count;

        // Inventory full? (no empty slot and no melon stack with room)
        boolean room = false;
        for (int i = 0; i < 36; i++) {
            ItemStack s = inv.getStack(i);
            if (s.isEmpty() || (s.isOf(Items.MELON_SLICE) && s.getCount() < s.getMaxCount())) {
                room = true;
                break;
            }
        }
        inventoryFull = !room;

        // Time goal counts time spent at the farm
        if (inArea && d.timeGoal != null && !d.timeGoal.completed) {
            d.timeGoal.progress++;
            if (d.timeGoal.progress >= d.timeGoal.target * 60 * 20) {
                d.timeGoal.completed = true;
                celebrate(client, "Time goal reached: " + d.timeGoal.target + " minutes!");
            }
        }

        scanStep(world);

        if (++saveTimer >= 20 * 30) {
            saveTimer = 0;
            if (dirty) {
                config.save();
                dirty = false;
            }
        }
    }

    private static void onBlockBroken(BlockPos pos, BlockState state) {
        if (!state.isOf(Blocks.MELON) || !isInArea(pos)) return;
        FarmConfig.ServerData d = data();
        long now = System.currentTimeMillis();
        if (sessionStart == 0) sessionStart = now;
        lastMelonBreak = now;
        sessionMelons++;
        d.todayMelons++;
        d.lifetimeMelons++;
        dirty = true;
    }

    private static void addSlices(int n) {
        FarmConfig.ServerData d = data();
        sessionSlices += n;
        d.todaySlices += n;
        d.lifetimeSlices += n;
        dirty = true;

        if (d.moneyGoal != null && !d.moneyGoal.completed) {
            d.moneyGoal.progress += n;
            if (slicesToBronze(d.moneyGoal.progress) >= d.moneyGoal.target) {
                d.moneyGoal.completed = true;
                celebrate(MinecraftClient.getInstance(), "Money goal reached: " + formatMoney(d.moneyGoal.target) + "!");
            }
        }
    }

    private static void celebrate(MinecraftClient client, String msg) {
        if (client.player != null) {
            client.player.sendMessage(Text.literal("[Melon Farm] ").formatted(Formatting.GOLD)
                    .append(Text.literal(msg).formatted(Formatting.GREEN)), false);
        }
        client.getSoundManager().play(PositionedSoundInstance.master(SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, 1.0f));
    }

    public static void resetSession() {
        sessionStart = 0;
        sessionMelons = 0;
        sessionSlices = 0;
    }

    // ---- area scanning: a few columns per tick so it never lags ----

    public static void resetScan() {
        scanX = Integer.MIN_VALUE;
        scanReady = false;
        readyMelons = 0;
        stemCount = 0;
        layerMelons = new TreeMap<>();
    }

    private static void scanStep(ClientWorld world) {
        if (!hasArea()) return;
        int x0 = minX(), x1 = maxX(), z0 = minZ(), z1 = maxZ(), y0 = minY(), y1 = maxY();

        if (scanX < x0 || scanX > x1 + 1) startPass(x0);

        BlockPos.Mutable pos = new BlockPos.Mutable();
        for (int col = 0; col < 4; col++) {
            if (scanX > x1) {
                finishPass();
                startPass(x0);
                return;
            }
            for (int z = z0; z <= z1; z++) {
                for (int y = y0; y <= y1; y++) {
                    pos.set(scanX, y, z);
                    BlockState s = world.getBlockState(pos);
                    if (s.isOf(Blocks.MELON)) {
                        passMelons++;
                        passMelonsByY.merge(y, 1, Integer::sum);
                    } else if (s.isOf(Blocks.MELON_STEM) || s.isOf(Blocks.ATTACHED_MELON_STEM)) {
                        passStems++;
                    } else if (s.isOf(Blocks.FARMLAND)) {
                        passFarmlandByY.merge(y + 1, 1, Integer::sum); // crops sit one above farmland
                    }
                }
            }
            scanX++;
        }
    }

    private static void startPass(int x0) {
        scanX = x0;
        passMelons = 0;
        passStems = 0;
        passMelonsByY.clear();
        passFarmlandByY.clear();
    }

    private static void finishPass() {
        readyMelons = passMelons;
        stemCount = passStems;
        TreeMap<Integer, Integer> layers = new TreeMap<>();
        for (Map.Entry<Integer, Integer> e : passFarmlandByY.entrySet()) {
            if (e.getValue() >= 10) layers.put(e.getKey(), passMelonsByY.getOrDefault(e.getKey(), 0));
        }
        layerMelons = layers;
        scanReady = true;

        FarmConfig.ServerData d = data();
        if (d != null && stemCount > d.bestStemCount) {
            d.bestStemCount = stemCount;
            dirty = true;
        }
    }

    // ---- actions used by the settings screen ----

    public static String setCorner(int which) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null) return "Not in a world";
        FarmConfig.ServerData d = data();
        BlockPos p = client.player.getBlockPos();
        int[] c = new int[]{p.getX(), p.getY(), p.getZ()};
        int[] other = which == 1 ? d.corner2 : d.corner1;
        if (other != null) {
            int w = Math.max(Math.abs(c[0] - other[0]), Math.abs(c[2] - other[2])) + 1;
            int h = Math.abs(c[1] - other[1]) + 1;
            if (w > MAX_AREA_WIDTH || h > MAX_AREA_HEIGHT) {
                return "Too big (max " + MAX_AREA_WIDTH + " wide, " + MAX_AREA_HEIGHT + " tall)";
            }
        }
        if (which == 1) d.corner1 = c; else d.corner2 = c;
        d.bestStemCount = 0;
        resetScan();
        config.save();
        return "Corner " + which + " set to " + c[0] + ", " + c[1] + ", " + c[2];
    }

    public static void clearArea() {
        FarmConfig.ServerData d = data();
        if (d == null) return;
        d.corner1 = null;
        d.corner2 = null;
        d.bestStemCount = 0;
        resetScan();
        config.save();
    }

    public static void markDirty() { dirty = true; }

    // ---- money helpers ----

    public static long slicesToBronze(long slices) {
        FarmConfig.ServerData d = data();
        int rate = d == null ? 3 : d.bronzePer64Slices;
        return slices * rate / 64;
    }

    /** Slices you need to earn this many more Bronze. */
    public static long bronzeToSlices(long bronze) {
        FarmConfig.ServerData d = data();
        int rate = d == null || d.bronzePer64Slices <= 0 ? 3 : d.bronzePer64Slices;
        return (bronze * 64 + rate - 1) / rate;
    }

    public static String formatMoney(long bronze) {
        long gold = bronze / 4096;
        long silver = (bronze / 64) % 64;
        long b = bronze % 64;
        StringBuilder sb = new StringBuilder();
        if (gold > 0) sb.append(gold).append("G ");
        if (gold > 0 || silver > 0) sb.append(silver).append("S ");
        sb.append(b).append("B");
        return sb.toString();
    }
}
