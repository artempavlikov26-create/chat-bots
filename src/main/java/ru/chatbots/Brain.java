package ru.chatbots;

import net.minecraft.server.MinecraftServer;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

/** Логика: когда и что боты говорят. */
public final class Brain {

    private final Bots bots;
    private final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "ChatBots-timer");
        t.setDaemon(true);
        return t;
    });
    private MinecraftServer server;

    public Brain(Bots bots) {
        this.bots = bots;
    }

    public void start(MinecraftServer server) {
        this.server = server;
        long interval = Math.max(10, ChatBotsMod.config().idleIntervalSeconds);
        timer.scheduleWithFixedDelay(() -> server.execute(this::idle), interval, interval, TimeUnit.SECONDS);
    }

    public void shutdown() {
        timer.shutdownNow();
    }

    /** Выполнить через delayMs миллисекунд в главном потоке сервера. */
    public void later(long delayMs, Runnable task) {
        if (server == null || timer.isShutdown()) return;
        timer.schedule(() -> server.execute(task), delayMs, TimeUnit.MILLISECONDS);
    }

    private void idle() {
        if (server.getPlayerList().getPlayerCount() == 0) return;
        if (ThreadLocalRandom.current().nextDouble() > ChatBotsMod.config().idleChance) return;
        Bots.Bot b = randomBot();
        if (b != null) speak(b, pick(ChatBotsMod.config().idleReplies, ""));
    }

    public void onPlayerChat(String player, String text) {
        List<Bots.Bot> list = new ArrayList<>(bots.all());
        if (list.isEmpty()) return;
        Collections.shuffle(list);
        String low = text.toLowerCase(Locale.ROOT);

        Bots.Bot speaker = null;
        boolean addressed = false;
        for (Bots.Bot b : list) {
            if (low.contains(b.name.toLowerCase(Locale.ROOT))) {
                speaker = b;
                addressed = true;
                break;
            }
        }
        if (speaker == null) {
            if (ThreadLocalRandom.current().nextDouble() > ChatBotsMod.config().replyChance) return;
            speaker = list.get(0);
        }
        if (!addressed && onCooldown(speaker)) return;
        speak(speaker, pick(findReplies(low), player));
    }

    public void onJoin(String player) {
        react(ChatBotsMod.config().joinReplies, ChatBotsMod.config().joinChance, player);
    }

    public void onQuit(String player) {
        react(ChatBotsMod.config().quitReplies, ChatBotsMod.config().joinChance, player);
    }

    public void onDeath(String player) {
        react(ChatBotsMod.config().deathReplies, ChatBotsMod.config().replyChance, player);
    }

    private void react(List<String> replies, double chance, String player) {
        if (ThreadLocalRandom.current().nextDouble() > chance) return;
        Bots.Bot b = randomBot();
        if (b != null && !onCooldown(b)) speak(b, pick(replies, player));
    }

    private List<String> findReplies(String lowerText) {
        Config cfg = ChatBotsMod.config();
        for (Config.Rule rule : cfg.rules) {
            if (rule.keywords == null || rule.replies == null) continue;
            for (String k : rule.keywords) {
                if (lowerText.contains(k.toLowerCase(Locale.ROOT))) {
                    return rule.replies;
                }
            }
        }
        return cfg.defaultReplies;
    }

    private static String pick(List<String> replies, String player) {
        if (replies == null || replies.isEmpty()) return "...";
        return replies.get(ThreadLocalRandom.current().nextInt(replies.size())).replace("%player%", player);
    }

    private Bots.Bot randomBot() {
        List<Bots.Bot> list = new ArrayList<>(bots.all());
        return list.isEmpty() ? null : list.get(ThreadLocalRandom.current().nextInt(list.size()));
    }

    private boolean onCooldown(Bots.Bot b) {
        return System.currentTimeMillis() - b.lastSpoke < ChatBotsMod.config().cooldownSeconds * 1000L;
    }

    /** Говорит с «человеческой» задержкой: чем длиннее фраза, тем дольше «печатает». */
    private void speak(Bots.Bot bot, String text) {
        long delay = 1000L + text.length() * 80L + ThreadLocalRandom.current().nextInt(1500);
        later(delay, () -> bots.say(bot, text));
    }
}
