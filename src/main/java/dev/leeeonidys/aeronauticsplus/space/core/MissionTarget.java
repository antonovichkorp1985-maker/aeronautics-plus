package dev.leeeonidys.aeronauticsplus.space.core;

import dev.leeeonidys.aeronauticsplus.space.compile.SpaceBodies;

/**
 * Stage 4B: one concrete vessel the mission screen previews, plus its stable id.
 * Holds no reference to live flight: preview runs a plan against an immutable
 * {@link VesselState} copy, so the world entity and orbit map are never touched.
 */
public record MissionTarget(String vesselId, VesselCompilation compilation, VesselState initial,
                            String trackId, long revision) {

    /** No vessel picked yet: preview stays disabled and the screen shows the empty state. */
    public static MissionTarget empty() {
        return new MissionTarget(null, null, null, null, 0L);
    }

    /** Compile the selected vessel for preview on a canonical parking orbit, if it can launch. */
    public static MissionTarget of(String id, VesselCompilation compiled) {
        String vesselId = id == null || id.isBlank() ? "vessel" : id;
        VesselState state = null;
        if (compiled != null && compiled.isLaunchable()) {
            try {
                state = compiled.toVesselState(vesselId, SpaceBodies.parkingOrbit());
            } catch (IllegalStateException notLaunchable) {
                state = null;
            }
        }
        return new MissionTarget(vesselId, compiled, state, vesselId, 0L);
    }

    /** Track id used to address this vessel on the server orbit map. */
    public String trackId() {
        return trackId == null || trackId.isBlank() ? vesselId : trackId;
    }

    /** Discrete map revision observed when the vessel was selected; used for stale checks. */
    public long revision() {
        return revision;
    }

    /** True when a launchable vessel is selected and Run may execute the preview. */
    public boolean previewable() {
        return initial != null;
    }

    /** True when a vessel was selected but it failed to compile/launch: show diagnostics. */
    public boolean blocked() {
        return compilation != null && initial == null;
    }

    /** Plan preview over an immutable copy. Never mutates the initial state or live flight. */
    public VesselState preview(MissionPlan plan) {
        if (!previewable()) {
            throw new IllegalStateException("No launchable vessel is selected to preview");
        }
        return MissionExecutor.execute(initial, plan);
    }
}
