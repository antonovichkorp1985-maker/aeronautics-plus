package dev.leeeonidys.aeronauticsplus.space.world;

import dev.leeeonidys.aeronauticsplus.space.compile.GridPos;
import dev.leeeonidys.aeronauticsplus.space.core.BurnAim;
import dev.leeeonidys.aeronauticsplus.space.core.BurnOutcome;
import dev.leeeonidys.aeronauticsplus.space.core.FlightFault;
import dev.leeeonidys.aeronauticsplus.space.core.FlightLoop;
import dev.leeeonidys.aeronauticsplus.space.core.FlightPresence;
import dev.leeeonidys.aeronauticsplus.space.core.MissionEvent;
import dev.leeeonidys.aeronauticsplus.space.core.MissionExecutor;
import dev.leeeonidys.aeronauticsplus.space.core.MissionPlan;
import dev.leeeonidys.aeronauticsplus.space.core.OrbitMap;
import dev.leeeonidys.aeronauticsplus.space.core.OrbitMapTrack;
import dev.leeeonidys.aeronauticsplus.space.core.OrbitState;
import dev.leeeonidys.aeronauticsplus.space.core.Vector3d;
import dev.leeeonidys.aeronauticsplus.space.core.VesselDynamics;
import dev.leeeonidys.aeronauticsplus.space.core.VesselState;
import net.minecraft.world.entity.Entity;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/** Overworld Kepler map. Survives chunk unload; reentry spawns {@link VesselEntity}. */
public final class OrbitMapData extends SavedData {
    public static final String ID = "aeronauticsplus_orbit_map";
    private static final double STEP_SECONDS = 0.05;
    private static final int MAX_PROCESSED_BURN_IDS = 512;

    /** Map tick step, exposed for tests. */
    public static double stepSeconds() {
        return STEP_SECONDS;
    }

    private final OrbitMap map = new OrbitMap();
    private final List<FlightLoop> pendingSpawn = new ArrayList<>();
    /** Burn IDs already executed this session; capped to avoid unbounded growth. */
    private final Set<String> processedBurnIds = new LinkedHashSet<>();

