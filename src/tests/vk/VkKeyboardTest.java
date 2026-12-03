package vk;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class VkKeyboardTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Test
    @DisplayName("Все JSON-ресурсы клавиатур загружаются и сериализуются в формат VK")
    void loadsAndSerializesAllKeyboardResources() throws Exception {
        for (String path : new String[]{
                "/vk/keyboards/start.json",
                "/vk/keyboards/direction.json",
                "/vk/keyboards/end_game.json"
        }) {
            VkKeyboard keyboard = VkKeyboard.loadResource(path);
            assertTrue(keyboard.inline(), path);
            assertFalse(keyboard.buttons().isEmpty(), path);

            String vkJson = keyboard.toVkJson();
            JsonNode root = MAPPER.readTree(vkJson);
            assertTrue(root.path("inline").asBoolean(), path);

            for (JsonNode row : root.path("buttons")) {
                for (JsonNode btn : row) {
                    JsonNode payloadNode = btn.path("action").path("payload");
                    assertTrue(payloadNode.isTextual(), "payload для VK должен быть строкой в " + path);
                    JsonNode parsedPayload = MAPPER.readTree(payloadNode.asText());
                    assertTrue(parsedPayload.hasNonNull("cmd"), "В payload должен быть cmd в " + path);
                }
            }
        }
    }

    @Test
    @DisplayName("Сериализованный payload кнопки из end_game.json корректно разбирается VkUpdates")
    void roundTripsButtonPayloadWithVkUpdates() throws Exception {
        VkKeyboard endGame = VkKeyboard.loadResource("/vk/keyboards/end_game.json");
        JsonNode root = MAPPER.readTree(endGame.toVkJson());

        String restartPayload = root.path("buttons").get(0).get(0).path("action").path("payload").asText();
        String quitPayload = root.path("buttons").get(1).get(0).path("action").path("payload").asText();

        JsonNode restartEvent = MAPPER.createObjectNode().set("object",
                MAPPER.createObjectNode().set("message",
                        MAPPER.createObjectNode()
                                .put("text", "Сыграть снова")
                                .put("payload", restartPayload)
                                .put("peer_id", 10L)
                                .put("from_id", 10L)));

        JsonNode quitEvent = MAPPER.createObjectNode().set("object",
                MAPPER.createObjectNode().set("message",
                        MAPPER.createObjectNode()
                                .put("text", "Выйти")
                                .put("payload", quitPayload)
                                .put("peer_id", 10L)
                                .put("from_id", 10L)));

        assertEquals("/restart", VkUpdates.text(restartEvent));
        assertEquals("/quit", VkUpdates.text(quitEvent));
    }
}
