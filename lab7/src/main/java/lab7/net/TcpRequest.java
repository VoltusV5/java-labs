package lab7.net;

import com.fasterxml.jackson.databind.node.ObjectNode;

public record TcpRequest(String op, ObjectNode arguments) {
    /*
    Имя операции и её параметры. У разных команд набор параметров различается.
    */
    public TcpRequest {
        if (op == null || op.isBlank() || arguments == null) {
            throw new IllegalArgumentException("Ожидались поля op и arguments.");
        }
    }

    public TcpRequest put(String name, String value) {
        arguments.put(name, value);
        return this;
    }

    public TcpRequest put(String name, int value) {
        arguments.put(name, value);
        return this;
    }
}
