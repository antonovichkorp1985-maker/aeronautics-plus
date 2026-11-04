package dev.leeeonidys.aeronauticsplus.space.world;

import dev.leeeonidys.aeronauticsplus.AeronauticsPlus;
import dev.leeeonidys.aeronauticsplus.client.MissionScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Server -> client acknowledgement of a confirmed mission burn.
 *  Carries burnId for correlation so late/stale responses are ignored. */
public record MissionBurnResultPayload(String trackId, String burnId, boolean success, String message)
        implements CustomPacketPayload {

    public static final Type<MissionBurnResultPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(AeronauticsPlus.MODID, "mission_burn_result"));
    public static final StreamCodec<RegistryFriendlyByteBuf, MissionBurnResultPayload> STREAM_CODEC =
            StreamCodec.of(
                    (buf, value) -> {
                        buf.writeUtf(value.trackId());
                        buf.writeUtf(value.burnId());
                        buf.writeBoolean(value.success());
                        buf.writeUtf(value.message());
                    },
                    buf -> new MissionBurnResultPayload(
                            buf.readUtf(256), buf.readUtf(64), buf.readBoolean(), buf.readUtf(512)));

    public MissionBurnResultPayload {
        if (trackId == null || trackId.isBlank() || trackId.length() > 256) {
            throw new IllegalArgumentException("Mission burn result track id is invalid");
        }
        if (burnId == null || burnId.isBlank() || burnId.length() > 64) {
            throw new IllegalArgumentException("Mission burn result burn id is invalid");
        }
        if (message == null || message.length() > 512) {
            throw new IllegalArgumentException("Mission burn result message is invalid");
        }
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(MissionBurnResultPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft.screen instanceof MissionScreen screen) {
                screen.onBurnResult(payload.trackId(), payload.burnId(), payload.success(), payload.message());
            }
        });
    }
}