    public static OrbitMapData get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(
                new SavedData.Factory<>(OrbitMapData::new, OrbitMapData::load),
                ID);
    }

    /** Discrete map revision: incremented on mutations, not on normal orbit-advance ticks. */
    public long mapRevision() {
        return map.revision();
    }

    /** Snapshot of map vessels, for test observation of post-burn state. */
    public List<FlightLoop> mapSnapshot() {
        return map.snapshot();
    }

    public static OrbitMapData load(CompoundTag tag, HolderLookup.Provider registries) {
        OrbitMapData data = new OrbitMapData();
        ListTag list = tag.getList("Vessels", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag entry = list.getCompound(i);
            try {
                GridPos pad = new GridPos(entry.getInt("PadX"), entry.getInt("PadY"), entry.getInt("PadZ"));
                OrbitState orbit = FlightCodec.readOrbit(entry);
                if (orbit == null) {
                    continue;
                }
                FlightLoop loop = FlightCodec.restore(entry.getString("Parts"), pad, orbit,
                        FlightCodec.readAttitude(entry), FlightCodec.readAngularVelocity(entry));
                if (loop.presence() == FlightPresence.ORBIT_MAP) {
                    data.map.enter(loop);
                } else {
                    data.pendingSpawn.add(loop);
                }
            } catch (RuntimeException ignored) {
                // skip a corrupt map row rather than crash the world
            }
        }
        data.map.setRevision(tag.getLong("Revision"));
        ListTag burned = tag.getList("ProcessedBurnIds", Tag.TAG_STRING);
        for (int i = 0; i < burned.size(); i++) {
            data.processedBurnIds.add(burned.getString(i));
        }
        return data;
    }

    public void enter(FlightLoop loop) {
        map.enter(loop);
        setDirty();
    }

    public FlightLoop takeParkedHabitat() {
        FlightLoop occupied = map.takeParkedHabitat();
        if (occupied != null) {
            setDirty();
        }
        return occupied;
    }

    /** Map vehicles plus Overworld entities, for the Kepler screen. */
    public List<OrbitMapTrack> tracks(ServerLevel level) {
        List<OrbitMapTrack> tracks = new ArrayList<>();
        for (FlightLoop loop : map.snapshot()) {
            tracks.add(OrbitMapTrack.from(loop));
        }
        if (level != null) {
            for (FlightLoop station : StationPocketData.get(level).loops()) {
                tracks.add(OrbitMapTrack.from(station));
            }
            for (Entity entity : level.getAllEntities()) {
                if (entity instanceof VesselEntity vessel) {
                    OrbitMapTrack track = vessel.mapTrack();
                    if (track != null) {
                        tracks.add(track);
                    }
                }
            }
        }
        return tracks;
    }

    /** Find a registered map vessel by its OrbitMapTrack id. */
    public FlightLoop findLoop(String trackId) {
        if (trackId == null || trackId.isBlank()) {
            return null;
        }
        for (FlightLoop loop : map.snapshot()) {
            if (OrbitMapTrack.from(loop).id().equals(trackId)) {
                return loop;
            }
        }
        return null;
    }

    /** Apply one discrete, validated spacecraft control to a vessel present on the map. */
    public String command(String trackId, int action) {
        try {
            boolean updated = map.update(trackId, loop -> applyControl(loop, action));
            if (!updated) {
                return "Выбранный аппарат уже не на орбитальной карте.";
            }
            setDirty();
            return switch (action) {
                case OrbitMapControlPayload.THROTTLE_DOWN, OrbitMapControlPayload.THROTTLE_UP -> "Тяга изменена на 10%.";
                case OrbitMapControlPayload.THROTTLE_CUT -> "Двигатель выключен.";
                case OrbitMapControlPayload.THROTTLE_FULL -> "Тяга установлена 100%.";
                case OrbitMapControlPayload.PITCH_DOWN -> "Угловая скорость: тангаж −0.1 рад/с.";
                case OrbitMapControlPayload.PITCH_UP -> "Угловая скорость: тангаж +0.1 рад/с.";
                case OrbitMapControlPayload.YAW_LEFT -> "Угловая скорость: рыскание −0.1 рад/с.";
                case OrbitMapControlPayload.YAW_RIGHT -> "Угловая скорость: рыскание +0.1 рад/с.";
                case OrbitMapControlPayload.ROLL_LEFT -> "Угловая скорость: крен −0.1 рад/с.";
                case OrbitMapControlPayload.ROLL_RIGHT -> "Угловая скорость: крен +0.1 рад/с.";
                case OrbitMapControlPayload.ZERO_ROTATION -> "Вращение остановлено.";
                case OrbitMapControlPayload.RCS_PULSE -> "Импульс РСУ.";
                default -> "Команда карты выполнена.";
            };
        } catch (RuntimeException failure) {
            String message = failure.getMessage();
            return message == null || message.isBlank() ? "Команда аппарата не выполнена." : message;
        }
    }

    /**
     * Server-authoritative execution of one confirmed burn on a selected orbit-map vessel.
     * All validation happens before any state is mutated: no partial burns, no exceptions
     * leak to the client, and a rejected burn leaves the vessel byte-identical.
     * <p>
     * The stale check uses the map's discrete revision (incremented on mutations, not on
     * normal orbit-advance ticks) so that routine Kepler progression between preview and
     * confirm does not invalidate a still-valid burn. A duplicated burnId is idempotent:
     * it is executed once and subsequent deliveries are rejected without mutation.
     */
    public String executeBurn(String trackId, long revision, String burnId,
                              double durationSeconds, BurnAim aim) {
        try {
            // Idempotency: one burnId executes at most once.
            if (processedBurnIds.contains(burnId)) {
                return "Burn уже выполнен (дубликат запроса игнорирован).";
            }
            // Locate the vessel first (read-only) so we can report delta-v on success.
            FlightLoop current = null;
            for (FlightLoop loop : map.snapshot()) {
                if (OrbitMapTrack.from(loop).id().equals(trackId)) {
                    current = loop;
                    break;
                }
            }
            if (current == null) {
                return "Выбранный аппарат уже не на орбитальной карте.";
            }
            // Revision check: vessel/state must not have been mutated since preview.
            // Normal map-tick orbit advancement does not change the revision.
            if (map.revision() != revision) {
                throw new IllegalStateException(
                        "Состояние карты изменилось после превью — burn отменён.");
            }
            // Must be a managed orbit-map vessel (not a world entity or station).
            if (current.presence() != FlightPresence.ORBIT_MAP) {
                throw new IllegalStateException(
                        "Аппарат не на орбитальной карте.");
            }
            // Control seat required.
            if (!current.hasController()) {
                throw new IllegalStateException("Нет бортового контроллера.");
            }
            VesselState vessel = current.vessel();
            // Active stage must produce thrust.
            if (!(vessel.activeStage().thrustNewtons() > 0.0)) {
                throw new IllegalStateException("Нет тяги на активной ступени.");
            }
            // Fuel path must match the engine.
            if (!vessel.activeStage().hasCompatibleFeed()) {
                throw new IllegalStateException(
                        "Топливная магистраль не совпадает с двигателем.");
            }
            // Pre-flight fuel check: the full burn must complete without depletion.
            BurnOutcome trial = VesselDynamics.attemptBurn(vessel, durationSeconds);
            if (trial.has(FlightFault.DRY_TANK)) {
                throw new IllegalStateException("Недостаточно топлива для полного burn.");
            }
            if (!trial.completed()) {
                throw new IllegalStateException(
                        "Burn не может быть выполнен полностью: " + trial.faultText());
            }
            // Apply the burn through the shared executor (same code path as preview).
            boolean updated = map.update(trackId, loop -> {
                MissionPlan plan = new MissionPlan(burnId, java.util.List.of(
                        MissionEvent.burn(burnId, durationSeconds, aim)));
                return loop.withVessel(MissionExecutor.execute(loop.vessel(), plan));
            });
            if (!updated) {
                return "Выбранный аппарат уже не на орбитальной карте.";
            }
            processedBurnIds.add(burnId);
            // Cap the dedup set: evict the oldest entry when full so it never grows unbounded.
            if (processedBurnIds.size() > MAX_PROCESSED_BURN_IDS) {
                String oldest = processedBurnIds.iterator().next();
                processedBurnIds.remove(oldest);
            }
            setDirty();
            return "Burn выполнен: Δv≈"
                    + String.format(Locale.ROOT, "%.1f", trial.deltaVMetersPerSecond())
                    + " м/с, топливо израсходовано.";
        } catch (RuntimeException failure) {
            String message = failure.getMessage();
            return message == null || message.isBlank() ? "Команда burn не выполнена." : message;
        }
    }

    private static FlightLoop applyControl(FlightLoop loop, int action) {
        if (!loop.hasController()) {
            throw new IllegalStateException("Нет бортового контроллера.");
        }
        return switch (action) {
            case OrbitMapControlPayload.THROTTLE_DOWN -> loop.withVessel(loop.vessel().nudgeLiveThrottle(-0.1));
            case OrbitMapControlPayload.THROTTLE_UP -> loop.withVessel(loop.vessel().nudgeLiveThrottle(0.1));
            case OrbitMapControlPayload.THROTTLE_CUT -> loop.withVessel(loop.vessel().withLiveThrottle(0.0));
            case OrbitMapControlPayload.THROTTLE_FULL -> loop.withVessel(loop.vessel().withLiveThrottle(1.0));
            case OrbitMapControlPayload.PITCH_DOWN -> addBodyRate(loop, new Vector3d(-0.1, 0.0, 0.0));
            case OrbitMapControlPayload.PITCH_UP -> addBodyRate(loop, new Vector3d(0.1, 0.0, 0.0));
            case OrbitMapControlPayload.YAW_LEFT -> addBodyRate(loop, new Vector3d(0.0, -0.1, 0.0));
            case OrbitMapControlPayload.YAW_RIGHT -> addBodyRate(loop, new Vector3d(0.0, 0.1, 0.0));
            case OrbitMapControlPayload.ROLL_LEFT -> addBodyRate(loop, new Vector3d(0.0, 0.0, -0.1));
            case OrbitMapControlPayload.ROLL_RIGHT -> addBodyRate(loop, new Vector3d(0.0, 0.0, 0.1));
            case OrbitMapControlPayload.ZERO_ROTATION -> loop.withVessel(loop.vessel().withAngularVelocity(Vector3d.ZERO));
            case OrbitMapControlPayload.RCS_PULSE -> loop.fireRcs(0.2);
            default -> throw new IllegalArgumentException("Unknown spacecraft control");
        };
    }

    private static FlightLoop addBodyRate(FlightLoop loop, Vector3d delta) {
        Vector3d current = loop.vessel().angularVelocityBody();
        Vector3d next = new Vector3d(
                clamp(current.x() + delta.x()),
                clamp(current.y() + delta.y()),
                clamp(current.z() + delta.z()));
        return loop.withVessel(loop.vessel().withAngularVelocity(next));
    }

    private static double clamp(double rate) {
        return Math.max(-1.0, Math.min(1.0, rate));
    }

    public void tick(ServerLevel level) {
        boolean dirty = map.size() > 0 || !pendingSpawn.isEmpty();
        while (map.capture()) {
            dirty = true;
        }
        List<FlightLoop> reentered = map.size() > 0 ? map.advance(STEP_SECONDS) : List.of();
        List<FlightLoop> waiting = new ArrayList<>(pendingSpawn);
        waiting.addAll(reentered);
        pendingSpawn.clear();
        for (FlightLoop loop : waiting) {
            if (VesselLaunch.spawn(level, loop) == null) {
                pendingSpawn.add(loop);
            }
        }
        if (dirty) {
            setDirty();
        }
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (FlightLoop loop : map.snapshot()) {
            list.add(write(loop));
        }
        for (FlightLoop loop : pendingSpawn) {
            list.add(write(loop));
        }
        tag.put("Vessels", list);
        tag.putLong("Revision", map.revision());
        ListTag burned = new ListTag();
        for (String id : processedBurnIds) {
            burned.add(StringTag.valueOf(id));
        }
        tag.put("ProcessedBurnIds", burned);
        return tag;
    }

    private static CompoundTag write(FlightLoop loop) {
        CompoundTag entry = new CompoundTag();
        GridPos pad = loop.padLeft().origin();
        entry.putInt("PadX", pad.x());
        entry.putInt("PadY", pad.y());
        entry.putInt("PadZ", pad.z());
        entry.putString("Parts", FlightCodec.encodeFlying(loop));
        FlightCodec.putOrbit(entry, loop.vessel().orbit());
        FlightCodec.putAttitude(entry, loop.vessel());
        return entry;
    }
}
