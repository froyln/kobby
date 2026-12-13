package dev.froyln.kobby;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class ConfigReloadTest {
    @Rule public final TemporaryFolder temporary = new TemporaryFolder();

    private final LiteModKobby mod = new LiteModKobby();

    private void reload(String json, long modified) throws Exception {
        File file = new File(temporary.getRoot(), "bobby112.json");
        Files.write(file.toPath(), json.getBytes(StandardCharsets.UTF_8));
        assertTrue(file.setLastModified(modified));
        Field path = LiteModKobby.class.getDeclaredField("configFile");
        path.setAccessible(true);
        path.set(mod, file);
        Method reload = LiteModKobby.class.getDeclaredMethod("reloadConfig");
        reload.setAccessible(true);
        reload.invoke(mod);
    }

    @Test public void reloadsRestoredBackupWithOlderTimestamp() throws Exception {
        reload("{\"enabled\":false}", 20000);
        assertFalse(mod.enabled);
        reload("{\"enabled\":true}", 10000);
        assertTrue(mod.enabled);
    }

    @Test public void rejectsMistypedBooleanWithoutApplyingOtherSettings() throws Exception {
        reload("{\"enabled\":\"treu\",\"cacheRenderDistance\":32}", 20000);
        assertTrue(mod.enabled);
        assertEquals(16, mod.cacheRenderDistance);
    }

    @Test public void loaderValidatesBeforeMutatingLiveSettings() {
        com.google.gson.GsonBuilder builder = new com.google.gson.GsonBuilder();
        mod.setupGsonSerialiser(builder);
        com.google.gson.Gson loader = builder.create();
        try {
            loader.fromJson("{\"cacheRenderDistance\":32,\"enabled\":\"treu\"}", LiteModKobby.class);
            fail("invalid startup settings accepted");
        } catch (com.google.gson.JsonParseException expected) {
            assertEquals(16, mod.cacheRenderDistance);
            assertTrue(mod.enabled);
        }
        assertSame(mod, loader.fromJson("{\"enabled\":false}", LiteModKobby.class));
        assertFalse(mod.enabled);
        assertTrue(loader.toJson(mod).contains("\"enabled\":false"));
    }

    @Test public void explicitNullDoesNotResetSettings() throws Exception {
        reload("{\"enabled\":false}", 1000);
        reload("{\"enabled\":null,\"fallbackEnabled\":true}", 2000);
        assertFalse(mod.enabled);
        assertFalse(mod.fallbackEnabled);
        reload("{\"cacheRenderDistance\":null,\"fallbackEnabled\":true}", 3000);
        assertFalse(mod.fallbackEnabled);
    }

    @Test public void detectsEditsWithUnchangedTimestamp() throws Exception {
        reload("{\"enabled\":false}", 1000);
        reload("{\"enabled\":true}", 1000);
        assertTrue(mod.enabled);
    }

    @Test public void retriesAfterPartialWrite() throws Exception {
        reload("{\"enabled\":false}", 1000);
        reload("{", 2000);
        assertFalse(mod.enabled);
        reload("{\"enabled\":true}", 2000);
        assertTrue(mod.enabled);
    }

    @Test public void rejectsNonStringProfiles() throws Exception {
        reload("{\"cacheProfile\":123,\"enabled\":false}", 1000);
        assertEquals("", mod.cacheProfile);
        assertTrue(mod.enabled);
    }

    @Test public void rejectsDuplicateKeys() throws Exception {
        reload("{\"enabled\":true,\"enabled\":false,\"cacheRenderDistance\":32}", 1000);
        assertTrue(mod.enabled);
        assertEquals(16, mod.cacheRenderDistance);
    }

    @Test public void startupRejectsDataAfterTheObject() {
        com.google.gson.GsonBuilder builder = new com.google.gson.GsonBuilder();
        mod.setupGsonSerialiser(builder);
        try {
            builder.create().fromJson("{\"enabled\":false} garbage", LiteModKobby.class);
            fail("trailing input accepted");
        } catch (com.google.gson.JsonParseException expected) {
            assertTrue(mod.enabled);
        }
    }

    @Test public void rejectsWrappedLiveDistance() throws Exception {
        reload("{\"integratedServerDistance\":4294967299}", 1000);
        assertEquals(0, mod.integratedServerDistance);
    }

    @Test public void rejectsFractionalDistance() throws Exception {
        reload("{\"integratedServerDistance\":6.9}", 1000);
        assertEquals(0, mod.integratedServerDistance);
    }

    @Test public void rejectsUnquotedNames() throws Exception {
        reload("{enabled:false}", 1000);
        assertTrue(mod.enabled);
    }

    @Test public void rejectsBareProfile() throws Exception {
        reload("{\"cacheProfile\":world}", 1000);
        assertEquals("", mod.cacheProfile);
    }

    @Test public void restoreBeforeNextPollWinsOverLocalWrite() throws Exception {
        reload("{\"enabled\":true}", 1000);
        mod.enabled = false;
        com.google.gson.GsonBuilder builder = new com.google.gson.GsonBuilder();
        mod.setupGsonSerialiser(builder);
        builder.create().toJson(mod);
        reload("{\"enabled\":true}", 1000);
        assertTrue(mod.enabled);
    }

    @Test public void rejectsQuotedDistance() throws Exception {
        reload("{\"cacheRenderDistance\":\"64\"}", 1000);
        assertEquals(16, mod.cacheRenderDistance);
    }

    @Test public void omittedProfileKeepsNamespaceUntilExplicitlyCleared() throws Exception {
        try {
            reload("{\"cacheProfile\":\"alpha\"}", 1000);
            reload("{\"enabled\":false}", 2000);
            assertEquals("alpha", mod.cacheProfile);
            reload("{\"cacheProfile\":\"\"}", 3000);
            assertEquals("", mod.cacheProfile);
        } finally {
            mod.setCacheProfile("");
        }
    }

    @Test public void preservesUnknownFieldsWhenSaving() throws Exception {
        reload("{\"future\":{\"option\":7}}", 1000);
        com.google.gson.GsonBuilder builder = new com.google.gson.GsonBuilder();
        mod.setupGsonSerialiser(builder);
        assertTrue(builder.create().toJson(mod).contains("\"option\":7"));
    }

    @Test public void malformedExternalFileBlocksLocalSavesUntilRepaired() throws Exception {
        reload("{", 1000);
        assertFalse(mod.reloadConfig());
        reload("{}", 1000);
        assertTrue(mod.reloadConfig());
    }
}
