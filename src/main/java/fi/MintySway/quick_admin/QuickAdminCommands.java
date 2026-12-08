package fi.MintySway.quick_admin;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

final class QuickAdminCommands {
    private static final long TPA_LIFETIME_MILLIS = 60_000L;
    private static final Pattern DURATION_PART =
            Pattern.compile("(\\d+)(months?|mo|weeks?|w|days?|d|hours?|h)", Pattern.CASE_INSENSITIVE);
    private static final Map<UUID, TeleportRequest> TELEPORT_REQUESTS = new HashMap<>();
    private static final Random RANDOM = new Random();

    private QuickAdminCommands() {
    }

    static void register() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> {
            dispatcher.register(literal("quickadmin")
                    .then(banCommand())
                    .then(literal("unban")
                            .requires(QuickAdminCommands::isAdmin)
                            .then(argument("player", StringArgumentType.word())
                                    .executes(context -> unban(context.getSource(),
                                            StringArgumentType.getString(context, "player"))))));

            dispatcher.register(literal("rtp").executes(context -> randomTeleport(context.getSource())));
            dispatcher.register(literal("sethome")
                    .executes(context -> setHome(context.getSource(), "home"))
                    .then(argument("name", StringArgumentType.word())
                            .executes(context -> setHome(context.getSource(),
                                    StringArgumentType.getString(context, "name")))));
            dispatcher.register(literal("home")
                    .executes(context -> home(context.getSource(), null))
                    .then(argument("name", StringArgumentType.word())
                            .executes(context -> home(context.getSource(),
                                    StringArgumentType.getString(context, "name")))));
            dispatcher.register(literal("list")
                    .then(literal("homes").executes(context -> listHomes(context.getSource()))));
            dispatcher.register(literal("homelist").executes(context -> listHomes(context.getSource())));
            dispatcher.register(literal("tpa")
                    .then(argument("player", EntityArgument.player())
                            .executes(context -> requestTeleport(context.getSource(),
                                    EntityArgument.getPlayer(context, "player")))));
            dispatcher.register(literal("tpaccept").executes(context -> acceptTeleport(context.getSource())));
        });

        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            ServerPlayer player = handler.player;
            QuickAdminData.Ban ban = QuickAdminData.ban(player.getUUID());
            if (ban == null) {
                return;
            }
            long remaining = ban.expiresAt() - System.currentTimeMillis();
            if (remaining <= 0) {
                QuickAdminData.bans().remove(player.getUUID());
                QuickAdminData.save();
                return;
            }
            player.connection.disconnect(banScreen(ban, remaining));
        });
    }

    private static LiteralArgumentBuilder<CommandSourceStack> banCommand() {
        return literal("ban")
                .requires(QuickAdminCommands::isAdmin)
                .then(argument("player", EntityArgument.player())
                        .then(argument("details", StringArgumentType.greedyString())
                                .executes(context -> banInput(
                                        context.getSource(),
                                        EntityArgument.getPlayer(context, "player"),
                                        StringArgumentType.getString(context, "details")))));
    }

    private static int setHome(CommandSourceStack source, String name) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        String normalizedName = name.toLowerCase(Locale.ROOT);
        if (!normalizedName.matches("[a-z0-9_-]{1,32}")) {
            source.sendFailure(message("Home names can contain only letters, numbers, _ and -.", ChatFormatting.RED));
            return 0;
        }

        Map<String, QuickAdminData.Home> homes = QuickAdminData.homes(player.getUUID());
        if (!homes.containsKey(normalizedName) && homes.size() >= QuickAdminConfig.maxHomes()) {
            source.sendFailure(message("You have reached the limit of " + QuickAdminConfig.maxHomes() + " homes.",
                    ChatFormatting.RED));
            return 0;
        }

        ServerLevel world = player.level();
        homes.put(normalizedName, new QuickAdminData.Home(
                world.dimension().identifier().toString(),
                player.getX(), player.getY(), player.getZ(), player.getYRot(), player.getXRot()));
        QuickAdminData.save();
        source.sendSuccess(() -> message("Home '" + normalizedName + "' saved.", ChatFormatting.GREEN), false);
        return 1;
    }

    private static int home(CommandSourceStack source, String name) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        Map<String, QuickAdminData.Home> homes = QuickAdminData.homes(player.getUUID());
        if (homes.isEmpty()) {
            source.sendFailure(message("You have no saved homes. Use /sethome <name>.", ChatFormatting.RED));
            return 0;
        }

        String selectedName = name == null ? (homes.size() == 1 ? homes.keySet().iterator().next() : null)
                : name.toLowerCase(Locale.ROOT);
        if (selectedName == null) {
            source.sendFailure(message("Choose a home: " + String.join(", ", homes.keySet()), ChatFormatting.YELLOW));
            return 0;
        }

        QuickAdminData.Home home = homes.get(selectedName);
        if (home == null) {
            source.sendFailure(message("No home named '" + selectedName + "'.", ChatFormatting.RED));
            return 0;
        }
        ServerLevel world = findWorld(source.getServer(), home.worldId());
        if (world == null) {
            source.sendFailure(message("That home's world is unavailable.", ChatFormatting.RED));
            return 0;
        }

        player.teleportTo(world, home.x(), home.y(), home.z(), Set.of(), home.yaw(), home.pitch(), false);
        source.sendSuccess(() -> message("Teleported to home '" + selectedName + "'.", ChatFormatting.GREEN), false);
        return 1;
    }

    private static int listHomes(CommandSourceStack source) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        Map<String, QuickAdminData.Home> homes = QuickAdminData.homes(player.getUUID());
        String list = homes.isEmpty() ? "You have no saved homes."
                : "Your homes: " + String.join(", ", homes.keySet());
        source.sendSuccess(() -> message(list, homes.isEmpty() ? ChatFormatting.YELLOW : ChatFormatting.AQUA), false);
        return homes.size();
    }

    private static int randomTeleport(CommandSourceStack source) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        ServerLevel world = player.level();
        int range = QuickAdminConfig.rtpRange();
        BlockPos spawn = world.getRespawnData().pos();
        for (int attempt = 0; attempt < 20; attempt++) {
            double angle = RANDOM.nextDouble() * Math.PI * 2;
            double distance = Math.sqrt(RANDOM.nextDouble()) * range;
            int x = spawn.getX() + (int) Math.round(Math.cos(angle) * distance);
            int z = spawn.getZ() + (int) Math.round(Math.sin(angle) * distance);
            BlockPos destination = new BlockPos(x,
                    world.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), z);
            if (world.getBlockState(destination).isAir()
                    && world.getBlockState(destination.above()).isAir()
                    && world.getBlockState(destination.below()).isSolidRender()
                    && world.getFluidState(destination).isEmpty()) {
                player.teleportTo(world, x + 0.5, destination.getY(), z + 0.5,
                        Set.of(), player.getYRot(), player.getXRot(), false);
                source.sendSuccess(() -> message("Random teleport complete.", ChatFormatting.GREEN), false);
                return 1;
            }
        }
        source.sendFailure(message("Couldn't find a safe random-teleport location. Try again.", ChatFormatting.RED));
        return 0;
    }

    private static int requestTeleport(CommandSourceStack source, ServerPlayer target)
            throws CommandSyntaxException {
        ServerPlayer requester = source.getPlayerOrException();
        if (requester.getUUID().equals(target.getUUID())) {
            source.sendFailure(message("You can't send a teleport request to yourself.", ChatFormatting.RED));
            return 0;
        }
        TELEPORT_REQUESTS.put(target.getUUID(), new TeleportRequest(requester.getUUID(),
                System.currentTimeMillis() + TPA_LIFETIME_MILLIS));
        source.sendSuccess(() -> message("Teleport request sent to " + target.getName().getString() + ".",
                ChatFormatting.GREEN), false);
        target.sendSystemMessage(message(requester.getName().getString()
                + " wants to teleport to you. Use /tpaccept within 60 seconds.", ChatFormatting.AQUA));
        return 1;
    }

    private static int acceptTeleport(CommandSourceStack source) throws CommandSyntaxException {
        ServerPlayer target = source.getPlayerOrException();
        TeleportRequest request = TELEPORT_REQUESTS.remove(target.getUUID());
        if (request == null || request.expiresAt() < System.currentTimeMillis()) {
            source.sendFailure(message("You have no active teleport requests.", ChatFormatting.RED));
            return 0;
        }
        ServerPlayer requester = source.getServer().getPlayerList().getPlayer(request.requesterId());
        if (requester == null) {
            source.sendFailure(message("That player is no longer online.", ChatFormatting.RED));
            return 0;
        }
        requester.teleportTo(target.level(), target.getX(), target.getY(), target.getZ(),
                Set.of(), target.getYRot(), target.getXRot(), false);
        source.sendSuccess(() -> message("Teleport request accepted.", ChatFormatting.GREEN), false);
        requester.sendSystemMessage(message(target.getName().getString() + " accepted your teleport request.",
                ChatFormatting.GREEN));
        return 1;
    }

    private static int ban(CommandSourceStack source, ServerPlayer target, long durationMillis, String reason) {
        if (reason.isBlank()) {
            source.sendFailure(message("A ban reason is required.", ChatFormatting.RED));
            return 0;
        }
        if (durationMillis <= 0) {
            source.sendFailure(message(
                    "Invalid ban duration. Use e.g. 2 Days or 24h1d1w, then provide a reason.",
                    ChatFormatting.RED));
            return 0;
        }

        long expiresAt;
        try {
            expiresAt = Math.addExact(System.currentTimeMillis(), durationMillis);
        } catch (ArithmeticException exception) {
            source.sendFailure(message("That ban duration is too long.", ChatFormatting.RED));
            return 0;
        }
        QuickAdminData.bans().put(target.getUUID(),
                new QuickAdminData.Ban(target.getName().getString(), expiresAt, reason));
        QuickAdminData.save();
        target.connection.disconnect(banScreen(QuickAdminData.ban(target.getUUID()),
                expiresAt - System.currentTimeMillis()));
        source.sendSuccess(() -> message(target.getName().getString() + " was banned for "
                + formatDuration(durationMillis) + ". Reason: " + reason, ChatFormatting.GOLD), true);
        return 1;
    }

    private static int banInput(CommandSourceStack source, ServerPlayer target, String input) {
        String details = input.trim();
        int separator = details.indexOf(' ');
        if (separator <= 0) {
            return invalidBanInput(source);
        }

        String durationToken = details.substring(0, separator);
        String remainder = details.substring(separator).trim();
        long durationMillis = parseDuration(durationToken);
        String reason = remainder;
        if (durationMillis <= 0) {
            int unitSeparator = remainder.indexOf(' ');
            if (unitSeparator < 0) {
                return invalidBanInput(source);
            }
            String unit = remainder.substring(0, unitSeparator);
            reason = remainder.substring(unitSeparator).trim();
            durationMillis = parseDuration(durationToken, unit);
        }
        if (durationMillis <= 0) {
            return invalidBanInput(source);
        }
        return ban(source, target, durationMillis, reason);
    }

    private static int invalidBanInput(CommandSourceStack source) {
        source.sendFailure(message(
                "Use /quickadmin ban <player> <2 Days|24h1d1w> <reason>.",
                ChatFormatting.RED));
        return 0;
    }

    private static long parseDuration(String amountText, String unitText) {
        long amount;
        try {
            amount = Long.parseLong(amountText);
        } catch (NumberFormatException exception) {
            return -1;
        }
        long multiplier = durationMultiplier(unitText);
        if (amount < 1 || multiplier == 0) {
            return -1;
        }
        try {
            return Math.multiplyExact(amount, multiplier);
        } catch (ArithmeticException exception) {
            return -1;
        }
    }

    private static long parseDuration(String expression) {
        Matcher matcher = DURATION_PART.matcher(expression);
        int parsedThrough = 0;
        long totalMillis = 0;
        boolean foundPart = false;
        try {
            while (matcher.find()) {
                if (matcher.start() != parsedThrough) {
                    return -1;
                }
                long amount = Long.parseLong(matcher.group(1));
                long part = Math.multiplyExact(amount, durationMultiplier(matcher.group(2)));
                totalMillis = Math.addExact(totalMillis, part);
                parsedThrough = matcher.end();
                foundPart = true;
            }
        } catch (ArithmeticException exception) {
            return -1;
        }
        return foundPart && parsedThrough == expression.length() && totalMillis > 0 ? totalMillis : -1;
    }

    private static long durationMultiplier(String unit) {
        return switch (unit.toLowerCase(Locale.ROOT)) {
            case "hour", "hours", "h" -> 3_600_000L;
            case "day", "days", "d" -> 86_400_000L;
            case "week", "weeks", "w" -> 604_800_000L;
            case "month", "months", "mo" -> 2_592_000_000L;
            default -> 0L;
        };
    }

    private static int unban(CommandSourceStack source, String playerName) {
        UUID match = QuickAdminData.bans().entrySet().stream()
                .filter(entry -> entry.getValue().playerName().equalsIgnoreCase(playerName))
                .map(Map.Entry::getKey)
                .findFirst()
                .orElse(null);
        if (match == null) {
            source.sendFailure(message("No active Quick Admin ban found for " + playerName + ".", ChatFormatting.RED));
            return 0;
        }
        QuickAdminData.bans().remove(match);
        QuickAdminData.save();
        source.sendSuccess(() -> message(playerName + " has been unbanned.", ChatFormatting.GREEN), true);
        return 1;
    }

    private static Component banScreen(QuickAdminData.Ban ban, long remainingMillis) {
        return Component.empty()
                .append(message("QUICK ADMIN", ChatFormatting.DARK_RED, ChatFormatting.BOLD))
                .append(Component.literal("\nYou are temporarily banned from this server.\n")
                        .withStyle(ChatFormatting.RED))
                .append(message("Reason: " + ban.reason() + "\n", ChatFormatting.GRAY))
                .append(message("Time remaining: " + formatDuration(remainingMillis) + "\n", ChatFormatting.YELLOW))
                .append(message("Ban expires: " + java.time.Instant.ofEpochMilli(ban.expiresAt()),
                        ChatFormatting.DARK_GRAY));
    }

    private static String formatDuration(long durationMillis) {
        long seconds = Math.max(0, durationMillis / 1_000);
        long days = seconds / 86_400;
        long hours = (seconds % 86_400) / 3_600;
        long minutes = (seconds % 3_600) / 60;
        long remainingSeconds = seconds % 60;
        if (days > 0) {
            return days + "d " + hours + "h " + minutes + "m " + remainingSeconds + "s";
        }
        if (hours > 0) {
            return hours + "h " + minutes + "m " + remainingSeconds + "s";
        }
        return minutes + "m " + remainingSeconds + "s";
    }

    private static ServerLevel findWorld(MinecraftServer server, String worldId) {
        for (ServerLevel world : server.getAllLevels()) {
            if (world.dimension().identifier().toString().equals(worldId)) {
                return world;
            }
        }
        return null;
    }

    private static boolean isAdmin(CommandSourceStack source) {
        return source.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER);
    }

    private static Component message(String value, ChatFormatting... formatting) {
        return Component.literal(value).withStyle(formatting);
    }

    private record TeleportRequest(UUID requesterId, long expiresAt) {
    }
}
