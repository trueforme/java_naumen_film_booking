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

### macOS и Linux

```bash
export DB_PASSWORD='укажите-свой-пароль'
docker compose up -d --wait db
./mvnw spring-boot:run
```

Остановить PostgreSQL с сохранением данных: `docker compose stop db`.

## Проверки

PowerShell: `.\mvnw.cmd test`; macOS и Linux: `./mvnw test`.

Тесты создают отдельную PostgreSQL через Testcontainers. Нужен запущенный Docker;
Compose и переменные подключения не нужны.
Проверяются миграции, ограничения БД, сервисы, API и права доступа.

Для разработки: `git config --local core.hooksPath .githooks` (один раз после клонирования).
Перед коммитом хук проверяет добавленные в индекс изменения на лишние пробелы и маркеры конфликтов.
Формат Java: `./mvnw spotless:check` — проверить, `./mvnw spotless:apply` — исправить.

## Залы и места

`HallService` принимает число мест по рядам, например `[8, 8, 6]`.
Нумерация с 1, до 100 рядов и 100 мест в ряду.

Архивный зал или зал с сеансами нельзя редактировать.
Архивирование и разархивирование сохраняют места и историю.

При создании сеанса нужно в одной транзакции заблокировать зал через `HallRepository.findByIdForUpdate`,
проверить архивность и создать сеанс с его местами.

## Просмотр бронирований

`BookingQueryService`: все бронирования, включая отменённые, с местами и зафиксированными ценами.
Страницы с 0, размер от 1 до 100. Сортировка: дата создания и ID по убыванию.

## Административный интерфейс

- `/admin` — обзор разделов.
- `/admin/halls` — управление залами и схема мест.
- `/admin/bookings` — все бронирования; `/admin/bookings/{id}` — детали.

Страницы и API требуют роль `ADMIN`. Вход через БД пока не подключён;
для проверки используйте локальный режим ниже.

### Локальная проверка

Запуск с тестовым администратором и временной PostgreSQL. Compose и `DB_PASSWORD` не нужны.

```bash
export PREVIEW_PASSWORD='укажите-пароль-для-проверки'
./mvnw spring-boot:test-run -Dspring-boot.run.main-class=ru.kinobroni.LocalPreviewApplication
```

В PowerShell: `$env:PREVIEW_PASSWORD = 'укажите-пароль-для-проверки'` и `./mvnw.cmd` вместо `./mvnw`.

Откройте <http://localhost:8080/admin>: логин `preview`, пароль из `PREVIEW_PASSWORD`.
При каждом запуске создаются два зала, сеанс, действующая и отменённая брони.
Остановка — `Ctrl+C`. Режим доступен только локально и не входит в обычную сборку.

## Административный API

| Метод | Путь | Действие |
| --- | --- | --- |
| GET | `/api/admin/halls?includeArchived=false` | Список залов |
| GET | `/api/admin/halls/{id}` | Схема зала |
| POST | `/api/admin/halls` | Создание зала |
| PUT | `/api/admin/halls/{id}` | Изменение названия и схемы |
| DELETE | `/api/admin/halls/{id}` | Архивирование с сохранением истории |
| POST | `/api/admin/halls/{id}/restore` | Разархивирование |
| GET | `/api/admin/bookings?page=0&size=20` | Страница бронирований |
| GET | `/api/admin/bookings/{id}` | Детали бронирования |

Тело создания и редактирования зала: `{"name":"Первый зал","seatsPerRow":[8,8,6]}`.
Ошибка входных данных: `{"status":400,"message":"…"}`.
Время в API передаётся в ISO 8601, на страницах — в UTC.

Изменяющие запросы требуют CSRF-токен: формы добавляют его автоматически,
API принимает в заголовке `X-CSRF-TOKEN`.
