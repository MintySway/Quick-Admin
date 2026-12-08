package fi.MintySway.quick_admin;

import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;

final class QuickAdminData {
    private static final Map<UUID, Map<String, Home>> HOMES = new HashMap<>();
    private static final Map<UUID, Ban> BANS = new HashMap<>();
    private static Path dataFile;

    private QuickAdminData() {
    }

    static void load(MinecraftServer server) {
        HOMES.clear();
        BANS.clear();
        dataFile = server.getWorldPath(LevelResource.ROOT).resolve("quickadmin.properties");
        if (!Files.exists(dataFile)) {
            return;
        }

        Properties properties = new Properties();
        try (InputStream input = Files.newInputStream(dataFile)) {
            properties.load(input);
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not read Quick Admin data from " + dataFile, exception);
        }

        for (String key : properties.stringPropertyNames()) {
            String[] parts = key.split(":", 3);
            if (parts.length != 3) {
                continue;
            }

            UUID playerId = UUID.fromString(parts[1]);
            String value = properties.getProperty(key);
            if (parts[0].equals("home")) {
                HOMES.computeIfAbsent(playerId, ignored -> new HashMap<>())
                        .put(parts[2], parseHome(value));
            } else if (parts[0].equals("ban")) {
                String[] banParts = value.split("\\|", 3);
                if (banParts.length == 3) {
                    BANS.put(playerId, new Ban(decode(banParts[1]),
                            Long.parseLong(banParts[0]), decode(banParts[2])));
                }
            }
        }
    }

    static void save() {
        if (dataFile == null) {
            return;
        }

        Properties properties = new Properties();
        HOMES.forEach((playerId, homes) -> homes.forEach((name, home) ->
                properties.setProperty("home:" + playerId + ":" + name, serializeHome(home))));
        BANS.forEach((playerId, ban) -> properties.setProperty("ban:" + playerId + ":entry",
                ban.expiresAt() + "|" + encode(ban.playerName()) + "|" + encode(ban.reason())));

        try {
            Files.createDirectories(dataFile.getParent());
            try (OutputStream output = Files.newOutputStream(dataFile)) {
                properties.store(output, "Quick Admin homes and timed bans");
            }
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not save Quick Admin data to " + dataFile, exception);
        }
    }

    static Map<String, Home> homes(UUID playerId) {
        return HOMES.computeIfAbsent(playerId, ignored -> new HashMap<>());
    }

    static Ban ban(UUID playerId) {
        return BANS.get(playerId);
    }

    static Map<UUID, Ban> bans() {
        return BANS;
    }

    private static String serializeHome(Home home) {
        return encode(home.worldId()) + "|" + home.x() + "|" + home.y() + "|" + home.z()
                + "|" + home.yaw() + "|" + home.pitch();
    }

    private static Home parseHome(String value) {
        String[] parts = value.split("\\|", 6);
        if (parts.length != 6) {
            throw new IllegalArgumentException("Invalid saved home data");
        }
        return new Home(decode(parts[0]), Double.parseDouble(parts[1]), Double.parseDouble(parts[2]),
                Double.parseDouble(parts[3]), Float.parseFloat(parts[4]), Float.parseFloat(parts[5]));
    }

    private static String encode(String value) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }

    private static String decode(String value) {
        return new String(Base64.getUrlDecoder().decode(value), StandardCharsets.UTF_8);
    }

    record Home(String worldId, double x, double y, double z, float yaw, float pitch) {
    }

    record Ban(String playerName, long expiresAt, String reason) {
    }
}
