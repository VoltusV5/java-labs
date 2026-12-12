package lab7.server;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.time.Instant;
import java.util.concurrent.Semaphore;
import lab7.io.CsvJournal;
import lab7.io.JsonMachineRepository;
import lab7.io.MachineJson;
import lab7.model.CoffeeMachine;
import lab7.model.CoffeeType;
import lab7.model.DripCoffeeMaker;
import lab7.model.GrinderCoffeeMachine;
import lab7.model.LatteMachine;
import lab7.model.MachineInventory;
import lab7.net.JsonFields;
import lab7.net.JsonProtocol;
import lab7.net.StatisticsSnapshot;

public final class RequestHandler {
    private static final String MAIN_FILE = JsonMachineRepository.DEFAULT_FILE;
    private final JsonMachineRepository files;
    private final Semaphore journalSlots = new Semaphore(4);
    private MachineInventory inventory;

    public RequestHandler(JsonMachineRepository files) throws IOException {
        /*
        Создаёт обработчик запросов с серверным хранилищем кофемашин.
        */
        this.files = files;
        this.inventory = files.read(MAIN_FILE);
    }

    public synchronized ObjectNode handle(String operation, ObjectNode request, Session session) throws IOException {
        /*
        Выполняет одну команду за раз. Фоновое обновление использует ту же блокировку.
        */
        return switch (operation) {
            case "show" -> show(snapshot(JsonFields.text(request, "file")));
            case "list" -> show(inventory);
            case "get" -> machineView(JsonFields.integer(request, "id"), machine(inventory, request));
            case "stats" -> statistics(inventory);
            case "replace" -> {
                String target = JsonFields.text(request, "target");
                replace(JsonFields.text(request, "file"), target);
                yield message("Файл заменён: " + target);
            }
            case "csvStart" -> startJournal(request, session);
            case "csvRecord" -> recordJournal(session);
            case "ping" -> JsonProtocol.object();
            case "add", "delete", "import", "act" -> changeInventory(operation, request);
            default -> throw new IllegalArgumentException("Неизвестная команда.");
        };
    }

    private MachineInventory snapshot(String name) throws IOException {
        return MAIN_FILE.equalsIgnoreCase(name) ? inventory : files.read(name);
    }

    private void replace(String source, String target) throws IOException {
        if (MAIN_FILE.equalsIgnoreCase(source) && MAIN_FILE.equalsIgnoreCase(target)) {
            throw new IllegalArgumentException("Укажите два разных файла.");
        }
        if (MAIN_FILE.equalsIgnoreCase(source)) {
            files.save(target, inventory);
        } else if (MAIN_FILE.equalsIgnoreCase(target)) {
            var replacement = files.read(source);
            files.save(MAIN_FILE, replacement);
            inventory = replacement;
        } else {
            files.replace(source, target);
        }
    }

    public synchronized void updateSettings() {
        for (var entry : inventory.entries()) {
            entry.getValue().updateLiveSettings();
        }
    }

    public synchronized StatisticsSnapshot liveStatistics() {
        return StatisticsSnapshot.from(inventory);
    }

    private ObjectNode changeInventory(String operation, ObjectNode request) throws IOException {
        /*
        Работает с отдельным снимком и подтверждает изменение после атомарного сохранения.
        */
        // Копируем модели через тот же снимок, который используется при сохранении.
        // Если проверка или запись файла не удалась, рабочий список останется прежним.
        MachineInventory updated = new MachineInventory();
        for (var entry : inventory.entries()) {
            int id = entry.getKey();
            updated.restore(id, MachineJson.restore(MachineJson.snapshot(id, entry.getValue())));
        }
        updated.restoreNextId(inventory.nextId());
        ObjectNode response;
        switch (operation) {
            case "add" -> {
                CoffeeMachine added = MachineJson.create(JsonFields.text(request, "type"));
                added.setManufacturer(JsonFields.text(request, "manufacturer"));
                added.setModel(JsonFields.text(request, "model"));
                added.setWaterCapacity(JsonFields.integer(request, "waterCapacity"));
                int id = updated.add(added);
                response = machineView(id, added).put("message", "Устройство добавлено. ID: " + id);
            }
            case "delete" -> {
                updated.remove(JsonFields.integer(request, "id"));
                response = message("Устройство удалено. ID остальных устройств сохранены.");
            }
            case "import" -> response = importMachines(updated, JsonFields.text(request, "file"));
            case "act" -> {
                CoffeeMachine machine = machine(updated, request);
                String result = act(machine, request);
                response = machineView(JsonFields.integer(request, "id"), machine).put("message", result);
            }
            default -> throw new IllegalArgumentException("Неизвестная команда изменения.");
        }
        files.save(MAIN_FILE, updated);
        inventory = updated;
        return response;
    }

