package lab6.net;

import com.fasterxml.jackson.databind.JsonNode;

public final class JsonFields {
    private JsonFields() {
        /*
        Закрывает создание экземпляров класса со статическими проверками.
        */
    }

    public static String text(JsonNode object, String name) {
        /*
        Возвращает непустое строковое поле или сообщает об ошибке формата.
        */
        JsonNode value = object.path(name);
        if (!value.isTextual() || value.textValue().isBlank()) {
            throw new IllegalArgumentException("Поле " + name + " должно быть непустой строкой.");
        }
        return value.textValue();
    }

    public static int integer(JsonNode object, String name) {
        /*
        Возвращает целое число из JSON без преобразования строк и дробных значений.
        */
        JsonNode value = object.path(name);
        if (!value.isIntegralNumber() || !value.canConvertToInt()) {
            throw new IllegalArgumentException("Поле " + name + " должно быть целым числом.");
        }
        return value.intValue();
    }

    public static boolean bool(JsonNode object, String name) {
        /*
        Возвращает логическое поле, проверяя его JSON-тип.
        */
        JsonNode value = object.path(name);
        if (!value.isBoolean()) {
            throw new IllegalArgumentException("Поле " + name + " должно быть true или false.");
        }
        return value.booleanValue();
    }
}
