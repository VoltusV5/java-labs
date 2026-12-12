package lab7.client;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.net.MulticastSocket;
import java.net.SocketTimeoutException;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;
import lab7.config.StatisticsConfig;
import lab7.net.JsonProtocol;
import lab7.net.StatisticsSnapshot;
import lab7.view.ConsoleView;

public final class StatisticsReceiver implements AutoCloseable {
    private final DatagramSocket socket;
    private final ConsoleView view;
    private final long staleAfter;

    public StatisticsReceiver(StatisticsConfig config, ConsoleView view) throws IOException {
        this.view = view;
        this.staleAfter = TimeUnit.SECONDS.toNanos(3L * config.sendSeconds());
        socket = openSocket(config);
        Thread listener = new Thread(this::receive, "udp-statistics");
        listener.setDaemon(true);
        listener.start();
    }

    private static DatagramSocket openSocket(StatisticsConfig config) throws IOException {
        int port = config.destination().getPort();
        boolean multicast = config.mode() == StatisticsConfig.Mode.MULTICAST;
        DatagramSocket socket = multicast ? new MulticastSocket(null) : new DatagramSocket(null);
        try {
            socket.setReuseAddress(multicast);
            socket.bind(new InetSocketAddress(port));
            if (multicast) {
                socket.joinGroup(config.destination(), config.networkInterface());
            }
            socket.setSoTimeout(1_000);
            return socket;
        } catch (IOException | RuntimeException e) {
            socket.close();
            throw e;
        }
    }

    private void receive() {
        /*
        Получает полные снимки по UDP. Ввод с клавиатуры остаётся в основном потоке.
        */
        byte[] bytes = new byte[JsonProtocol.MAX_DATAGRAM_BYTES + 1];
        DatagramPacket packet = new DatagramPacket(bytes, bytes.length);
        StatisticsSnapshot latest = null;
        long lastUpdate = 0;
        while (!socket.isClosed()) {
            try {
                packet.setLength(bytes.length);
                socket.receive(packet);
                if (packet.getLength() <= JsonProtocol.MAX_DATAGRAM_BYTES) {
                    var update = decode(packet);
                    if (update != null && (latest == null || update.timestamp() > latest.timestamp())) {
                        latest = update;
                        lastUpdate = System.nanoTime();
                        view.updateStatistics(update);
                    }
                }
            } catch (SocketTimeoutException e) {
                // Периодически просыпаемся, чтобы проверить свежесть данных.
            } catch (IOException e) {
                if (!socket.isClosed()) {
                    view.error("Приём UDP-статистики остановлен: " + e.getMessage());
                    view.updateStatistics(null);
                }
                return;
            }
            if (latest != null && System.nanoTime() - lastUpdate >= staleAfter) {
                latest = null;
                view.updateStatistics(null);
            }
        }
    }

    private StatisticsSnapshot decode(DatagramPacket packet) {
        byte[] data = Arrays.copyOf(packet.getData(), packet.getLength());
        try {
            return JsonProtocol.decode(data, StatisticsSnapshot.class);
        } catch (IOException e) {
            // Повреждённый или посторонний пакет можно пропустить до следующего снимка.
            return null;
        }
    }

    @Override
    public void close() {
        socket.close();
    }
}
