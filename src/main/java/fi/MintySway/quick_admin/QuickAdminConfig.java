package fi.MintySway.quick_admin;

import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

final class QuickAdminConfig {
    private static final String MAX_HOMES = "max-homes";
    private static final String RTP_RANGE = "rtp-range";
    private static final int DEFAULT_MAX_HOMES = 10;
    private static final int DEFAULT_RTP_RANGE = 5_000;
    private static final int MAX_RTP_RANGE = 30_000_000;

    private static int maxHomes = DEFAULT_MAX_HOMES;
    private static int rtpRange = DEFAULT_RTP_RANGE;

    private QuickAdminConfig() {
    }

    static void load() {
        Path configFile = FabricLoader.getInstance().getConfigDir().resolve("quick_admin.properties");
        Properties properties = new Properties();
        try {
            if (Files.exists(configFile)) {
                try (InputStream input = Files.newInputStream(configFile)) {
                    properties.load(input);
                }
            }

            maxHomes = readPositiveInteger(properties, MAX_HOMES, DEFAULT_MAX_HOMES);
            rtpRange = readPositiveInteger(properties, RTP_RANGE, DEFAULT_RTP_RANGE);
            if (rtpRange > MAX_RTP_RANGE) {
                throw new IllegalArgumentException(RTP_RANGE + " must not exceed " + MAX_RTP_RANGE);
            }

            boolean needsWrite = !Files.exists(configFile)
                    || !properties.containsKey(MAX_HOMES)
                    || !properties.containsKey(RTP_RANGE);
            if (needsWrite) {
                properties.setProperty(MAX_HOMES, Integer.toString(maxHomes));
                properties.setProperty(RTP_RANGE, Integer.toString(rtpRange));
                Files.createDirectories(configFile.getParent());
                try (OutputStream output = Files.newOutputStream(configFile)) {
                    properties.store(output, "max-homes sets the per-player home limit; "
                            + "rtp-range is the maximum distance in blocks from the current dimension's spawn; "
                            + "restart the server after editing");
                }
            }
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not read or write " + configFile, exception);
        }
    }

    static int maxHomes() {
        return maxHomes;
    }

    static int rtpRange() {
        return rtpRange;
    }

    private static int readPositiveInteger(Properties properties, String key, int defaultValue) {
        String value = properties.getProperty(key);
        if (value == null) {
            return defaultValue;
        }

        int parsed;
        try {
            parsed = Integer.parseInt(value);
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException("Invalid integer for " + key + ": " + value, exception);
        }
        if (parsed < 1) {
            throw new IllegalArgumentException(key + " must be at least 1");
        }
        return parsed;
    }
}
