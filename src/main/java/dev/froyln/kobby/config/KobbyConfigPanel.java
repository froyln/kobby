package dev.froyln.kobby.config;

import com.mumfrey.liteloader.core.LiteLoader;
import com.mumfrey.liteloader.modconfig.AbstractConfigPanel;
import com.mumfrey.liteloader.modconfig.ConfigPanelHost;
import dev.froyln.kobby.LiteModKobby;
import dev.froyln.kobby.cache.CacheProfile;
import dev.froyln.kobby.cache.CacheRenderDistance;
import dev.froyln.kobby.cache.IntegratedServerDistance;
import java.util.List;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiTextField;
import org.lwjgl.input.Keyboard;

public final class KobbyConfigPanel extends AbstractConfigPanel {
    private LiteModKobby mod;
    private boolean initialEnabled;
    private boolean initialFallback;
    private boolean initialTint;
    private boolean initialLod;
    private int initialDistance;
    private int initialServerDistance;
    private String initialProfile;
    private boolean enabled;
    private boolean fallback;
    private boolean tint;
    private boolean lod;
    private int distance;
    private int serverDistance;
    private GuiButton serverValue;
    private GuiButton serverDecrease;
    private GuiButton serverIncrease;
    private GuiButton decrease;
    private GuiButton increase;
    private GuiButton value;
    private GuiTextField profile;
    private String profileDraft;

    @Override
    public String getPanelTitle() {
        return "Kobby terrain cache";
    }

    @Override
    protected void addOptions(ConfigPanelHost host) {
        mod = host.getMod();
        enabled = initialEnabled = mod.enabled;
        fallback = initialFallback = mod.fallbackEnabled;
        tint = initialTint = mod.tintCachedTerrain;
        lod = initialLod = mod.distantTerrainLod;
        distance = initialDistance = Math.max(2, Math.min(CacheRenderDistance.MAX_DISTANCE, mod.cacheRenderDistance));
        profileDraft = initialProfile = mod.cacheProfile;
        serverDistance = initialServerDistance = IntegratedServerDistance.normalize(mod.integratedServerDistance);
        buildControls(host);
    }

    private void buildControls(ConfigPanelHost host) {
        int width = Math.max(140, Math.min(220, host.getWidth() - 20));
        addControl(new GuiButton(1, 10, 10, width, 20, "Terrain cache: " + state(enabled)), button -> {
            enabled = !enabled;
            button.displayString = "Terrain cache: " + state(enabled);
        });
        addLabel(2, 10, 42, width, 12, 0xFFFFFF, "Cached terrain distance");
        decrease = addControl(new GuiButton(3, 10, 58, 30, 20, "-"), button -> {
            distance = Math.max(2, distance - (GuiScreen.isShiftKeyDown() ? 16 : 1));
            updateDistance();
        });
        value = addControl(new GuiButton(4, 44, 58, width - 68, 20, ""), null);
        value.enabled = false;
        increase = addControl(new GuiButton(5, width - 20, 58, 30, 20, "+"), button -> {
            distance = Math.min(CacheRenderDistance.MAX_DISTANCE, distance + (GuiScreen.isShiftKeyDown() ? 16 : 1));
            updateDistance();
        });
        updateDistance();
        addControl(new GuiButton(6, 10, 92, width, 20, "Fallback world: " + state(fallback)), button -> {
            fallback = !fallback;
            button.displayString = "Fallback world: " + state(fallback);
        });
        addLabel(8, 10, 126, width, 12, 0xFFFFFF, "Cache profile (next connection)");
        boolean focused = profile != null && profile.isFocused();
        // LiteLoader's text-field helper retains old fields when options are rebuilt.
        profile = new ProfileField(mc.fontRenderer, width - 4);
        profile.setText(profileDraft);
        profile.setFocused(focused);
        addLabel(10, 10, 178, width, 12, 0xFFFFFF, "Singleplayer live distance");
        serverDecrease = addControl(new GuiButton(11, 10, 194, 30, 20, "-"), button -> {
            serverDistance = serverDistance <= 3 ? 0 : serverDistance - 1;
            updateServerDistance();
        });
        serverValue = addControl(new GuiButton(12, 44, 194, width - 68, 20, ""), null);
        serverValue.enabled = false;
        serverIncrease = addControl(new GuiButton(13, width - 20, 194, 30, 20, "+"), button -> {
            serverDistance = serverDistance == 0 ? 3 : serverDistance + 1;
            updateServerDistance();
        });
        updateServerDistance();
        addControl(new GuiButton(14, 10, 228, width, 20, "Tint cached terrain: " + state(tint)), button -> {
            tint = !tint;
            button.displayString = "Tint cached terrain: " + state(tint);
        });
        addControl(new GuiButton(15, 10, 262, width, 20, "Distant terrain LOD: " + state(lod)), button -> {
            lod = !lod;
            button.displayString = "Distant terrain LOD: " + state(lod);
        });
        List<String> help = mc.fontRenderer.listFormattedStringToWidth(
                "Blank profile keeps your existing cache. Names: letters, numbers, spaces, . _ -. "
                + "Reconnect to apply a new profile. Auto live distance follows Minecraft options. "
                + "Overriding changes singleplayer loading and simulation, including LAN guests. "
                + "Shift-click adjusts cached distance by 16. Distances above 32 require distant terrain LOD in skylit dimensions. "
                + "Fallback reads matching saves/bobby-fallback. Terrain is visual only; saved on close.", width);
        addLabel(7, 10, 296, width, help.size() * 10, 0xBBBBBB, help.toArray(new String[0]));
    }

