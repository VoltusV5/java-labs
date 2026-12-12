package lab7.net;

import lab7.model.CoffeeMachine;
import lab7.model.DripCoffeeMaker;
import lab7.model.GrinderCoffeeMachine;
import lab7.model.LatteMachine;
import lab7.model.MachineInventory;

public record StatisticsSnapshot(long timestamp, Group drip, Group latte, Group grinder) {
    /*
    Один UDP-пакет содержит количество и диапазоны характеристик для каждого типа.
    */
    public StatisticsSnapshot {
        if (timestamp <= 0 || drip == null || latte == null || grinder == null) {
            throw new IllegalArgumentException("Неверный снимок статистики.");
        }
    }

    public static StatisticsSnapshot from(MachineInventory inventory) {
        return new StatisticsSnapshot(System.currentTimeMillis(),
                summarize(inventory, DripCoffeeMaker.class),
                summarize(inventory, LatteMachine.class),
                summarize(inventory, GrinderCoffeeMachine.class));
    }

    private static Group summarize(MachineInventory inventory, Class<? extends CoffeeMachine> type) {
        int count = 0;
        int minTemperature = Integer.MAX_VALUE;
        int maxTemperature = 0;
        int minSetting = Integer.MAX_VALUE;
        int maxSetting = 0;
        for (var entry : inventory.entries()) {
            CoffeeMachine machine = entry.getValue();
            if (!type.isInstance(machine)) {
                continue;
            }
            count++;
            minTemperature = Math.min(minTemperature, machine.getTemperature());
            maxTemperature = Math.max(maxTemperature, machine.getTemperature());
            int setting = extraSetting(machine);
            minSetting = Math.min(minSetting, setting);
            maxSetting = Math.max(maxSetting, setting);
        }
        if (count == 0) {
            return new Group(0, 0, 0, 0, 0);
        }
        return new Group(count, minTemperature, maxTemperature, minSetting, maxSetting);
    }

    private static int extraSetting(CoffeeMachine machine) {
        if (machine instanceof LatteMachine latte) {
            return latte.getMilkTemperature();
        }
        if (machine instanceof DripCoffeeMaker drip) {
            return drip.getStrength();
        }
        return ((GrinderCoffeeMachine) machine).getStrength();
    }

    public record Group(int count, int minTemperature, int maxTemperature, int minSetting, int maxSetting) {
        public Group {
            if (count < 0 || count > MachineInventory.MAX_MACHINES
                    || (count > 0 && (minTemperature < 1 || maxTemperature < minTemperature
                    || minSetting < 1 || maxSetting < minSetting))) {
                throw new IllegalArgumentException("Неверные характеристики группы.");
            }
        }
    }
}
