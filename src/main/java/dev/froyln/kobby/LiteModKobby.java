package dev.froyln.kobby;

import com.mumfrey.liteloader.Tickable;
import com.mumfrey.liteloader.Configurable;
import com.mumfrey.liteloader.modconfig.ConfigPanel;
import dev.froyln.kobby.config.KobbyConfigPanel;
import com.mumfrey.liteloader.core.LiteLoader;
import com.mumfrey.liteloader.modconfig.ExposableOptions;
import com.mumfrey.liteloader.modconfig.AdvancedExposable;
import com.google.gson.Gson;
import com.google.gson.TypeAdapter;
import com.google.gson.JsonObject;
import com.google.gson.JsonElement;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;
import java.io.IOException;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonDeserializer;
import com.google.gson.JsonParseException;
import com.google.gson.annotations.Expose;

import java.io.File;
import java.io.StringReader;
import java.nio.charset.Charset;
import java.nio.file.Files;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.util.math.MathHelper;
import org.lwjgl.input.Keyboard;

import dev.froyln.kobby.cache.ChunkCache;
import dev.froyln.kobby.cache.DistantTerrain;
import dev.froyln.kobby.cache.CacheProfile;
import dev.froyln.kobby.cache.CacheRenderDistance;
import dev.froyln.kobby.cache.IntegratedServerDistance;
import dev.froyln.kobby.cache.CachedTerrainTint;
import dev.froyln.kobby.cache.RenderChunkLookup;
import net.minecraft.entity.Entity;

@ExposableOptions(filename = "bobby112.json")
public class LiteModKobby implements Tickable, Configurable, AdvancedExposable {
    public static final String VERSION = "@MOD_VERSION@";
    private static final Gson CONFIG_READER = new GsonBuilder()
            .excludeFieldsWithoutExposeAnnotation()
            .registerTypeAdapter(boolean.class, (JsonDeserializer<Boolean>) (json, type, context) -> {
                if (json.isJsonPrimitive()) {
                    String value = json.getAsString();
                    if ("true".equalsIgnoreCase(value)) return true;
                    if ("false".equalsIgnoreCase(value)) return false;
                }
                throw new JsonParseException("Expected true or false");
            }).create();

    @Expose
    public boolean enabled = true;

    @Expose
    public int cacheRenderDistance = 16;

    @Expose
    public boolean fallbackEnabled = false;

    @Expose
    public String cacheProfile = "";

    @Expose
    public int integratedServerDistance = 0;

    @Expose
    public boolean tintCachedTerrain = false;

    @Expose
    public boolean distantTerrainLod = false;

    private static final int MAX_CONFIG_BYTES = 1024 * 1024;
    private File configFile;
    private long configModified = Long.MIN_VALUE;
    private volatile String lastConfig;
    private JsonObject extraSettings = new JsonObject();
    private int configTicks;
    private boolean configReadFailed;
    private int lastTintLevel;
    private KeyBinding toggleKey;

    @Override
    public String getName() {
        return "Kobby";
    }

    @Override
    public String getVersion() {
        return VERSION;
    }

    @Override
    public Class<? extends ConfigPanel> getConfigPanelClass() {
        return KobbyConfigPanel.class;
    }

    @Override
    public void init(File configPath) {
        ChunkCache.initialize(LiteLoader.getGameDirectory());
        configFile = new File(LiteLoader.getCommonConfigFolder(), "bobby112.json");
        reloadConfig();
        try {
            setCacheProfile(cacheProfile);
        } catch (IllegalArgumentException invalid) {
            setCacheProfile("");
            System.err.println("[Kobby] Invalid cache profile; using the default profile");
        }
        toggleKey = new KeyBinding("Toggle Kobby terrain cache", Keyboard.KEY_NONE, "Kobby");
        LiteLoader.getInput().registerKeyBinding(toggleKey);
        System.out.println("[Kobby] " + VERSION + " loaded");
    }

    @Override
    public void onTick(Minecraft client, float partialTicks, boolean inGame, boolean clock) {
        if (clock) {
            if (++configTicks >= 20 || (!configReadFailed && configFile != null && configFile.lastModified() != configModified)) {
                configTicks = 0;
                reloadConfig();
            }
            while (toggleKey.isPressed()) {
                if (inGame && client.currentScreen == null && reloadConfig()) {
                    enabled = !enabled;
                    LiteLoader.getInstance().writeConfig(this);
                    client.ingameGUI.setOverlayMessage("Kobby terrain cache: " + (enabled ? "enabled" : "disabled"), false);
                }
            }
            setCacheProfile(cacheProfile);
            CacheRenderDistance.configure(cacheRenderDistance);
            DistantTerrain.configure(distantTerrainLod);
            IntegratedServerDistance.configure(integratedServerDistance);
            boolean tintChanged = CachedTerrainTint.configure(tintCachedTerrain);
            int tintLevel = CachedTerrainTint.sky(15, client.gameSettings.gammaSetting);
            tintChanged |= enabled && tintCachedTerrain && tintLevel != lastTintLevel;
            lastTintLevel = tintLevel;
            boolean fallbackChanged = ChunkCache.setFallbackEnabled(fallbackEnabled);
            boolean wasEnabled = ChunkCache.isEnabled();
            ChunkCache.setEnabled(enabled);
            if ((wasEnabled != enabled || fallbackChanged || tintChanged) && client.world != null) {
                client.renderGlobal.loadRenderers();
            }
        }
        WorldClient world = client.world;
        Entity camera = RenderChunkLookup.camera(client);
        if (world != null && camera != null) {
            int centerX = MathHelper.floor(camera.posX) >> 4;
            int centerZ = MathHelper.floor(camera.posZ) >> 4;
            int distance = CacheRenderDistance.get(client.gameSettings.renderDistanceChunks);
            if (enabled) {
                int projected = CacheRenderDistance.projected(client.gameSettings.renderDistanceChunks, world.provider.hasSkyLight());
                ChunkCache.scanAround(world, centerX, centerZ, distance + 2, projected > distance ? projected : 0);
            }
            if (clock) DistantTerrain.update(world, centerX, centerZ, distance, distantTerrainLod);
        }
    }

