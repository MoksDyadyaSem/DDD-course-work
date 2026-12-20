# Архитектура FastFood Network

FastFood Network работает в одном процессе Spring Boot. Три предметных модуля отвечают за закупки (Purchasing), складской учёт (Inventory) и заказы посетителей (Orders). Четвёртый модуль Analytics доставляет сведения о выданных заказах в ClickHouse и строит отчёт.

![Приёмка, движение запасов и выдача заказов](diagrams/context-map.svg)

Приёмка поставки и оприходование её строк должны завершиться вместе. Для этого оба модуля участвуют в одной транзакции PostgreSQL. Отчёт допускает задержку. Если ClickHouse недоступен, кассир всё равно может выдать готовый заказ.

## Порты и адаптеры

В каждом модуле входной адаптер принимает запрос и вызывает метод входного порта. Порт задаёт доступные операции, а класс из `application` реализует их. Для обращения к хранилищам прикладному коду достаточно интерфейсов выходных портов. Реализацию этих интерфейсов подставляет Spring.

![Компоненты приложения и путь записи заказа](diagrams/architecture.svg)

| Модуль | Входной адаптер | Входной порт | Реализация |
| --- | --- | --- | --- |
| Purchasing | `SupplyController` | `SupplyCommandPort` | `SupplyService` |
| Purchasing | `SupplyController`, `SupplierController` | `SupplyQueryPort` | `SupplyService` |
| Inventory | `InventoryController` | `InventoryCommandPort` | `InventoryCommandService` |
| Inventory | `InventoryController`, `ProductController` | `InventoryQueryPort` | `InventoryQueryService` |
| Orders | `OrderController` | `OrderCommandPort` | `OrderCommandHandler` |
| Orders | `OrderController` | `OrderQueryPort` | `OrderQueryHandler` |
| Orders | `MenuController` | `MenuQueryPort` | `OrderQueryHandler` |
| Analytics | `AnalyticsController` | `AnalyticsQueryPort` | `AnalyticsQueryHandler` |
| Analytics | `AnalyticsController`, `AnalyticsOutboxWorker` | `AnalyticsSyncPort` | `AnalyticsSyncHandler` |

### Как проследить выдачу заказа в коде

1. При `POST /api/orders/{id}/complete` [OrderController](../src/main/java/ru/fastfood/orders/adapter/in/web/OrderController.java) вызывает `complete(id)` у [OrderCommandPort](../src/main/java/ru/fastfood/orders/port/in/OrderCommandPort.java).
2. [OrderCommandHandler](../src/main/java/ru/fastfood/orders/application/OrderCommandHandler.java) блокирует заказ через [CustomerOrderRepository](../src/main/java/ru/fastfood/orders/port/out/CustomerOrderRepository.java). Заказ проверяет, можно ли его выдать. Для первой выдачи нужен статус `READY`.
3. [JdbcCustomerOrderRepository](../src/main/java/ru/fastfood/orders/adapter/out/jdbc/JdbcCustomerOrderRepository.java) сохраняет изменение. При первой выдаче обработчик также вызывает `CompletedOrderSink.publish`. [OutboxCompletedOrderSink](../src/main/java/ru/fastfood/analytics/adapter/out/jdbc/OutboxCompletedOrderSink.java) регистрирует задание в той же транзакции. При ошибке откатываются обе записи.
4. После фиксации транзакции [AnalyticsOutboxWorker](../src/main/java/ru/fastfood/analytics/adapter/in/scheduling/AnalyticsOutboxWorker.java) через `AnalyticsSyncPort` запускает обработку очереди. Обработчик проверяет через адаптер ClickHouse, есть ли факт для этого заказа. Если факта нет, обработчик записывает его.

### Границы модулей

Контроллеры находятся в `adapter.in.web`, задачи планировщика в `adapter.in.scheduling`. Интерфейсы и данные прикладных операций собраны в `port.in`, обращения к хранилищам и поставщику описаны в `port.out`. Для реализации этих интерфейсов служат пакеты `adapter.out.jdbc`, `adapter.out.clickhouse` и `adapter.out.supplier`.

Контракты, которые используются несколькими модулями, выделены в `shared.port`. Например, при `POST /api/supplies/{id}/accept` закупки вызывают [StockReceiptPort](../src/main/java/ru/fastfood/shared/port/StockReceiptPort.java). Этот порт реализует [StockReceiptService](../src/main/java/ru/fastfood/inventory/application/StockReceiptService.java) на складе. Склад получает идентификаторы строк и продуктов, количества и сроки годности. Комментарий поставщика остаётся в закупках. Если приёмка прерывается после первой строки, транзакция отменяет и изменения поставки, и приход на склад. Этот случай воспроизводит `SupplyAcceptRollbackTest`.

