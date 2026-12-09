package vk;

import okhttp3.Request;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import storage.InMemoryProgressRepository;
import storage.PlayerProgress;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class SessionResumeTest {

    private static final class RecordingVkClient extends VkClient {
        final List<String> sentTexts = new CopyOnWriteArrayList<>();
        final List<String> sentAttachments = new CopyOnWriteArrayList<>();
        volatile CountDownLatch expectedMessages = new CountDownLatch(0);

        RecordingVkClient() {
            super("test_token", 1L);
        }

        @Override
        String execute(Request request) {
            return "{\"response\": 1}";
        }

        @Override
        public void markAsRead(long peerId) {}

        @Override
        public String uploadMessagesPhoto(long peerId, byte[] imageBytes) {
            return "photo1_1";
        }

        @Override
        public void sendMessage(long peerId, String text) {
            sentTexts.add(text);
            expectedMessages.countDown();
        }

        @Override
        public void sendMessageWithKeyboard(long peerId, String text, String keyboard) {
            sentTexts.add(text);
            expectedMessages.countDown();
        }

        @Override
        public void sendMessageWithKeyboard(long peerId, String text, String keyboard, String attachment) {
            sentTexts.add(text);
            if (attachment != null) {
                sentAttachments.add(attachment);
            }
            expectedMessages.countDown();
        }
    }

    @Test
    @DisplayName("При наличии сохранения сессия продолжается без баннера и обновляет прогресс")
    void resumesSavedGameWithoutBanner() throws Exception {
        InMemoryProgressRepository repo = new InMemoryProgressRepository();
        repo.save(777L, new PlayerProgress(1, 4));

        RecordingVkClient client = new RecordingVkClient();
        client.expectedMessages = new CountDownLatch(2);

        SessionManager manager = new SessionManager(client, repo);
        manager.handleMessage(777L, 777L, "d");

        assertTrue(client.expectedMessages.await(3, TimeUnit.SECONDS));
        assertTrue(client.sentTexts.stream().noneMatch(t -> t.contains("Нажмите кнопку ниже, чтобы начать")));
        assertFalse(client.sentAttachments.isEmpty(), "Карта должна отправляться с вложением-картинкой");
        assertEquals(new PlayerProgress(2, 3), repo.load(777L).orElseThrow());

        client.expectedMessages = new CountDownLatch(1);
        manager.handleMessage(777L, 777L, "q");
        assertTrue(client.expectedMessages.await(3, TimeUnit.SECONDS));

        long deadline = System.currentTimeMillis() + 2000;
        while (repo.load(777L).isPresent() && System.currentTimeMillis() < deadline) {
            Thread.sleep(20);
        }
        assertTrue(repo.load(777L).isEmpty());
    }
}