    private ObjectNode importMachines(MachineInventory updated, String name) throws IOException {
        if (JsonMachineRepository.isTextFile(name)) {
            var result = files.readText(name, false);
            if (result.machines().isEmpty()) {
                throw new IllegalArgumentException("В файле нет блоков кофемашин.");
            }
            updated.addAll(result.machines());
            return message("Добавлено устройств: " + result.machines().size()
                    + ". Свойств прочитано: " + result.propertiesRead()
                    + ", пропущено: " + result.propertiesMissing()
                    + ", некорректных: " + result.problems().size());
        }
        var source = snapshot(name);
        updated.checkSpace(source.size());
        for (var entry : source.entries()) {
            var machine = entry.getValue();
            // При импорте основного файла каждая новая запись должна получить свой объект.
            updated.add(MachineJson.restore(MachineJson.snapshot(entry.getKey(), machine)));
        }
        return message("Добавлено устройств: " + source.size());
    }

    private static CoffeeMachine machine(MachineInventory inventory, ObjectNode request) {
        /*
        Находит машину по ID или сообщает, что выбранного устройства нет.
        */
        CoffeeMachine machine = inventory.get(JsonFields.integer(request, "id"));
        if (machine == null) {
            throw new IllegalArgumentException("Устройство с таким ID не найдено.");
        }
        return machine;
    }

    private static String act(CoffeeMachine machine, ObjectNode request) {
        /*
        Выполняет выбранную операцию через методы модели. Правила устройства проверяются на сервере.
        */
        String action = JsonFields.text(request, "action");
        switch (action) {
            case "manufacturer" -> machine.setManufacturer(JsonFields.text(request, "value"));
            case "model" -> machine.setModel(JsonFields.text(request, "value"));
            case "waterCapacity" -> machine.setWaterCapacity(JsonFields.integer(request, "value"));
            case "temperature" -> machine.setTemperature(JsonFields.integer(request, "value"));
            case "turnOn" -> machine.turnOn();
            case "turnOff" -> machine.turnOff();
            case "coffeeType" -> machine.selectCoffee(CoffeeType.valueOf(JsonFields.text(request, "value")));
            case "foamLevel" -> machine.adjustFoam(JsonFields.integer(request, "value"));
            case "brew" -> { return machine.brew(); }
            case "water" -> machine.refillWater(JsonFields.integer(request, "value"));
            case "drainWater" -> machine.drainWater();
            case "clean" -> machine.clean();
            case "randomize" -> machine.randomizeSettings();
            default -> actSpecific(machine, action, request);
        }
        return "Действие завершено.";
    }

    private static void actSpecific(CoffeeMachine machine, String action, ObjectNode request) {
        /*
        Передаёт специальные команды обработчику нужного типа устройства.
        */
        if (machine instanceof DripCoffeeMaker drip) {
            switch (action) {
                case "groundCapacity" -> drip.setGroundCapacity(JsonFields.integer(request, "value"));
                case "strength" -> drip.chooseStrength(JsonFields.integer(request, "value"));
                case "portionVolume" -> drip.choosePortion(JsonFields.integer(request, "value"));
                case "groundCoffee" -> drip.addGroundCoffee(JsonFields.integer(request, "value"));
                case "replaceFilter" -> drip.replaceFilter();
                case "toggleWarming" -> drip.toggleWarming();
                case "discardGroundCoffee" -> drip.discardGroundCoffee();
                default -> throw new IllegalArgumentException("Действие недоступно для капельной кофеварки.");
            }
        } else if (machine instanceof LatteMachine latte) {
            switch (action) {
                case "milkCapacity" -> latte.setMilkCapacity(JsonFields.integer(request, "value"));
                case "milkTemperature" -> latte.chooseMilkTemperature(JsonFields.integer(request, "value"));
                case "milkRatio" -> latte.chooseMilkRatio(JsonFields.integer(request, "value"));
                case "capsuleCapacity" -> latte.setCapsuleCapacity(JsonFields.integer(request, "value"));
                case "milk" -> latte.refillMilk(JsonFields.integer(request, "value"));
                case "capsules" -> latte.addCapsules(JsonFields.integer(request, "value"));
                case "rinseMilkSystem" -> latte.rinseMilkSystem();
                case "discardMilk" -> latte.discardMilk();
                default -> throw new IllegalArgumentException("Действие недоступно для латте-машины.");
            }
        } else if (machine instanceof GrinderCoffeeMachine grinder) {
            switch (action) {
                case "beanCapacity" -> grinder.setBeanCapacity(JsonFields.integer(request, "value"));
                case "grindLevel" -> grinder.chooseGrind(JsonFields.integer(request, "value"));
                case "strength" -> grinder.chooseStrength(JsonFields.integer(request, "value"));
                case "wasteCapacity" -> grinder.setWasteCapacity(JsonFields.integer(request, "value"));
                case "beans" -> grinder.addBeans(JsonFields.integer(request, "value"));
                case "grindPortion" -> grinder.grindPortion();
                case "emptyWaste" -> grinder.emptyWaste();
                case "discardBeans" -> grinder.discardBeans();
                default -> throw new IllegalArgumentException("Действие недоступно для машины с кофемолкой.");
            }
        }
    }

