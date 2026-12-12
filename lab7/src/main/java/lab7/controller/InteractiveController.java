package lab7.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import lab7.client.TcpClient;
import lab7.net.TcpRequest;
import lab7.view.ConsoleView;

public final class InteractiveController {
    private final ConsoleView view;
    private final TcpClient client;
    private String fileName = "example.json";
    private int selectedId;

    public InteractiveController(ConsoleView view, TcpClient client) {
        /*
        Связывает интерактивное меню с сетевым клиентом.
        */
        this.view = view;
        this.client = client;
    }

    public void run() {
        /*
        Обрабатывает главное меню. После ошибки запроса позволяет выбрать следующее действие.
        */
        view.line("Лабораторная работа №7. Интерактивный клиент");
        try {
            while (true) {
                int choice = view.readMainChoice(selectedId);
                try {
                    switch (choice) {
                        case 1 -> view.showSnapshot(client.request(TcpClient.command("list")).path("machines"));
                        case 2 -> addMachine();
                        case 3 -> {
                            int id = selectedMachine();
                            if (id != 0) {
                                showMessage(client.request(TcpClient.command("delete").put("id", id)));
                                selectedId = 0;
                            }
                        }
                        case 4, 5, 6 -> workWithSelectedMachine(choice);
                        case 7 -> showStatistics();
                        case 8 -> {
                            view.line("Чтение файла на сервере: " + fileName);
                            showMessage(client.request(TcpClient.command("import").put("file", fileName)));
                        }
                        case 9 -> changeFileName();
                        case 10 -> {
                            int id = selectMachine();
                            if (id != 0) {
                                selectedId = id;
                            }
                        }
                        case 0 -> {
                            view.line("Программа завершена.");
                            return;
                        }
                    }
                } catch (IOException | IllegalArgumentException | IllegalStateException e) {
                    view.error(e.getMessage());
                }
            }
        } catch (ConsoleView.EndOfInputException e) {
            view.line("\nВвод завершён. Программа закрыта.");
        }
    }

    private void changeFileName() {
        /*
        Запоминает имя серверного файла для следующего импорта.
        */
        String name = view.readLine("Имя JSON- или TXT-файла на сервере: ").strip();
        if (name.isBlank()) {
            throw new IllegalArgumentException("Введите имя файла.");
        }
        fileName = name;
    }

    private int selectMachine() throws IOException {
        /*
        Показывает свежий список и запрашивает ID. Снимок используется только для выбора.
        */
        JsonNode machines = client.request(TcpClient.command("list")).path("machines");
        if (machines.isEmpty()) {
            throw new IllegalStateException("Список устройств пуст.");
        }
        view.showSnapshot(machines);
        while (true) {
            int id = view.readInt("ID устройства (0 — отмена): ", 0, Integer.MAX_VALUE);
            if (id == 0) {
                return 0;
            }
            for (JsonNode machine : machines) {
                if (machine.path("id").asInt() == id) {
                    return id;
                }
            }
            view.line("Выберите ID из списка.");
        }
    }

    private int selectedMachine() throws IOException {
        if (selectedId == 0) {
            selectedId = selectMachine();
        }
        return selectedId;
    }

    private void workWithSelectedMachine(int choice) throws IOException {
        int id = selectedMachine();
        if (id == 0) {
            return;
        }
        switch (choice) {
            case 4 -> editMachine(id);
            case 5 -> operateMachine(id);
            case 6 -> view.machine(action(id, "randomize"));
        }
    }

    private void addMachine() throws IOException {
        /*
        Собирает параметры нового устройства и отправляет их для проверки и сохранения.
        */
        view.machineTypes();
        int choice = view.readInt("Тип: ", 0, 3);
        if (choice == 0) {
            return;
        }
        String type = switch (choice) {
            case 1 -> "DripCoffeeMaker";
            case 2 -> "LatteMachine";
            default -> "GrinderCoffeeMachine";
        };
        showMessage(client.request(TcpClient.command("add").put("type", type)
                .put("manufacturer", view.readText("Фирма: ")).put("model", view.readText("Модель: "))
                .put("waterCapacity", view.readInt("Объём бака (мл): ", 300, 5000))));
    }

