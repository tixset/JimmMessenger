# Архитектура Jimm Android

## 🏗️ Слои приложения

### 1. UI Layer (Layer Представления)
Отвечает за взаимодействие с пользователем.

**Главные компоненты:**
- `MainActivity.java` - главное меню, переключение функций
- `LoadingActivity.java` - экран авторизации и загрузки
- `ContactListActivity.java` - список контактов
- `ChatActivity.java` - экран чата с выбранным контактом
- `SearchActivity.java` - поиск пользователей
- `SettingsActivity.java` - настройки приложения

**Адаптеры и вспомогательные:**
- `StatusTextListAdapter.java` - рендеринг списка статусов
- `ContactListAdapter.java` - адаптер для списка контактов
- `ChatHistoryAdapter.java` - адаптер для истории сообщений

**Провайдеры иконок:**
- `StatusSpriteProvider.java` - стандартные иконки статусов (Online, Away, DND, FFC, NA, Invisible, Offline)
- `XStatusSpriteProvider.java` - иконки Extended Status (37 вариантов)
- `MiconSpriteProvider.java` - иконки меню

```
┌─────────────────────────────┐
│   User Interface (Activities,│
│   Dialogs, Fragments)       │
├─────────────────────────────┤
│  Adapters & Providers       │
│  (List, Sprite, Resource)   │
└──────────────┬──────────────┘
               │
               ▼
```

### 2. Application State Layer (Слой состояния)
Управление состоянием приложения и синхронизация данных между компонентами.

**Главные компоненты:**
- `AppState.java` - синглтон состояния приложения
  - Текущий пользователь (UIN, пароль, статус)
  - Список контактов и их статусы
  - История сообщений
  - Настройки приложения
  - Слушатели изменений состояния

**Модели данных:**
- `Contact.java` - информация о контакте (UIN, имя, группа, статус)
- `ContactList.java` - коллекция контактов
- `ContactListItem.java` - элемент в UI списка контактов
- `Message.java` - структура сообщения
- `SearchResult.java` - результат поиска контакта

```
┌────────────────────────┐
│   AppState (Singleton) │
├────────────────────────┤
│ • Contacts             │
│ • Current User         │
│ • Messages             │
│ • Settings             │
│ • Listeners            │
└──────────┬─────────────┘
           │
     ┌─────┴─────┐
     ▼           ▼
  Contact   ContactList
  (Model)    (Collection)
```

### 3. Network Layer (Сетевой слой)
Обработка ICQ протокола и сетевого взаимодействия.

**Главные компоненты:**
- `IcqGateway.java` - высокоуровневый API для ICQ операций
  - `connect()` - подключение и авторизация
  - `disconnect()` - отключение
  - `searchUsers(query)` - поиск контактов
  - `sendMessage(uin, text)` - отправка сообщения
  - Управление SNAC пакетами

**Управление сессией:**
- `AuthorizationAction.java` - авторизация через auth.icq.com
- `MainSession.java` - основная сессия на BOS сервере
- Обработчики различных типов пакетов

**Протоколы (в legacy-core):**
- `FlapSocketTransport.java` - FLAP протокол (framelayer)
  - Отправка и получение FLAP пакетов
  - Управление каналами (SIGNON, DATA, ERROR, CLOSE)
  
- `SnacPacket.java` - SNAC пакеты (Simple Network Atomic Communication)
  - Кодирование/декодирование семейства и подтипа
  - Обработка флагов и версии

- `FromIcqSrvPacket.java` - парсинг пакетов от сервера
  - Распознавание типов пакетов
  - Извлечение данных (списки контактов, статусы, сообщения)

```
┌──────────────────────────┐
│   IcqGateway (API)       │
├──────────────────────────┤
│ • connect/disconnect     │
│ • sendMessage            │
│ • searchUsers            │
│ • Handle SNAC packets    │
└──────────┬───────────────┘
           │
      ┌────┴────┐
      ▼         ▼
  AuthAction  MainSession
  (auth.icq)   (BOS server)
      │         │
      └────┬────┘
           ▼
    ┌──────────────────┐
    │ FLAP Transport   │
    │ SNAC Protocol    │
    └────────┬─────────┘
             ▼
      Network Socket
      (auth/BOS server)
```

### 4. Data Persistence Layer (Слой хранилища)
Сохранение данных локально.

**Компоненты:**
- `HistoryStorage.java` - хранилище истории сообщений (SQLite)
- `SharedPreferences` - хранение параметров приложения
- `File storage` - кэш и временные данные

## 🔄 Поток данных

### Подключение к серверу

```
LoadingActivity
    │
    ├─> showProgress("Connecting...")
    │
    ├─> AppState.connect(uin, password)
    │
    ├─> IcqGateway.connect()
    │
    ├─> AuthorizationAction
    │   ├─> connect to auth.icq.com:5190
    │   ├─> send credentials via FLAP/SNAC
    │   ├─> receive auth cookie
    │   └─> notify success/error
    │
    ├─> MainSession (if auth success)
    │   ├─> connect to BOS server:5190
    │   ├─> send auth cookie via FLAP
    │   ├─> SNAC handshake (service ready)
    │   ├─> request buddy list
    │   └─> start receiving status updates
    │
    └─> ContactListActivity (if success)
        or error dialog (if failed)
```

### Поиск контактов

```
SearchActivity
    │
    ├─> User enters query
    │
    ├─> onSearchButtonClick()
    │
    ├─> IcqGateway.searchUsers(query)
    │
    ├─> Send SNAC "Search User" request
    │
    ├─> Wait for server response
    │
    ├─> DisplayResults
    │   ├─ SearchResult[]
    │   ├─ Normalize status icons
    │   └─ Show in SearchResultAdapter
    │
    └─> User can:
        ├─> Tap result → Add to contacts
        ├─> Long-press → Show context menu
        │   ├─> "Add contact"
        │   └─> "User info"
        └─> View full user details
```

