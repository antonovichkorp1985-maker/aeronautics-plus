package dev.leeeonidys.aeronauticsplus.space.world.earth;

import dev.leeeonidys.aeronauticsplus.AeronauticsPlus;
import dev.leeeonidys.aeronauticsplus.client.LodHorizonRenderer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Server-to-client sync packet carrying the player's active 1:1 vertical stratum offset
 * ({@code stratumOffsetY = activeStratum * 1024}) so {@link LodHorizonRenderer} keeps the
 * 180 km Voxel LOD horizon visually locked to the live materialized stratum blocks.
 */
public record CubicStratumSyncPayload(
        String dimensionId,
        int activeStratum,
        int stratumOffsetY) implements CustomPacketPayload {

    public static final Type<CubicStratumSyncPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(AeronauticsPlus.MODID, "cubic_stratum_sync"));

    public static final StreamCodec<FriendlyByteBuf, CubicStratumSyncPayload> STREAM_CODEC =
            new StreamCodec<>() {
                @Override
                public CubicStratumSyncPayload decode(FriendlyByteBuf buf) {
                    String dim = buf.readUtf(128);
                    int stratum = buf.readVarInt();
                    int offsetY = buf.readVarInt();
                    return new CubicStratumSyncPayload(dim, stratum, offsetY);
                }

                @Override
                public void encode(FriendlyByteBuf buf, CubicStratumSyncPayload p) {
                    buf.writeUtf(p.dimensionId(), 128);
                    buf.writeVarInt(p.activeStratum());
                    buf.writeVarInt(p.stratumOffsetY());
                }
            };

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(CubicStratumSyncPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> LodHorizonRenderer.setActiveStratumOffsetY(payload.stratumOffsetY()));
    }
}
