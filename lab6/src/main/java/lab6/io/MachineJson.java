package lab6.io;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.function.IntConsumer;
import lab6.model.CoffeeMachine;
import lab6.model.CoffeeType;
import lab6.model.DripCoffeeMaker;
import lab6.model.GrinderCoffeeMachine;
import lab6.model.LatteMachine;
import lab6.net.JsonFields;
import lab6.net.JsonProtocol;

public final class MachineJson {
    private MachineJson() {
        /*
        Закрывает создание экземпляров класса преобразования.
        */
    }

    public static CoffeeMachine create(String type) {
        /*
        Создаёт кофемашину из одного из трёх поддерживаемых типов.
        */
        return switch (type) {
            case "DripCoffeeMaker" -> new DripCoffeeMaker();
            case "LatteMachine" -> new LatteMachine();
            case "GrinderCoffeeMachine" -> new GrinderCoffeeMachine();
            default -> throw new IllegalArgumentException("Неизвестный тип кофемашины.");
        };
    }

    public static ObjectNode snapshot(int id, CoffeeMachine machine) {
        /*
        Записывает настройки, запасы и служебное состояние машины в JSON.

        Returns:
            JSON-объект, из которого можно восстановить машину после запуска.
        */
        ObjectNode data = JsonProtocol.object();
        data.put("id", id)
                .put("type", machine.getClass().getSimpleName())
                .put("manufacturer", machine.getManufacturer())
                .put("model", machine.getModel())
                .put("waterCapacity", machine.getWaterCapacity())
                .put("water", machine.getWater())
                .put("temperature", machine.getTemperature())
                .put("coffeeType", machine.getCoffeeType().name())
                .put("powered", machine.isPowered())
                .put("cupsMade", machine.getCupsMade())
                .put("cupsSinceCleaning", machine.getCupsSinceCleaning())
                .put("foamLevel", machine.getFoamLevel());
        if (machine instanceof DripCoffeeMaker drip) {
            data.put("groundCapacity", drip.getGroundCapacity())
                    .put("groundCoffee", drip.getGroundCoffee()).put("strength", drip.getStrength())
                    .put("portionVolume", drip.getPortionVolume()).put("keepWarm", drip.isKeepWarm())
                    .put("filterUses", drip.getFilterUses());
        } else if (machine instanceof LatteMachine latte) {
            data.put("milkCapacity", latte.getMilkCapacity()).put("milk", latte.getMilk())
                    .put("milkTemperature", latte.getMilkTemperature()).put("milkRatio", latte.getMilkRatio())
                    .put("capsuleCapacity", latte.getCapsuleCapacity()).put("capsules", latte.getCapsules())
                    .put("milkSystemDirty", latte.isMilkSystemDirty());
        } else if (machine instanceof GrinderCoffeeMachine grinder) {
            data.put("beanCapacity", grinder.getBeanCapacity()).put("beans", grinder.getBeans())
                    .put("grindLevel", grinder.getGrindLevel()).put("strength", grinder.getStrength())
                    .put("groundCoffee", grinder.getGroundCoffee()).put("wasteCapacity", grinder.getWasteCapacity())
                    .put("waste", grinder.getWaste());
        }
        return data;
    }

    public static CoffeeMachine restore(JsonNode data) {
        /*
        Создаёт машину из записи JSON и проверяет значения методами модели.

        Args:
            data: объект из массива machines.
        */
        CoffeeMachine machine = create(JsonFields.text(data, "type"));
        if (data.has("manufacturer")) {
            machine.setManufacturer(JsonFields.text(data, "manufacturer"));
        }
        if (data.has("model")) {
            machine.setModel(JsonFields.text(data, "model"));
        }
        if (data.has("coffeeType")) {
            machine.selectCoffee(CoffeeType.valueOf(JsonFields.text(data, "coffeeType")));
        }
        applyInt(data, "waterCapacity", machine::setWaterCapacity);
        applyStock(data, "water", machine::refillWater);
        applyInt(data, "temperature", machine::setTemperature);
        applyInt(data, "foamLevel", machine::adjustFoam);
        restoreSpecific(machine, data);
        machine.restoreUsage(flag(data, "powered"), number(data, "cupsMade"), number(data, "cupsSinceCleaning"));
        if (machine instanceof DripCoffeeMaker drip) {
            drip.restoreFilterAndWarming(number(data, "filterUses"), flag(data, "keepWarm"));
        }
        return machine;
    }

    private static void restoreSpecific(CoffeeMachine machine, JsonNode data) {
        /*
        Восстанавливает настройки и запасы до включения машины. Степень помола меняется только при выключенном питании.
        */
        if (machine instanceof DripCoffeeMaker drip) {
            applyInt(data, "groundCapacity", drip::setGroundCapacity);
            applyStock(data, "groundCoffee", drip::addGroundCoffee);
            applyInt(data, "strength", drip::chooseStrength);
            applyInt(data, "portionVolume", drip::choosePortion);
        } else if (machine instanceof LatteMachine latte) {
            applyInt(data, "milkCapacity", latte::setMilkCapacity);
            applyStock(data, "milk", latte::refillMilk);
            applyInt(data, "milkTemperature", latte::chooseMilkTemperature);
            applyInt(data, "milkRatio", latte::chooseMilkRatio);
            applyInt(data, "capsuleCapacity", latte::setCapsuleCapacity);
            applyStock(data, "capsules", latte::addCapsules);
            latte.restoreMilkSystem(flag(data, "milkSystemDirty"));
        } else if (machine instanceof GrinderCoffeeMachine grinder) {
            applyInt(data, "beanCapacity", grinder::setBeanCapacity);
            applyStock(data, "beans", grinder::addBeans);
            applyInt(data, "grindLevel", grinder::chooseGrind);
            applyInt(data, "strength", grinder::chooseStrength);
            applyInt(data, "wasteCapacity", grinder::setWasteCapacity);
            grinder.restoreGroundCoffeeAndWaste(number(data, "groundCoffee"), number(data, "waste"));
        }
    }

    private static void applyInt(JsonNode data, String name, IntConsumer setter) {
        /*
        Применяет числовое свойство, если оно задано в файле.
        */
        if (data.has(name)) {
            setter.accept(JsonFields.integer(data, name));
        }
    }

    private static void applyStock(JsonNode data, String name, IntConsumer refill) {
        /*
        Восстанавливает запас в пустом контейнере. Для нулевого запаса долив не требуется.
        */
        int value = number(data, name);
        if (value != 0) {
            refill.accept(value);
        }
    }

    private static int number(JsonNode data, String name) {
        /*
        Возвращает целое значение или ноль для отсутствующего поля состояния.
        */
        return data.has(name) ? JsonFields.integer(data, name) : 0;
    }

    private static boolean flag(JsonNode data, String name) {
        /*
        Возвращает логическое значение или false для отсутствующего поля состояния.
        */
        return data.has(name) && JsonFields.bool(data, name);
    }
}
