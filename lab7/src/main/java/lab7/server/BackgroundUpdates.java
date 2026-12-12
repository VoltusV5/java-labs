package lab7.server;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.MulticastSocket;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import lab7.config.StatisticsConfig;
import lab7.net.JsonProtocol;
import lab7.view.ConsoleView;

public final class BackgroundUpdates implements AutoCloseable {
    private final ScheduledExecutorService tasks = Executors.newSingleThreadScheduledExecutor();

    public BackgroundUpdates(RequestHandler handler, StatisticsConfig config, ConsoleView view) {
        tasks.scheduleWithFixedDelay(() -> {
            try {
                handler.updateSettings();
            } catch (RuntimeException e) {
                view.error("Не удалось обновить настройки: " + e.getMessage());
            }
        }, config.updateSeconds(), config.updateSeconds(), TimeUnit.SECONDS);
        tasks.scheduleWithFixedDelay(() -> publish(handler, config, view),
                0, config.sendSeconds(), TimeUnit.SECONDS);
    }

    private void publish(RequestHandler handler, StatisticsConfig config, ConsoleView view) {
        /*
        UDP-пакет несёт полный снимок. После сбоя следующая отправка состоится по расписанию.
        */
        try (var socket = new MulticastSocket()) {
            if (config.mode() == StatisticsConfig.Mode.BROADCAST) {
                socket.setBroadcast(true);
            }
            if (config.networkInterface() != null) {
                socket.setNetworkInterface(config.networkInterface());
            }
            byte[] data = JsonProtocol.encode(handler.liveStatistics(), JsonProtocol.MAX_DATAGRAM_BYTES);
            socket.send(new DatagramPacket(data, data.length, config.destination()));
        } catch (IOException | RuntimeException e) {
            view.error("Не удалось отправить UDP-статистику: " + e.getMessage());
        }
    }

    @Override
    public void close() {
        tasks.shutdownNow();
    }
}
