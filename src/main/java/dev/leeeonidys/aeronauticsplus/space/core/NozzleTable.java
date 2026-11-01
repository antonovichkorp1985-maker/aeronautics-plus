package dev.leeeonidys.aeronauticsplus.space.core;

import java.net.URL;
import java.util.HashMap;
import java.util.Map;
import java.util.Scanner;
import java.util.Collections;

public final class NozzleTable {

    public static final class NozzleSpec {
        public final double exitAreaRatio;
        public final double ispVacSeconds;
        public final double ispSeaSeconds;
        public final double thrustVacNewtons;
        public final double thrustSeaNewtons;
        public final double minThrottleFraction;
        public final double gimbalLimitDegrees;

        NozzleSpec(double exitAreaRatio, double ispVacSeconds, double ispSeaSeconds,
                 double thrustVacNewtons, double thrustSeaNewtons, double minThrottleFraction,
                 double gimbalLimitDegrees) {
            this.exitAreaRatio = exitAreaRatio;
            this.ispVacSeconds = ispVacSeconds;
            this.ispSeaSeconds = ispSeaSeconds;
            this.thrustVacNewtons = thrustVacNewtons;
            this.thrustSeaNewtons = thrustSeaNewtons;
            this.minThrottleFraction = minThrottleFraction;
            this.gimbalLimitDegrees = gimbalLimitDegrees;
        }
    }

    private static final Map<String, NozzleSpec> CACHE;

    static {
        CACHE = load();
    }

    private static Map<String, NozzleSpec> load() {
        try {
            URL url = NozzleTable.class.getResource("/data/aeronauticsplus/nozzles/nozzles.json");
            if (url == null) return Collections.emptyMap();
            Scanner scanner = new Scanner(url.openStream()).useDelimiter("\\A");
            String json = scanner.hasNext() ? scanner.next() : "";
            scanner.close();
            return parse(json);
        } catch (Exception e) {
            return Collections.emptyMap();
        }
    }

    private static Map<String, NozzleSpec> parse(String json) {
        Map<String, NozzleSpec> result = new HashMap<>();
        java.util.regex.Pattern nozzlePattern = java.util.regex.Pattern.compile("\"(\\w+)\":\\s*\\{([^}]+)\\}");
        java.util.regex.Matcher nozzleMatcher = nozzlePattern.matcher(json);
        while (nozzleMatcher.find()) {
            String id = nozzleMatcher.group(1);
            String body = nozzleMatcher.group(2);
            double exitAreaRatio = 8.0;
            double ispVacSeconds = 311.0;
            double ispSeaSeconds = 282.0;
            double thrustVacNewtons = 845000.0;
            double thrustSeaNewtons = 845000.0;
            double minThrottleFraction = 0.4;
            double gimbalLimitDegrees = 15.0;
            java.util.regex.Pattern paramPattern = java.util.regex.Pattern.compile("\"(\\w+)\":\\s*([0-9.]+)");
            java.util.regex.Matcher paramMatcher = paramPattern.matcher(body);
            while (paramMatcher.find()) {
                String key = paramMatcher.group(1);
                double value = Double.parseDouble(paramMatcher.group(2));
                switch (key) {
                    case "exitAreaRatio" -> exitAreaRatio = value;
                    case "ispVacSeconds" -> ispVacSeconds = value;
                    case "ispSeaSeconds" -> ispSeaSeconds = value;
                    case "thrustVacNewtons" -> thrustVacNewtons = value;
                    case "thrustSeaNewtons" -> thrustSeaNewtons = value;
                    case "minThrottleFraction" -> minThrottleFraction = value;
                    case "gimbalLimitDegrees" -> gimbalLimitDegrees = value;
                }
            }
            result.put(id, new NozzleSpec(exitAreaRatio, ispVacSeconds, ispSeaSeconds,
                    thrustVacNewtons, thrustSeaNewtons, minThrottleFraction, gimbalLimitDegrees));
        }
        return result;
    }

    public static NozzleSpec get(String nozzleId) {
        return CACHE.getOrDefault(nozzleId, null);
    }
}