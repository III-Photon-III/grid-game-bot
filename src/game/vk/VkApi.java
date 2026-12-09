package vk;

/** Интерфейс отправки сообщений VK-боту. */
public interface VkApi {

    void sendMessage(long peerId, String text);

    void sendMessageWithKeyboard(long peerId, String text, String keyboard);

    default String uploadMessagesPhoto(long peerId, byte[] pngBytes) {
        return null;
    }

    default void sendMessageWithKeyboard(long peerId, String text, String keyboard, String attachment) {
        sendMessageWithKeyboard(peerId, text, keyboard);
    }
}