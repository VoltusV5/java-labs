package lab6.config;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

public record NetworkConfig(InetSocketAddress address) {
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
        int port;
        try {
            port = Integer.parseInt(values.getProperty("server.port", "").strip());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("server.port должен быть целым числом.");
        }
        if (port < 1 || port > 65535) {
            throw new IllegalArgumentException("server.port должен быть от 1 до 65535.");
        }
        InetAddress ip = InetAddress.getByName(host);
        InetSocketAddress address = new InetSocketAddress(ip, port);
        return new NetworkConfig(address);
    }
}
