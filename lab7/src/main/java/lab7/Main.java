package lab7;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import lab7.config.NetworkConfig;
import lab7.controller.CommandController;
import lab7.io.JsonMachineRepository;
import lab7.server.RequestHandler;
import lab7.server.TcpServer;
import lab7.view.ConsoleView;

public final class Main {
    public static void main(String[] args) {
        /*
        Запускает сервер или консольный клиент и передаёт код завершения операционной системе.
        */
        int status = run(args, new ConsoleView());
        if (status != 0) {
            System.exit(status);
        }
    }

    private static int run(String[] args, ConsoleView view) {
        /*
        Выбирает режим запуска и обрабатывает ошибки конфигурации и открытия серверного порта.
        */
        if (args.length == 0 || !args[0].equals("--server")) {
            return new CommandController(view).run(args);
        }
        if (args.length != 1) {
            view.error("Запуск сервера: --server без дополнительных аргументов.");
            return 2;
        }
        try {
            NetworkConfig config = NetworkConfig.load(Path.of("Application.properties"));
            runServer(config, view);
            return 0;
        } catch (IOException | IllegalArgumentException | SecurityException e) {
            view.error("Не удалось запустить сервер: " + e.getMessage());
            return 1;
        }
    }

    private static void runServer(NetworkConfig config, ConsoleView view) throws IOException {
        /*
        Запускает сервер с блокировкой каталога, чтобы два процесса не меняли одни и те же файлы.
        */
        Path directory = Files.createDirectories(Path.of("data")).toRealPath();
        try (var channel = FileChannel.open(directory.resolve(".server.lock"), LinkOption.NOFOLLOW_LINKS,
                     StandardOpenOption.CREATE, StandardOpenOption.WRITE);
             var lock = channel.tryLock()) {
            if (lock == null) {
                throw new IOException("Каталог данных уже используется другим сервером.");
            }
            var repository = new JsonMachineRepository(directory);
            repository.initialize();

            RequestHandler handler = new RequestHandler(repository);
            TcpServer server = new TcpServer(handler, view);
            server.run(config.address(), config.statistics());
        }
    }
}
