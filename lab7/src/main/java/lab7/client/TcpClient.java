package lab7.client;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.EOFException;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import lab7.net.JsonProtocol;
import lab7.net.TcpRequest;
import lab7.net.TcpResponse;

public final class TcpClient {
    private final InetSocketAddress address;

    public TcpClient(InetSocketAddress address) {
        /*
        Запоминает адрес для последующих запросов.
        */
        this.address = address;
    }

    public ObjectNode request(TcpRequest message) throws IOException {
        /*
        Отправляет один запрос в отдельном соединении и возвращает данные ответа.
        */
        try (var session = connect()) {
            return session.request(message);
        }
    }

    public Session connect() throws IOException {
        /*
        Открывает TCP-соединение с ограничением времени ожидания.
        */
        Socket socket = new Socket();
        try {
            socket.connect(address, 3_000);
            socket.setSoTimeout(18_000);
            return new Session(socket);
        } catch (IOException e) {
            try {
                socket.close();
            } catch (IOException closeFailure) {
                e.addSuppressed(closeFailure);
            }
            throw new IOException("Не удалось подключиться к серверу " + address + ".", e);
        }
    }

    public static TcpRequest command(String operation) {
        /*
        Создаёт запрос с именем операции.
        */
        return new TcpRequest(operation, JsonProtocol.object());
    }

    public static final class Session implements AutoCloseable {
        private final Socket socket;

        private Session(Socket socket) {
            /*
            Сохраняет открытое соединение для обмена сообщениями.
            */
            this.socket = socket;
        }

        public ObjectNode request(TcpRequest message) throws IOException {
            /*
            Отправляет запрос и читает ответ целиком. После сбоя запрос автоматически не повторяется.
            */
            byte[] bytes;
            try {
                JsonProtocol.write(socket.getOutputStream(), message, JsonProtocol.MAX_REQUEST_BYTES);
                var input = socket.getInputStream();
                int first = input.read();
                if (first == -1) {
                    throw new EOFException("Сервер закрыл соединение.");
                }
                bytes = JsonProtocol.read(input, first, JsonProtocol.MAX_MESSAGE_BYTES);
            } catch (SocketTimeoutException e) {
                throw new IOException("Сервер не ответил вовремя. Результат запроса неизвестен.", e);
            } catch (IOException e) {
                throw new IOException("Связь с сервером прервана. Результат запроса неизвестен.", e);
            }
            var reply = JsonProtocol.decode(bytes, TcpResponse.class);
            if (!reply.ok()) {
                throw new RequestException(reply.error());
            }
            return reply.data();
        }

        @Override
        public void close() throws IOException {
            /*
            Закрывает сокет и связанные потоки.
            */
            socket.close();
        }
    }

    public static final class RequestException extends IOException {
        private static final long serialVersionUID = 1L;

        private RequestException(String message) {
            /*
            Сохраняет сообщение о запросе, отклонённом сервером.
            */
            super(message);
        }
    }
}