    public void setCacheProfile(String value) {
        cacheProfile = ChunkCache.configureProfile(value);
    }

    @Override
    public File getConfigFile(File file, File directory, String name) {
        configFile = file;
        return file;
    }

    @Override
    public void setupGsonSerialiser(GsonBuilder builder) {
        builder.registerTypeAdapter(LiteModKobby.class, new TypeAdapter<LiteModKobby>() {
            @Override
            public LiteModKobby read(JsonReader reader) throws IOException {
                if (configFile != null && configFile.length() > MAX_CONFIG_BYTES) {
                    reader.skipValue();
                    return LiteModKobby.this;
                }
                LiteModKobby config = readConfig(reader);
                if (config != null) applyConfig(config);
                return LiteModKobby.this;
            }

            @Override
            public void write(JsonWriter writer, LiteModKobby value) throws IOException {
                JsonObject output = CONFIG_READER.toJsonTree(value).getAsJsonObject();
                value.extraSettings.entrySet().forEach(entry -> output.add(entry.getKey(), entry.getValue()));
                CONFIG_READER.toJson(output, writer);
                lastConfig = null;
            }
        });
    }

    private LiteModKobby readConfig(JsonReader reader) throws IOException {
        JsonObject values = new JsonObject();
        TypeAdapter<JsonElement> parser = CONFIG_READER.getAdapter(JsonElement.class);
        reader.setLenient(false);
        reader.beginObject();
        while (reader.hasNext()) {
            String name = reader.nextName();
            if (values.has(name)) throw new JsonParseException("Duplicate setting " + name);
            values.add(name, parser.read(reader));
        }
        reader.endObject();
        if (reader.peek() != com.google.gson.stream.JsonToken.END_DOCUMENT) {
            throw new JsonParseException("Trailing config data");
        }
        if (values.toString().getBytes(Charset.defaultCharset()).length > MAX_CONFIG_BYTES) return null;
        for (String name : new String[]{"enabled", "cacheRenderDistance", "fallbackEnabled",
                "integratedServerDistance", "tintCachedTerrain", "distantTerrainLod"}) {
            if (values.has(name) && values.get(name).isJsonNull()) {
                throw new JsonParseException("Null setting " + name);
            }
        }
        if (values.has("cacheProfile") && (!values.get("cacheProfile").isJsonPrimitive()
                || !values.getAsJsonPrimitive("cacheProfile").isString())) {
            throw new JsonParseException("Expected a profile name");
        }
        for (String name : new String[]{"cacheRenderDistance", "integratedServerDistance"}) {
            if (!values.has(name)) continue;
            if (!values.get(name).isJsonPrimitive() || !values.getAsJsonPrimitive(name).isNumber()) {
                throw new JsonParseException("Expected a number for " + name);
            }
            try {
                values.addProperty(name, values.get(name).getAsBigDecimal().intValueExact());
            } catch (ArithmeticException | NumberFormatException invalid) {
                throw new JsonParseException("Expected a 32-bit integer for " + name, invalid);
            }
        }
        LiteModKobby parsed = CONFIG_READER.fromJson(values, LiteModKobby.class);
        if (!values.has("cacheProfile")) parsed.cacheProfile = cacheProfile;
        CONFIG_READER.toJsonTree(parsed).getAsJsonObject().entrySet().forEach(entry -> values.remove(entry.getKey()));
        parsed.extraSettings = values;
        return parsed;
    }

    private void applyConfig(LiteModKobby config) {
        String profile = CacheProfile.normalize(config.cacheProfile);
        extraSettings = config.extraSettings;
        enabled = config.enabled;
        cacheRenderDistance = config.cacheRenderDistance;
        fallbackEnabled = config.fallbackEnabled;
        integratedServerDistance = config.integratedServerDistance;
        tintCachedTerrain = config.tintCachedTerrain;
        distantTerrainLod = config.distantTerrainLod;
        setCacheProfile(profile);
    }

    public boolean reloadConfig() {
        if (configFile == null) return false;
        if (!configFile.isFile()) return Files.notExists(configFile.toPath());
        long modified = configFile.lastModified();
        try {
            if (configFile.length() > MAX_CONFIG_BYTES) throw new IOException("Config exceeds 1 MiB");
            String contents = new String(Files.readAllBytes(configFile.toPath()), Charset.defaultCharset());
            if (modified == configModified && contents.equals(lastConfig)) {
                configReadFailed = false;
                return true;
            }
            JsonReader reader = new JsonReader(new StringReader(contents));
            LiteModKobby config = readConfig(reader);
            if (config == null) throw new IOException("Config exceeds 1 MiB");
            applyConfig(config);
            configModified = modified;
            lastConfig = contents;
            configReadFailed = false;
            return true;
        } catch (Exception e) {
            if (!configReadFailed) System.err.println("[Kobby] Could not reload config: " + e.getMessage());
            configReadFailed = true;
            return false;
        }
    }

    @Override
    public void upgradeSettings(String version, File configPath, File oldConfigPath) {
    }
}
