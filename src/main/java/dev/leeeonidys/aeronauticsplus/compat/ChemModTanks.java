package dev.leeeonidys.aeronauticsplus.compat;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import java.util.ArrayList;
import java.util.List;

/** Lightweight ChemMod tank detection for the vessel scanner.
 *  Uses block name heuristics since FluidHandler capabilities vary by Fo version.
 *  Actual fluid read is deferred to when ChemMod APIs are available. */
public final class ChemModTanks {

    private ChemModTanks() {
    }

    /** Check if a block at pos is a ChemMod tank (naming heuristic). */
    public static boolean isTankBlock(Level level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        try {
            return state.getBlock().toString().toLowerCase().contains("tank")
                    || state.getBlock().toString().toLowerCase().contains("vessel");
        } catch (Exception e) {
            return false;
        }
    }

    /** Scan a column of blocks (pos + up to 2 margin vertical) for ChemMod tanks. */
    public static List<BlockPos> scanTankColumn(Level level, BlockPos pos) {
        List<BlockPos> tanks = new ArrayList<>();
        for (int y = -2; y <= 2; y++) {
            BlockPos check = pos.above(y);
            if (isTankBlock(level, check)) {
                tanks.add(check);
            }
        }
        return tanks;
    }
}