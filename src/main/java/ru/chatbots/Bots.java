package ru.chatbots;

import com.mojang.authlib.GameProfile;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ClientboundRotateHeadPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.phys.Vec3;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Хранение ботов и вся работа с пакетами.
 * Бот - это ServerPlayer, который не добавляется в мир сервера: игрокам лишь отправляются
 * пакеты, поэтому бот виден в табе и в мире, но не нагружает сервер.
 * Если после смены версии что-то не скомпилируется, править в основном нужно этот файл.
 */
public final class Bots {

    public static final class Bot {
        public final String name;
        public final ServerPlayer fake;
        public volatile long lastSpoke;

        Bot(String name, ServerPlayer fake) {
            this.name = name;
            this.fake = fake;
        }
    }

    private final Map<String, Bot> bots = new LinkedHashMap<>();
    private MinecraftServer server;

    public void load(MinecraftServer server) {
        this.server = server;
        bots.clear();
        for (Config.BotData d : ChatBotsMod.config().bots) {
            ServerLevel level = findLevel(d.dimension);
            if (level == null) {
                ChatBotsMod.LOGGER.warn("Бот {}: измерение {} не найдено, пропускаю", d.name, d.dimension);
                continue;
            }
            bots.put(key(d.name), new Bot(d.name, createFake(level, d.name, d.x, d.y, d.z, d.yaw, d.pitch)));
        }
    }

    private void save() {
        List<Config.BotData> list = new ArrayList<>();
        for (Bot b : bots.values()) {
            Config.BotData d = new Config.BotData();
            d.name = b.name;
            d.dimension = b.fake.level().dimension().toString();
            d.x = b.fake.getX();
            d.y = b.fake.getY();
            d.z = b.fake.getZ();
            d.yaw = b.fake.getYRot();
            d.pitch = b.fake.getXRot();
            list.add(d);
        }
        ChatBotsMod.config().bots = list;
        ChatBotsMod.saveConfig();
    }

    public boolean add(String name, ServerLevel level, Vec3 pos, float yaw, float pitch) {
        if (bots.containsKey(key(name))) {
            return false;
        }
        Bot bot = new Bot(name, createFake(level, name, pos.x, pos.y, pos.z, yaw, pitch));
        bots.put(key(name), bot);
        save();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            show(p, bot);
        }
        return true;
    }

    public boolean remove(String name) {
        Bot bot = bots.remove(key(name));
        if (bot == null) {
            return false;
        }
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            hide(p, bot);
        }
        save();
        return true;
    }

    public Bot get(String name) {
        return bots.get(key(name));
    }

    public Collection<Bot> all() {
        return new ArrayList<>(bots.values());
    }

    public void showAll(ServerPlayer viewer) {
        for (Bot b : bots.values()) {
            show(viewer, b);
        }
    }

    public void hideAllFromEveryone() {
        if (server == null) return;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            for (Bot b : bots.values()) {
                hide(p, b);
            }
        }
    }

    /** Бот пишет в общий чат. */
    public void say(Bot bot, String text) {
        bot.lastSpoke = System.currentTimeMillis();
        server.getPlayerList().broadcastSystemMessage(Component.literal("<" + bot.name + "> " + text), false);
    }

    // ----- пакеты -----

    private static void show(ServerPlayer viewer, Bot bot) {
        ServerPlayer f = bot.fake;
        // 1) запись в табе
        viewer.connection.send(new ClientboundPlayerInfoUpdatePacket(
                EnumSet.of(ClientboundPlayerInfoUpdatePacket.Action.ADD_PLAYER,
                        ClientboundPlayerInfoUpdatePacket.Action.UPDATE_LISTED,
                        ClientboundPlayerInfoUpdatePacket.Action.UPDATE_LATENCY,
                        ClientboundPlayerInfoUpdatePacket.Action.UPDATE_GAME_MODE),
                List.of(f)));

        // 2) фигурка в мире, только если игрок в том же измерении
        if (viewer.level() != f.level()) {
            return;
        }
        viewer.connection.send(new ClientboundAddEntityPacket(
                f.getId(), f.getUUID(), f.getX(), f.getY(), f.getZ(),
                f.getXRot(), f.getYRot(), EntityType.PLAYER, 0, Vec3.ZERO, f.getYRot()));
        viewer.connection.send(new ClientboundRotateHeadPacket(f, (byte) (f.getYRot() * 256.0F / 360.0F)));
        // Слои скина: 0x7F включает все (шляпа, куртка, рукава, штаны). Индекс 17 для Player.
        viewer.connection.send(new ClientboundSetEntityDataPacket(f.getId(),
                List.of(new SynchedEntityData.DataValue<>(17, EntityDataSerializers.BYTE, (byte) 0x7F))));
    }

    private static void hide(ServerPlayer viewer, Bot bot) {
        viewer.connection.send(new ClientboundRemoveEntitiesPacket(bot.fake.getId()));
        viewer.connection.send(new ClientboundPlayerInfoRemovePacket(List.of(bot.fake.getUUID())));
    }

    private ServerPlayer createFake(ServerLevel level, String name, double x, double y, double z,
                                    float yaw, float pitch) {
        UUID id = UUID.nameUUIDFromBytes(("ChatBots:" + name.toLowerCase(Locale.ROOT)).getBytes(StandardCharsets.UTF_8));
        ServerPlayer p = new ServerPlayer(server, level, new GameProfile(id, name), ClientInformation.createDefault());
        p.setPos(x, y, z);
        p.setYRot(yaw);
        p.setXRot(pitch);
        p.setYHeadRot(yaw);
        return p;
    }

    private ServerLevel findLevel(String dimension) {
        for (ServerLevel l : server.getAllLevels()) {
            if (l.dimension().toString().equals(dimension)) {
                return l;
            }
        }
        return null;
    }

    private static String key(String name) {
        return name.toLowerCase(Locale.ROOT);
    }
}
