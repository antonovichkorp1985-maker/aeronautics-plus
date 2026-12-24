package dev.leeeonidys.aeronauticsplus.space.world;

import dev.leeeonidys.aeronauticsplus.AeronauticsPlus;
import dev.leeeonidys.aeronauticsplus.space.lod.HighSpeedThrottlePolicy;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Server-side NeoForge event hook for high-speed & high-altitude chunk-load throttling.
 * Delegates pure physics computation to {@link HighSpeedThrottlePolicy}.
 */
@EventBusSubscriber(modid = AeronauticsPlus.MODID, bus = EventBusSubscriber.Bus.GAME)
public final class HighSpeedChunkThrottleEvents {
    private static final Map<UUID, HighSpeedThrottlePolicy.ThrottleSnapshot> PLAYER_STATES =
            new ConcurrentHashMap<>();

    private HighSpeedChunkThrottleEvents() {
    }

    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        Entity craft = player.getVehicle() != null ? player.getVehicle() : player;
        Vec3 vTick = craft.getDeltaMovement();
        double speedMPerS = vTick.length() * 20.0;
        double altitudeM = Math.max(0.0, craft.getY() - player.level().getSeaLevel());
        int baseViewDistance = player.server.getPlayerList().getViewDistance();
        PLAYER_STATES.put(player.getUUID(),
                HighSpeedThrottlePolicy.evaluate(speedMPerS, altitudeM, baseViewDistance));
    }

    public static HighSpeedThrottlePolicy.ThrottleSnapshot stateOf(UUID playerId) {
        return PLAYER_STATES.get(playerId);
    }
}
