package lab7.net;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.StreamReadConstraints;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

public final class JsonProtocol {
    public static final int MAX_REQUEST_BYTES = 16 * 1024;
    public static final int MAX_MESSAGE_BYTES = 2 * 1024 * 1024;
    public static final int MAX_DATAGRAM_BYTES = 1200;
    private static final ObjectMapper JSON = JsonMapper.builder(JsonFactory.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .streamReadConstraints(StreamReadConstraints.builder()
                    .maxNestingDepth(24).maxNumberLength(32).maxStringLength(4096).build())
            .build()).enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .disable(MapperFeature.ALLOW_COERCION_OF_SCALARS).build();

    private JsonProtocol() {
        /*
        Закрывает создание экземпляров класса со статическими методами.
        */
    }

    public static ObjectNode object() {
        /*
        Создаёт пустой JSON-объект для сообщения или записи файла.
        */
        return JSON.createObjectNode();
    }

    public static ObjectNode parse(byte[] bytes) throws IOException {
        /*
        Декодирует UTF-8 и разбирает ровно один JSON-объект.
        */
        String text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        JsonNode value = JSON.readTree(text.startsWith("\uFEFF") ? text.substring(1) : text);
        if (!(value instanceof ObjectNode object)) {
            throw new IOException("Ожидался JSON-объект.");
        }
        return object;
    }

    public static <T> T decode(byte[] bytes, Class<T> type) throws IOException {
        return JSON.treeToValue(parse(bytes), type);
    }

    public static byte[] encode(Object object, int limit) throws IOException {
        /*
        Кодирует объект компактным JSON в UTF-8 и проверяет размер результата.
        */
        byte[] bytes = JSON.writeValueAsBytes(object);
        if (bytes.length > limit) {
            throw new IOException("Размер JSON превышает допустимый предел.");
        }
        return bytes;
    }

    public static byte[] read(InputStream input, int first, int limit) throws IOException {
        /*
        Дочитывает заголовок и тело сообщения после уже прочитанного первого байта.

        Args:
            input: поток соединения.
            first: первый байт четырёхбайтового заголовка.
            limit: максимальное количество байтов в теле сообщения.

        Raises:
            IOException: если длина неверна или сообщение оборвалось.
        */
        byte[] rest = input.readNBytes(3);
        if (rest.length != 3) {
            throw new EOFException("Заголовок сообщения оборвался.");
        }
        int length = (first << 24) | ((rest[0] & 255) << 16)
                | ((rest[1] & 255) << 8) | (rest[2] & 255);
        if (length < 1 || length > limit) {
            throw new IOException("Недопустимая длина сообщения: " + length);
        }
        byte[] bytes = input.readNBytes(length);
        if (bytes.length != length) {
            throw new EOFException("Тело сообщения оборвалось.");
        }
        return bytes;
    }

    public static void write(OutputStream output, Object value, int limit) throws IOException {
        /*
        Объединяет заголовок и весь JSON в одном буфере и отправляет его в TCP-поток.
        */
        byte[] bytes = encode(value, limit);
        byte[] message = ByteBuffer.allocate(Integer.BYTES + bytes.length)
                .putInt(bytes.length).put(bytes).array();
        output.write(message);
        output.flush();
    }
}