    private void editMachine(int id) throws IOException {
        /*
        Отправляет изменение общего или специального свойства выбранной кофемашины.
        */
        view.editMenu();
        ObjectNode result = switch (view.readInt("Свойство: ", 0, 5)) {
            case 1 -> client.request(actionRequest(id, "manufacturer").put("value", view.readText("Фирма: ")));
            case 2 -> client.request(actionRequest(id, "model").put("value", view.readText("Модель: ")));
            case 3 -> numericAction(id, "waterCapacity", "Объём бака (мл): ", 300, 5000);
            case 4 -> numericAction(id, "temperature", "Температура кофе (°C): ", 80, 96);
            case 5 -> editSpecific(id, machine(id).path("type").asText());
            default -> null;
        };
        if (result != null) {
            view.machine(result);
        }
    }

    private ObjectNode editSpecific(int id, String type) throws IOException {
        /*
        Показывает настройки по типу машины и отправляет выбранное число серверу.
        */
        switch (type) {
            case "DripCoffeeMaker" -> {
                view.dripSettings();
                return switch (view.readInt("Свойство: ", 0, 3)) {
                    case 1 -> numericAction(id, "groundCapacity", "Вместимость (г): ", 30, 500);
                    case 2 -> numericAction(id, "strength", "Крепость: ", 1, 3);
                    case 3 -> numericAction(id, "portionVolume", "Объём порции (мл): ", 100, 300);
                    default -> null;
                };
            }
            case "LatteMachine" -> {
                view.latteSettings();
                return switch (view.readInt("Свойство: ", 0, 5)) {
                    case 1 -> numericAction(id, "milkCapacity", "Вместимость (мл): ", 200, 1500);
                    case 2 -> numericAction(id, "milkTemperature", "Температура молока (°C): ", 45, 70);
                    case 3 -> numericAction(id, "milkRatio", "Доля молока: ", 1, 3);
                    case 4 -> numericAction(id, "capsuleCapacity", "Вместимость (шт.): ", 1, 30);
                    case 5 -> numericAction(id, "foamLevel", "Уровень пенки: ", 0, 5);
                    default -> null;
                };
            }
            case "GrinderCoffeeMachine" -> {
                view.grinderSettings();
                return switch (view.readInt("Свойство: ", 0, 4)) {
                    case 1 -> numericAction(id, "beanCapacity", "Вместимость (г): ", 30, 1000);
                    case 2 -> numericAction(id, "grindLevel", "Степень помола: ", 1, 5);
                    case 3 -> numericAction(id, "strength", "Крепость: ", 1, 3);
                    case 4 -> numericAction(id, "wasteCapacity", "Вместимость отходов (г): ", 20, 300);
                    default -> null;
                };
            }
            default -> throw new IllegalArgumentException("Неизвестный тип устройства.");
        }
    }

    private void operateMachine(int id) throws IOException {
        /*
        Выводит меню устройства и передаёт операции по его ID.
        */
        view.line("Устройство ID " + id + ": " + machine(id).path("label").asText());
        while (true) {
            view.operationMenu();
            int choice = view.readInt("Действие: ", 0, 10);
            if (choice == 0) {
                return;
            }
            try {
                switch (choice) {
                    case 1 -> showMessage(action(id, "turnOn"));
                    case 2 -> showMessage(action(id, "turnOff"));
                    case 3 -> selectCoffee(id);
                    case 4 -> showMessage(numericAction(id, "foamLevel", "Уровень пенки: ", 0, 5));
                    case 5 -> showMessage(action(id, "brew"));
                    case 6 -> showMessage(refill(id, machine(id), "water", "waterCapacity", "Вода (мл): "));
                    case 7 -> showMessage(action(id, "drainWater"));
                    case 8 -> showMessage(action(id, "clean"));
                    case 9 -> specialAction(id);
                    case 10 -> view.machine(machine(id));
                }
            } catch (IOException | IllegalArgumentException | IllegalStateException e) {
                view.error(e.getMessage());
            }
        }
    }

    private void selectCoffee(int id) throws IOException {
        /*
        Запрашивает у сервера допустимые напитки и отправляет выбранный напиток.
        */
        JsonNode coffees = machine(id).path("coffees");
        if (coffees.isEmpty()) {
            throw new IllegalStateException("Нет доступных напитков.");
        }
        int index = 1;
        for (JsonNode coffee : coffees) {
            view.line(index++ + ". " + coffee.path("label").asText());
        }
        int choice = view.readInt("Напиток: ", 1, coffees.size());
        showMessage(client.request(actionRequest(id, "coffeeType").put("value",
                coffees.get(choice - 1).path("name").asText())));
    }

