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
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.ItemEnchantmentsComponent;
import net.minecraft.enchantment.Enchantments;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.sound.SoundEvent;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.MutableText;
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

    public static final long SESSION_TIMEOUT_MS = 60 * 1000;      // reset averages after 1 min away
    public static final int DAILY_RESET_HOUR = 1;                 // "today" resets at 1:00 AM
    public static final int MAX_AREA_WIDTH = 256;
    public static final int MAX_AREA_HEIGHT = 64;

    public static final int GOLD_COLOR = 0xFFD84A;
    public static final int SILVER_COLOR = 0xDDDDDD;
    public static final int BRONZE_COLOR = 0xE08A4A;

    public static final long RATE_WARMUP_MS = 60 * 1000;          // averages need 1 min of data

    // Custom font with pixel icons: gold, silver, bronze coin, melon slice
    public static final Identifier ICON_FONT = Identifier.of("melonfarm", "icons");
    public static final char GOLD_ICON = '\uE000';
    public static final char SILVER_ICON = '\uE001';
    public static final char BRONZE_ICON = '\uE002';
    public static final char MELON_ICON = '\uE003';

    public static FarmConfig config;
    public static String serverKey = null;

    private static KeyBinding hudKey;
    private static KeyBinding settingsKey;

    // ---- session (resets after 1 min away from the farm) ----
    public static long sessionStart = 0;   // 0 = no session yet
    public static long sessionMelons = 0;
    public static long sessionSlices = 0;
    public static long lastInArea = 0;
    private static long lastMelonBreak = 0;
    private static boolean lastBreakCounted = false; // was there room for the drops?
    private static int lastBreakFortune = 0;
    public static boolean inArea = false;

    // ---- slice pickup tracking ----
    private static int prevSliceCount = -1;
    public static int slicesInInventory = 0;
    public static boolean inventoryFull = false;
    private static long lastFullAlert = 0;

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

        ClientPlayerBlockBreakEvents.AFTER.register((world, player, pos, state) -> onBlockBroken(player, pos, state));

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
        FarmConfig.ServerData d = config.server(serverKey);
        if (d.layerMax == null) d.layerMax = new HashMap<>();
        if (d.yieldByFortune == null) d.yieldByFortune = new HashMap<>();
        return d;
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
                goalComplete(client, Text.literal(d.timeGoal.target + " minutes at the farm"));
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

    private static void onBlockBroken(ClientPlayerEntity player, BlockPos pos, BlockState state) {
        if (!state.isOf(Blocks.MELON) || !isInArea(pos)) return;
        MinecraftClient client = MinecraftClient.getInstance();
        FarmConfig.ServerData d = data();
        long now = System.currentTimeMillis();

        if (inventoryFull) {
            if (now - lastFullAlert > 3000) {
                lastFullAlert = now;
                showTitle(client, Text.literal("Inventory Full!").formatted(Formatting.RED, Formatting.BOLD),
                        Text.literal("Your melon slices are dropping on the ground").formatted(Formatting.YELLOW));
                playSound(client, SoundEvents.ENTITY_VILLAGER_NO, 1.0f, 1.0f);
            }
        }

        if (sessionStart == 0) sessionStart = now;
        lastMelonBreak = now;
        sessionMelons++;
        d.todayMelons++;
        d.lifetimeMelons++;

        // Only learn slices-per-melon from melons whose drops could actually be picked up
        lastBreakCounted = !inventoryFull;
        lastBreakFortune = fortuneOf(player.getMainHandStack());
        if (lastBreakCounted) {
            long[] y = d.yieldByFortune.computeIfAbsent(String.valueOf(lastBreakFortune), k -> new long[2]);
            y[0]++;
        }
        dirty = true;
    }

    private static void addSlices(int n) {
        MinecraftClient client = MinecraftClient.getInstance();
        FarmConfig.ServerData d = data();

        long bronzeBefore = slicesToBronze(d.todaySlices);
        sessionSlices += n;
        d.todaySlices += n;
        d.lifetimeSlices += n;
        long bronzeAfter = slicesToBronze(d.todaySlices);

        if (lastBreakCounted) {
            long[] y = d.yieldByFortune.computeIfAbsent(String.valueOf(lastBreakFortune), k -> new long[2]);
            y[1] += n;
        }
        dirty = true;

        // Coin milestones (based on today's total)
        if (bronzeAfter / 4096 > bronzeBefore / 4096) {
            showTitle(client, Text.literal("+1 ").withColor(GOLD_COLOR).formatted(Formatting.BOLD)
                            .append(icon(GOLD_ICON)).append(Text.literal(" Gold!").withColor(GOLD_COLOR).formatted(Formatting.BOLD)),
                    Text.literal("Today: ").formatted(Formatting.GRAY).append(moneyText(bronzeAfter)));
            playSound(client, SoundEvents.ENTITY_PLAYER_LEVELUP, 0.9f, 1.0f);
            playSound(client, SoundEvents.ENTITY_FIREWORK_ROCKET_TWINKLE, 1.0f, 0.8f);
        } else if (bronzeAfter / 64 > bronzeBefore / 64) {
            if (client.inGameHud != null) {
                client.inGameHud.setOverlayMessage(Text.literal("+1 ").withColor(SILVER_COLOR).append(icon(SILVER_ICON))
                        .append(Text.literal(" Silver  ").withColor(SILVER_COLOR))
                        .append(Text.literal("(today: ").formatted(Formatting.GRAY))
                        .append(moneyText(bronzeAfter))
                        .append(Text.literal(")").formatted(Formatting.GRAY)), false);
            }
            playSound(client, SoundEvents.ENTITY_EXPERIENCE_ORB_PICKUP, 1.2f, 0.7f);
            playSound(client, SoundEvents.ENTITY_PLAYER_LEVELUP, 1.6f, 0.4f);
        }

        if (d.moneyGoal != null && !d.moneyGoal.completed) {
            d.moneyGoal.progress += n;
            if (slicesToBronze(d.moneyGoal.progress) >= d.moneyGoal.target) {
                d.moneyGoal.completed = true;
                goalComplete(client, Text.literal("Earned ").append(moneyText(d.moneyGoal.target)));
            }
        }
    }

    private static void goalComplete(MinecraftClient client, Text what) {
        showTitle(client, Text.literal("Goal Complete!").formatted(Formatting.GOLD, Formatting.BOLD),
                Text.empty().formatted(Formatting.GREEN).append(what));
        playSound(client, SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, 1.0f, 1.0f);
        if (client.player != null) {
            client.player.sendMessage(Text.literal("[Melon Farm] ").formatted(Formatting.GOLD)
                    .append(Text.literal("Goal complete: ").formatted(Formatting.GREEN)).append(what), false);
        }
    }

    private static void showTitle(MinecraftClient client, Text title, Text subtitle) {
        if (client.inGameHud == null) return;
        client.inGameHud.setTitleTicks(5, 40, 15);
        client.inGameHud.setSubtitle(subtitle);
        client.inGameHud.setTitle(title);
    }

    private static void playSound(MinecraftClient client, SoundEvent sound, float pitch, float volume) {
        if (!config.soundsEnabled) return;
        client.getSoundManager().play(PositionedSoundInstance.master(sound, pitch, volume));
    }

    public static void resetSession() {
        sessionStart = 0;
        sessionMelons = 0;
        sessionSlices = 0;
    }

    // ---- tool / yield ----

    public static int fortuneOf(ItemStack stack) {
        ItemEnchantmentsComponent ench = stack.getOrDefault(DataComponentTypes.ENCHANTMENTS, ItemEnchantmentsComponent.DEFAULT);
        for (var e : ench.getEnchantmentEntries()) {
            if (e.getKey().matchesKey(Enchantments.FORTUNE)) return e.getIntValue();
        }
        return 0;
    }

    /** Average slices per melon for the tool you're holding: measured once there's enough data, otherwise the vanilla average. */
    public static double slicesPerMelon() {
        MinecraftClient client = MinecraftClient.getInstance();
        FarmConfig.ServerData d = data();
        int fortune = client.player == null ? 0 : fortuneOf(client.player.getMainHandStack());
        if (d != null) {
            long[] y = d.yieldByFortune.get(String.valueOf(fortune));
            if (y != null && y[0] >= 20 && y[1] > 0) return (double) y[1] / y[0];
        }
        double[] vanilla = {5.0, 5.5, 6.0, 6.45};
        return vanilla[Math.min(Math.max(fortune, 0), 3)];
    }

    public static boolean slicesPerMelonMeasured() {
        MinecraftClient client = MinecraftClient.getInstance();
        FarmConfig.ServerData d = data();
        if (d == null || client.player == null) return false;
        long[] y = d.yieldByFortune.get(String.valueOf(fortuneOf(client.player.getMainHandStack())));
        return y != null && y[0] >= 20 && y[1] > 0;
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
        FarmConfig.ServerData d = data();
        TreeMap<Integer, Integer> layers = new TreeMap<>();
        for (Map.Entry<Integer, Integer> e : passFarmlandByY.entrySet()) {
            if (e.getValue() < 10) continue;
            int ready = passMelonsByY.getOrDefault(e.getKey(), 0);
            layers.put(e.getKey(), ready);
            if (d != null) {
                String k = String.valueOf(e.getKey());
                if (ready > d.layerMax.getOrDefault(k, 0)) {
                    d.layerMax.put(k, ready);
                    dirty = true;
                }
            }
        }
        layerMelons = layers;
        scanReady = true;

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
        d.layerMax.clear();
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
        d.layerMax.clear();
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

    /** Plain text money, e.g. "1g 5s 12b". */
    public static String formatMoney(long bronze) {
        long gold = bronze / 4096;
        long silver = (bronze / 64) % 64;
        long b = bronze % 64;
        StringBuilder sb = new StringBuilder();
        if (gold > 0) sb.append(gold).append("g ");
        if (gold > 0 || silver > 0) sb.append(silver).append("s ");
        sb.append(b).append("b");
        return sb.toString();
    }

    /** A pixel icon from the mod's font. Drawn white so the icon keeps its own colors. */
    public static MutableText icon(char c) {
        return Text.literal(String.valueOf(c)).styled(st -> st.withFont(ICON_FONT).withColor(0xFFFFFF).withBold(false));
    }

    /** Money with coin icons, e.g. 1(gold) 5(silver) 12(bronze). */
    public static MutableText moneyText(long bronze) {
        long gold = bronze / 4096;
        long silver = (bronze / 64) % 64;
        long b = bronze % 64;
        MutableText t = Text.empty();
        if (gold > 0) t.append(Text.literal(String.valueOf(gold)).withColor(GOLD_COLOR)).append(icon(GOLD_ICON)).append(" ");
        if (gold > 0 || silver > 0) t.append(Text.literal(String.valueOf(silver)).withColor(SILVER_COLOR)).append(icon(SILVER_ICON)).append(" ");
        t.append(Text.literal(String.valueOf(b)).withColor(BRONZE_COLOR)).append(icon(BRONZE_ICON));
        return t;
    }

    /** True once the session has a full minute of data, so per-minute averages are realistic. */
    public static boolean ratesReady() {
        return sessionStart != 0 && System.currentTimeMillis() - sessionStart >= RATE_WARMUP_MS;
    }

    public static double sessionMinutes() {
        return Math.max((System.currentTimeMillis() - sessionStart) / 60000.0, 1.0);
    }
}
