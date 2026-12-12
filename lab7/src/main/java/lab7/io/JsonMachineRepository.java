package lab7.io;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Locale;
import java.util.regex.Pattern;
import lab7.model.DripCoffeeMaker;
import lab7.model.GrinderCoffeeMachine;
import lab7.model.LatteMachine;
import lab7.model.MachineInventory;
import lab7.net.JsonFields;
import lab7.net.JsonProtocol;

public final class JsonMachineRepository {
    public static final String DEFAULT_FILE = "machines.json";
    public static final String EXAMPLE_FILE = "example.json";
    private static final Pattern FILE_NAME = Pattern.compile("[\\p{L}\\p{N}_-][\\p{L}\\p{N}_ .-]{0,95}");
    private static final Pattern WINDOWS_DEVICE = Pattern.compile(
            "(?i)(?:CON|PRN|AUX|NUL|COM[0-9¹²³]|LPT[0-9¹²³])(?:[ .].*)?");
    private final Path directory;

    public JsonMachineRepository(Path directory) throws IOException {
        /*
        Создаёт каталог данных и запоминает его фактический абсолютный путь.
        */
        this.directory = Files.createDirectories(directory).toRealPath();
    }

    public void initialize() throws IOException {
        /*
        Создаёт основной список и учебный пример, если соответствующих файлов ещё нет.
        */
        Path file = resolve(DEFAULT_FILE, ".json");
        if (Files.notExists(file, LinkOption.NOFOLLOW_LINKS)) {
            MachineInventory inventory = new MachineInventory();
            inventory.add(new DripCoffeeMaker());
            inventory.add(new LatteMachine());
            inventory.add(new GrinderCoffeeMachine());
            save(DEFAULT_FILE, inventory);
        }
        installExample(EXAMPLE_FILE, ".json");
        installExample("example.txt", ".txt");
    }

    private void installExample(String name, String suffix) throws IOException {
        Path example = resolve(name, suffix);
        if (Files.notExists(example, LinkOption.NOFOLLOW_LINKS)) {
            try (var input = JsonMachineRepository.class.getResourceAsStream("/" + name)) {
                if (input == null) {
                    throw new IOException("В сборке отсутствует " + name + ".");
                }
                MachineFiles.replace(example, input.readAllBytes());
            }
        }
    }

    public Path resolve(String name, String suffix) throws IOException {
        /*
        Проверяет имя файла в каталоге данных и отклоняет ссылки и специальные файлы.
        */
        if (!FILE_NAME.matcher(name).matches() || !name.toLowerCase(Locale.ROOT).endsWith(suffix)
                || WINDOWS_DEVICE.matcher(name).matches()) {
            throw new IllegalArgumentException("Укажите имя файла " + suffix + " без пути.");
        }
        Path file = directory.resolve(name);
        if (!Files.notExists(file, LinkOption.NOFOLLOW_LINKS)
                && !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Ожидался обычный файл: " + name);
        }
        return file;
    }

    public MachineInventory read(String name) throws IOException {
        /*
        Читает ограниченный снимок JSON и восстанавливает машины и их ID.
        */
        if (isTextFile(name)) {
            var result = readText(name, true);
            MachineInventory inventory = new MachineInventory();
            inventory.addAll(result.machines());
            return inventory;
        }
        return decode(name, readBytes(resolve(name, ".json")));
    }

    public static boolean isTextFile(String name) {
        return name.toLowerCase(Locale.ROOT).endsWith(".txt");
    }

    public CoffeeMachineFileReader.Result readText(String name, boolean strict) throws IOException {
        return new CoffeeMachineFileReader().read(resolve(name, ".txt"), strict);
    }

    private byte[] readBytes(Path path) throws IOException {
        /*
        Читает содержимое обычного файла с ограничением размера.
        */
        try (var input = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
            byte[] bytes = input.readNBytes(JsonProtocol.MAX_MESSAGE_BYTES + 1);
            if (bytes.length > JsonProtocol.MAX_MESSAGE_BYTES) {
                throw new IOException("Слишком большой файл JSON: " + path.getFileName());
            }
            return bytes;
        }
    }

    private MachineInventory decode(String name, byte[] bytes) throws IOException {
        /*
        Разбирает снимок и проверяет, что все машины можно восстановить.
        */
        try {
            var data = JsonProtocol.parse(bytes);
            JsonNode machines = data.path("machines");
            if (!machines.isArray() || machines.size() > MachineInventory.MAX_MACHINES) {
                throw new IOException("Поле machines должно быть массивом до "
                        + MachineInventory.MAX_MACHINES + " устройств.");
            }
            MachineInventory inventory = new MachineInventory();
            for (JsonNode machine : machines) {
                inventory.restore(JsonFields.integer(machine, "id"), MachineJson.restore(machine));
            }
            if (data.has("nextId")) {
                inventory.restoreNextId(JsonFields.integer(data, "nextId"));
            }
            return inventory;
        } catch (IllegalArgumentException | IllegalStateException e) {
            throw new IOException("Некорректные данные в " + name + ": " + e.getMessage(), e);
        }
    }

    public void save(String name, MachineInventory inventory) throws IOException {
        /*
        Записывает полный снимок только после успешного преобразования в JSON.
        */
        Path target = resolve(name, ".json");
        var data = JsonProtocol.object().put("nextId", inventory.nextId());
        var machines = data.putArray("machines");
        for (var entry : inventory.entries()) {
            machines.add(MachineJson.snapshot(entry.getKey(), entry.getValue()));
        }
        MachineFiles.replace(target, JsonProtocol.encode(data, JsonProtocol.MAX_MESSAGE_BYTES));
    }

    public void replace(String source, String target) throws IOException {
        /*
        Проверяет исходный снимок и безопасно заменяет другой JSON-файл.
        */
        String suffix = isTextFile(source) ? ".txt" : ".json";
        Path first = resolve(source, suffix);
        Path second = resolve(target, suffix);
        if (first.equals(second) || (Files.exists(first) && Files.exists(second) && Files.isSameFile(first, second))) {
            throw new IllegalArgumentException("Укажите два разных файла.");
        }
        byte[] bytes = readBytes(first);
        if (suffix.equals(".txt")) {
            new CoffeeMachineFileReader().parse(bytes, true);
        } else {
            decode(source, bytes);
        }
        MachineFiles.replace(second, bytes);
    }
}
