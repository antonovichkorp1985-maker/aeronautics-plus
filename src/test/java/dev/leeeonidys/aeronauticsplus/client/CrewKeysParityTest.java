package dev.leeeonidys.aeronauticsplus.client;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Stage 4A.4: key localization parity. The set of {@code key.aeronauticsplus.*}
 * ids registered by {@link CrewKeys#ALL} must exactly match the set of keys
 * present in both {@code en_us.json} and {@code ru_ru.json}.
 * <p>
 * CrewKeys.java source is parsed instead of referencing {@code CrewKeys.ALL}
 * directly, because {@code net.minecraft.client.KeyMapping} is not on the
 * test compile classpath ({@code compileOnly} Minecraft dependency).
 */
class CrewKeysParityTest {

    private static final Pattern BIND_PATTERN = Pattern.compile("bind\\(\"(\\w+)\",");
    private static final Pattern KEY_PATTERN = Pattern.compile("\"key\\.aeronauticsplus\\.(\\w+)\"");

    /** Suffixes extracted from {@code bind("id", ...)} calls in CrewKeys.java. */
    private static Set<String> registeredKeys() {
        Set<String> keys = new HashSet<>();
        try {
            Path path = Path.of("src/main/java/dev/leeeonidys/aeronauticsplus/client/CrewKeys.java");
            String source = Files.readString(path);
            Matcher m = BIND_PATTERN.matcher(source);
            while (m.find()) {
                keys.add(m.group(1));
            }
        } catch (IOException ignored) {
        }
        return keys;
    }

    /** Suffixes of {@code key.aeronauticsplus.*} keys found in a lang file. */
    private static Set<String> langKeys(String langFile) {
        Set<String> keys = new HashSet<>();
        try (var is = CrewKeysParityTest.class.getResourceAsStream("/assets/aeronauticsplus/lang/" + langFile)) {
            if (is == null) return keys;
            String content = new String(is.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            Matcher m = KEY_PATTERN.matcher(content);
            while (m.find()) {
                keys.add(m.group(1));
            }
        } catch (Exception ignored) {
        }
        return keys;
    }

    @Test
    void enUsKeysEqualRegisteredKeys() {
        assertEquals(registeredKeys(), langKeys("en_us.json"),
                "en_us.json key.aeronauticsplus.* keys must match CrewKeys bind() ids: "
                        + langKeys("en_us.json") + " vs " + registeredKeys());
    }

    @Test
    void ruRuKeysEqualRegisteredKeys() {
        assertEquals(registeredKeys(), langKeys("ru_ru.json"),
                "ru_ru.json key.aeronauticsplus.* keys must match CrewKeys bind() ids: "
                        + langKeys("ru_ru.json") + " vs " + registeredKeys());
    }

    @Test
    void enUsAndRuRuKeysAreEqual() {
        assertEquals(langKeys("en_us.json"), langKeys("ru_ru.json"),
                "en_us.json and ru_ru.json key.aeronauticsplus.* sets must be identical");
    }
}
