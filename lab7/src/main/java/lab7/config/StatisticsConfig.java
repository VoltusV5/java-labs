package lab7.config;

import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.util.Locale;
import java.util.Properties;

public record StatisticsConfig(InetSocketAddress destination, Mode mode, NetworkInterface networkInterface,
                               int updateSeconds, int sendSeconds) {
    public enum Mode { UNICAST, MULTICAST, BROADCAST }

    static StatisticsConfig load(Properties values) throws IOException {
        Mode mode;
        try {
            mode = Mode.valueOf(values.getProperty("statistics.mode", "unicast").strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("statistics.mode: укажите unicast, multicast или broadcast.");
        }
        String defaultHost = switch (mode) {
            case UNICAST -> "127.0.0.1";
            case MULTICAST -> "239.255.7.7";
            case BROADCAST -> "255.255.255.255";
        };
        String host = values.getProperty("statistics.host", defaultHost).strip();
        if (host.isEmpty()) {
            throw new IllegalArgumentException("Укажите адрес в statistics.host.");
        }
        InetAddress ip = InetAddress.getByName(host);
        if (mode == Mode.MULTICAST && !ip.isMulticastAddress()
                || mode != Mode.MULTICAST && ip.isMulticastAddress()
                || mode == Mode.BROADCAST && !(ip instanceof Inet4Address)
                || ip.isAnyLocalAddress()) {
            throw new IllegalArgumentException("statistics.host не подходит для выбранного режима UDP.");
        }
        int port = NetworkConfig.number(values, "statistics.port", "5051", 65535);
        String interfaceIp = values.getProperty("statistics.interface", "").strip();
        NetworkInterface networkInterface = null;
        if (mode == Mode.MULTICAST && !interfaceIp.isEmpty()) {
            networkInterface = NetworkInterface.getByInetAddress(InetAddress.getByName(interfaceIp));
            if (networkInterface == null || !networkInterface.isUp()) {
                throw new IllegalArgumentException("statistics.interface: укажите IP активного сетевого интерфейса.");
            }
        }
        return new StatisticsConfig(new InetSocketAddress(ip, port), mode, networkInterface,
                NetworkConfig.number(values, "machines.interval.seconds", "5", 86400),
                NetworkConfig.number(values, "statistics.interval.seconds", "5", 86400));
    }
}
