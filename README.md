# КиноБрони

Веб-приложение для просмотра расписания и бронирования билетов в кинотеатр.

Проектирование: [схема БД и правила хранения](docs/database.md).

## Требования

- JDK 21
- Docker с Docker Compose
- интернет для первой загрузки зависимостей и Docker-образов

Устанавливать Maven отдельно не требуется: в репозитории есть Maven Wrapper.

## Запуск

Выполняйте команды из папки проекта в одном терминале. Docker должен быть запущен.

`DB_PASSWORD` обязателен. По умолчанию: `DB_USERNAME=kinobroni`,
`DB_URL=jdbc:postgresql://localhost:5432/kinobroni`.
При повторном запуске используйте тот же пароль БД.

### Windows PowerShell

```powershell
$env:DB_PASSWORD = 'укажите-свой-пароль'
docker compose up -d --wait db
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
export DB_PASSWORD='укажите-свой-пароль'
docker compose up -d --wait db
./mvnw spring-boot:run
```

Остановить PostgreSQL с сохранением данных: `docker compose stop db`.

После запуска главная страница доступна по адресу <http://localhost:8080/>.

Если порт 8080 занят, можно выбрать другой порт:

```powershell
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.arguments=--server.port=18080"
```

## Проверки

Docker должен быть запущен. Тесты создают отдельную PostgreSQL через Testcontainers.
Compose и переменные подключения не нужны.

```powershell
.\mvnw.cmd test
```

На macOS: `./mvnw test`.

Проверяются главная страница, запуск приложения, миграции, ограничения БД, репозитории и сервис залов.

## Залы и места

`HallService`: создание, редактирование, архивирование, список залов и схема мест.
Схема — число мест по рядам, например `[8, 8, 6]`. Нумерация с 1, до 10 000 мест в зале.

После создания сеанса схема мест фиксируется; название зала можно менять.
Архивные залы доступны только для просмотра.

Создание сеанса: в одной транзакции заблокировать зал через `HallRepository.findByIdForUpdate`,
проверить архивность и создать сеанс с его местами.
