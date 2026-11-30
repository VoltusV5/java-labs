package lab6.server;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.time.Instant;
import java.util.concurrent.Semaphore;
import lab6.io.CsvJournal;
import lab6.io.JsonMachineRepository;
import lab6.io.MachineJson;
import lab6.model.CoffeeMachine;
import lab6.model.CoffeeType;
import lab6.model.DripCoffeeMaker;
import lab6.model.GrinderCoffeeMachine;
import lab6.model.LatteMachine;
import lab6.model.MachineInventory;
import lab6.net.JsonFields;
import lab6.net.JsonProtocol;

public final class RequestHandler {
    private static final String MAIN_FILE = JsonMachineRepository.DEFAULT_FILE;
    private final JsonMachineRepository files;
    private final Semaphore journalSlots = new Semaphore(4);

    public RequestHandler(JsonMachineRepository files) {
        /*
        Создаёт обработчик запросов с серверным хранилищем кофемашин.
        */
        this.files = files;
    }

    public synchronized ObjectNode handle(ObjectNode request, Session session) throws IOException {
        /*
        Проверяет команду и выполняет её. Чтение и изменение файлов выполняются последовательно.
        */
        String operation = JsonFields.text(request, "op");
        return switch (operation) {
            case "show" -> show(files.read(JsonFields.text(request, "file")));
            case "list" -> show(files.read(MAIN_FILE));
            case "get" -> machineView(JsonFields.integer(request, "id"), machine(files.read(MAIN_FILE), request));
            case "stats" -> statistics(files.read(MAIN_FILE));
            case "replace" -> {
                String target = JsonFields.text(request, "target");
                files.replace(JsonFields.text(request, "file"), target);
                yield message("Файл заменён: " + target);
            }
            case "csvStart" -> startJournal(request, session);
            case "csvRecord" -> recordJournal(session);
            case "ping" -> JsonProtocol.object();
            case "add", "delete", "import", "act" -> changeInventory(operation, request);
            default -> throw new IllegalArgumentException("Неизвестная команда.");
        };
    }

    private ObjectNode changeInventory(String operation, ObjectNode request) throws IOException {
        /*
        Работает с отдельным снимком и подтверждает изменение после атомарного сохранения.
        */
        MachineInventory inventory = files.read(MAIN_FILE);
        ObjectNode response;
        switch (operation) {
            case "add" -> {
                CoffeeMachine added = MachineJson.create(JsonFields.text(request, "type"));
                added.setManufacturer(JsonFields.text(request, "manufacturer"));
                added.setModel(JsonFields.text(request, "model"));
                added.setWaterCapacity(JsonFields.integer(request, "waterCapacity"));
                int id = inventory.add(added);
                response = machineView(id, added).put("message", "Устройство добавлено. ID: " + id);
            }
            case "delete" -> {
                inventory.remove(JsonFields.integer(request, "id"));
                response = message("Устройство удалено. ID остальных устройств сохранены.");
            }
            case "import" -> {
                var source = files.read(JsonFields.text(request, "file"));
                inventory.checkSpace(source.size());
                for (var entry : source.entries()) {
                    inventory.add(entry.getValue());
                }
                response = message("Добавлено устройств: " + source.size());
            }
            case "act" -> {
                CoffeeMachine machine = machine(inventory, request);
                String result = act(machine, request);
                response = machineView(JsonFields.integer(request, "id"), machine).put("message", result);
            }
            default -> throw new IllegalArgumentException("Неизвестная команда изменения.");
        }
        files.save(MAIN_FILE, inventory);
        return response;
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
        MachineInventory first = files.read(source);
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
        int added = session.journal.record(Instant.now(), files.read(session.source));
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
