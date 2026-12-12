package lab7.io;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;

public final class MachineFiles {
    private MachineFiles() {
        /*
        Закрывает создание экземпляров класса со статическими операциями.
        */
    }

    public static void replace(Path target, byte[] contents) throws IOException {
        /*
        Пишет данные во временный файл и атомарно заменяет файл назначения.

        Args:
            target: путь к файлу назначения.
            contents: полностью подготовленные байты для записи.
        */
        Path temporary = Files.createTempFile(target.getParent(), ".lab7-", ".tmp");
        try {
            try (FileChannel channel = FileChannel.open(temporary, StandardOpenOption.WRITE)) {
                ByteBuffer buffer = ByteBuffer.wrap(contents);
                while (buffer.hasRemaining()) {
                    channel.write(buffer);
                }
                channel.force(true);
            }
            Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
}
