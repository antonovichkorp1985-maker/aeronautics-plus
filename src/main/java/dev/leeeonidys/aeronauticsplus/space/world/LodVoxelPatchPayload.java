package dev.leeeonidys.aeronauticsplus.space.world;

import dev.leeeonidys.aeronauticsplus.AeronauticsPlus;
import dev.leeeonidys.aeronauticsplus.client.LodHorizonClientRuntime;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Compact server -> client payload carrying a real-world sampled Minecraft/TFC voxel LOD patch.
 *
 * <p>Each cell in the {@code gridSize × gridSize} patch stores the real {@code ChunkGenerator}
 * surface elevation (metres) and packed RGB surface colour (from real biome/surface map colour)
 * at cell spacing {@code cellSizeMeters = 2^lodLevel}.</p>
 */
public record LodVoxelPatchPayload(
        String dimensionId,
        int lodLevel,
        int patchX,
        int patchZ,
        int cellSizeMeters,
        int gridSize,
        int seaLevel,
        int[] heights,
        int[] rgbColors) implements CustomPacketPayload {

    public static final int MAX_GRID_SIZE = 16;

    public static final Type<LodVoxelPatchPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(AeronauticsPlus.MODID, "lod_voxel_patch"));

    public static final StreamCodec<RegistryFriendlyByteBuf, LodVoxelPatchPayload> STREAM_CODEC =
            StreamCodec.of(
                    (buf, value) -> {
                        buf.writeUtf(value.dimensionId(), 128);
                        buf.writeVarInt(value.lodLevel());
                        buf.writeVarInt(value.patchX());
                        buf.writeVarInt(value.patchZ());
                        buf.writeVarInt(value.cellSizeMeters());
                        buf.writeVarInt(value.gridSize());
                        buf.writeVarInt(value.seaLevel());
                        buf.writeVarIntArray(value.heights());
                        buf.writeVarIntArray(value.rgbColors());
                    },
                    buf -> new LodVoxelPatchPayload(
                            buf.readUtf(128),
                            buf.readVarInt(),
                            buf.readVarInt(),
                            buf.readVarInt(),
                            buf.readVarInt(),
                            buf.readVarInt(),
                            buf.readVarInt(),
                            buf.readVarIntArray(MAX_GRID_SIZE * MAX_GRID_SIZE),
                            buf.readVarIntArray(MAX_GRID_SIZE * MAX_GRID_SIZE)));

    public LodVoxelPatchPayload {
        if (dimensionId == null || dimensionId.isBlank()) {
            throw new IllegalArgumentException("dimensionId must not be blank");
        }
        if (gridSize < 1 || gridSize > MAX_GRID_SIZE) {
            throw new IllegalArgumentException("gridSize out of range: " + gridSize);
        }
        int expected = gridSize * gridSize;
        if (heights == null || heights.length != expected || rgbColors == null || rgbColors.length != expected) {
            throw new IllegalArgumentException("heights and rgbColors must have length " + expected);
        }
    }

    /** World-space X origin of this patch in blocks. */
    public int originX() {
        return patchX * gridSize * cellSizeMeters;
    }

    /** World-space Z origin of this patch in blocks. */
    public int originZ() {
        return patchZ * gridSize * cellSizeMeters;
    }

    /** Total width of this patch in blocks. */
    public int patchSpanMeters() {
        return gridSize * cellSizeMeters;
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(LodVoxelPatchPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> LodHorizonClientRuntime.acceptServerPatch(payload));
    }
}
