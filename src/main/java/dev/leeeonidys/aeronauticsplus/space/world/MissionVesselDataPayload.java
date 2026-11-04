package dev.leeeonidys.aeronauticsplus.space.world;

import dev.leeeonidys.aeronauticsplus.AeronauticsPlus;
import dev.leeeonidys.aeronauticsplus.client.MissionClient;
import dev.leeeonidys.aeronauticsplus.client.MissionScreen;
import dev.leeeonidys.aeronauticsplus.space.world.FlightCodec;
import dev.leeeonidys.aeronauticsplus.space.compile.GridPos;
import dev.leeeonidys.aeronauticsplus.space.compile.VesselBlockCompiler;
import dev.leeeonidys.aeronauticsplus.space.compile.VesselBlockGrid;
import dev.leeeonidys.aeronauticsplus.space.core.BurnAim;
import dev.leeeonidys.aeronauticsplus.space.core.CelestialBody;
import dev.leeeonidys.aeronauticsplus.space.core.MissionEvent;
import dev.leeeonidys.aeronauticsplus.space.core.MissionPlan;
import dev.leeeonidys.aeronauticsplus.space.core.MissionTarget;
import dev.leeeonidys.aeronauticsplus.space.core.OrbitState;
import dev.leeeonidys.aeronauticsplus.space.core.SolarSystem;
import dev.leeeonidys.aeronauticsplus.space.core.Vector3d;
import dev.leeeonidys.aeronauticsplus.space.core.VesselCompilation;
import dev.leeeonidys.aeronauticsplus.space.core.VesselState;
import net.minecraft.client.Minecraft;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.List;

/** Server response with the compiled vessel data for a selected orbit-map track.
 *  The client reconstructs a {@link VesselState} for preview without touching live flight. */
public record MissionVesselDataPayload(
        String trackId, String vesselId, String partsPayload,
        double padX, double padY, double padZ,
        String bodyId,
        double posX, double posY, double posZ,
        double velX, double velY, double velZ,
        double epoch, long revision)
        implements CustomPacketPayload {

    public static final Type<MissionVesselDataPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(AeronauticsPlus.MODID, "mission_vessel_data"));
    public static final StreamCodec<RegistryFriendlyByteBuf, MissionVesselDataPayload> STREAM_CODEC =
            StreamCodec.of(
                    (buf, value) -> {
                        buf.writeUtf(value.trackId());
                        buf.writeUtf(value.vesselId());
                        buf.writeUtf(value.partsPayload());
                        buf.writeDouble(value.padX());
                        buf.writeDouble(value.padY());
                        buf.writeDouble(value.padZ());
                        buf.writeUtf(value.bodyId());
                        buf.writeDouble(value.posX());
                        buf.writeDouble(value.posY());
                        buf.writeDouble(value.posZ());
                        buf.writeDouble(value.velX());
                        buf.writeDouble(value.velY());
                        buf.writeDouble(value.velZ());
                        buf.writeDouble(value.epoch());
                        buf.writeLong(value.revision());
                    },
                    buf -> new MissionVesselDataPayload(
                            buf.readUtf(256), buf.readUtf(256), buf.readUtf(4096),
                            buf.readDouble(), buf.readDouble(), buf.readDouble(),
                            buf.readUtf(64),
                            buf.readDouble(), buf.readDouble(), buf.readDouble(),
                            buf.readDouble(), buf.readDouble(), buf.readDouble(),
                            buf.readDouble(), buf.readLong()));

    public MissionVesselDataPayload {
        if (trackId == null || trackId.isBlank() || trackId.length() > 256) {
            throw new IllegalArgumentException("Mission vessel data track id is invalid");
        }
        if (vesselId == null || vesselId.isBlank() || vesselId.length() > 128) {
            throw new IllegalArgumentException("Mission vessel data vessel id is invalid");
        }
        if (partsPayload == null || partsPayload.length() > 4096) {
            throw new IllegalArgumentException("Mission vessel data parts payload is invalid");
        }
        if (bodyId == null || bodyId.isBlank()) {
            throw new IllegalArgumentException("Mission vessel data body id is invalid");
        }
        if (revision < 0L) {
            throw new IllegalArgumentException("Mission vessel data revision is invalid");
        }
    }

    /** Reconstruct the vessel orbit from the payload data. */
    public OrbitState orbit() {
        CelestialBody body = SolarSystem.body(bodyId());
        return new OrbitState(
                body,
                new Vector3d(posX(), posY(), posZ()),
                new Vector3d(velX(), velY(), velZ()),
                epoch());
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(MissionVesselDataPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft.screen instanceof MissionScreen) {
                return;
            }
            try {
                GridPos pad = new GridPos((int) payload.padX(), (int) payload.padY(), (int) payload.padZ());
                VesselBlockGrid grid = FlightCodec.flyingGrid(payload.partsPayload(), pad);
                VesselCompilation compiled = VesselBlockCompiler.analyze(grid);
                VesselState state = compiled.toVesselState(payload.vesselId(), payload.orbit());
                MissionTarget target = new MissionTarget(
                        payload.vesselId(), compiled, state, payload.trackId(), payload.revision());
                MissionPlan plan = new MissionPlan("burn", List.of(
                        MissionEvent.burn("burn", 5.0, BurnAim.PROGRADE)));
                minecraft.setScreen(new MissionScreen(target, plan));
            } catch (RuntimeException ignored) {
                // Corrupt vessel data — leave the screen unchanged.
            }
        });
    }
}
