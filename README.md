# КиноБрони

Веб-приложение для просмотра расписания и бронирования билетов в кинотеатр.

Проектирование: [схема БД и правила хранения](docs/database.md).

## Требования

- JDK 21 (для тестов и запуска через Maven)
- Docker с Docker Compose
- интернет для первой загрузки зависимостей и Docker-образов

Устанавливать Maven отдельно не требуется: в репозитории есть Maven Wrapper.

## Запуск


`DB_PASSWORD` обязателен. По умолчанию: `DB_USERNAME=kinobroni`,
`DB_URL=jdbc:postgresql://localhost:5432/kinobroni`.
При повторном запуске нужно использовать тот же пароль БД.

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

Форматтер Java: Spotless + google-java-format (AOSP).
Проверить формат: `./mvnw spotless:check`; исправить: `./mvnw spotless:apply`.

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
- `/admin/reports` — формирование, история и скачивание CSV-отчётов по бронированиям.

Страницы и API требуют роль `ADMIN`. Вход через `/login` использует аккаунты из БД;
для проверки с готовым администратором доступен локальный режим.

### Первый администратор

При запуске через Maven или Docker Compose первый `ADMIN` создаётся из `BOOTSTRAP_ADMIN_LOGIN` и `BOOTSTRAP_ADMIN_PASSWORD`.

### Локальная проверка

Запуск с тестовым администратором и временной PostgreSQL. Compose и `DB_PASSWORD` не нужны.

```bash
export PREVIEW_PASSWORD='пароль-для-проверки'
./mvnw spring-boot:test-run -Dspring-boot.run.main-class=ru.kinobroni.LocalPreviewApplication
```

В PowerShell: `$env:PREVIEW_PASSWORD = 'пароль-для-проверки'` и `./mvnw.cmd` вместо `./mvnw`.

Адрес админки: <http://localhost:8080/admin>. Логин — `preview`, пароль — из `PREVIEW_PASSWORD`.
При каждом запуске создаются два зала, сеанс, действующая и отменённая брони.
Остановка — `Ctrl+C`. Режим доступен только локально и не входит в обычную сборку.

JavaMelody: `/admin/monitoring` (только `ADMIN`, метрики в формате Prometheus).

## Административный API

[Спецификация OpenAPI](docs/openapi.yaml).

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
| GET | `/api/admin/reports?page=0&size=20` | История CSV-отчётов |
| POST | `/api/admin/reports` | Постановка отчёта по бронированиям в очередь (`202`) |
| GET | `/api/admin/reports/{id}` | Текущий статус и доступность CSV |
| GET | `/api/admin/reports/{id}/download` | Скачивание готового CSV |

Тело создания и редактирования зала: `{"name":"Первый зал","seatsPerRow":[8,8,6]}`.

`PUT /api/admin/screenings/{id}`: `hallId`, `startsAt`, `price` и `expectedVersion` (поле `version` из `GET` по тому же пути). Устаревшая версия — `409`.

Тело формирования отчёта: `{"from":"2030-01-01","to":"2030-01-31"}`. Обе даты включаются,
период не может превышать 366 дней. CSV сохраняется в PostgreSQL в UTF-8 и содержит одну строку
на каждое место бронирования с зафиксированной ценой. Статус доступен по `Location` из ответа `202`;
скачивание при `downloadAvailable: false` возвращает `409`.

Общий предел задач `PENDING` и `PROCESSING` задаётся через `reports.queue.capacity`
(переменная `REPORTS_QUEUE_CAPACITY`, по умолчанию 100, значение должно совпадать у всех
экземпляров). При заполнении возвращается `503`; запрос можно повторить позже. Автоматического
удаления сохранённых отчётов нет. Один обработчик на экземпляр приложения забирает по одному отчёту. При остановке задания в очереди сохраняются,
а после запуска прерванные задания переходят в `FAILED`, когда с начала обработки прошло пять минут.

Ошибка входных данных: `{"status":400,"message":"…"}`.
Время в API передаётся в ISO 8601, на страницах — в UTC.

Изменяющие запросы требуют CSRF-токен: формы добавляют его автоматически,
API принимает в заголовке `X-CSRF-TOKEN`.
