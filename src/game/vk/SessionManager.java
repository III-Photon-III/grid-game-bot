package vk;

import storage.InMemoryProgressRepository;
import storage.PlayerProgressRepository;

import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Управляет сессиями игроков и распределяет входящие сообщения по диалогам.
 */
public final class SessionManager {

    private final VkClient client;
    private final PlayerProgressRepository repository;
    private final Map<Long, VkSession> sessions = new ConcurrentHashMap<>();

    public SessionManager(VkClient client) {
        this(client, new InMemoryProgressRepository());
    }

    public SessionManager(VkClient client, PlayerProgressRepository repository) {
        this.client = Objects.requireNonNull(client, "client");
        this.repository = Objects.requireNonNull(repository, "repository");
    }

    public void handleMessage(long peerId, long fromId, String text) {
        if (text == null || text.isEmpty() || peerId == 0) {
            return;
        }
        if (fromId < 0) {
            // Сообщение отправлено сообществом: игнорируем собственное эхо
            return;
        }

        boolean[] created = {false};
        VkSession session = sessions.computeIfAbsent(peerId, id -> {
            created[0] = true;
            return new VkSession(id, client, repository, s -> sessions.remove(id, s));
        });
        if (created[0]) {
            client.markAsRead(peerId);
        }
        // Для новой игры первое сообщение только запускает баннер;
        // саму игру пользователь начнёт нажатием кнопки "Начать игру".
        if (!created[0] || !session.isWaitingStartBanner()) {
            session.offer(text);
        }
    }

    public int getActiveSessionsCount() {
        return sessions.size();
    }
}