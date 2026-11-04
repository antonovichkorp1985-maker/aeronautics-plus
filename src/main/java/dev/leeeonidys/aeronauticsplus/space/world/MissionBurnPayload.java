package dev.leeeonidys.aeronauticsplus.space.world;

import dev.leeeonidys.aeronauticsplus.AeronauticsPlus;
import dev.leeeonidys.aeronauticsplus.space.core.BurnAim;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Client intent to execute one confirmed burn on a selected orbit-map vessel.
 *  The server re-validates everything; the client never sends authoritative state. */
public record MissionBurnPayload(String trackId, long revision, String burnId,
                                 double durationSeconds, String aimName)
        implements CustomPacketPayload {

    public static final Type<MissionBurnPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(AeronauticsPlus.MODID, "mission_burn"));
    public static final StreamCodec<RegistryFriendlyByteBuf, MissionBurnPayload> STREAM_CODEC =
            StreamCodec.of(
                    (buf, value) -> {
                        buf.writeUtf(value.trackId());
                        buf.writeLong(value.revision());
                        buf.writeUtf(value.burnId());
                        buf.writeDouble(value.durationSeconds());
                        buf.writeUtf(value.aimName());
                    },
                    buf -> new MissionBurnPayload(
                            buf.readUtf(256), buf.readLong(), buf.readUtf(256),
                            buf.readDouble(), buf.readUtf(64)));

    public MissionBurnPayload {
        if (trackId == null || trackId.isBlank() || trackId.length() > 256) {
            throw new IllegalArgumentException("Mission burn track id is invalid");
        }
        if (revision < 0L) {
            throw new IllegalArgumentException("Mission burn revision is invalid");
        }
        if (burnId == null || burnId.isBlank() || burnId.length() > 64) {
            throw new IllegalArgumentException("Mission burn id is invalid");
        }
        if (durationSeconds < 0.0 || !Double.isFinite(durationSeconds)) {
            throw new IllegalArgumentException("Mission burn duration is invalid");
        }
        try {
            BurnAim.valueOf(aimName);
        } catch (IllegalArgumentException badAim) {
            throw new IllegalArgumentException("Mission burn aim is invalid");
        }
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(MissionBurnPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            Player player = context.player();
            if (!(player instanceof ServerPlayer serverPlayer)) {
                return;
            }
            ServerLevel overworld = serverPlayer.server.getLevel(Level.OVERWORLD);
            if (overworld == null) {
                serverPlayer.displayClientMessage(
                        Component.literal("Орбитальная карта недоступна."), true);
                return;
            }
            OrbitMapData.BurnResult result = OrbitMapData.get(overworld)
                    .executeBurn(payload.trackId(), payload.revision(), payload.burnId(),
                            payload.durationSeconds(), BurnAim.valueOf(payload.aimName()));
            PacketDistributor.sendToPlayer(serverPlayer,
                    new MissionBurnResultPayload(payload.trackId(), payload.burnId(),
                            result.success(), result.message()));
        });
    }
}