    private void updateServerDistance() {
        serverDecrease.enabled = serverDistance != 0;
        serverIncrease.enabled = serverDistance < 32;
        serverValue.displayString = serverDistance == 0 ? "Auto" : serverDistance + " chunks";
    }

    private void updateDistance() {
        decrease.enabled = distance > 2;
        increase.enabled = distance < CacheRenderDistance.MAX_DISTANCE;
        value.displayString = distance + " chunks";
    }

    private static String state(boolean value) {
        return value ? "ON" : "OFF";
    }

    @Override
    public void onPanelResize(ConfigPanelHost host) {
        if (mod != null) {
            profileDraft = profile.getText();
            clearOptions();
            buildControls(host);
        }
    }

    @Override
    public void drawPanel(ConfigPanelHost host, int mouseX, int mouseY, float partialTicks) {
        super.drawPanel(host, mouseX, mouseY, partialTicks);
        if (profile != null) profile.drawTextBox();
    }

    @Override
    public void onTick(ConfigPanelHost host) {
        super.onTick(host);
        if (profile != null) profile.updateCursorCounter();
    }

    @Override
    public void mousePressed(ConfigPanelHost host, int mouseX, int mouseY, int button) {
        super.mousePressed(host, mouseX, mouseY, button);
        if (profile != null) profile.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public void keyPressed(ConfigPanelHost host, char character, int key) {
        if (key == Keyboard.KEY_ESCAPE) super.keyPressed(host, character, key);
        else if (profile != null) profile.textboxKeyTyped(character, key);
    }

    @Override
    public void onPanelHidden() {
        if (mod != null) {
            String name = CacheProfile.normalize(profile.getText());
            if (initialEnabled == enabled && initialDistance == distance && initialFallback == fallback
                    && initialTint == tint && initialLod == lod && initialServerDistance == serverDistance
                    && initialProfile.equals(name)) return;
            if (!mod.reloadConfig()) return;
            if (initialEnabled != enabled) mod.enabled = enabled;
            if (initialDistance != distance) mod.cacheRenderDistance = distance;
            if (initialFallback != fallback) mod.fallbackEnabled = fallback;
            if (initialTint != tint) mod.tintCachedTerrain = tint;
            if (initialLod != lod) mod.distantTerrainLod = lod;
            if (initialServerDistance != serverDistance) mod.integratedServerDistance = serverDistance;
            if (!initialProfile.equals(name)) mod.setCacheProfile(name);
            LiteLoader.getInstance().writeConfig(mod);
        }
    }

    static final class ProfileField extends GuiTextField {
        ProfileField(net.minecraft.client.gui.FontRenderer font, int width) {
            super(9, font, 12, 146, width, 18);
            setMaxStringLength(128);
            setValidator(CacheProfile::isValid);
        }

        @Override
        public void deleteFromCursor(int amount) {
            int cursor = getCursorPosition();
            if (cursor == getSelectionEnd() && Math.abs(amount) == 1) {
                if (amount < 0 && cursor > 0) amount = -Character.charCount(getText().codePointBefore(cursor));
                if (amount > 0 && cursor < getText().length()) amount = Character.charCount(getText().codePointAt(cursor));
            }
            super.deleteFromCursor(amount);
        }

        @Override
        public void moveCursorBy(int amount) {
            int pos = getSelectionEnd();
            if (Math.abs(amount) == 1 && pos + amount >= 0 && pos + amount <= getText().length()) {
                amount = getText().offsetByCodePoints(pos, amount) - pos;
            }
            super.moveCursorBy(amount);
        }
    }
}
