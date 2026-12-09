package view;

import exceptions.VkApiException;
import model.*;
import vk.VkApi;
import vk.VkKeyboard;

import java.util.concurrent.BlockingQueue;

public final class VkView implements GameView {
    private String lastGrid;
    private String lastAttachment;
    private static final String START_KEYBOARD =
            VkKeyboard.loadResource("/vk/keyboards/start.json").toVkJson();
    private static final String DIRECTION_KEYBOARD =
            VkKeyboard.loadResource("/vk/keyboards/direction.json").toVkJson();
    private static final String END_GAME_KEYBOARD =
            VkKeyboard.loadResource("/vk/keyboards/end_game.json").toVkJson();
    private enum Tile {
        WALL("⬛"),
        FLOOR("⬜"),
        PLAYER("🟦"),
        EXIT("🟩"),
        MONSTER("🟪"),
        POTION("🟨");

        private final String symbol;

        Tile(String symbol) {
            this.symbol = symbol;
        }

        String symbol() {
            return symbol;
        }
    }

    private final long peerId;
    private final VkApi api;
    private final BlockingQueue<String> inputQueue;

    private final ConsoleView texts = new ConsoleView();

    public VkView(long peerId, VkApi api, BlockingQueue<String> inputQueue) {
        this.peerId = peerId;
        this.api = api;
        this.inputQueue = inputQueue;
    }

