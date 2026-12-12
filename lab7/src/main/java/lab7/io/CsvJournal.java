package lab7.io;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import lab7.model.MachineInventory;

public final class CsvJournal implements AutoCloseable {
    private static final String HEADER = "timestamp,machine,property,value\r\n";
    private static final long LOCK_POSITION = Long.MAX_VALUE - 1;
    private final FileChannel channel;
    private final FileLock lock;
    private Map<Property, String> previous = Map.of();

    private record Property(String machine, String name) {}

    public CsvJournal(Path path) throws IOException {
        /*
        Открывает журнал и резервирует один байт за концом файла. Журнал остаётся доступным для чтения.
        */
        channel = FileChannel.open(path, LinkOption.NOFOLLOW_LINKS, StandardOpenOption.CREATE,
                StandardOpenOption.READ, StandardOpenOption.WRITE);
        try {
            lock = channel.tryLock(LOCK_POSITION, 1, false);
            if (lock == null) {
                throw new IOException("Журнал уже используется.");
            }
            checkExistingJournal();
        } catch (OverlappingFileLockException e) {
            channel.close();
            throw new IOException("Журнал уже используется.", e);
        } catch (IOException | RuntimeException e) {
            channel.close();
            throw e;
        }
    }

    private void checkExistingJournal() throws IOException {
        /*
        Проверяет заголовок и окончание последней записи существующего CSV.
        */
        long size = channel.size();
        if (size == 0) {
            return;
        }
        byte[] header = HEADER.getBytes(StandardCharsets.UTF_8);
        ByteBuffer first = ByteBuffer.allocate(header.length);
        while (first.hasRemaining() && channel.read(first) != -1) {
            // Собираем заголовок даже при неполном чтении.
        }
        channel.position(size - 1);
        ByteBuffer last = ByteBuffer.allocate(1);
        if (first.hasRemaining() || !Arrays.equals(header, first.array())
                || channel.read(last) != 1 || last.get(0) != '\n') {
            throw new IOException("Неверный формат или незавершённая запись журнала CSV.");
        }
    }

    public int record(Instant time, MachineInventory inventory) throws IOException {
        /*
        Записывает отличия от предыдущего снимка. При ошибке восстанавливает прежний размер файла.

        Returns:
            Количество добавленных строк без заголовка.
        */
        Map<Property, String> current = snapshot(inventory);
        if (current.equals(previous)) {
            return 0;
        }
        long start = channel.size();
        StringBuilder rows = new StringBuilder();
        if (start == 0) {
            rows.append(HEADER);
        }
        int count = 0;
        for (var entry : current.entrySet()) {
            if (!entry.getValue().equals(previous.get(entry.getKey()))) {
                appendRow(rows, time, entry.getKey(), entry.getValue());
                count++;
            }
        }
        for (Property property : previous.keySet()) {
            if (!current.containsKey(property)) {
                appendRow(rows, time, property, "");
                count++;
            }
        }
        try {
            channel.position(start);
            ByteBuffer bytes = StandardCharsets.UTF_8.encode(rows.toString());
            while (bytes.hasRemaining()) {
                channel.write(bytes);
            }
            channel.force(false);
        } catch (IOException e) {
            try {
                channel.truncate(start);
            } catch (IOException rollbackFailure) {
                e.addSuppressed(rollbackFailure);
            }
            throw e;
        }
        previous = current;
        return count;
    }

    private static void appendRow(StringBuilder rows, Instant time, Property property, String value) {
        /*
        Добавляет строку CSV и экранирует кавычки в значении свойства.
        */
        rows.append(time).append(',').append(property.machine()).append(',').append(property.name())
                .append(",\"").append(value.replace("\"", "\"\"")).append("\"\r\n");
    }

    private static Map<Property, String> snapshot(MachineInventory inventory) {
        /*
        Собирает значения по постоянному ID машины и имени свойства.
        */
        Map<Property, String> values = new LinkedHashMap<>();
        for (var entry : inventory.entries()) {
            var data = MachineJson.snapshot(entry.getKey(), entry.getValue());
            String id = data.path("type").asText() + "#" + entry.getKey();
            for (var field : data.properties()) {
                if (!field.getKey().equals("id")) {
                    values.put(new Property(id, field.getKey()), field.getValue().asText());
                }
            }
        }
        return values;
    }

    @Override
    public void close() throws IOException {
        /*
        Снимает блокировку журнала и закрывает файл.
        */
        try {
            lock.close();
        } finally {
            channel.close();
        }
    }
}