    private void specialAction(int id) throws IOException {
        /*
        Показывает дополнительные действия с учётом типа и запасов по свежему снимку.
        */
        ObjectNode data = machine(id);
        ObjectNode result;
        switch (data.path("type").asText()) {
            case "DripCoffeeMaker" -> {
                view.dripActions();
                result = switch (view.readInt("Действие: ", 0, 4)) {
                    case 1 -> refill(id, data, "groundCoffee", "groundCapacity", "Кофе (г): ");
                    case 2 -> action(id, "replaceFilter");
                    case 3 -> action(id, "toggleWarming");
                    case 4 -> action(id, "discardGroundCoffee");
                    default -> null;
                };
            }
            case "LatteMachine" -> {
                view.latteActions();
                result = switch (view.readInt("Действие: ", 0, 4)) {
                    case 1 -> refill(id, data, "milk", "milkCapacity", "Молоко (мл): ");
                    case 2 -> refill(id, data, "capsules", "capsuleCapacity", "Капсулы (шт.): ");
                    case 3 -> action(id, "rinseMilkSystem");
                    case 4 -> action(id, "discardMilk");
                    default -> null;
                };
            }
            case "GrinderCoffeeMachine" -> {
                view.grinderActions();
                result = switch (view.readInt("Действие: ", 0, 4)) {
                    case 1 -> refill(id, data, "beans", "beanCapacity", "Зёрна (г): ");
                    case 2 -> action(id, "grindPortion");
                    case 3 -> action(id, "emptyWaste");
                    case 4 -> action(id, "discardBeans");
                    default -> null;
                };
            }
            default -> throw new IllegalArgumentException("Неизвестный тип устройства.");
        }
        if (result != null) {
            showMessage(result);
        }
    }

    private ObjectNode refill(int id, ObjectNode data, String stock, String capacity, String prompt)
            throws IOException {
        /*
        Вычисляет свободное место по снимку. Сервер повторно проверяет его перед изменением.
        */
        int free = data.path(capacity).asInt() - data.path(stock).asInt();
        if (free <= 0) {
            throw new IllegalStateException("Контейнер уже заполнен.");
        }
        return numericAction(id, stock, prompt, 1, free);
    }

    private ObjectNode machine(int id) throws IOException {
        /*
        Запрашивает актуальное состояние одного устройства.
        */
        return client.request(TcpClient.command("get").put("id", id));
    }

    private ObjectNode action(int id, String name) throws IOException {
        /*
        Отправляет действие, которому не нужен дополнительный параметр.
        */
        return client.request(actionRequest(id, name));
    }

    private ObjectNode numericAction(int id, String name, String prompt, int min, int max) throws IOException {
        /*
        Читает числовой параметр и передаёт его вместе с действием.
        */
        return client.request(actionRequest(id, name).put("value", view.readInt(prompt, min, max)));
    }

    private TcpRequest actionRequest(int id, String name) {
        /*
        Формирует запрос действия над машиной с указанным ID.
        */
        return TcpClient.command("act").put("id", id).put("action", name);
    }

    private void showMessage(ObjectNode result) {
        /*
        Печатает текстовый результат серверной команды.
        */
        view.line(result.path("message").asText());
    }

    private void showStatistics() throws IOException {
        /*
        Запрашивает и выводит рассчитанную сервером статистику.
        */
        var data = client.request(TcpClient.command("stats"));
        if (data.path("count").asInt() == 0) {
            view.line("Нет устройств.");
            return;
        }
        view.line("Устройств: " + data.path("count").asInt()
                + "; включено: " + data.path("powered").asInt()
                + "; приготовлено чашек: " + data.path("cups").asLong());
        if (data.path("best").asInt() == 0) {
            view.line("Пока никто не приготовил кофе.");
            return;
        }
        view.line("Самые активные устройства, чашек: " + data.path("best").asInt());
        for (JsonNode leader : data.path("leaders")) {
            view.line("ID " + leader.path("id").asInt() + " | " + leader.path("name").asText());
        }
    }
}
