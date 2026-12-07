package ru.chatbots;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.tree.LiteralCommandNode;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerEntityWorldChangeEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public final class ChatBotsMod implements ModInitializer {

    public static final Logger LOGGER = LoggerFactory.getLogger("ChatBots");

    private static final Path CONFIG_FILE = FabricLoader.getInstance().getConfigDir().resolve("chatbots.json");
    private static Config config;

    private final Bots bots = new Bots();
    private final Brain brain = new Brain(bots);

    public static Config config() {
        return config;
    }

    public static void saveConfig() {
        config.save(CONFIG_FILE);
    }

    @Override
    public void onInitialize() {
        config = Config.load(CONFIG_FILE);

        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            bots.load(server);
            brain.start(server);
            LOGGER.info("Загружено ботов: {}", bots.all().size());
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> brain.shutdown());

        // Чат
        ServerMessageEvents.CHAT_MESSAGE.register((message, sender, params) ->
                brain.onPlayerChat(sender.getName().getString(), message.signedContent()));

        // Вход и выход: показываем ботов в табе и в мире
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            ServerPlayer p = handler.getPlayer();
            brain.later(1000, () -> {
                bots.showAll(p);
                brain.onJoin(p.getName().getString());
            });
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) ->
                brain.onQuit(handler.getPlayer().getName().getString()));

        // При смене измерения и возрождении клиент очищает сущности, поэтому показываем ботов заново
        ServerEntityWorldChangeEvents.AFTER_PLAYER_CHANGE_WORLD.register((player, origin, destination) ->
                brain.later(500, () -> bots.showAll(player)));
        ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer, newPlayer, alive) ->
                brain.later(500, () -> bots.showAll(newPlayer)));

        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (entity instanceof ServerPlayer p) {
                brain.onDeath(p.getName().getString());
            }
        });

        CommandRegistrationCallback.EVENT.register((dispatcher, registry, env) -> registerCommands(dispatcher));
    }

    private void registerCommands(CommandDispatcher<CommandSourceStack> dispatcher) {
        LiteralArgumentBuilder<CommandSourceStack> root = Commands.literal("chatbot")
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .then(Commands.literal("spawn")
                        .then(Commands.argument("name", StringArgumentType.word()).executes(ctx -> {
                            String name = StringArgumentType.getString(ctx, "name");
                            if (name.length() > 16) {
                                ctx.getSource().sendFailure(Component.literal("Имя бота не длиннее 16 символов."));
                                return 0;
                            }
                            ServerPlayer p = ctx.getSource().getPlayerOrException();
                            boolean ok = bots.add(name, p.level(), p.position(), p.getYRot(), p.getXRot());
                            if (ok) {
                                ctx.getSource().sendSuccess(() -> Component.literal("Бот " + name + " создан."), true);
                            } else {
                                ctx.getSource().sendFailure(Component.literal("Бот с таким именем уже есть."));
                            }
                            return ok ? 1 : 0;
                        })))
                .then(Commands.literal("remove")
                        .then(Commands.argument("name", StringArgumentType.word())
                                .suggests((ctx, b) -> SharedSuggestionProvider.suggest(names(), b))
                                .executes(ctx -> {
                                    String name = StringArgumentType.getString(ctx, "name");
                                    boolean ok = bots.remove(name);
                                    if (ok) {
                                        ctx.getSource().sendSuccess(() -> Component.literal("Бот удалён."), true);
                                    } else {
                                        ctx.getSource().sendFailure(Component.literal("Такого бота нет."));
                                    }
                                    return ok ? 1 : 0;
                                })))
                .then(Commands.literal("list").executes(ctx -> {
                    List<String> n = names();
                    ctx.getSource().sendSuccess(
                            () -> Component.literal("Боты (" + n.size() + "): " + String.join(", ", n)), false);
                    return n.size();
                }))
                .then(Commands.literal("say")
                        .then(Commands.argument("name", StringArgumentType.word())
                                .suggests((ctx, b) -> SharedSuggestionProvider.suggest(names(), b))
                                .then(Commands.argument("text", StringArgumentType.greedyString()).executes(ctx -> {
                                    Bots.Bot bot = bots.get(StringArgumentType.getString(ctx, "name"));
                                    if (bot == null) {
                                        ctx.getSource().sendFailure(Component.literal("Такого бота нет."));
                                        return 0;
                                    }
                                    bots.say(bot, StringArgumentType.getString(ctx, "text"));
                                    return 1;
                                }))))
                .then(Commands.literal("reload").executes(ctx -> {
                    bots.hideAllFromEveryone();
                    config = Config.load(CONFIG_FILE);
                    bots.load(ctx.getSource().getServer());
                    for (ServerPlayer p : ctx.getSource().getServer().getPlayerList().getPlayers()) {
                        bots.showAll(p);
                    }
                    ctx.getSource().sendSuccess(
                            () -> Component.literal("Конфиг перезагружен, ботов: " + bots.all().size()), true);
                    return 1;
                }));

        LiteralCommandNode<CommandSourceStack> node = dispatcher.register(root);
        dispatcher.register(Commands.literal("cb").requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .redirect(node));
    }

    private List<String> names() {
        List<String> n = new ArrayList<>();
        bots.all().forEach(b -> n.add(b.name));
        return n;
    }
}
