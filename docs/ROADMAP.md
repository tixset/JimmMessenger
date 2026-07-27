# Jimm Android Port Roadmap

## 1. Цель

Довести Android-порт Jimm до функционального и протокольного паритета с legacy J2ME-версией, с упором на:

- корректную ICQ-протокольную совместимость;
- отсутствие фейковых/локальных заглушек там, где нужны реальные серверные операции;
- надежную работу на реальном устройстве (сборка, запуск, сетевой обмен, персистентность).

---

## 2. Что уже сделано

### 2.1. Сессия, авторизация, базовый протокол

- Реализован рабочий cookie-based main session после логина.
- Добавлены и расширены post-login SNAC-пакеты и handshake-логика.
- Улучшено диагностическое логирование gateway/transport для отладки реального обмена.
- Подтверждена стабильная сборка и запуск на устройстве (adb install + runtime-проверки).

### 2.2. Roster / contacts parity

- Добавлены серверные ID контакта в модель:
  - `serverGroupId`
  - `serverItemId`
- Реализованы серверные операции:
  - добавление контакта;
  - удаление контакта;
  - переименование контакта.
- Введен ACK-driven поток через `SRV_UPDATEACK (0x0013/0x000E)`:
  - ожидание подтверждения операции;
  - таймаут и обработка ошибок сервера;
  - логирование результата операции.
- Для add/delete добавлена синхронизация group-record (TLV `0x00C8`) с отдельным ACK-этапом.

### 2.3. Privacy parity

- Реализовано серверное добавление/удаление правил private lists (visible/invisible/ignore).
- Privacy-операции переведены на ACK-подтверждение, а не fire-and-forget.

### 2.4. User info / META parity

- Реализован запрос подробной информации о пользователе (META).
- Добавлен парсинг ключевых полей:
  - nick, first/last name, email, city, state;
  - home/cell phone;
  - age, gender, home page;
  - birthday (из расширенного блока).
- Добавлено сохранение собственного профиля на сервер (`CLI_SET_FULLINFO`) с обработкой ACK (`META_SET_FULLINFO_ACK`).
- Экран "Show/edit my details" переведен с локального `SharedPreferences` на server-backed load/save.

### 2.5. Messaging parity

- Отправка сообщений вынесена в фоновые потоки UI-экрана.
- Обработка входящих format1-сообщений стабилизирована.
- Добавлена обработка format2 file-offer уведомлений (чтобы не терялись молча).

### 2.6. File transfer parity (direct connection)

- Реализована отправка файла через direct connection:
  - handshake;
  - init/start пакеты;
  - передача сегментами;
  - завершение и логирование.
- Реализован receiver-side direct connection:
  - локальный listener socket;
  - прием входящего файла;
  - сохранение в app storage;
  - системная запись о принятом файле.
- Добавлена публикация DC endpoint в статусе (TLV `0x000C`) для обнаружения peer-клиентами.
- Модель контакта расширена DC-метаданными:
  - internal/external IP;
  - DC port;
  - auth cookie;
  - protocol/type.
- В UI чата добавлена кнопка `File` с формой отправки.

### 2.7. History parity

- История сообщений вынесена из одной строки в `SharedPreferences` в файловое хранилище (`history/*.log`).
- Добавлены:
  - загрузка/сортировка истории;
  - сохранение истории;
  - миграция legacy-формата из `SharedPreferences` при первом запуске.
- Сохранена синхронизация read/unread-состояний в текущем app flow.

### 2.8. UI/behavior cleanup

- Убраны/сокращены misleading-меню и заглушки, которые имитировали серверные действия.
- Контактные/privacy/user-info сценарии переведены на реальные сетевые операции, где возможно.

### 2.9. Server-side compatibility (April 2026)

- На сервере добавлен fallback для поиска по UIN в нестандартном клиентском формате:
  - если запрос приходит как `SearchWhitePages2 (0x055F)` с TLV UIN,
  - сервер принудительно обрабатывает его как `SearchByUIN2 (0x0569)`.
- Убрано избыточное `log.Printf`-логирование сырых payload/hex-dump в обработчике ICQ metadata:
  - меньше риск утечки персональных данных в логи;
  - меньше шум и нагрузка на лог-хранилище.
- Для неподдерживаемых ICQ metadata subtype добавлено явное предупреждение и возврат ошибки,
  вместо молчаливого `return nil`.

---

## 3. Что еще осталось сделать

### 3.1. File transfer (high priority)

- Добавить полноценный UI accept/reject для входящего файла (сейчас receive flow auto-accept).
- Добавить выбор директории сохранения и политику перезаписи/переименования файла.
- Добавить прогресс-бар, скорость и ETA для входящего/исходящего трансфера.
- Добавить явную обработку отказа peer и отмены пользователем во время передачи.
- Добавить ретраи/таймауты для нестабильных мобильных сетей.

