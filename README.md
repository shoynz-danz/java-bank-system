# Persistent Bank (PostgreSQL, JDBC и JPA)

## Запуск БД и приложения

### Локальный PostgreSQL 17
1. Создать пользователя и две базы (`bank` и тестовую `bank_test`):
   ```sql
   CREATE USER bank WITH PASSWORD 'bank';
   CREATE DATABASE bank OWNER bank;
   CREATE DATABASE bank_test OWNER bank;
   ```
2. Накатить схему на основную базу:
   ```powershell
   psql -U bank -d bank -f src/main/resources/db/schema.sql
   ```
3. Создать `db.properties` в корне проекта (файл в `.gitignore`):
   ```properties
   db.url=jdbc:postgresql://localhost:5432/bank
   db.user=bank
   db.password=bank
   ```
   *(Можно задать и через переменные окружения `DB_URL`, `DB_USER`, `DB_PASSWORD`, а для тестов — `TEST_DB_URL`, `TEST_DB_USER`, `TEST_DB_PASSWORD`; по умолчанию тесты сами берут `bank_test`.)*

### Docker Compose (вариант)
```powershell
docker compose up -d
```
Схема из `src/main/resources/db/schema.sql` применится при создании контейнера, адрес будет `jdbc:postgresql://localhost:55432/bank`.

### Классы и тесты
- Проверка БД (`SELECT 1`): `bank.db.DbCheckApplication`
- Основной запуск: `bank.PersistentBankApplication` (аргумент `jpa` или `jdbc`)
- Все тесты (нужна запущенная PostgreSQL и `bank_test`): `mvn test` или в IDEA правый клик по `src/test/java` -> `Run 'All Tests'`

## Схема БД (`src/main/resources/db/schema.sql`)
- `accounts` — `id`, `account_number` (`UNIQUE`, 10 цифр), `owner`, `account_type` (`DEBIT`/`SAVINGS`/`CREDIT`), `balance`, `minimum_balance`, `credit_limit`, `closed`, `created_at`. Проверки в БД: у `DEBIT`/`SAVINGS` баланс `>= 0`, у `CREDIT` не ниже `-credit_limit`. Счёт при закрытии не удаляется (`closed = TRUE`), чтобы сохранялась история.
- `transactions` — `id`, `operation_type` (`DEPOSIT`/`WITHDRAWAL`/`TRANSFER`), `from_account_id`, `to_account_id` (FK на `accounts`), `amount > 0`, `commission >= 0`, `status` (`SUCCESS`/`REJECTED`), `error_message`, `created_at` + индексы.

## Этапы (1–8)
1. Подключение к PostgreSQL (`DbConfig`, `DbConnectionFactory`, `DbCheckApplication`).
2. Схема таблиц и ограничения (`schema.sql`).
3. `JdbcAccountRepository` и маппинг всех типов счетов.
4. `AccountService`: открытие, пополнение, списание и закрытие с сохранением в БД.
5. `TransferService`: перевод в одной транзакции (`commit`/`rollback`, точка имитации сбоя).
6. `JdbcTransactionJournal` и отчёты в `BankReports`.
7. `JpaAccountRepository`, `AccountEntity`, `persistence.xml` (`validate`) и Dirty Checking.
8. Интеграционные тесты JDBC и JPA на `bank_test` (`PostgresPersistenceIntegrationTest`, `JpaAccountRepositoryIntegrationTest`).

## Ограничения и учёт ошибок
- Бизнес-отказы (нехватка средств, лимит, закрытый/заблокированный/несуществующий счёт) при `amount > 0` откатывают транзакцию и пишутся отдельно со статусом `REJECTED`. Невалидные суммы (`<= 0`) и технические ошибки БД/журнала транзакцию откатывают и в журнал не пишутся.
- В режиме `jpa` переводы отключены (`UnsupportedOperationException`), чтобы не мешать JDBC- и JPA-транзакции — для переводов с журналом используется `jdbc`.
- В доменных классах суммы хранятся в `double`, при записи в БД переводятся в `BigDecimal` (`NUMERIC(19,2)`).
- Конкурентные переводы с `SELECT FOR UPDATE` (этап 9) не подключались.

---

# Конкурентный банк 2.0

## Сравнение стратегий ExecutorService (Этап 2)

Нагрузка: 1000 заявок на перевод, искусственная задержка 1 ms, 5 счетов (общий баланс 500 000).

| Режим | Время (ms) | Уникальных потоков | Завершено | Инвариант |
|-------|------------|--------------------|-----------|-----------|
| single | 1668 | 1 | 1000/1000 | OK |
| fixed (4) | 317 | 4 | 1000/1000 | OK |
| cached | 40 | 211 | 1000/1000 | OK |

### Выводы по эксперименту
- `single` — 1 поток выполняет всё строго по очереди, поэтому время максимальное (1668 ms).
- `fixed (4)` — работает ровно 4 потока. Пока они заняты (или спят на `Thread.sleep`), остальные заявки копятся в неограниченной очереди и ждут освобождения потока.
- `cached` — не держит фиксированную очередь, а сразу создаёт новый поток, если все текущие заняты. Из-за задержки 1 ms пул успел наплодить **211 потоков**. На задачах с ожиданием (I/O) это дало 40 ms, но больше потоков — не всегда быстрее: при тысячах блокирующих задач `cached` может сожрать всю память и замедлить CPU частыми переключениями контекста (context switch).


## Перегрузка и ограничение очереди (Этап 5)
- Конфигурация `ThreadPoolExecutor`: `corePoolSize = 2`, `maximumPoolSize = 4`, `ArrayBlockingQueue<>(10)`, политика `ThreadPoolExecutor.AbortPolicy`.
- Когда заняты все 4 потока и все 10 мест в очереди, следующие заявки выбрасывают `RejectedExecutionException`. Диспетчер ловит их и считает отдельно в счётчике `overloaded`, не смешивая с бизнес-отказами (`InsufficientFundsException` и т.д.).
- При `CallerRunsPolicy` отклоняемая задача выполняется прямо в вызывающем потоке (`main`), из-за чего отправитель физически тормозит и темп генерации новых заявок автоматически падает.

## Virtual Threads vs Fixed Pool (Этап 7)
Нагрузка: 1000 задач, каждая спит 20 ms (`Thread.sleep(20)` — имитация I/O).

| Пул | Время (ms) |
|-----|------------|
| FixedThreadPool (16) | 1326 |
| VirtualThreadPerTaskExecutor | 49 |

- **Почему быстрее:** виртуальные потоки не занимают потоки ОС во время ожидания (`sleep` / I/O) — JVM снимает их с carrier-потока и выполняет другие задачи. Прироста на чистых вычислениях CPU нет, выигрыш именно на ожидании.
- **Какие ограничения всё равно нужны:** база данных и внешние API не выдержат 10 000 одновременных запросов, поэтому всё равно нужны пулы соединений БД (connection pool) или семафоры.

## Корректное завершение (Этап 8)
- После отправки всех заявок вызывается `workerExecutor.shutdown()` (приём новых задач прекращён).
- Все принятые задачи дожидаются итогов через `future.get(timeout)`.
- Периодический монитор отменяется через `task.cancel(false)` и `scheduler.shutdown()`.
- `reportExecutor` также останавливается через `shutdown()` и `awaitTermination()`, процесс завершается сам без `System.exit()`.