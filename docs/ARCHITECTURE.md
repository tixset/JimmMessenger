# Архитектура Jimm Messenger

## Структура репозитория

| Путь | Назначение |
|---|---|
| `app/src/main/java/org/jimm/android/` | Экраны, настройки и Android-интеграции |
| `app/src/main/java/org/jimm/android/net/` | OSCAR-сессия, контакты, присутствие, профили, сообщения, группы и файлы |
| `app/src/main/java/org/jimm/android/state/` | Состояние приложения, аккаунт, Room и миграции |
| `app/src/main/java/org/jimm/android/logging/` | Журнал, ротация и экспорт диагностики |
| `app/src/main/res/` | Разметка, настройки, изображения, английские и русские строки |
| `legacy-core/src/main/java/org/jimm/legacy/` | FLAP, SNAC, кодеки, аутентификация и транспорт прокси |
| `legacy-core/src/test/` | JVM-тесты протокола и транспорта |
| `scripts/` | Локальные вспомогательные сценарии |

## От входа до BOS

`ConnectionSettings` рассчитывает адрес, порт и прокси с учётом активного профиля. `OscarTls` проверяет TLS на маршруте без отправки учётных данных. `LoadingActivity` и `IcqConnectionService` запускают `AuthorizationAction`. После получения cookie `IcqGateway` открывает BOS, поднимает обработчики SNAC и инициирует загрузку SSI и присутствия. `ConnectionState` отслеживает фазу и поколение попытки. `SessionReplies` связывает ответы с запросами соответствующей сессии.

`SsiRoster` и `SsiAuthorizationManager` обрабатывают серверный список, приватность и авторизацию. `MetaService` обслуживает поиск и профили. Для поиска по UIN legacy-совместимые серверы могут использовать `0x0569` или обрабатывать вариант `0x055F` с TLV UIN. Поддержку конкретного сервера определяет его реализация META.

Экранные подписки `IcqGateway.observeUi` ограничены активным профилем и состоянием `RESUMED`. Экраны снимают собственные подписки при паузе. Сетевые проверки и чтение страниц истории чата выполняются вне главного потока.

## История, файлы и хранение

