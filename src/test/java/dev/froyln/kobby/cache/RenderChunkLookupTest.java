package dev.froyln.kobby.cache;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.multiplayer.ChunkProviderClient;
import net.minecraft.world.chunk.Chunk;
import org.junit.Before;
import org.junit.After;
import org.junit.Test;
import static org.junit.Assert.*;

public class RenderChunkLookupTest {
    @Before
    public void reset() {
        ChunkCache.setEnabled(false);
        ChunkCache.setEnabled(true);
        ChunkCache.begin(null);
        ChunkCache.updateWindow(0, 0, 4, new LongOpenHashSet());
    }
    @After
    public void clear() { ChunkCache.setEnabled(false); ChunkCache.setEnabled(true); }

    @Test
    public void cachedCenterCanMeshWithoutUnknownNeighbors() {
        ChunkProviderClient provider = new ChunkProviderClient(null);
        ChunkCache.store(null, new Chunk(null, 0, 0));
        assertTrue(RenderChunkLookup.hasRenderNeighbor(null, provider, 0, 0, 1, 0));
        assertTrue(provider.getLoadedChunk(1, 0) == null);
    }

    @Test
    public void emptyRenderSectionsCanBridgeUnvisitedGapsWithinTheWindow() {
        ChunkProviderClient provider = new ChunkProviderClient(null);
        assertTrue(RenderChunkLookup.hasRenderNeighbor(null, provider, 0, 0, 1, 0));
        assertNull(provider.getLoadedChunk(0, 0));
        assertFalse(RenderChunkLookup.hasRenderNeighbor(null, provider, 10, 0, 11, 0));
        ChunkCache.setEnabled(false);
        assertFalse(RenderChunkLookup.hasRenderNeighbor(null, provider, 0, 0, 1, 0));
        ChunkCache.setEnabled(true);
        ChunkCache.updateWindow(0, 0, 4, new LongOpenHashSet());
        ChunkCache.store(null, new Chunk(null, 0, 0));
        provider.loadChunk(0, 0);
        assertTrue(RenderChunkLookup.hasRenderNeighbor(null, provider, 0, 0, 1, 0));
        ChunkCache.setEnabled(false);
        assertFalse(RenderChunkLookup.hasRenderNeighbor(null, provider, 0, 0, 1, 0));
        provider.loadChunk(1, 0);
        assertTrue(RenderChunkLookup.hasRenderNeighbor(null, provider, 0, 0, 1, 0));
    }
    @Test
    public void renderCameraWinsOverStationaryPlayerAndFallsBackSafely() {
        net.minecraft.entity.Entity player = new CameraEntity();
        net.minecraft.entity.Entity camera = new CameraEntity();
        camera.posX = 320;
        assertSame(camera, RenderChunkLookup.camera(camera, player));
        assertEquals(320, RenderChunkLookup.camera(camera, player).posX, 0);
        assertEquals(0, player.posX, 0);
        assertSame(player, RenderChunkLookup.camera(null, player));
        assertNull(RenderChunkLookup.camera((net.minecraft.entity.Entity) null, null));
    }

    @Test
    public void connectsSparseCachedIslandsWithBoundedRenderOnlyColumns() {
        it.unimi.dsi.fastutil.longs.LongSet columns = RenderChunkLookup.connectedColumns(
                new long[]{net.minecraft.util.math.ChunkPos.asLong(8, 0)}, 0, 0, 10);
        assertEquals(9, columns.size());
        for (int x = 0; x <= 8; x++) assertTrue(columns.contains(net.minecraft.util.math.ChunkPos.asLong(x, 0)));
        assertTrue(RenderChunkLookup.connectedColumns(new long[0], 0, 0, 10).isEmpty());
        assertTrue(RenderChunkLookup.connectedColumns(new long[]{net.minecraft.util.math.ChunkPos.asLong(34, 0)}, 0, 0, 100).isEmpty());
        assertEquals(1, RenderChunkLookup.connectedColumns(new long[]{net.minecraft.util.math.ChunkPos.asLong(Integer.MAX_VALUE, Integer.MIN_VALUE)}, Integer.MAX_VALUE, Integer.MIN_VALUE, 10).size());
    }

    private static class CameraEntity extends net.minecraft.entity.Entity {
        CameraEntity() { super(null); }
        protected void entityInit() {}
        protected void readEntityFromNBT(net.minecraft.nbt.NBTTagCompound tag) {}
        protected void writeEntityToNBT(net.minecraft.nbt.NBTTagCompound tag) {}
    }

    @Test public void oppositeCornersUseConnectedDiagonalPaths() {
        it.unimi.dsi.fastutil.longs.LongSet columns = RenderChunkLookup.connectedColumns(new long[]{
                net.minecraft.util.math.ChunkPos.asLong(33, 33),
                net.minecraft.util.math.ChunkPos.asLong(-33, -33)}, 0, 0, 33);
        assertTrue(columns.size() < 200);
        for (int i = -33; i < 33; i++) {
            assertTrue(columns.contains(net.minecraft.util.math.ChunkPos.asLong(i, i)));
            assertTrue(columns.contains(net.minecraft.util.math.ChunkPos.asLong(i + 1, i)));
        }
    }

    @Test public void accessOrderCannotChangeBridgeMembership() {
        long a = net.minecraft.util.math.ChunkPos.asLong(1, 3);
        long b = net.minecraft.util.math.ChunkPos.asLong(8, 6);
        assertEquals(RenderChunkLookup.connectedColumns(new long[]{a, b}, 0, 0, 32),
                RenderChunkLookup.connectedColumns(new long[]{b, a}, 0, 0, 32));
    }

    @Test public void shallowSightLinesHaveAnUpperAndLowerBridge() {
        for (int sign : new int[]{-1, 1}) {
            long target = net.minecraft.util.math.ChunkPos.asLong(22, sign);
            it.unimi.dsi.fastutil.longs.LongSet path = RenderChunkLookup.connectedColumns(new long[]{target}, 0, 0, 32);
            for (int x = 1; x < 22; x++) {
                assertTrue(path.contains(net.minecraft.util.math.ChunkPos.asLong(x, 0)));
                assertTrue(path.contains(net.minecraft.util.math.ChunkPos.asLong(x, sign)));
            }
        }
    }
}
