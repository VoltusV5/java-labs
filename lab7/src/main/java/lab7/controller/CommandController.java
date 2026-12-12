package lab7.controller;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.concurrent.TimeUnit;
import lab7.client.TcpClient;
import lab7.client.StatisticsReceiver;
import lab7.config.NetworkConfig;
import lab7.config.StatisticsConfig;
import lab7.view.ConsoleView;

public final class CommandController {
    private final ConsoleView view;

    public CommandController(ConsoleView view) {
        /*
        Сохраняет представление для вывода результатов и ошибок клиента.
        */
        this.view = view;
    }

    public int run(String[] args) {
        /*
        Проверяет ключ, загружает настройки клиента и запускает выбранную команду.

        Returns:
            0 при успешной работе, 1 при ошибке сети или файла, 2 при ошибке аргументов.
        */
        String command = args.length == 0 ? "--help" : args[0];
        int expected = switch (command) {
            case "--help", "help", "--interactive" -> 0;
            case "--show" -> 1;
            case "--replace", "--watch" -> 2;
            case "--csv" -> 3;
            default -> -1;
        };
        if (expected < 0 || (args.length > 0 && args.length != expected + 1)) {
            view.error("Неизвестный ключ или неверное число аргументов. Используйте --help.");
            return 2;
        }
        if (command.equals("--help") || command.equals("help")) {
            view.help();
            return 0;
        }
        try {
            int seconds = switch (command) {
                case "--watch" -> period(args[2]);
                case "--csv" -> period(args[3]);
                default -> 0;
            };
            var config = NetworkConfig.load(Path.of("Application.properties"));
            var client = new TcpClient(config.address());
            switch (command) {
                case "--interactive" -> interactive(client, config.statistics());
                case "--show" -> show(client, args[1]);
                case "--replace" -> {
                    var response = client.request(TcpClient.command("replace")
                            .put("file", args[1]).put("target", args[2]));
                    view.line(response.path("message").asText());
                }
                case "--watch" -> watch(client, args[1], seconds);
                case "--csv" -> journal(client, args[1], args[2], seconds);
                default -> throw new IllegalArgumentException("Неизвестный ключ.");
            }
            return 0;
        } catch (IllegalArgumentException e) {
            view.error(e.getMessage());
            return 2;
        } catch (IOException | SecurityException e) {
            view.error(e.getMessage());
            return 1;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return 0;
        }
    }

    private void interactive(TcpClient client, StatisticsConfig config) {
        StatisticsReceiver receiver;
        try {
            receiver = new StatisticsReceiver(config, view);
        } catch (IOException | SecurityException e) {
            view.error("UDP-статистика недоступна: " + e.getMessage());
            new InteractiveController(view, client).run();
            return;
        }
        try (receiver) {
            new InteractiveController(view, client).run();
        }
    }

    private void show(TcpClient client, String file) throws IOException {
        /*
        Запрашивает и выводит один серверный снимок.
        */
        var result = client.request(TcpClient.command("show").put("file", file));
        view.showSnapshot(result.path("machines"));
    }

    private void watch(TcpClient client, String file, int seconds) throws InterruptedException {
        /*
        Запрашивает свежий снимок в каждом цикле и продолжает работу после ошибки чтения.
        */
        view.line("Наблюдение за " + file + ". Для остановки нажмите Ctrl+C.");
        while (!Thread.currentThread().isInterrupted()) {
            view.line(Instant.now());
            try {
                show(client, file);
            } catch (IOException e) {
                view.error(e.getMessage());
            }
            TimeUnit.SECONDS.sleep(seconds);
        }
    }

    private void journal(TcpClient client, String file, String output, int seconds)
            throws IOException, InterruptedException {
        /*
        Открывает журнал на сервере и запрашивает запись изменений с заданным интервалом.
        */
        try (var session = client.connect()) {
            var result = session.request(TcpClient.command("csvStart")
                    .put("file", file).put("journal", output).put("seconds", seconds));
            view.line(result.path("message").asText() + ". Для остановки нажмите Ctrl+C.");
            view.line("Записано строк: " + result.path("rows").asInt());
            while (!Thread.currentThread().isInterrupted()) {
                waitForSample(session, seconds);
                try {
                    result = session.request(TcpClient.command("csvRecord"));
                    view.line("Записано строк: " + result.path("rows").asInt());
                } catch (TcpClient.RequestException e) {
                    view.error(e.getMessage());
                }
            }
        }
    }

    private void waitForSample(TcpClient.Session session, int seconds) throws IOException, InterruptedException {
        /*
        Ждёт очередного чтения. При больших интервалах подтверждает, что клиент ещё подключён.
        */
        int remaining = seconds;
        while (remaining > 20) {
            TimeUnit.SECONDS.sleep(20);
            session.request(TcpClient.command("ping"));
            remaining -= 20;
        }
        TimeUnit.SECONDS.sleep(remaining);
    }

    private int period(String argument) {
        /*
        Преобразует аргумент в положительный интервал в секундах.
        */
        try {
            int seconds = Integer.parseInt(argument);
            if (seconds > 0) {
                return seconds;
            }
        } catch (NumberFormatException e) {
            // Некорректное число и выход за предел int.
        }
        throw new IllegalArgumentException("Интервал должен быть положительным целым числом.");
    }
}