- `AccountStore` выделяет стабильный идентификатор профиля. `AppState` привязывает данные к нему и поддерживает импорт данных прежних версий. Настройка адреса сервера не меняет идентификатор.
- `HistoryDatabase` хранит сообщения, состояния отправки и ссылки на вложения в `chat-history.db`. Порядок задаётся парой `timestamp, id`. Галерея выбирает кандидатов со ссылками порциями и исключает защищённые сообщения.
- `OutgoingMessages` ставит текст в очередь и сопоставляет обновления доставки. `FileTransfers` хранит очередь и журнал передач. `FileTransferCoordinator` согласовывает OSCAR Rendezvous, выбирает прямой или relay-маршрут и выполняет OFT2.
- Ссылки на вложения хранятся вместе с сообщениями. Удаление строки журнала передач и сохранность исходного файла определяются независимо. Временное хранилище ограничено по объёму и сроку. [Передача файлов](ARCHITECTURE.md#oscar-file-transfer)
- Пароли аккаунтов и прокси защищает `CredentialStore` через Android Keystore. Парольный режим сообщений QIP — отдельная функция совместимости. История локальная, межустройственной синхронизации и серверных push-уведомлений нет.

## Диагностика

`AppLogger` буферизует записи, ротирует журнал и отдаёт страницы без загрузки всего файла на экран. `DiagnosticReport` собирает ограниченный набор метаданных событий. Системный тег Logcat — `Jimm`. Перед передачей полного журнала проверьте его содержимое.

<a id="oscar-registration"></a>

## Регистрация обычного UIN через OSCAR

Ниже описан обмен, который выполняет [RegistrationSession](../legacy-core/src/main/java/org/jimm/legacy/transport/RegistrationSession.java) при регистрации обычного аккаунта. Создание UIN группового чата выполняется в уже открытой сессии по [другому запросу](#oscar-groups).

### Подключение и запрос

1. Клиент открывает соединение с сервером входа по выбранному маршруту и, если режим включён, устанавливает TLS.
2. Клиент отправляет приветствие FLAP по каналу `0x01` с версией протокола `00 00 00 01` и ожидает ответ `ConnectPacket`.
3. Клиент отправляет по FLAP-каналу `0x02` SNAC семейства BUCP `0x0017`, подтип `0x0004`, идентификатор запроса `1`. Тело содержит TLV `0x0001`. Смещения в таблице отсчитываются от начала тела SNAC.

| Смещение | Размер | Поле |
|---:|---:|---|
| 0 | 2 | Тип TLV `0x0001`, big-endian |
| 2 | 2 | Длина значения TLV, `51 + N`, big-endian |
| 4 | 4 | Нули |
| 8 | 4 | `28 00 00 00` |
| 12 | 32 | Нулевое заполнение |
| 44 | 2 | `N + 1`, little-endian |
| 46 | `N + 1` | Пароль ASCII и завершающий байт `00` |
| `47 + N` | 4 | Нули |
| `51 + N` | 4 | `F2 07 00 00` |

`N` — длина пароля, от 1 до 8 печатных ASCII-символов. Пароль помещается в пакет как есть. Без TLS содержимое OSCAR-пакета доступно на незашифрованном участке.

#### Пример тела SNAC для пароля `demo`

```text
00 01 00 37
00 00 00 00 28 00 00 00
00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00
00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00
05 00 64 65 6D 6F 00
00 00 00 00 F2 07 00 00
```

### Ответ

Jimm Messenger ожидает SNAC `0x0017/0x0005` с идентификатором `0` или `1`. В теле должно быть не менее 44 байтов. Четыре байта по смещению 40 образуют беззнаковый 32-битный UIN в little-endian. Например, `A1 86 01 00` — это UIN `100001`. Нулевой UIN, короткое тело и неожиданный SNAC считаются ошибкой. При успехе приложение показывает UIN и сохраняет новый профиль.

<a id="oscar-groups"></a>

## Групповые чаты Open OSCAR Server

Это расширение Open OSCAR Server. Клиент отправляет команду после входа в BOS
и завершения авторизации. Обычная учётная запись создаётся отдельным
[запросом регистрации](#oscar-registration). Пакеты ниже относятся к групповому UIN.

### Создание группы

Запрос — SNAC `0x0015/0x0002` (ICQDBQuery). Тело содержит TLV `0x0001`.
Заголовки SNAC и TLV используют big-endian. Внутренние числа в значении TLV
используют little-endian.

| Поле значения TLV | Размер | Значение |
|---|---:|---|
| Длина остатка | 2 | `15` |
| UIN в метаданных | 4 | UIN авторизованного клиента |
| Тип метазапроса | 2 | `0x07D0` |
| Номер запроса ICQ | 2 | Выбирает клиент |
| Подтип | 2 | `0xF101` |
| Owner UIN | 4 | UIN авторизованного клиента |
| Видимость в поиске | 1 | `0` — скрыт, `1` — видим |

Пароль в запросе отсутствует. Оба UIN должны совпадать с UIN текущей сессии.
Владельцем может стать обычная учётная запись ICQ. На сервере должна быть
включена проверка пароля (`DISABLE_AUTH=false`).

Пример TLV для владельца `100001`, номера запроса ICQ `9` и скрытой группы:

```text
00 01 00 11
0F 00 A1 86 01 00 D0 07 09 00 01 F1 A1 86 01 00 00
```

Ответ приходит как SNAC `0x0015/0x0003` с исходным ID запроса SNAC.
Его TLV `0x0001` содержит длину остатка `15`, UIN владельца, тип
`0x07DA`, исходный номер запроса ICQ, подтип `0xF101`, один байт статуса
и четырёхбайтовый UIN группы. Внутренние поля используют little-endian.

| Статус | Значение |
|---|---|
| `0x0A` | Группа создана. Хвост содержит случайный свободный девятизначный UIN |
| `0x32` | Запрос отклонён. UIN группы равен нулю |
| `0x14` | Ошибка сервера. UIN группы равен нулю |

Каждый принятый запрос создаёт новую запись. После тайм-аута повтор запроса
может создать ещё одну группу.

Для примера выше ответ с UIN группы `123456789` и SNAC Request ID
`0x0000002A` выглядит так. Пример начинается с заголовка SNAC.

```text
00 15 00 03 00 00 00 00 00 2A
00 01 00 11
0F 00 A1 86 01 00 DA 07 09 00 01 F1 0A 15 CD 5B 07
```

### Идентификация группы и владельца

Сервер сохраняет владельца и видимость в SQLite. При удалении аккаунта
владельца его групповые записи удаляются вместе с ним. Владелец меняет флаг поиска командой `%CHANGE_VISIBILITY`. Он применяется
к результатам поиска. Прямой запрос профиля по известному UIN остаётся доступен.

### Групповой бот

После создания сервер поднимает виртуальную OSCAR-сессию группы. При запуске
он восстанавливает группы, состав контактов, роли и статусы из SQLite.
Владелец сразу попадает в контакты и получает стандартный запрос авторизации ICQ.
Внешний вход в групповой UIN через пароль не предусмотрен.

Команды и ответы передаются обычными текстовыми ICBM. Сервер проверяет UIN
сессии отправителя и членство в группе. Клиент отправляет ICBM `0x0004/0x0006` на UIN группы. Для новых реализаций
подходит канал `0x0001` с TLV `0x0002` и стандартным фрагментом текста OSCAR.
Ответы и рассылка приходят в ICBM `0x0004/0x0007` от UIN группы, в канале
`0x0001`, с кодировкой текста UTF-16BE. Запрос авторизации для клиента
с поддержкой SSI приходит как `0x0013/0x0019`.

| Кто может отправить | Команда | Пример | Действие |
|---|---|---|---|
| Владелец | `%CHANGE_OWNER:UIN` | `%CHANGE_OWNER:100002` | Передать владение. Новый владелец добавляется в контакты при необходимости |
| Владелец | `%CHANGE_VISIBILITY:TRUE\|FALSE` | `%CHANGE_VISIBILITY:FALSE` | Скрыть группу из поиска. Значение `TRUE` возвращает её в поиск |
| Владелец | `%DELETE_GROUP:TRUE` | `%DELETE_GROUP:TRUE` | Удалить группу и закрыть её сессию |
| Владелец или `ADMIN` | `%CHANGE_NAME:NAME` | `%CHANGE_NAME:Клуб ICQ` | Изменить имя в профиле группы |
| Владелец или `ADMIN` | `%CHANGE_STATUS:CODE` | `%CHANGE_STATUS:0x01` | Установить статус ICQ |
| Владелец или `ADMIN` | `%CHANGE_XSTATUS:CODE:TEXT` | `%CHANGE_XSTATUS:4:Тема: история ICQ` | Установить ICQ mood и текст статуса. Код 0 очищает оба поля |
| Владелец или `ADMIN` | `%CHANGE_BDAY:TRUE\|FALSE` | `%CHANGE_BDAY:TRUE` | Изменить видимость флага дня рождения |
| Владелец, `ADMIN` или `MODER` | `%ADD_USER:UIN` | `%ADD_USER:100003` | Добавить контакт с ролью `USER` и отправить запрос авторизации. Повторное добавление сохраняет текущую роль |
| Владелец, `ADMIN` или `MODER` | `%DEL_USER:UIN` | `%DEL_USER:100003` | Удалить контакт. Текущий владелец защищён от удаления |
| Владелец, `ADMIN` или `MODER` | `%ACCEPT_AUTH:UIN` | `%ACCEPT_AUTH:100003` | Одобрить ожидающую заявку и добавить пользователя с ролью `USER` |
| Владелец, `ADMIN` или `MODER` | `%REJECT_AUTH:UIN` | `%REJECT_AUTH:100003` | Отклонить ожидающую заявку без добавления в контакты |
| Владелец или `ADMIN` | `%CHANGE_ROLE:UIN:ROLE` | `%CHANGE_ROLE:100003:MODER` | Назначить существующему контакту `ADMIN`, `MODER` или `USER` |
| Любой контакт | `%MESSAGE:TEXT` | `%MESSAGE:Привет: всем!` | Разослать `100001:Привет: всем!` всем контактам, включая отправителя с UIN `100001` |
| Любой контакт | `%HELP` | `%HELP` | Отправить только автору список команд, доступных его роли |
| Любой контакт | `%MEMBERS` | `%MEMBERS` | Отправить только автору список UIN и ролей всех контактов, включая офлайн |

Команды чувствительны к регистру. `%HELP` и `%MEMBERS` принимаются без
аргументов. Ответ на помощь начинается с `%HELP:`, за которым следуют
перевод строки и по одной команде на строку. Список контактов приходит без заголовка, по одному `UIN:ROLE` на строку.
Владелец обозначается как `OWNER`, остальные роли — `ADMIN`, `MODER` и
`USER`. После `%CHANGE_OWNER` метка `OWNER` отображается у нового владельца.
Строки разделяются LF. Пример ответа.

```text
100001:OWNER
100002:MODER
100003:USER
```

При составе свыше 100 контактов сервер отправляет несколько сообщений.
В каждом до 100 строк. UIN отсортированы по строковому представлению.

Коды статусов принимаются в десятичном формате или с префиксом `0x`.
Невидимый статус отклоняется. Расширенный статус передаётся как ICQ mood
в TLV `0x001D`, текст идёт как status note. Отображение зависит от клиента.
Двоеточия внутри текста сообщения и статуса сохраняются. Обычный статус,
mood и флаг дня рождения доступны контактам через присутствие OSCAR.
В поиске отображается профиль видимой группы без её статуса. Включение
поиска не открывает присутствие. После удаления контакта сервер отправляет
ему уведомление об уходе группы из онлайна и прекращает обновления статуса.

Офлайн-доставка использует очередь ICQ и учитывает настройки приватности
получателей. Успешное изменение сопровождается системным сообщением. Транспортный
ICBM ACK подтверждает только приём пакета.

### Запросы авторизации

Клиент отправляет стандартный запрос авторизации на UIN группы через SSI
`0x0013/0x0018` или ICQ ICBM `0x0004/0x0006` в канале `0x0004` с типом
`0x06`. Для пользователя, который уже входит в контакты, бот автоматически
подтверждает авторизацию. Для остальных сохраняется одна ожидающая заявка на
UIN, поэтому повтор до решения не создаёт ещё одно уведомление.

Владелец, администраторы и модераторы получают обычное сообщение от группы.

```text
SYS:AUTH_REQUEST:100003:Хочу вступить в группу
```

Первое поле после типа события — UIN заявителя. Остаток — пояснение, оно
может быть пустым или содержать двоеточия. Для решения менеджер отправляет
`%ACCEPT_AUTH:100003` или `%REJECT_AUTH:100003` на UIN группы.
Заявитель получает стандартный ответ авторизации ICQ. Для SSI это
`0x0013/0x001B`, где `Accepted=1` означает согласие и `Accepted=0` —
отказ. Ожидающие заявки сохраняются после перезапуска. Участники с ролью
`USER` видят итог решения в группе, но не получают входящую заявку.

### Системные сообщения

Бот отправляет обычные текстовые ICBM от UIN группы с телом
`SYS:SYS_EVENT_TYPE:MESSAGE_TEXT`. Клиент выделяет тип события по первым
двум двоеточиям и сохраняет остальной текст целиком. События изменения
состава, настроек и ролей получают текущие контакты группы. Сообщение об
удалении получают контакты, которые состояли в группе на момент удаления,
включая офлайн. Адресаты `AUTH_REQUEST` — только владелец, `ADMIN` и `MODER`.

| Событие | Тело сообщения |
|---|---|
| `GROUP_CREATED` | `SYS:GROUP_CREATED:100001` |
| `CHANGE_OWNER` | `SYS:CHANGE_OWNER:100001:100002` |
| `CHANGE_VISIBILITY` | `SYS:CHANGE_VISIBILITY:100001:FALSE` |
| `CHANGE_NAME` | `SYS:CHANGE_NAME:100001:Клуб ICQ` |
| `CHANGE_STATUS` | `SYS:CHANGE_STATUS:100001` |
| `CHANGE_XSTATUS` | `SYS:CHANGE_XSTATUS:100001` |
| `CHANGE_BDAY` | `SYS:CHANGE_BDAY:100001` |
| `ADD_USER` | `SYS:ADD_USER:100001:100003` |
| `DEL_USER` | `SYS:DEL_USER:100001:100003` |
| `CHANGE_ROLE` | `SYS:CHANGE_ROLE:100001:100003:MODER` |
| `AUTH_REQUEST` | `SYS:AUTH_REQUEST:100003:Хочу вступить в группу` |
| `ACCEPT_AUTH` | `SYS:ACCEPT_AUTH:100002:100003` |
| `REJECT_AUTH` | `SYS:REJECT_AUTH:100002:100003` |
| `DELETE_GROUP` | `SYS:DELETE_GROUP:100001` |

В уведомлениях об изменении статусов указан только UIN инициатора. Значения
статусов и текст расширенного статуса передаются в присутствии OSCAR,
доступ к которому проверяется по списку контактов. Повтор команды, которая
уже установила указанное значение, не создаёт системное событие.

### Пример работы клиента

1. Подключиться под обычным ICQ UIN `100001` и завершить вход в BOS.
2. Выполнить запрос создания группы с ID SNAC `0x0000002A` и номером ICQ `9`.
3. Разобрать ответ `0x0015/0x0003`, проверить статус `0x0A` и сохранить UIN
   группы `123456789`. Обработать входящий запрос авторизации от этого UIN.
4. Отправить на UIN группы `%CHANGE_NAME:Клуб ICQ`, затем
   `%ADD_USER:100002`. Сервер отправит запрос авторизации пользователю
   `100002`.
5. Отправить `%MEMBERS`. Ответ придёт только отправителю. В первой
   строке будет `100001:OWNER`, во второй — `100002:USER`.
6. Отправить `%MESSAGE:Всем привет!`. Оба участника получат обычное сообщение
   `100001:Всем привет!` от UIN группы. Клиент может выделить UIN автора
   по первому двоеточию. Двоеточия в остальном тексте являются частью текста.

<a id="oscar-file-transfer"></a>

## Передача файлов через OSCAR Rendezvous и OFT2

Open OSCAR Server пересылает сигнальные сообщения Rendezvous между клиентами
через их соединения с BOS. При прямой передаче получатель открывает отдельное
TCP-соединение с отправителем. По нему клиенты обмениваются заголовками OFT2 и
байтами файла. Ниже описаны прямой и relay-маршруты для одного файла.

### Согласование через BOS

Запрос проходит в SNAC `0x0004/0x0006` внутри FLAP-канала `0x02`. В теле
ICBM клиент указывает восьмибайтовый cookie, номер ICBM-канала `0x0002`,
имя или UIN адресата и TLV `0x0005` с данными Rendezvous. Адресат получает
SNAC `0x0004/0x0007` с информацией об отправителе и тем же cookie.
Заголовки, длины и числовые поля ниже передаются в big-endian.

Значение внешнего TLV `0x0005` начинается со следующих полей.

| Смещение | Размер | Поле |
|---:|---:|---|
| 0 | 2 | Тип Rendezvous. `0x0000` — предложение, `0x0001` — отмена, `0x0002` — принятие |
| 2 | 8 | Cookie ICBM |
| 10 | 16 | Capability Send File `09461343-4C7F-11D1-8222-444553540000` |
| 26 | Переменный | Вложенные TLV |

| Вложенный TLV | Содержимое |
|---|---|
| `0x000A` | Номер предложения, 2 байта. Первое предложение имеет номер 1 |
| `0x0002` | Дополнительный IPv4 отправителя или адрес relay, 4 байта |
| `0x0003` | IPv4 отправителя, 4 байта. BOS может заменить его наблюдаемым адресом |
| `0x0004` | IPv4 отправителя по данным сервера, 4 байта |
| `0x0005` | TCP-порт для прямого подключения, 2 байта |
| `0x000B` | Код причины отмены, 2 байта |
| `0x2711` | Данные предложения Send File |
| `0x2712` | Необязательное ASCII-имя кодировки имени файла, например `UTF-8` или `windows-1251` |

В `0x2711` передаются флаг одиночного файла `0x0001` (2 байта), количество
файлов (2 байта), суммарный размер (4 байта) и имя с нулевым терминатором.
Пример полного вложенного TLV для файла `hi.txt` размером 3 байта.

```text
27 11 00 0F  00 01 00 01 00 00 00 03  68 69 2E 74 78 74 00
```

Если отправитель запросил транспортный ACK, сервер отвечает SNAC
`0x0004/0x000C`. Этот ACK относится к доставке сигнального ICBM сервером.
Согласие адресата приходит отдельным Rendezvous с типом `0x0002`.
[Описание формата и примеры сетевых обменов](https://www.cs.cmu.edu/~jhclark/aim/On%20Sending%20Files%20via%20OSCAR.pdf#page=5)

### Прямой TCP-поток OFT2

1. Отправитель открывает TCP-порт и отправляет предложение Rendezvous.
2. Получатель после согласия подключается к указанному адресу и порту и
   передаёт принятие Rendezvous через BOS.
3. Отправитель передаёт заголовок OFT2 Prompt (`0x0101`) по прямому соединению.
4. Получатель отвечает OFT2 ACK (`0x0202`).
5. Отправитель передаёт ровно столько байтов, сколько заявлено для текущего
   файла. У самих байтов файла отсутствуют заголовки FLAP и SNAC.
6. Получатель передаёт OFT2 Done (`0x0204`) с количеством принятых байтов и
   контрольной суммой.

Основные поля заголовка OFT2. В таблице приведены смещения от его начала.

| Смещение | Размер | Поле |
|---:|---:|---|
| 0 | 4 | ASCII `OFT2` |
| 4 | 2 | Полная длина заголовка, обычно 256 байт |
| 6 | 2 | Тип заголовка |
| 8 | 8 | Cookie |
| 20 | 8 | Четыре двухбайтовых счётчика файлов и частей |
| 28 | 4 | Суммарный размер |
| 32 | 4 | Размер текущего файла |
| 36 | 4 | Время изменения файла |
| 40 | 4 | Контрольная сумма файла |
| 60 | 4 | Количество принятых байтов |
| 64 | 4 | Контрольная сумма принятых байтов |
| 188 | 2 | Кодировка имени файла |
| 190 | 2 | Подкод кодировки |
| 192 | Переменный | Имя файла и заполнение до длины заголовка |

Первые восемь байтов Prompt с заголовком размером 256 байт имеют вид
`4F 46 54 32 01 00 01 01`. TCP представляет собой поток. Клиент сначала
читает длину заголовка, затем дочитывает заголовок целиком. После ACK
получатель читает заявленное число байтов файла и только затем отправляет
Done. Полная раскладка служебных полей, расчёт контрольной суммы и варианты
возобновления описаны в исследовании протокола.
[Заголовок OFT2 и последовательность прямой передачи](https://www.cs.cmu.edu/~jhclark/aim/On%20Sending%20Files%20via%20OSCAR.pdf#page=13)

### Relay и возобновление

Если прямой маршрут не сработал и указан ретранслятор, клиент подключается к
нему, выделяет слот и повторяет предложение через BOS. В предложении
`0x0002` содержит адрес relay, `0x0005` — PIN, а пустой TLV `0x0010`
указывает relay-маршрут. TLV `0x0016` и `0x0017` несут побитовую
инверсию адреса и PIN. Получатель присоединяется по PIN и cookie. После
сигнала готовности обе стороны используют тот же поток OFT2.

Для возобновления получатель может указать смещение и контрольную сумму
уже принятой части через `0x0205`. Отправитель проверяет префикс и отвечает
`0x0106`. Получатель подтверждает смещение и сумму через `0x0207`.
В окончательном Done отправитель сверяет cookie, размер и переданную
контрольную сумму. Служебные значения суммы принимаются для совместимости
с клиентами, которые её не заполняют.

Форматы реализованы в [OscarFileTransfer](../app/src/main/java/org/jimm/android/net/OscarFileTransfer.java)
и [OscarFileRelay](../app/src/main/java/org/jimm/android/net/OscarFileRelay.java).

### Поддержка в Open OSCAR Server

При обработке предложения с TLV `0x0003` сервер подставляет в него IPv4,
с которого клиент подключился к OSCAR, и добавляет TLV `0x0004`. Этот
адрес должен быть достижим для получателя по указанному TCP-порту. Если
между клиентом и сервером есть NAT или прокси, видимый серверу адрес может
отличаться от адреса, подходящего для прямого подключения. Для внешнего
получателя проброс настраивается на TCP-порт клиента, открытый для OFT2.

Open OSCAR Server реализует сигнальную пересылку. Сервис проксирования
файлов и передача файлов через группового бота отсутствуют. Прямой сценарий
документирован для AIM. Поддержка конкретной версии ICQ, QIP или Jimm зависит
от реализации в клиенте и здесь не подтверждена.

<a id="oscar-message-recall"></a>

## Отзыв личных сообщений OSCAR

Клиент хранит идентификаторы, отметки отзыва и курсор по профилю, аккаунту и адресу OSCAR. После замены базы сервера на том же адресе очистите локальные данные аккаунта перед повторным входом. [MessageRecall.java](../app/src/main/java/org/jimm/android/net/MessageRecall.java)

Version 1 of the Open OSCAR Server recall extension applies to private
channel 1 messages in the BOS session. The recipient needs an extension-aware
client to remove a message from local history after delivery. A recall can also
cancel a pending offline message before the recipient retrieves it.

### Negotiate after BOS sign-on

For version 1, send SNAC family `0x0004`, subtype `0xF100`, with body `00 01` to request
version 1. Wait for subtype `0xF101` with version `1` and status `0`.
Negotiate again on each connection. Keep the ordinary messaging path if the
server rejects the negotiation, returns a generic SNAC error, or times out.
The server enables the extension when account authentication is active.

All integer fields below are unsigned and big-endian. The normal SNAC
header is `family:u16, subtype:u16, flags:u16, requestId:u32`. Requests
use flags zero. Replies echo the request ID. The layouts below describe
the SNAC body after the header.

### Wire messages

All rows belong to family `0x0004`.

| Subtype | Direction | Body fields in order |
|---|---|---|
| `0xF100` | Client → server | `version:u16` |
| `0xF101` | Server → client | `version:u16, status:u16` |
| `0xF102` | Client → server | `messageId:u64` |
| `0xF103` | Server → client | `messageId:u64, status:u16` |
| `0xF104` | Client → server | `afterCursor:u64` |
| `0xF105` | Server → client | `cursor:u64, hasMore:u8, status:u16` |
| `0xF106` | Server → client | `cookie:u64, messageId:u64, queued:u8` |
| `0xF107` | Server → client | `cursor:u64, messageId:u64, sender:string8, recipient:string8` |

`string8` is a one-byte byte count followed by that many screen-name bytes,
with no NUL terminator. Treat screen names as identities and do not assume
they are numeric. `queued` is `1` for the offline queue and `0` for the
online delivery path. It describes server acceptance. `hasMore` is `1`
when another page is available. IDs and cursors generated by this version
fit in a positive signed Kotlin `Long`. Use a big-endian `ByteBuffer`
and `getLong()` or `putLong()`. Cursor zero is the initial sync position.

| Status | Meaning |
|---|---|
| `0` | Success |
| `1` | Extension unavailable or not negotiated |
| `2` | Unsupported version or malformed request |
| `3` | Message absent or sender does not own it |
| `4` | Temporary server error |

For example, recalling message ID `42` with request ID `0x1234` uses the
following SNAC bytes, inside the ordinary FLAP data frame.

```text
00 04 F1 02 00 00 00 00 12 34 00 00 00 00 00 00 00 2A
```

A successful reply for that request uses these bytes.

```text
00 04 F1 03 00 00 00 00 12 34 00 00 00 00 00 00 00 2A 00 00
```

### Send and store the stable ID

After successful negotiation, keep sending text with standard
`0x0004/0x0006` on ICBM channel 1. Generate a distinct cookie per in-flight
message and keep the pending UI entry associated with its SNAC request ID
and cookie. For a recallable direct message, `0xF106` replaces the standard
`0x0004/0x000C` acknowledgment and returns the stable ID. A normal ICBM error
still reports a failed send. Include the existing empty ICBM Store TLV
`0x0006` if offline delivery is desired. Group bot traffic and other
channels use their regular acknowledgment behavior.

Incoming text uses standard `0x0004/0x0007`. The top-level message TLV
`0xF100`, after the sender user-info block, carries an eight-byte
`messageId`. For ID `42` its bytes are `F1 00 00 08 00 00 00 00 00 00 00 2A`.
The ID is issued by the server, so omit this TLV from client sends.
Older messages and messages from peers that did not negotiate recall can
arrive without it.

Persist the ID alongside the local message. Scope IDs and sync cursors
to the server and signed-in account. Clear that mapping if switching to a
different database for the same server address. For incoming offline text
with IDs, use standard BOS ICBM retrieval `0x0004/0x0010`, which returns
`0x0004/0x0007` messages and completion `0x0004/0x0017`. The historical ICQ
metadata retrieval path `0x003C` has nowhere to carry the ID. Use one
offline retrieval path per sign-on.

### Apply a recall

1. Show **Delete for everyone** on outgoing messages that have a confirmed
   stable ID. Send `0xF102` with the ID. The server verifies that the current
   account sent the message.
2. On success, remove the content from local history. Keep a tombstone
   keyed by ID so a delayed copy of the message cannot reappear. A repeated
   request returns success with the same underlying event.
3. For every `0xF107`, remove matching local content and persist the
   tombstone even if the message is unknown. Treat duplicates and either
   order of message delivery and recall as normal. An event can arrive
   before the send acknowledgment or the recall reply.
4. After negotiation, send `0xF104` using the last **completed sync cursor**
   for the account, or zero. Run sync before requesting offline messages.
   Apply each event and commit the cursor from `0xF105` only after all
   events on that successful page are persisted. Continue while
   `hasMore=1`. Replaying an interrupted page is safe. An unsolicited
   `0xF107` has request ID `0x80000000` and must not advance the completed sync
   cursor. That prevents a live event from skipping older events.
5. Sync again on reconnect and periodically while connected to recover any
   event that could not be pushed to a live session. On a timeout, retry
   recall or sync using the same message ID or completed cursor. A send
   retry is different and can duplicate an already accepted message.

A reply confirms the server recorded the recall. It does not confirm that
the recipient applied it. Legacy clients such as QIP 2005 receive normal
messages and keep their existing local history. Version 1 covers new
direct channel 1 messages sent by opted-in OSCAR clients. It does not cover
TOC, WebAPI, the legacy UDP protocol, file transfers or group bot messages.

<a id="oscar-group-files"></a>

## Групповые вложения через WebAPI

Jimm Messenger принимает HTTPS-адрес WebAPI в настройках активного аккаунта. При повторном выборе того же файла клиент использует сохранённый UUID незавершённой загрузки. [GroupAttachments.java](../app/src/main/java/org/jimm/android/GroupAttachments.java)

Group files use HTTP for the file bytes and a standard OSCAR text message
from the group UIN for notification. An Android client keeps its usual
OSCAR connection for chat and uses the server's WebAPI URL for attachments.

### Server requirements

The server operator enables WebAPI with `ENABLE_WEBAPI=1` and keeps
account authentication enabled with `DISABLE_AUTH=false`. The client needs
the HTTP base URL from the operator. WebAPI listens on port 9000 by default.
Use an HTTPS reverse proxy for remote access because requests contain a
login password or bearer token. OSCAR and the WebAPI base URL can use
different ports or hosts.

Each attachment must be 1 byte to 16 MiB. The server keeps it for seven
days and applies group and server storage limits. The uploader and each
downloader must be a current member of the group. Dropping group membership
removes access, including for previously uploaded files.

### Authenticate

Send `POST /auth/clientLogin?f=json` with `Content-Type: application/json`
and a body with the personal ICQ account credentials.

```json
{"username":"100001","password":"ACCOUNT_PASSWORD"}
```

On success take `response.data.token.a` from the JSON body. Send it as
`Authorization: Bearer TOKEN` on all attachment endpoints. No developer
API key or WebAPI session ID is required for these endpoints. Keep the token
out of URLs and logs. A token expires after 24 hours. On HTTP 401 obtain a
new token and retry. A group UIN cannot sign in to this API.

### Upload

Generate and persist a UUID for the upload, preferably UUIDv4 in its
canonical lowercase form. Upload the raw bytes to:

```http
PUT /icq/groups/123456789/files/a8dccb67-3ca4-46bb-9cc3-aec53c5c6e09
Authorization: Bearer TOKEN
Content-Type: application/octet-stream
Content-Disposition: attachment; filename="notes.txt"

<raw bytes>
```

Send the name in `filename` or RFC 5987 `filename*`, for example
`attachment; filename*=UTF-8''%D0%BE%D1%82%D1%87%D1%91%D1%82.pdf`.
Use a file name with no path separators or control characters and a UTF-8
length of at most 255 bytes. Multipart encoding is unnecessary.
Provide `Content-Length` when the selected Android content provider
supplies the size. The server enforces the limit for streamed bodies too.

HTTP **201** returns a newly stored attachment. HTTP **200** returns the
same attachment when a retry repeats its UUID, name, bytes, group and sender.
Reuse the UUID on connection loss or retry. A different file with the same
UUID returns **409**.

Example response, also used for items in the listing:

```json
{
  "id": "a8dccb67-3ca4-46bb-9cc3-aec53c5c6e09",
  "sender": "100001",
  "name": "notes.txt",
  "size": 518,
  "createdAt": 1766102400,
  "expiresAt": 1766707200,
  "sequence": 42
}
```

Times are Unix seconds. The group is supplied by the request path.
Use the upload response to insert the attachment into the sender's history.

### Receive and reconcile

After saving the file, the server attempts to deliver an ordinary text
message from the group UIN to its members, including the uploader.

```text
SYS:FILE:100001:a8dccb67-3ca4-46bb-9cc3-aec53c5c6e09
```

Treat this as a system event only when its OSCAR sender is the known group
UIN. The fields after `SYS:FILE:` are the uploader UIN and the UUID.
The notification contains no file bytes or credentials. Existing clients
such as QIP 2005 can display it as text. Android can turn it into an
attachment card after obtaining metadata through the listing.

List attachments using:

```http
GET /icq/groups/123456789/files?after=0
Authorization: Bearer TOKEN
```

The response is `{"files":[...],"cursor":42,"hasMore":false}`. Each page
has at most 100 records in ascending sequence order. Start at zero and pass
the returned cursor as `after` while `hasMore` is true. Cache the cursor per
WebAPI server, account and group after saving the results locally.
Synchronize on reconnect, on opening the conversation, and on receiving a
file notification. Merge uploads, notices and listed files by group UIN
and attachment UUID. A notice may be buffered, delivered twice, or missed,
so advance the cursor from list responses only. An expired file may have
a notice but no listing entry.

### Download

```http
GET /icq/groups/123456789/files/a8dccb67-3ca4-46bb-9cc3-aec53c5c6e09
Authorization: Bearer TOKEN
```

The server returns the bytes as `application/octet-stream` and supplies
the file name in `Content-Disposition`. Requests with `Range` can resume
downloads with HTTP 206. Cache a local copy only as the signed-in user
requests, and use Android's storage APIs to write it to a user-selected
location. A downloaded copy remains on the device after server expiry.

| HTTP status | Client action |
|---|---|
| 400 | Validate the UUID, filename, cursor or upload body |
| 401 | Renew the WebAPI login token |
| 404 | Reload the group or mark the attachment unavailable |
| 409 | Check for UUID reuse and reserve a new UUID for a different file |
| 413 | Reject a file over 16 MiB |
| 503 | Retry with backoff and respect `Retry-After` |
| 507 | Report that the group or server storage quota is exhausted |

Group files use a separate path from direct OSCAR file transfer and
from the direct-message recall extension.

<a id="oscar-group-password"></a>

## Защищённые паролем сообщения в группах

Jimm Messenger может запрашивать пароль для отдельного сообщения или хранить пароль группы в зашифрованном виде с ключом Android Keystore. Пароль привязан к профилю и UIN группы. При ошибке расшифровки сохранённым паролем клиент предлагает ввести пароль для конкретного сообщения. Для Argon2id используется Bouncy Castle, для AES-GCM — Android Cipher. [GroupProtectedText.java](../app/src/main/java/org/jimm/android/net/GroupProtectedText.java)

The client encrypts a message before sending it. The group bot checks
membership and relays the encrypted envelope through the existing OSCAR
chat and offline queue. The client obtains the password separately from
the message and decrypts locally.

### Availability and transport

The server offers this feature with account authentication enabled
(`DISABLE_AUTH=false`). Send `%HELP` to the group UIN. Support is indicated
by the `%PROTECTED:1:PAYLOAD` line in its response.

Send a regular OSCAR ICBM text message to the group UIN, using SNAC
`0x0004/0x0006` on channel 1, with this text:

```text
%PROTECTED:1:<payload>
```

The bot broadcasts the following text in a normal incoming channel 1 ICBM
(`0x0004/0x0007`), including a copy to the sender:

```text
SYS:PROTECTED:1:<sender-uin>:<payload>
```

The bot fills in `sender-uin` from the account that submitted the
message. Parse this prefix only when the incoming OSCAR sender is the
known group UIN. Store the ciphertext even when the recipient has not
entered the password. BOS ICBM offline retrieval (`0x0004/0x0010`)
returns the same protected text envelope. Deduplicate echoes or retries by group UIN,
sender UIN and payload. The ICBM ACK confirms that the bot handled the
request, and `SYS:ERROR` can report a rejected command or a delivery
failure. The returned group echo confirms that the bot accepted the
message for broadcast. It does not confirm delivery to every member.

### Version 1 payload

Use **Argon2id** as the password-based key derivation function and
**AES-256-GCM** for authenticated encryption. Use an established
Argon2 library and Android's `javax.crypto.Cipher` with
`AES/GCM/NoPadding`. [RFC 9106](https://www.rfc-editor.org/rfc/rfc9106.html#section-4) · [Android cryptography guide](https://developer.android.com/privacy-and-security/cryptography)

1. Encode the password as UTF-8 exactly as entered. Preserve whitespace
   and case, and apply no Unicode normalization.
2. Generate a fresh **16-byte salt** and a fresh **12-byte GCM nonce**
   for every encryption using `SecureRandom`.
3. Derive a **32-byte key** using Argon2id version `0x13`,
   memory **65,536 KiB**, **3** iterations, and parallelism **4**.
   Use the salt from step 2 and empty optional secret and associated data
   for the KDF. The AES-GCM associated data below is separate.
4. Initialize AES-GCM with the derived key, the nonce, and a
   **128-bit authentication tag**, using `GCMParameterSpec(128, nonce)`.
   Call `updateAAD` with the ASCII bytes of the following string.
   Substitute both UINs in decimal with no leading zeroes or whitespace.

   ```text
   OSCAR-GROUP-PROTECTED:1:<group-uin>:<sender-uin>
   ```

5. Pass the UTF-8 message to `doFinal`. Its input must be **1 to 2,048
   bytes**. Android appends the 16-byte GCM tag to the ciphertext.
6. Concatenate `salt || nonce || ciphertext || tag`. Encode that byte
   array as canonical URL-safe Base64 with no padding or line breaks
   (`URL_SAFE | NO_PADDING | NO_WRAP`). The result is `<payload>`.

On receipt, verify version 1 and canonical Base64 before deriving a key.
Accept decoded envelopes between 45 and 2,092 bytes. The salt is bytes
0–15, the nonce is bytes 16–27, and the rest is ciphertext and tag.
Build the AAD from the actual group UIN and the sender UIN in the bot's
notice. Pass the ciphertext with its tag to `doFinal` in decrypt mode.
Show text only after GCM verifies the tag and the decrypted bytes decode
as UTF-8. On failure, keep the message locked and allow a password retry.

Run the KDF off the Android UI thread with bounded concurrency. Keep
the password and plaintext out of network logs and diagnostics. If the
client offers to remember the password, store it using local storage
protected by Android Keystore. Never retry a failed protected send as a
plain `%MESSAGE` without the user explicitly choosing that action.

### Interoperability test vector

The following salt and nonce are fixed for the test only. Generate fresh
values for real messages.

| Field | Value |
|---|---|
| Group UIN | `123456789` |
| Sender UIN | `100001` |
| Password | `example password for test vectors only` |
| Plaintext | `Hello, group!` |
| Salt, hex | `000102030405060708090a0b0c0d0e0f` |
| Nonce, hex | `101112131415161718191a1b` |
| Argon2id key, hex | `af16ba49ba1447e70d46e9956df6c46123fc13ad872e82fce2b4f291e0787335` |

Expected outgoing text:

```text
%PROTECTED:1:AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaG4kKxMY267e51mSy42P_19R7JH5e0ZoEvRf8gcDn
```

Expected group echo for the same envelope:

```text
SYS:PROTECTED:1:100001:AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaG4kKxMY267e51mSy42P_19R7JH5e0ZoEvRf8gcDn
```

### Password sharing

Agree on a strong password outside the group chat. Group membership
controls who receives new messages, and the password controls who can
decrypt a copy. Anyone who already has the password and a saved envelope
can decrypt that copy even after leaving the group. When membership
changes, use a fresh password for future messages if former members
should lose access to future ciphertext.

The server sees the group UIN, sender UIN, message size and timing.
The password protects message content. This extension covers group text
messages. Group attachments retain their separate WebAPI behavior.

<a id="oscar-group-recall"></a>

## Отзыв сообщений в группах OSCAR

Jimm Messenger сначала запрашивает версию 2. Если сервер не подтверждает её, клиент пробует версию 1 для личных сообщений. Курсоры двух версий хранятся отдельно. [MessageRecall.java](../app/src/main/java/org/jimm/android/net/MessageRecall.java)

Group messages arrive as OSCAR channel 1 ICBMs from the group UIN. An author
can withdraw their own text or password-protected message with one request.
The server looks up the original audience and sends each recipient an event
with the ID of their copy. It also removes copies still waiting for offline
delivery. Group commands, system notices, and file attachments have no recall ID.

### Packet format

These are SNACs in foodgroup `0x0004` (ICBM). All multibyte integers use
big-endian byte order. The table shows the body after the standard SNAC header.
UIN fields in events are ASCII, each prefixed by its byte count as a `uint8`.

| Subtype | Direction | Body |
| --- | --- | --- |
| `0xF100` | Client → server | `version:uint16`, send 2 after BOS sign-on completes |
| `0xF101` | Server → client | `version:uint16, status:uint16` |
| `0xF102` | Client → server | `messageID:uint64` from the sender's acceptance |
| `0xF103` | Server → client | `messageID:uint64, status:uint16` |
| `0xF104` | Client → server | `afterCursor:uint64`, exclusive |
| `0xF105` | Server → client | `cursor:uint64, hasMore:uint8, status:uint16` |
| `0xF106` | Server → client | `cookie:uint64, messageID:uint64, queued:uint8` |
| `0xF107` | Server → client | `cursor:uint64, messageID:uint64, sender:UIN, recipient:UIN` |

Status values are 0 for success, 1 for unavailable, 2 for invalid request,
3 for a message that cannot be recalled by this account, and 4 for a server
error. Version 1 remains available for direct channel 1 recall. Enable version
2 on every BOS connection to use both direct and group recall. Only show group
recall controls after successful version 2 negotiation.

### Sending and receiving

1. Send a normal channel 1 `0x0006` ICBM to the group UIN, using a fresh
   cookie. Example text: `%MESSAGE:Meeting at 19:00`. Password-protected
   messages use the same flow with `%PROTECTED:1:<payload>`.
2. Match `0xF106` to the outgoing message using the SNAC request ID and cookie.
   Store its ID in local history and enable **Recall**. For a group send,
   `queued` is 0. Acceptance identifies the broadcast and does not confirm
   delivery to every member.
3. Read TLV `0xF100` of length 8 from the outer TLV list of incoming
   `0x0007` channel 1 ICBMs. The value is this account's copy ID. Android
   can store it in a Kotlin `Long`. The ID is opaque. Avoid truncating it
   to 32 bits or storing it as a floating-point number.
4. The author's group echo has the same ID as `0xF106`. Use that ID to
   deduplicate the echo and the local outgoing row. Other participants get
   different copy IDs and should use those IDs only to match recall events.
   Display messages without the TLV as ordinary messages.
5. For offline messages request OSCAR ICBM offline retrieval (`0x0010`)
   after negotiating. Offline copies in `0x0007` carry the same TLV. The
   legacy ICQ offline metadata response does not carry recall IDs.

### Withdrawing and applying events

Send `0xF102` with the ID from the outgoing acceptance. For example, the
body for ID 42 is `00 00 00 00 00 00 00 2A`. Requesting recall again for
the same outgoing ID is safe. A recipient's copy ID cannot withdraw the
author's message. Group role grants no additional recall rights.

On a group `0xF107`, `sender` is the original author and `recipient` is
the group UIN. The ID is the viewer's copy ID, or the acceptance ID for the
author. For direct messages the two UIN fields identify the direct
participants. Match the event within the signed-in account and server by ID.
No message text, protected payload, or password is included.

Persist deletion markers keyed by account, server, and message ID. Apply
events idempotently and persist the marker even if the local message has yet
to arrive. The marker must prevent a later live delivery, offline retrieval,
or sender echo from restoring deleted text. On a successful `0xF103`, the
author can also apply the marker immediately for the ID in that reply.

On reconnect, after negotiating version 2, request `0xF104` from the last
completed cursor for this server, account, and protocol version. Start at
zero for a new version 2 cursor, even when migrating from version 1. Apply
all `0xF107` events in the page before persisting a successful `0xF105`
cursor. When `hasMore=1`, request another page from the returned cursor.
Live events have request ID `0x80000000`. Apply them immediately without
advancing the replay cursor, since an earlier event might still need replay.

Only original recipients receive the event. Joining later does not grant
access to old events. An original recipient can still replay an event after
leaving. Removing the group removes its server-side recall records. Clients
that never opted in still receive ordinary group text and cannot remove
already delivered copies automatically.