    @Override
    public String readLine() {
        try {
            return inputQueue.take();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
    }

    @Override
    public void printBanner() {
        String text = "ИГРА «ЛАБИРИНТ»\n\n"
                + "Скользите по лабиринту от препятствия к препятствию и доберитесь до выхода.\n"
                + "Монстры отнимают здоровье, зелья лечат (не выше максимума).\n"
                + "При нуле здоровья — поражение.\n\n"
                + "Обозначения на карте:\n"
                + "  Синий рыцарь — вы (игрок)\n"
                + "  Зелёный портал — выход с уровня\n"
                + "  Фиолетовый монстр — враг (отнимает здоровье)\n"
                + "  Красное зелье — восстановление здоровья\n"
                + "  Тёмные каменные блоки — стены\n"
                + "  Светлая плитка — свободный путь\n\n"
                + "Управление: кнопки под картой или W / A / S / D, Q — выход, /help — справка.\n\n"
                + "Нажмите кнопку ниже, чтобы начать…";
        send(text, START_KEYBOARD);
        String firstInput = readLine();
        if (firstInput != null && (firstInput.startsWith("/") || "q".equalsIgnoreCase(firstInput.trim()))) {
            inputQueue.offer(firstInput);
        }
    }

    @Override
    public void printHelp() {
        send("СПРАВКА И КОМАНДЫ\n\n"
                + "Управление: кнопки под картой или W вверх, S вниз, A влево, D вправо, Q выход.\n\n"
                + "Команды:\n"
                + "  /help — эта справка\n"
                + "  /restart — новый забег с нуля:\n"
                + "    здоровье и прогресс сбрасываются,\n"
                + "    обучающие уровни начинаются заново\n"
                + "  /seed N — новый забег с сидом N\n"
                + "    (детерминированные лабиринты)\n"
                + "  /quit — выйти из игры\n\n"
                + "Правила:\n"
                + "  Вы скользите до ближайшей стены или зелёного портала (выхода).\n"
                + "  Фиолетовый монстр — минус здоровье (монстр исчезает).\n"
                + "  Красное зелье — плюс здоровье (не выше максимума).\n"
                + "  При 0 здоровья — поражение.\n\n"
                + "Нажмите кнопку или отправьте любое сообщение, чтобы вернуться в игру…");
    }

    @Override
    public void render(Level level, Player player, String statusMessage) {
        StringBuilder text = new StringBuilder();
        text.append("Уровень: ").append(player.getCurrentLevelNumber())
                .append(" | Пройдено: ").append(player.getLevelsCompleted())
                .append(" | Здоровье: ").append(player.getHealth())
                .append(" / ").append(player.getMaxHealth());
        if (statusMessage != null && !statusMessage.isEmpty()) {
            text.append("\n\n").append(statusMessage);
        }

        String attachment = getOrUploadMapAttachment(level, player);
        if (attachment == null) {
            // Fallback на старую эмодзи-сетку, если загрузка фото не сработала
            text.append("\n\n").append(grid(level, player));
        }

        send(text.toString(), DIRECTION_KEYBOARD, attachment);
    }

    private String getOrUploadMapAttachment(Level level, Player player) {
        String currentGrid = grid(level, player);
        if (currentGrid.equals(lastGrid) && lastAttachment != null) {
            return lastAttachment;
        }
        try {
            byte[] png = MapImageRenderer.renderPng(level, player);
            String uploaded = api.uploadMessagesPhoto(peerId, png);
            if (uploaded != null && !uploaded.isEmpty()) {
                lastGrid = currentGrid;
                lastAttachment = uploaded;
                return uploaded;
            }
        } catch (RuntimeException e) {
            System.err.println("Failed to upload map image for peer " + peerId
            + " (" + e.getClass().getSimpleName() + "): " + e.getMessage());
        }
        return null;
    }

    @Override
    public void printExit(Player player) {
        String text = "ВЫ ВЫШЛИ ИЗ ИГРЫ\n"
                + "Пройдено уровней: " + player.getLevelsCompleted()
                + "\n\n";
        send(text, END_GAME_KEYBOARD);
    }

    @Override
    public void printDefeat(Player player) {
        String text = "ВЫ ПОГИБЛИ\n"
                + "Вас убил монстр. Здоровье: "
                + Math.max(0, player.getHealth()) + " / " + player.getMaxHealth()
                + "\nПройдено уровней: " + player.getLevelsCompleted()
                + "\n\n/restart — сыграть ещё раз, /quit — выйти";
        send(text, END_GAME_KEYBOARD);
    }

    @Override
    public String getInvalidCommandMessage() {
        return texts.getInvalidCommandMessage();
    }

    @Override
    public String getUnknownCommandMessage(String command) {
        return texts.getUnknownCommandMessage(command);
    }

    @Override
    public String getRestartMessage() {
        return texts.getRestartMessage();
    }

    @Override
    public String getSeedMessage(long seed) {
        return texts.getSeedMessage(seed);
    }

    @Override
    public String getInvalidSeedMessage() {
        return texts.getInvalidSeedMessage();
    }

    @Override
    public String getHealMessage(int health, int maxHealth) {
        return texts.getHealMessage(health, maxHealth);
    }

    @Override
    public String getDamageMessage(int health, int maxHealth) {
        return texts.getDamageMessage(health, maxHealth);
    }

    @Override
    public String getLevelCompleteMessage(int levelsCompleted) {
        return texts.getLevelCompleteMessage(levelsCompleted);
    }

    private String grid(Level level, Player player) {
        Position playerPosition = player.getPosition();
        StringBuilder builder = new StringBuilder();
        for (int row = 0; row < level.getHeight(); row++) {
            for (int col = 0; col < level.getWidth(); col++) {
                builder.append(tileAt(level, playerPosition, new Position(row, col)).symbol());
            }
            builder.append('\n');
        }
        int length = builder.length();
        if (length > 0) {
            builder.setLength(length - 1);
        }
        return builder.toString();
    }

    private Tile tileAt(Level level, Position playerPosition, Position position) {
        if (position.equals(playerPosition)) {
            return Tile.PLAYER;
        }
        if (level.isExit(position)) {
            return Tile.EXIT;
        }
        if (level.isItem(position)) {
            return tileOf(level.itemAt(position));
        }
        if (level.cellAt(position) == Level.Cell.WALL) {
            return Tile.WALL;
        }
        return Tile.FLOOR;
    }

    private Tile tileOf(Item item) {
        if (item instanceof Monster) {
            return Tile.MONSTER;
        }
        if (item instanceof Potion) {
            return Tile.POTION;
        }
        return Tile.FLOOR;
    }

    private void send(String text) {
        send(text, null, null);
    }

    private void send(String text, String keyboard) {
        send(text, keyboard, null);
    }

    private void send(String text, String keyboard, String attachment) {
        System.out.println("DEBUG send to peer " + peerId + ": " + text.substring(0, Math.min(text.length(), 80)));
        try {
            if (attachment != null) {
                api.sendMessageWithKeyboard(peerId, text, keyboard, attachment);
            } else if (keyboard != null) {
                api.sendMessageWithKeyboard(peerId, text, keyboard);
            } else {
                api.sendMessage(peerId, text);
            }
        } catch (RuntimeException e) {
            String detail = e.getMessage();
            if (e instanceof VkApiException apiErr) {
                detail = "VK API error " + apiErr.getErrorCode() + ": " + e.getMessage();
            }
            System.err.println("Failed to send VK message to peer " + peerId + ": " + detail);
        }
    }
}