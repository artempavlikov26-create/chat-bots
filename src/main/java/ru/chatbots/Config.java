package ru.chatbots;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Конфиг мода: config/chatbots.json. Создаётся автоматически при первом запуске. */
public final class Config {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    /** Шанс, что случайный бот ответит на обычное сообщение (0.0 - 1.0). Если назвать бота по имени, ответит всегда. */
    public double replyChance = 0.45;
    /** Пауза между репликами одного бота, секунды. */
    public int cooldownSeconds = 6;
    /** Как часто бот может заговорить сам, секунды, и с каким шансом. */
    public int idleIntervalSeconds = 180;
    public double idleChance = 0.5;
    /** Шанс поприветствовать вошедшего и проводить вышедшего. */
    public double joinChance = 0.7;

    public List<BotData> bots = new ArrayList<>();
    public List<Rule> rules = new ArrayList<>();

    public List<String> defaultReplies = List.of(
            "Хм, интересно.", "А я думал о том же.", "Согласен, %player%.",
            "Ну да, бывает.", "Расскажи подробнее?", "Ха, понятно.");
    public List<String> joinReplies = List.of(
            "О, %player% зашёл! Привет!", "С возвращением, %player%.", "%player%, наконец-то, мы тебя заждались.");
    public List<String> quitReplies = List.of("Пока, %player%!", "%player% ушёл, ну ладно.");
    public List<String> deathReplies = List.of(
            "%player%, держись, бывает.", "Ой, %player%, неудачно.", "F в чат за %player%.",
            "Вещи свои успеешь забрать?");
    public List<String> idleReplies = List.of(
            "Скучновато без дела...", "Кто-нибудь хочет сходить в шахту?",
            "Нашёл бы деревню с жителями, торговал бы.", "Интересно, какая сегодня погода?",
            "Пойду соберу ещё пшеницы.");

    public static final class BotData {
        public String name;
        public String dimension;
        public double x, y, z;
        public float yaw, pitch;
    }

    public static final class Rule {
        public List<String> keywords;
        public List<String> replies;

        public Rule(List<String> keywords, List<String> replies) {
            this.keywords = keywords;
            this.replies = replies;
        }
    }

    private static List<Rule> defaultRules() {
        List<Rule> r = new ArrayList<>();
        r.add(new Rule(List.of("привет", "здарова", "хай", "здравствуй"),
                List.of("Привет, %player%!", "О, %player%, здарова!", "Хай-хай, как дела?")));
        r.add(new Rule(List.of("как дела", "как жизнь", "что нового"),
                List.of("Норм, копаю потихоньку. А у тебя?", "Отлично! Строю и не жалуюсь.",
                        "Бывало и лучше, криперы замучили.")));
        r.add(new Rule(List.of("помогите", "помоги", "help"),
                List.of("%player%, что случилось? Рассказывай.", "Держись, %player%, сейчас что-нибудь придумаем!")));
        r.add(new Rule(List.of("алмаз", "diamond"),
                List.of("Алмазы на уровне Y -59, копай шахту лесенкой.",
                        "Мне вчера алмазы выпали, чуть не расплакался от счастья.")));
        r.add(new Rule(List.of("крипер", "creeper"),
                List.of("Крипер... ШШШШШ... не хочу вспоминать.", "Нельзя просто так взять и не вздрогнуть от шипения.")));
        r.add(new Rule(List.of("дом", "база", "постро"),
                List.of("Покажешь потом? Люблю смотреть на чужие постройки.", "Главное, чтобы факелов хватило.")));
        r.add(new Rule(List.of("лол", "хах", "ахах", "ржу"),
                List.of("Ахах, точно!", "Жиза)", "Я бы тоже посмеялся, но у меня руки в блоках.")));
        r.add(new Rule(List.of("спасибо", "благодарю", "спс"),
                List.of("Обращайся, %player%!", "Всегда пожалуйста.")));
        r.add(new Rule(List.of("бот", "ты бот", "ты живой"),
                List.of("Я? Конечно нет, просто быстро печатаю.", "Бот не бот, а поболтать могу.",
                        "Не обижай, я такой же житель этого сервера.")));
        return r;
    }

    public static Config load(Path file) {
        Config cfg = null;
        if (Files.exists(file)) {
            try (Reader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                cfg = GSON.fromJson(in, Config.class);
            } catch (Exception e) {
                ChatBotsMod.LOGGER.error("Не удалось прочитать {}, использую значения по умолчанию", file, e);
            }
        }
        if (cfg == null) {
            cfg = new Config();
            cfg.rules = defaultRules();
            cfg.save(file);
        }
        if (cfg.bots == null) cfg.bots = new ArrayList<>();
        if (cfg.rules == null) cfg.rules = defaultRules();
        return cfg;
    }

    public void save(Path file) {
        try {
            Files.createDirectories(file.getParent());
            try (Writer out = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
                GSON.toJson(this, out);
            }
        } catch (IOException e) {
            ChatBotsMod.LOGGER.error("Не удалось сохранить {}", file, e);
        }
    }
}
