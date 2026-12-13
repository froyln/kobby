package dev.froyln.kobby.cache;

import net.minecraft.util.math.ChunkPos;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class DistantTerrainTest {
    @Test
    public void lodStartsAtTwelveAndStopsAtVisibleDistance() {
        assertFalse(DistantTerrain.inBand(ChunkPos.asLong(-11, 0), 0, 0, 16));
        assertTrue(DistantTerrain.inBand(ChunkPos.asLong(-12, 12), 0, 0, 16));
        assertTrue(DistantTerrain.inBand(ChunkPos.asLong(0, -16), 0, 0, 16));
        assertFalse(DistantTerrain.inBand(ChunkPos.asLong(0, -17), 0, 0, 16));
        assertFalse(DistantTerrain.inBand(ChunkPos.asLong(-12, 12), -1, 1, 16));
    }

    @Test
    public void outerBandCoversOnlyColumnsPastNativeDistanceThrough128() {
        assertFalse(DistantTerrain.inOuterBand(ChunkPos.asLong(32, 0), 0, 0, 32, 128));
        assertTrue(DistantTerrain.inOuterBand(ChunkPos.asLong(-33, 0), 0, 0, 32, 128));
        assertTrue(DistantTerrain.inOuterBand(ChunkPos.asLong(-128, 128), 0, 0, 32, 128));
        assertFalse(DistantTerrain.inOuterBand(ChunkPos.asLong(129, 0), 0, 0, 32, 128));
        assertFalse(DistantTerrain.inOuterBand(ChunkPos.asLong(33, 0), 0, 0, 32, 0));
        assertFalse(DistantTerrain.inOuterBand(ChunkPos.asLong(0, 0), 0, 0, -3, 0));
    }

    @Test
    public void farSamplePreservesHeight256AndMaterialColor() {
        Bootstrap.register();
        Chunk chunk = new Chunk(null, -128, 0);
        assertEquals(0L, DistantTerrain.sampleFar(chunk));
        ExtendedBlockStorage top = new ExtendedBlockStorage(240, false);
        chunk.getBlockStorageArray()[15] = top;
        top.set(8, 15, 8, Blocks.STONE.getDefaultState());
        long sample = DistantTerrain.sampleFar(chunk);
        assertEquals(256L, sample >>> 24);
        assertEquals(Blocks.STONE.getDefaultState().getMaterial().getMaterialMapColor().colorValue, sample & 0xffffffL);
    }

    @Test
    public void wallsMeetNeighborSurfacesAndUseShortSkirtsAtOpenEdges() {
        assertEquals(62, DistantTerrain.wallBottom(70, 62));
        assertEquals(66, DistantTerrain.wallBottom(70, 0));
        assertEquals(0, DistantTerrain.wallBottom(2, 0));
    }

    @Test public void sparseSurfaceSurvivesMissedSampleCenters() {
        Bootstrap.register();
        Chunk chunk = new Chunk(null, 14, 0);
        ExtendedBlockStorage section = new ExtendedBlockStorage(0, true);
        chunk.getBlockStorageArray()[0] = section;
        section.set(0, 3, 0, Blocks.STONE.getDefaultState());
        assertEquals(4, new DistantTerrain.Surface(chunk).maxHeight);
    }

    @Test public void farTilesPreserveNegativeEdgesMissesAndPruning() {
        DistantTerrain.clearFar();
        try {
            for (int x = -17; x <= 16; x++) {
                DistantTerrain.putFar(ChunkPos.asLong(x, -33), (long) (x + 18) << 24);
            }
            for (int x = -17; x <= 16; x++) assertEquals(x + 18, DistantTerrain.farHeight(x, -33));
            long key = ChunkPos.asLong(-1, -33);
            DistantTerrain.putFar(key, 0);
            assertTrue(DistantTerrain.hasFar(key));
            assertEquals(0, DistantTerrain.farHeight(-1, -33));
            DistantTerrain.pruneFar(0, 0, 32, 33);
            assertEquals(34, DistantTerrain.farHeight(16, -33));
            DistantTerrain.pruneFar(0, 0, 32, 0);
            assertFalse(DistantTerrain.hasFar(key));
            assertEquals(0, DistantTerrain.farHeight(16, -33));
        } finally {
            DistantTerrain.clearFar();
        }
    }

    @Test public void farSamplingFindsTerrainBeyondAnEmptyCenter() {
        Bootstrap.register();
        Chunk chunk = new Chunk(null, 44, 0);
        ExtendedBlockStorage section = new ExtendedBlockStorage(0, true);
        chunk.getBlockStorageArray()[0] = section;
        section.set(0, 3, 0, Blocks.STONE.getDefaultState());
        assertEquals(4, DistantTerrain.sampleFar(chunk) >>> 24);
        section.set(8, 1, 8, Blocks.STONE.getDefaultState());
        assertEquals(2, DistantTerrain.sampleFar(chunk) >>> 24);
    }
}