### 3.2. Profile parity (medium priority)

- Расширить save/read профиля до полного набора legacy-полей (work/about/interests и др.).
- Добавить валидацию полей (email, birthday format) и понятные сообщения об ошибках сервера.

### 3.3. History/storage parity (medium priority)

- Добавить ограничения размера истории (per-contact/global), ротацию и очистку по политике.
- Добавить экспорт истории (txt/csv) и batch-операции по аналогии с legacy-подходом.
- Добавить более строгую атомарность записи/восстановления после crash во время записи.

### 3.4. Roster robustness (medium priority)

- Дожать state-machine parity для сложных операций (move/group scenarios) в духе legacy `UpdateContactListAction`.
- Добавить явное восстановление после race/duplicate ACK и better retry/backoff на transient errors.

### 3.5. Тестирование и стабилизация (high priority)

- Написать интеграционные тесты для критических протокольных сценариев:
  - roster add/delete/rename + ACK;
  - privacy add/delete + ACK;
  - profile save + ACK;
  - file transfer send/receive.
- Добавить regression checklist и smoke tests для реального устройства.
- Усилить crash-safe логи вокруг сетевых таймаутов и reconnect.

### 3.6. Server compatibility gaps (high priority)

- Проверить полный цикл поиска по всем веткам:
  - `0x0569` (UIN2),
  - `0x055F` (whitepages2),
  - fallback `0x055F + TLV UIN`.
- Прогнать реальные сценарии status/presence на чистой БД:
  - наличие `clientSideBuddyList/feedbag` связей,
  - видимость `BuddyArrived/BuddyDeparted` при mutual/non-mutual lists,
  - реакция Android-клиента на эти события.
- Ввести ограничение уровня детализации логов metadata-пакетов (debug-only),
  чтобы в production не возвращался verbose payload logging.
- Добавить отдельные интеграционные кейсы на сервере для старых клиентов (QIP/Jimm):
  - FullInfo2/ShortInfo ACK sequence,
  - unsupported subtype behavior,
  - profile save compatibility subtypes (`0x0C3A`, `0x03E9`, `0x042E`).
- Проверить корректность обработки `DirectoryQuery/DirectoryUpdate`:
  - где допустим compatibility mapping в basic info,
  - где нужно жестко отвечать `not implemented`.

### 3.7. Security/ops risks (medium priority)

- Исключить хранение чувствительных файлов в git-рабочем дереве (`.api_credentials`, `container.env`).
- Добавить sanity-check перед деплоем:
  - нет секретов в diff,
  - нет debug payload dumps,
  - лог-уровень соответствует окружению.

---

## 4. Идеи по улучшению

### 4.1. Протокол и надежность

- Ввести централизованный OperationTracker для всех ack-driven операций (roster, privacy, profile save).
- Унифицировать таймауты/ошибки/ретраи в одном policy-слое.
- Добавить корреляционные ID в логах (request/ack), чтобы быстрее разбирать инциденты.

### 4.2. Архитектура

- Разделить `IcqGateway` на подсистемы:
  - SessionGateway
  - RosterGateway
  - MetaGateway
  - MessageGateway
  - FileTransferGateway
- Выделить парсеры SNAC/META в отдельные классы для unit-тестируемости.

### 4.3. UX

- Добавить отдельный экран File Transfers с очередью, прогрессом и историей передач.
- Добавить уведомления о входящем файле с действиями `Принять` / `Отклонить`.
- Добавить в карточку контакта диагностические DC-поля (для отладки совместимости).

### 4.4. Производительность и хранение

- Для истории перейти на append-only journaling + периодическую компакцию.
- Добавить lazy loading истории по страницам для больших чатов.

### 4.5. Наблюдаемость

- Ввести structured logging (event type, uin, family/cmd, latency, result).
- Добавить lightweight telemetry counters (локально):
  - успешные/провальные ACK-операции;
  - успешные/провальные file transfers;
  - средние таймауты по типам операций.

---

## 5. Предлагаемый порядок следующих задач

1. Серверные интеграционные проверки поиска и статусов (включая `0x055F+UIN` fallback).
2. Inbound file transfer UI (accept/reject) + progress + cancel.
3. Полный profile field parity (work/about/interests) + валидация.
4. History limits/export/rotation.
5. Roster advanced state-machine parity (move/group edge cases).
6. Интеграционные тесты и регрессионный набор (client + server).

---

## 6. Definition of Done (перед релизом)

- Все ключевые операции работают через серверные подтверждения, без фейковых сценариев.
- File transfer send/receive стабильно работает на реальном устройстве.
- История надежно хранится и не теряется при перезапуске/сбоях.
- Есть воспроизводимый smoke/integration набор тестов.
- Логи позволяют диагностировать сбои без ручного реверса пакетов.