### Отправка сообщения

```
ChatActivity
    │
    ├─> User types message
    │
    ├─> onSendButtonClick()
    │
    ├─> IcqGateway.sendMessage(uin, text)
    │
    ├─> Send SNAC "New Message" packet
    │   ├─ Recipient UIN
    │   ├─ Message text
    │   ├─ Message ID
    │   └─ Flags
    │
    ├─> Store in local history
    │   └─> HistoryStorage.addMessage()
    │
    ├─> Update ChatHistoryAdapter
    │
    └─> Receive ACK from server
        └─> Update message delivery status
```

## 🔌 Обработка входящих пакетов

Все входящие SNAC пакеты обрабатываются в цикле приема `MainSession`:

```
FlapSocketTransport.getPacket()
    │
    ├─> Read FLAP header
    │
    ├─> Read FLAP payload
    │
    └─> Return to MainSession
        │
        ├─> Parse SNAC (Family, Subtype, RequestID, Flags)
        │
        ├─> Route по типу:
        │   ├─ Family 0x01 (General): Service negotiation
        │   ├─ Family 0x03 (Buddy): Buddy list & status updates
        │   ├─ Family 0x04 (Messages): Incoming messages
        │   ├─ Family 0x0F (User): User info responses
        │   └─ Family 0x15 (Chat): Chat room messages
        │
        └─> Handle packet
            ├─ Update AppState
            ├─ Notify listeners
            └─ Update UI
```

## 📊 Диаграмма классов (основные)

```
AppState (Singleton)
├── currentUser: User
├── contactList: ContactList
├── messageHistory: List<Message>
└── statusListeners: List<StatusListener>

Contact
├── uin: long
├── alias: String
├── firstName: String
├── lastName: String
├── email: String
├── group: ContactGroup
├── status: String (Online, Away, DND, etc.)
├── xStatus: String (Angry, Duck, etc.)
└── lastSeen: long

ContactList
├── contacts: List<Contact>
├── groups: List<ContactGroup>
└── getContact(uin): Contact

IcqGateway
├── authServer: String
├── bosServer: String
├── transport: FlapSocketTransport
├── connect(): void
├── searchUsers(query): SearchResult[]
└── sendMessage(uin, text): void

FlapSocketTransport
├── socket: Socket
├── sendPacket(SnacPacket): void
└── getPacket(): SnacPacket

SnacPacket
├── family: int
├── subtype: int
├── requestID: int
├── flags: int
└── data: byte[]
```

## 🎨 Жизненный цикл Activities

### LoadingActivity (Авторизация)
```
onCreate()
    │
    ├─> Initialize UI
    ├─> Show splash screen
    │
    ├─> startIcqConnection()
    │   └─> IcqGateway.connect()
    │
    onConnectionSuccess()
    │
    ├─> startActivity(ContactListActivity)
    └─> finish()

onConnectionError()
    │
    ├─> showError(message)
    ├─> Enable Close button
    │
    onCloseClick()
    └─> finish()
```

### ContactListActivity (Список контактов)
```
onCreate()
    ├─> Initialize ListView
    ├─> Load contacts from AppState
    └─> Register status listener

onResume()
    ├─> Refresh contact statuses
    └─> Sort contacts

onContactClick()
    ├─> startActivity(ChatActivity, uin)
    └─> Pass UIN to chat screen

onStatusChanged()
    ├─> Get updated Contact
    ├─> Notify adapter
    └─> Refresh ListView

onDestroy()
    └─> Unregister listener
```

## 🔐 Безопасность

### Хранение данных
- Пароль НЕ сохраняется в SharedPreferences (только запрашивается при каждом подключении)
- История сообщений хранится локально (не передается куда-либо)
- UIN сохраняется как последний использованный (без пароля)

### Сетевой протокол
- Используется TCPSocket на порт 5190 (стандартный ICQ порт)
- Протокол не шифруется (только обфускация SNAC данных)
- Авторизационные пакеты отправляются в открытом виде

## 🚀 Оптимизация

### Кэширование иконок
- `StatusSpriteProvider` и `XStatusSpriteProvider` кэшируют Bitmap объекты
- LRU кэш (с ограничением памяти) для часто используемых иконок
- Async загрузка для больших изображений

### Асинхронные операции
- Сетевые запросы выполняются в отдельном потоке (`MainThread` в legacy-core)
- UI обновления отправляются в главный поток через Handler
- Работа с файлами и SQLite выполняется асинхронно

### Управление памятью
- Оптимизация ListView через переиспользование view элементов
- Очистка слушателей при destroy компонентов
- Кэш размер ограничен максимальным доступным heap'ом

## 📦 Зависимости между модулями

```
app (Android Application)
│
├─ depends on: legacy-core
├─ depends on: androidx.appcompat:appcompat:1.7.0
├─ depends on: com.google.android.material:material:1.12.0
└─ depends on: androidx.preference:preference:1.2.1

legacy-core (Library)
└─ depends on: Android Framework
```

## 🔍 Точки расширения

### Добавление нового типа сообщения
1. Определить новый SNAC Family/Subtype
2. Добавить обработчик в `FromIcqSrvPacket`
3. Создать Message подкласс
4. Добавить UI для отображения

### Поддержка нового транспорта
1. Реализовать `Transport` интерфейс
2. Добавить `connect()`, `send()`, `receive()` методы
3. Обновить `IcqGateway` для использования нового транспорта

### Локализация
1. Добавить новый `res/values-xx/strings.xml` для языка
2. Обновить `AppState.loadLanguage(locale)`
3. Переиспользовать существующие TextResource ключи
