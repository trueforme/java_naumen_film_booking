# КиноБрони

Веб-приложение для просмотра расписания и бронирования билетов в кинотеатр.

Проектирование: [схема БД и правила хранения](docs/database.md).

## Требования

- JDK 21
- подключение к интернету при первой сборке, чтобы Maven загрузил зависимости

Устанавливать Maven отдельно не требуется: в репозитории есть Maven Wrapper.

## Запуск

### Windows PowerShell

Если `java -version` уже показывает Java 21:

```powershell
.\mvnw.cmd spring-boot:run
```

Если JDK 21 установлен, но в `PATH` выбрана другая Java:

```powershell
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-21'
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
.\mvnw.cmd spring-boot:run
```

### macOS

```bash
./mvnw spring-boot:run
```

После запуска главная страница доступна по адресу <http://localhost:8080/>.

Если порт 8080 занят, можно выбрать другой порт:

```powershell
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.arguments=--server.port=18080"
```

## Проверки

```powershell
.\mvnw.cmd test
```

Тесты проверяют загрузку Spring-контекста и ответ главной страницы на `GET /`.
