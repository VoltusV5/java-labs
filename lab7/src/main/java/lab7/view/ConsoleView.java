package lab7.view;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Scanner;
import lab7.net.StatisticsSnapshot;

public final class ConsoleView {
    /*
    Выводит меню, состояния и сообщения в консоль, читает ввод в UTF-8.
    */
    private final Scanner input = new Scanner(System.in, StandardCharsets.UTF_8);
    private final PrintStream output = new PrintStream(System.out, true, StandardCharsets.UTF_8);
    private final PrintStream errors = new PrintStream(System.err, true, StandardCharsets.UTF_8);
    private final DateTimeFormatter clock = DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault());
    private StatisticsSnapshot statistics;
    private boolean waitingForMainChoice;
    private int selectedId;

    public void line(Object message) {
        /*
        Выводит сообщение с переводом строки.
        */
        output.println(message);
    }

    public void error(String message) {
        /*
        Выводит сообщение об ошибке в поток ошибок.
        */
        errors.println("Ошибка: " + message);
    }

    public void machine(JsonNode machine) {
        /*
        Печатает ID и описание кофемашины из серверного ответа.
        */
        line("ID " + machine.path("id").asInt() + " | " + machine.path("description").asText());
    }

    public void help() {
        /*
        Выводит справку по режиму сервера и ключам клиента.
        */
        line("""
                Лабораторная работа №7. Кофемашины по TCP, статистика по UDP
                Запуск: java -jar target/lab7.jar <ключ> [аргументы]

                  --server                              Запустить TCP-сервер
                  --show <файл>                         Показать серверный снимок JSON или TXT
                  --replace <источник> <назначение>     Заменить серверный файл
                  --watch <файл> <секунды>              Периодически выводить снимок
                  --csv <файл> <журнал.csv> <сек>       Записывать изменения на сервере
                  --interactive                         Открыть интерактивное меню
                  --help                                Показать справку
                """);
    }

    public void showSnapshot(JsonNode machines) {
        /*
        Выводит полученные кофемашины в порядке ответа сервера.
        */
        if (machines.isEmpty()) {
            line("Нет устройств.");
            return;
        }
        for (JsonNode machine : machines) {
            machine(machine);
        }
    }

    public int readMainChoice(int id) {
        while (true) {
            synchronized (this) {
                selectedId = id;
                waitingForMainChoice = true;
                mainMenu();
            }
            String value;
            try {
                value = nextLine().strip();
            } finally {
                synchronized (this) {
                    waitingForMainChoice = false;
                }
            }
            try {
                int choice = Integer.parseInt(value);
                if (choice >= 0 && choice <= 10) {
                    return choice;
                }
            } catch (NumberFormatException e) {
                // Неверный ввод повторно запрашивается.
            }
            line("Введите целое число от 0 до 10.");
        }
    }

    public synchronized void updateStatistics(StatisticsSnapshot snapshot) {
        statistics = snapshot;
        if (waitingForMainChoice) {
            mainMenu();
        }
    }

    private void mainMenu() {
        /*
        Выводит главное меню интерактивного режима.
        */
        line("\nСтатистика по UDP");
        if (statistics == null) {
            line("Нет свежих данных от сервера.");
        } else {
            line("Обновлено в " + clock.format(Instant.ofEpochMilli(statistics.timestamp())));
            printGroup("Капельные кофеварки", statistics.drip(), "крепость", "");
            printGroup("Латте-машины", statistics.latte(), "температура молока", " °C");
            printGroup("Машины с кофемолкой", statistics.grinder(), "крепость", "");
        }
        line(selectedId == 0 ? "\nУстройство не выбрано." : "\nВыбрано устройство ID " + selectedId);
        line("1. Показать устройства\n2. Добавить устройство\n3. Удалить устройство"
                + "\n4. Изменить свойства\n5. Работа с устройством"
                + "\n6. Случайные настройки\n7. Статистика кофейни\n8. Прочитать устройства из файла"
                + "\n9. Изменить имя файла\n10. Выбрать устройство\n0. Выход");
        output.print("Выберите действие [0-10]: ");
        output.flush();
    }

    private void printGroup(String title, StatisticsSnapshot.Group group, String setting, String unit) {
        String text = title + " — " + group.count();
        if (group.count() > 0) {
            text += " | температура кофе " + range(group.minTemperature(), group.maxTemperature()) + " °C"
                    + " | " + setting + " " + range(group.minSetting(), group.maxSetting()) + unit;
        }
        line(text);
    }

    private String range(int min, int max) {
        return min == max ? Integer.toString(min) : min + "–" + max;
    }

    public void machineTypes() {
        /*
        Показывает доступные типы кофемашин при добавлении устройства.
        */
        line("1. Капельная кофеварка\n2. Латте-машина\n3. Кофемашина с кофемолкой\n0. Отмена");
    }

    public void editMenu() {
        /*
        Выводит меню общих настроек кофемашины.
        */
        line("1. Фирма\n2. Модель\n3. Объём бака\n4. Температура кофе"
                + "\n5. Настройки выбранного типа устройства\n0. Отмена");
    }

    public void dripSettings() {
        /*
        Показывает настройки капельной кофеварки.
        */
        line("1. Контейнер кофе\n2. Крепость\n3. Объём порции\n0. Отмена");
    }

    public void latteSettings() {
        /*
        Показывает настройки латте-машины.
        */
        line("1. Молочный бак\n2. Температура молока\n3. Доля молока"
                    + "\n4. Контейнер капсул\n5. Уровень пенки\n0. Отмена");
    }

    public void grinderSettings() {
        /*
        Показывает настройки кофемашины с кофемолкой.
        */
        line("1. Контейнер зёрен\n2. Степень помола\n3. Крепость"
                    + "\n4. Контейнер отходов\n0. Отмена");
    }

    public void operationMenu() {
        /*
        Показывает действия для работы с выбранным устройством.
        */
        line("1. Включить\n2. Выключить\n3. Выбрать кофе\n4. Настроить пенку"
                    + "\n5. Приготовить кофе\n6. Добавить воду\n7. Слить воду"
                    + "\n8. Очистить устройство\n9. Специальные действия\n10. Показать состояние\n0. Назад");
    }

    public void dripActions() {
        /*
        Выводит дополнительные действия капельной кофеварки.
        */
        line("1. Добавить молотый кофе\n2. Заменить фильтр"
                    + "\n3. Переключить подогрев\n4. Удалить молотый кофе\n0. Отмена");
    }

    public void latteActions() {
        /*
        Выводит дополнительные действия латте-машины.
        */
        line("1. Добавить молоко\n2. Добавить капсулы"
                    + "\n3. Промыть молочный модуль\n4. Слить молоко\n0. Отмена");
    }

    public void grinderActions() {
        /*
        Выводит дополнительные действия кофемашины с кофемолкой.
        */
        line("1. Добавить зёрна\n2. Измельчить порцию"
                    + "\n3. Очистить контейнер отходов\n4. Удалить зёрна и молотый кофе\n0. Отмена");
    }

    public int readInt(String prompt, int min, int max) {
        /*
        Читает целое число в заданном диапазоне, повторяя запрос при ошибке.

        Args:
            prompt: текст приглашения ко вводу.
            min: нижняя граница диапазона.
            max: верхняя граница диапазона.

        Returns:
            Целое число от min до max включительно.
        */
        while (true) {
            String line = readLine(prompt + "[" + min + "-" + max + "] ").strip();
            try {
                int value = Integer.parseInt(line);
                if (value >= min && value <= max) {
                    return value;
                }
            } catch (NumberFormatException e) {
                // Неверное число и переполнение обрабатываются одинаково.
            }
            output.println("Введите целое число от " + min + " до " + max + ".");
        }
    }

    public String readText(String prompt) {
        /*
        Запрашивает название до успешной проверки.

        Returns:
            Непустое название без крайних пробелов.
        */
        while (true) {
            String value = readLine(prompt).strip();
            if (!value.isBlank()) {
                return value;
            }
            output.println("Введите непустое название.");
        }
    }

    public String readLine(String prompt) {
        /*
        Читает строку из консоли.

        Args:
            prompt: текст приглашения ко вводу.

        Returns:
            Введённая строка.

        Raises:
            EndOfInputException: если ввод закончился.
        */
        output.print(prompt);
        output.flush();
        return nextLine();
    }

    private String nextLine() {
        if (!input.hasNextLine()) {
            throw new EndOfInputException();
        }
        return input.nextLine();
    }

    public static final class EndOfInputException extends RuntimeException {
        /*
        Сообщает контроллеру, что ввод из консоли закончился.
        */
        private static final long serialVersionUID = 1L;
    }
}
