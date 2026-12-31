package dev.leeeonidys.aeronauticsplus.space.world;

import dev.leeeonidys.aeronauticsplus.AeronauticsPlus;
import dev.leeeonidys.aeronauticsplus.space.core.VanillaDimensionPolicy;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityTravelToDimensionEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;

/**
 * Disables fantasy vanilla dimensions (The Nether and The End):
 * <ul>
 *   <li>Cancels all entity/player travel into {@code minecraft:the_nether} and {@code minecraft:the_end}.</li>
 *   <li>Prevents Nether portal ignition ({@link BlockEvent.PortalSpawnEvent}).</li>
 *   <li>Prevents inserting an Eye of Ender into an End Portal Frame.</li>
 * </ul>
 * Paired with empty datapack overrides for {@code minecraft:ruined_portals} and
 * {@code minecraft:strongholds} so portal structures never generate in the world.
 */
@EventBusSubscriber(modid = AeronauticsPlus.MODID, bus = EventBusSubscriber.Bus.GAME)
public final class VanillaDimensionsBlockEvents {
    private VanillaDimensionsBlockEvents() {
    }

    /** Returns {@code true} if the target dimension is blocked (Nether or End). */
    public static boolean isBlockedDimension(ResourceKey<Level> dimension) {
        return dimension != null && VanillaDimensionPolicy.isBlockedDimensionId(dimension.location().toString());
    }

    @SubscribeEvent
    public static void onEntityTravelToDimension(EntityTravelToDimensionEvent event) {
        if (isBlockedDimension(event.getDimension())) {
            event.setCanceled(true);
            if (event.getEntity() instanceof ServerPlayer player) {
                player.displayClientMessage(
                        Component.literal("§cNether and End travel are disabled in Aeronautics Plus."),
                        true);
            }
        }
    }

    @SubscribeEvent
    public static void onPortalSpawn(BlockEvent.PortalSpawnEvent event) {
        event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (event.getItemStack().is(Items.ENDER_EYE)
                && event.getLevel().getBlockState(event.getPos()).is(Blocks.END_PORTAL_FRAME)) {
            event.setCanceled(true);
            if (event.getEntity() instanceof ServerPlayer player) {
                player.displayClientMessage(
                        Component.literal("§cEnd portals are disabled in Aeronautics Plus."),
                        true);
            }
        }
    }
}