    private static ObjectNode show(MachineInventory inventory) {
        /*
        Формирует один ответ со всеми устройствами из снимка.
        */
        var response = JsonProtocol.object();
        var machines = response.putArray("machines");
        for (var entry : inventory.entries()) {
            machines.add(machineView(entry.getKey(), entry.getValue()));
        }
        return response;
    }

    private static ObjectNode machineView(int id, CoffeeMachine machine) {
        /*
        Собирает данные, подписи и допустимые напитки для временного отображения на клиенте.
        */
        ObjectNode data = MachineJson.snapshot(id, machine)
                .put("description", machine.toString()).put("label", machine.getDeviceType());
        var coffees = data.putArray("coffees");
        for (CoffeeType type : machine.getAvailableCoffeeTypes()) {
            coffees.add(JsonProtocol.object().put("name", type.name()).put("label", type.toString()));
        }
        return data;
    }

    private static ObjectNode statistics(MachineInventory inventory) {
        /*
        Подсчитывает чашки, включённые устройства и ID самых активных машин.
        */
        int powered = 0;
        int best = 0;
        long cups = 0;
        for (var entry : inventory.entries()) {
            CoffeeMachine machine = entry.getValue();
            powered += machine.isPowered() ? 1 : 0;
            cups += machine.getCupsMade();
            best = Math.max(best, machine.getCupsMade());
        }
        var data = JsonProtocol.object().put("count", inventory.size()).put("powered", powered)
                .put("cups", cups).put("best", best);
        var leaders = data.putArray("leaders");
        if (best > 0) {
            for (var entry : inventory.entries()) {
                CoffeeMachine machine = entry.getValue();
                if (machine.getCupsMade() == best) {
                    leaders.add(JsonProtocol.object().put("id", entry.getKey())
                            .put("name", machine.getManufacturer() + " " + machine.getModel()));
                }
            }
        }
        return data;
    }

    private ObjectNode startJournal(ObjectNode request, Session session) throws IOException {
        /*
        Создаёт журнал на время соединения и записывает начальный снимок.
        */
        if (session.journal != null) {
            throw new IllegalStateException("В этом соединении журнал уже открыт.");
        }
        int seconds = JsonFields.integer(request, "seconds");
        if (seconds < 1) {
            throw new IllegalArgumentException("Интервал должен быть положительным.");
        }
        String source = JsonFields.text(request, "file");
        String journal = JsonFields.text(request, "journal");
        MachineInventory first = snapshot(source);
        if (!journalSlots.tryAcquire()) {
            throw new IOException("Слишком много открытых журналов.");
        }
        session.slot = journalSlots;
        try {
            session.journal = new CsvJournal(files.resolve(journal, ".csv"));
            int rows = session.journal.record(Instant.now(), first);
            session.source = source;
            return message("Журнал на сервере: " + journal).put("rows", rows);
        } catch (IOException | RuntimeException e) {
            try {
                session.close();
            } catch (IOException closeFailure) {
                e.addSuppressed(closeFailure);
            }
            throw e;
        }
    }

    private ObjectNode recordJournal(Session session) throws IOException {
        /*
        Читает очередной снимок и записывает изменения в уже открытый журнал.
        */
        if (session.journal == null) {
            throw new IllegalStateException("Сначала откройте журнал.");
        }
        int added = session.journal.record(Instant.now(), snapshot(session.source));
        return JsonProtocol.object().put("rows", added);
    }

    private static ObjectNode message(String text) {
        /*
        Формирует результат с сообщением для консоли.
        */
        return JsonProtocol.object().put("message", text);
    }

    static final class Session implements AutoCloseable {
        private CsvJournal journal;
        private String source;
        private Semaphore slot;

        boolean active() {
            /*
            Проверяет, нужно ли оставить соединение открытым для журнала.
            */
            return journal != null;
        }

        @Override
        public void close() throws IOException {
            /*
            Закрывает серверный журнал при завершении соединения.
            */
            try {
                if (journal != null) {
                    CsvJournal current = journal;
                    journal = null;
                    current.close();
                }
            } finally {
                if (slot != null) {
                    slot.release();
                    slot = null;
                }
            }
        }
    }
}
