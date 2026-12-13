package dev.froyln.kobby.cache;

import java.io.*;
import net.minecraft.nbt.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class TerrainNbtTest {
    @Test public void acceptsEverySupportedPayloadType() throws Exception {
        NBTTagCompound root = new NBTTagCompound();
        root.setByte("byte", (byte) 1); root.setShort("short", (short) 2);
        root.setInteger("int", 3); root.setLong("long", 4);
        root.setFloat("float", 5); root.setDouble("double", 6);
        root.setByteArray("bytes", new byte[]{1, 2}); root.setString("string", "abcdefghijkl");
        NBTTagList list = new NBTTagList(); list.appendTag(new NBTTagInt(7)); root.setTag("list", list);
        root.setTag("empty", new NBTTagList()); root.setTag("compound", new NBTTagCompound());
        root.setIntArray("ints", new int[]{8, 9}); root.setTag("longs", new NBTTagLongArray(new long[]{10, 11}));
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) { CompressedStreamTools.write(root, out); }
        assertEquals(root, TerrainNbt.read(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray()))));
    }

    @Test public void rejectsArrayOverflowNegativeAndTruncatedLengths() throws Exception {
        for (int type : new int[]{7, 11, 12}) for (int count : new int[]{Integer.MAX_VALUE, 1 << 29, -1, 4}) {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (DataOutputStream out = new DataOutputStream(bytes)) {
                out.writeByte(10); out.writeUTF(""); out.writeByte(type); out.writeUTF("bad");
                out.writeInt(count); out.writeByte(0);
            }
            reject(bytes.toByteArray());
        }
    }

    @Test public void rejectsInvalidListsAndExcessiveDepth() throws Exception {
        for (int type : new int[]{0, 13}) {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (DataOutputStream out = new DataOutputStream(bytes)) {
                out.writeByte(10); out.writeUTF(""); out.writeByte(9); out.writeUTF("bad");
                out.writeByte(type); out.writeInt(1); out.writeByte(0);
            }
            reject(bytes.toByteArray());
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            out.writeByte(10); out.writeUTF("");
            for (int i = 0; i < 513; i++) { out.writeByte(10); out.writeUTF("nested"); }
            for (int i = 0; i < 514; i++) out.writeByte(0);
        }
        reject(bytes.toByteArray());
    }

    private static void reject(byte[] bytes) throws Exception {
        try {
            TerrainNbt.read(new DataInputStream(new ByteArrayInputStream(bytes)));
            fail("malformed NBT was admitted");
        } catch (IOException expected) { assertNotNull(expected.getMessage()); }
    }

    @Test public void rejectsVersionsThatWouldBeCoercedToZero() {
        NBTTagCompound root = new NBTTagCompound();
        NBTTagCompound level = new NBTTagCompound();
        level.setInteger("xPos", 0);
        level.setInteger("zPos", 0);
        level.setIntArray("HeightMap", new int[256]);
        level.setByteArray("Biomes", new byte[256]);
        level.setTag("Sections", new NBTTagList());
        root.setTag("Level", level);
        assertTrue(TerrainNbt.sanitize(root, 0, 0));
        root.setString("DataVersion", "4000");
        assertFalse(TerrainNbt.sanitize(root, 0, 0));
    }

    @Test public void rejectsBytesAfterRootCompound() throws Exception {
        reject(new byte[]{10, 0, 0, 0, 1});
    }

    @Test public void acceptsMissingButNotNegativeVersions() {
        NBTTagCompound root = FallbackWorldTest.terrain(0, 0);
        root.removeTag("DataVersion");
        assertTrue(TerrainNbt.sanitize(root, 0, 0));
        root.setInteger("DataVersion", -1);
        assertFalse(TerrainNbt.sanitize(root, 0, 0));
    }

    @Test public void acceptsUnknownBiomeSentinelAndRejectsUnregisteredIds() {
        net.minecraft.init.Bootstrap.register();
        NBTTagCompound root = FallbackWorldTest.terrain(0, 0);
        byte[] biomes = root.getCompoundTag("Level").getByteArray("Biomes");
        biomes[0] = (byte) 255;
        assertTrue(TerrainNbt.sanitize(root, 0, 0));
        biomes[0] = (byte) 254;
        assertFalse(TerrainNbt.sanitize(root, 0, 0));
    }

    @Test public void rejectsRepeatedVersionTags() throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            out.writeByte(10);
            out.writeUTF("");
            for (int value : new int[]{4000, 1343}) {
                out.writeByte(3);
                out.writeUTF("DataVersion");
                out.writeInt(value);
            }
            out.writeByte(0);
        }
        reject(bytes.toByteArray());
    }
}
