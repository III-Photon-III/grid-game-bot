package vk;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonSerializer;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.List;

/**
 * Jackson-модель inline-клавиатуры VK Bots API.
 * Читается из JSON-ресурсов и сериализуется в формат, который ждёт VK API.
 */

@JsonIgnoreProperties(ignoreUnknown = true)
public record VkKeyboard(boolean inline, List<List<Button>> buttons) {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Button(Action action, String color) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Action(
            String type,
            @JsonSerialize(using = StringifiedPayloadSerializer.class) ButtonPayload payload,
            String label
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ButtonPayload(String cmd) {}

    public static VkKeyboard loadResource(String resourcePath) {
        try (InputStream in = VkKeyboard.class.getResourceAsStream(resourcePath)) {
            if (in == null) {
                throw new IllegalStateException("Не найден ресурс клавиатуры: " + resourcePath);
            }
            return MAPPER.readValue(in, VkKeyboard.class);
        } catch (IOException e) {
            throw new UncheckedIOException("Ошибка чтения клавиатуры " + resourcePath, e);
        }
    }


    public String toVkJson() {
        try {
            return MAPPER.writeValueAsString(this);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Ошибка сериализации клавиатуры VK", e);
        }
    }

    private static final class StringifiedPayloadSerializer extends JsonSerializer<ButtonPayload> {
        @Override
        public void serialize(ButtonPayload value, JsonGenerator gen, SerializerProvider serializers)
                throws IOException {
            if (value == null) {
                gen.writeNull();
            } else {
                gen.writeString(MAPPER.writeValueAsString(value));
            }
        }
    }
}
