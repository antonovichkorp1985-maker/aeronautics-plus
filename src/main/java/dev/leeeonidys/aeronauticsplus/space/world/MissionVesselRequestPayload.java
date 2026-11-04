package dev.leeeonidys.aeronauticsplus.space.world;

import dev.leeeonidys.aeronauticsplus.AeronauticsPlus;
import dev.leeeonidys.aeronauticsplus.space.core.FlightLoop;
import dev.leeeonidys.aeronauticsplus.space.core.OrbitMapTrack;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Client requests the compiled vessel data for a selected orbit-map track,
 *  so the mission screen can preview a burn on the real vessel state. */
public record MissionVesselRequestPayload(String trackId) implements CustomPacketPayload {

    public static final Type<MissionVesselRequestPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(AeronauticsPlus.MODID, "mission_vessel_request"));
    public static final StreamCodec<RegistryFriendlyByteBuf, MissionVesselRequestPayload> STREAM_CODEC =
            StreamCodec.of(
                    (buf, value) -> buf.writeUtf(value.trackId()),
                    buf -> new MissionVesselRequestPayload(buf.readUtf(256)));

    public MissionVesselRequestPayload {
        if (trackId == null || trackId.isBlank() || trackId.length() > 256) {
            throw new IllegalArgumentException("Mission vessel request track id is invalid");
        }
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(MissionVesselRequestPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            Player player = context.player();
            if (!(player instanceof ServerPlayer serverPlayer)) {
                return;
            }
            ServerLevel overworld = serverPlayer.server.getLevel(Level.OVERWORLD);
            if (overworld == null) {
                return;
            }
            OrbitMapData mapData = OrbitMapData.get(overworld);
            FlightLoop found = mapData.findLoop(payload.trackId());
            if (found == null) {
                return;
            }
            String partsPayload = FlightCodec.encodeFlying(found);
            var pad = found.padLeft().origin();
            var vessel = found.vessel();
            var orbit = vessel.orbit();
            PacketDistributor.sendToPlayer(serverPlayer,
                    new MissionVesselDataPayload(
                            payload.trackId(),
                            vessel.id(),
                            partsPayload,
                            pad.x(), pad.y(), pad.z(),
                            orbit.centralBody().id(),
                            orbit.positionMeters().x(), orbit.positionMeters().y(), orbit.positionMeters().z(),
                            orbit.velocityMetersPerSecond().x(), orbit.velocityMetersPerSecond().y(), orbit.velocityMetersPerSecond().z(),
                            orbit.epochSeconds(), mapData.mapRevision()));
        });
    }
}
