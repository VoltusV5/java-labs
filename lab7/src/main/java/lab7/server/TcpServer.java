package lab7.server;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import lab7.config.StatisticsConfig;
import lab7.net.JsonProtocol;
import lab7.net.TcpRequest;
import lab7.net.TcpResponse;
import lab7.view.ConsoleView;

public final class TcpServer {
    private static final int MAX_CONNECTIONS = 12;
    private final RequestHandler handler;
    private final ConsoleView view;
    private final ScheduledThreadPoolExecutor deadlines = new ScheduledThreadPoolExecutor(1);

    public TcpServer(RequestHandler handler, ConsoleView view) {
        /*
        Настраивает обработчик, вывод и удаление отменённых таймеров.
        */
        this.handler = handler;
        this.view = view;
        deadlines.setRemoveOnCancelPolicy(true);
    }

    public void run(InetSocketAddress address, StatisticsConfig statistics) throws IOException {
        /*
        Принимает TCP-соединения и выделяет каждому свободный рабочий поток.

        Args:
            address: IP-адрес и порт сервера.
        */
        var workers = new ThreadPoolExecutor(0, MAX_CONNECTIONS, 30, TimeUnit.SECONDS,
                new SynchronousQueue<>());
        try (ServerSocket listener = new ServerSocket()) {
            listener.bind(address);
            view.line("Сервер слушает " + listener.getLocalSocketAddress());
            try (var updates = new BackgroundUpdates(handler, statistics, view)) {
                while (!Thread.currentThread().isInterrupted()) {
                    Socket connection = listener.accept();
                    try {
                        workers.execute(() -> serve(connection));
                    } catch (RejectedExecutionException e) {
                        closeSocket(connection);
                    }
                }
            }
        } finally {
            workers.shutdownNow();
            deadlines.shutdown();
        }
    }

    private void serve(Socket socket) {
        /*
        Обслуживает запросы одного клиента. При ошибке фрейма закрывает только это соединение.
        */
        try (socket; var session = new RequestHandler.Session()) {
            var input = socket.getInputStream();
            var output = socket.getOutputStream();
            do {
                socket.setSoTimeout(session.active() ? 45_000 : 5_000);
                int first = input.read();
                if (first == -1) {
                    return;
                }
                var deadline = deadlines.schedule(() -> closeSocket(socket), 15, TimeUnit.SECONDS);
                try {
                    byte[] request = JsonProtocol.read(input, first, JsonProtocol.MAX_REQUEST_BYTES);
                    JsonProtocol.write(output, response(request, session), JsonProtocol.MAX_MESSAGE_BYTES);
                } finally {
                    deadline.cancel(false);
                }
            } while (session.active());
        } catch (SocketTimeoutException e) {
            view.error("Соединение закрыто по тайм-ауту.");
        } catch (IOException e) {
            view.error("Соединение закрыто: " + e.getMessage());
        } catch (RuntimeException e) {
            view.error("Ошибка обработки соединения: " + e.getClass().getSimpleName());
        }
    }

    private TcpResponse response(byte[] bytes, RequestHandler.Session session) {
        /*
        Формирует ответ с результатом или понятной ошибкой для клиента.
        */
        TcpRequest request;
        try {
            request = JsonProtocol.decode(bytes, TcpRequest.class);
        } catch (IOException e) {
            return TcpResponse.failure("Некорректный JSON или формат запроса.");
        }
        try {
            return TcpResponse.success(handler.handle(request.op(), request.arguments(), session));
        } catch (IllegalArgumentException | IllegalStateException e) {
            return TcpResponse.failure(e.getMessage());
        } catch (IOException | SecurityException e) {
            view.error("Ошибка серверного файла: " + e.getMessage());
            String message = e instanceof java.nio.file.NoSuchFileException
                    ? "Файл на сервере не найден."
                    : e instanceof java.nio.file.FileSystemException || e instanceof SecurityException
                    ? "Файл на сервере недоступен." : e.getMessage();
            return TcpResponse.failure(message);
        }
    }

    private static void closeSocket(Socket socket) {
        /*
        Закрывает соединение при истечении тайм-аута или отсутствии свободного потока.
        */
        try {
            socket.close();
        } catch (IOException e) {
            // Соединение уже закрывается.
        }
    }
}
