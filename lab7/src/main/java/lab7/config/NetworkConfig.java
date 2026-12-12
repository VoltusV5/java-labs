package lab7.config;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

public record NetworkConfig(InetSocketAddress address, StatisticsConfig statistics) {
    public static NetworkConfig load(Path file) throws IOException {
        /*
        Читает адрес и порт из Application.properties.

        Args:
            file: путь к файлу настроек в UTF-8.

        Returns:
            Проверенный адрес для подключения клиента или запуска сервера.
        */
        if (!Files.isRegularFile(file)) {
            throw new IOException("Файл настроек не найден: " + file);
        }
        Properties values = new Properties();
        try (var reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            values.load(reader);
        }
        String host = values.getProperty("server.host", "").strip();
        if (host.isEmpty() || host.length() > 253) {
            throw new IllegalArgumentException("Укажите адрес в server.host.");
        }
        int port = number(values, "server.port", "", 65535);
        InetAddress ip = InetAddress.getByName(host);
        return new NetworkConfig(new InetSocketAddress(ip, port), StatisticsConfig.load(values));
    }

    static int number(Properties values, String name, String defaultValue, int max) {
        int number;
        try {
            number = Integer.parseInt(values.getProperty(name, defaultValue).strip());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(name + ": нужно целое число.");
        }
        if (number < 1 || number > max) {
            throw new IllegalArgumentException(name + ": допустимо от 1 до " + max + ".");
        }
        return number;
    }
}
