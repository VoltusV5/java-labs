# Лабораторная работа №6. Кофемашины по TCP

## Сборка и запуск

Нужны JDK 17 или новее и Maven. Команды выполняются из папки `lab6`.

```powershell
mvn clean package
chcp 65001
java -jar target/lab6.jar --server
```

В другом терминале из той же папки:

```powershell
chcp 65001
java -jar target/lab6.jar --interactive
```

В `Application.properties` задаются `server.host` и `server.port`. По умолчанию
сервер слушает `127.0.0.1:5050`.

## Команды клиента

```powershell
java -jar target/lab6.jar --help
java -jar target/lab6.jar --show machines.json
java -jar target/lab6.jar --replace example.json backup.json
java -jar target/lab6.jar --watch machines.json 5
java -jar target/lab6.jar --csv machines.json changes.csv 5
```