Закупки и склад читают общую таблицу `product` через разные адаптеры. Изменение порога дефицита касается склада, а переименование общей колонки потребует проверки обоих адаптеров. Модули выпускаются и запускаются вместе.

## CQRS для аналитического отчёта

Для выдачи нужны статус заказа и готовность всех его позиций. Для отчёта достаточно идентификатора заказа, даты и суммы. Модель записи хранится в PostgreSQL. Запрос `GET /api/analytics/completed-orders` проходит через `AnalyticsQueryPort`, `AnalyticsQueryHandler` и `CompletedOrderFactStore`. Адаптер читает `completed_order_fact` в ClickHouse. Текущие заказы, поставки, склад и обзорная страница используют PostgreSQL.

Время ресторана задано как `Europe/Moscow`. Значение `restaurant_date` определяет, в какой отчётный день войдёт выдача. Сумма отражает стоимость выданных заказов. Оплата в модели отсутствует.

## Transactional Outbox и сверка

![Запись выдачи, повторная доставка и чтение отчёта](diagrams/analytics-flow.svg)

Выдача заказа и строка `analytics_outbox` пишутся в одной транзакции PostgreSQL. ClickHouse в этой транзакции не участвует. Фоновый доставщик примерно раз в секунду обрабатывает до 50 строк `NEW` и `FAILED`. Отдельное задание проверяет до 50 строк `RECHECK` и `VERIFY`. В пуле планировщика предусмотрены два потока, поэтому долгие исторические проверки не удерживают блокировку доставки новых фактов. При добавлении в очередь строка получает номер из последовательности PostgreSQL. После неудачной попытки она получает новый номер и переходит в конец очереди.

Полную сверку запускает `POST /api/analytics/sync/retry` или кнопка «Повторить доставку». Если после отметки `SENT` факт пропадёт из ClickHouse, обычная доставка этого не обнаружит. Начало сверки, верхняя граница ID и курсор хранятся в PostgreSQL. За цикл в outbox ставятся не более 50 заказов. Сохранение каждого задания и продвижение курсора происходят в одной транзакции. После остановки процесса или временного сбоя PostgreSQL следующий цикл продолжает незавершённый обход. Новые заказы за границей снимка доставляются обычным outbox. Статус `reconciliationInProgress` показывает незавершённый обход или проверки. Непроверенные `SENT` внутри границы учитываются как ожидающие, а не как подтверждённые. Если оставшийся объём ещё неизвестен, `pendingCount` может включать один маркер самого обхода.

`RECHECK` учитывается как ожидание. При ошибке проверки или вставки строка становится `VERIFY` и учитывается как ошибка. Перед вставкой обработчик проверяет наличие факта по `order_id` и отправляет его только при отсутствии. Это требует дополнительного запроса ClickHouse и не устраняет гонку между поиском и вставкой. Номер очереди служит версией. Устаревшая проверка не может перезаписать более новое состояние строки.

Два экземпляра приложения могут одновременно вставить один факт, так как блокировка действует только в пределах одного процесса. Сбой после вставки ClickHouse и до отметки PostgreSQL тоже допускает повторную вставку. Отчёт читает `completed_order_fact FINAL`, поэтому при неизменном факте повторные записи с одним `order_id` не увеличивают число и сумму. Общей транзакции двух СУБД и гарантии exactly-once нет. До фиксации начала сверки в PostgreSQL её возобновление не гарантируется. Проверка соединения показывает доступность базы на момент запроса. Она не устанавливает полноту отчёта.

Повторный запрос во время обхода продолжает уже запущенную сверку, а не создаёт вторую. Потеря факта после его проверки не обнаруживается этим же обходом. Для неё нужна следующая сверка.

Миграции `V4`–`V5` добавляют очередь и состояние сверки. Старые и новые доставщики нельзя запускать одновременно. DDL блокирует outbox на время изменения структуры.

При доступном ClickHouse целевая задержка составляет 5 секунд. Гарантия по времени отсутствует. В статусе синхронизации поле `lagGuarantee` равно `false`.

## Границы проекта

В этот контур не входят корпоративное развёртывание, встроенная аутентификация, брокер сообщений и отдельные микросервисы контекстов.
