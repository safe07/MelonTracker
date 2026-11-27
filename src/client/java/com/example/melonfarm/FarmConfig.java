package com.example.melonfarm;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/** Everything the mod remembers, saved to .minecraft/config/melonfarm.json */
public class FarmConfig {

    public static class Goal {
        public long target;       // money goal: Bronze. time goal: minutes.
        public long progress;     // money goal: slices collected. time goal: ticks spent farming.
        public boolean completed;
    }

    public static class ServerData {
        public int[] corner1;     // null until set
        public int[] corner2;

        public int bronzePer64Slices = 3;

        public long lifetimeMelons;
        public long lifetimeSlices;

        public String todayKey = "";
        public long todayMelons;
        public long todaySlices;

        public int bestStemCount; // most stems ever seen in the area, for "missing stems"
        public Map<String, Integer> layerMax = new HashMap<>();    // layer Y -> most ready melons seen
        public Map<String, long[]> yieldByFortune = new HashMap<>(); // fortune level -> {melons, slices}

        public Goal moneyGoal;    // null = no goal
        public Goal timeGoal;
    }

    public boolean hudVisible = true;
    public boolean hudOnLeft = false;
    public boolean compact = false;
    public int goalBarPosition = 0; // 0 = top, 1 = lower, 2 = lowest
    public boolean soundsEnabled = true;

    public Map<String, ServerData> servers = new HashMap<>();

    // ---------------------------------------------------------------------

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("melonfarm.json");
    }

    public static FarmConfig load() {
        try {
            Path f = file();
            if (Files.exists(f)) {
                try (Reader r = Files.newBufferedReader(f)) {
                    FarmConfig c = GSON.fromJson(r, FarmConfig.class);
                    if (c != null) {
                        if (c.servers == null) c.servers = new HashMap<>();
                        return c;
                    }
                }
            }
        } catch (Exception e) {
            System.err.println("[MelonFarm] Could not read config: " + e);
        }
        return new FarmConfig();
    }

    public void save() {
        try {
            Path f = file();
            Files.createDirectories(f.getParent());
            try (Writer w = Files.newBufferedWriter(f)) {
                GSON.toJson(this, w);
            }
        } catch (Exception e) {
            System.err.println("[MelonFarm] Could not save config: " + e);
        }
    }

    public ServerData server(String key) {
        return servers.computeIfAbsent(key, k -> new ServerData());
    }
}
