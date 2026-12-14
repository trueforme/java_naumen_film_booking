# База данных «КиноБрони»

## ER-диаграмма

```mermaid
erDiagram
    USERS ||--o{ BOOKINGS : creates
    USERS ||--o{ NOTIFICATIONS : receives
    USERS ||--o{ REPORTS : requests
    USERS o|--o{ AUDIT_EVENTS : performs
    MOVIES ||--o{ SCREENINGS : shown_at
    HALLS ||--o{ SEATS : contains
    HALLS ||--o{ SCREENINGS : hosts
    SCREENINGS ||--o{ SCREENING_SEATS : contains
    SEATS ||--o{ SCREENING_SEATS : used_in
    SCREENINGS ||--o{ BOOKINGS : receives
    BOOKINGS ||--|{ BOOKING_ITEMS : includes
    SCREENING_SEATS ||--o{ BOOKING_ITEMS : has_history
    BOOKING_ITEMS o|--o| SCREENING_SEATS : current_assignment
```

## Таблицы

Общие типы: первичный ключ `id BIGINT` (автогенерация), время — `TIMESTAMPTZ`, внешние ключи — `BIGINT`.
`→` обозначает ссылку на `id` таблицы, `?` — допустимый `NULL`; остальные поля обязательны.

| Таблица | Основные поля |
| --- | --- |
| `users` | `login VARCHAR(100)`, `password_hash VARCHAR(255)`, `role VARCHAR(20)`, `registered_at` |
| `movies` | `title VARCHAR(255)`, `description TEXT`, `genre VARCHAR(100)`, `duration_minutes INTEGER`, `age_rating INTEGER`, `published BOOLEAN` |
| `halls` | `name VARCHAR(100)`, `archived BOOLEAN` |
| `seats` | `hall_id → halls`, `row_number INTEGER`, `seat_number INTEGER` |
| `screenings` | `movie_id → movies`, `hall_id → halls`, `starts_at`, `ends_at`, `price NUMERIC(12,2)`, `status VARCHAR(20)` |
| `screening_seats` | `screening_id → screenings`, `seat_id → seats`, `hall_id → halls`, `current_booking_item_id → booking_items`? |
| `bookings` | `user_id → users`, `screening_id → screenings`, `number UUID`, `status VARCHAR(20)`, `created_at`, `cancelled_at`?, `cancellation_reason TEXT`?, `operation_id UUID` |
| `booking_items` | `booking_id → bookings`, `screening_seat_id → screening_seats`, `screening_id → screenings`, `price NUMERIC(12,2)` |
| `notifications` | `user_id → users`, `message TEXT`, `created_at`, `read_at`? |
| `reports` | `requested_by → users`, `parameters JSONB`, `status VARCHAR(20)`, `created_at`, `completed_at`?, `content BYTEA`? (CSV) |
| `audit_events` | `actor_id → users`?, `action VARCHAR(100)`, `entity_type VARCHAR(100)`, `entity_id BIGINT`?, `created_at`, `details JSONB` |

`audit_events.entity_id` — идентификатор объекта без внешнего ключа; `reports.content` — CSV.

## Основные ограничения

- Логин непустой, нормализован и уникален; пароль хранится как BCrypt-хеш. Роли: `USER`, `ADMIN`.
- Уникальны: место `(hall_id, row_number, seat_number)`, место сеанса `(screening_id, seat_id)`, номер брони `number`, операция `(user_id, operation_id)`, позиция `(booking_id, screening_seat_id)` и заполненный `current_booking_item_id`.
- Ряд, номер места и длительность положительные; цены и возрастное ограничение неотрицательные; `ends_at > starts_at`.
- Статусы: сеанс — `SCHEDULED / CANCELLED`, бронь — `ACTIVE / CANCELLED`, отчёт — `PENDING / PROCESSING / READY / FAILED`. Дата и причина отмены заполнены только у отменённой брони.
- Действующие сеансы одного зала не пересекаются по интервалу `[starts_at, ends_at)`; в PostgreSQL — ограничение исключения GiST с расширением `btree_gist`.
- Составные внешние ключи обеспечивают совпадение зала у сеанса и места, сеанса у брони и позиции, а также принадлежность текущей позиции именно этому месту сеанса. Для этого сохранены `screening_seats.hall_id` и `booking_items.screening_id`; целевые пары ключей имеют `UNIQUE`.
- `current_booking_item_id = NULL` означает свободное место. Ссылка на позицию добавляется после создания обеих таблиц. История позиций, зафиксированные окончание сеанса и цена места сохраняются; удаление связанных записей ограничено (`ON DELETE RESTRICT`).
- В одной брони — от одного до всех свободных мест сеанса. Занятие и освобождение мест выполняются в транзакции под блокировкой строки сеанса.
