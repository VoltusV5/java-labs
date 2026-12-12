package lab7.net;

import com.fasterxml.jackson.databind.node.ObjectNode;

public record TcpResponse(Boolean ok, ObjectNode data, String error) {
    /*
    Успешный ответ содержит данные, отказ содержит текст ошибки.
    */
    public TcpResponse {
        if (ok == null || (ok && data == null) || (!ok && error == null)) {
            throw new IllegalArgumentException("Неверный формат ответа сервера.");
        }
    }

    public static TcpResponse success(ObjectNode data) {
        return new TcpResponse(true, data, null);
    }

    public static TcpResponse failure(String error) {
        String message = error == null ? "Операция завершилась ошибкой." : error;
        return new TcpResponse(false, null, message);
    }
}
