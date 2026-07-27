# 📁 Структура проекта Jimm Android

Полное описание структуры каталогов и назначение файлов.

## 🏗️ Корневая структура

```
/root/workspace/jimm/android/
├── app/                          # ← Основное Android приложение
├── legacy-core/                  # ← Библиотека с наследованной логикой J2ME
├── gradle/                        # ← Gradle wrapper и конфигурация
├── scripts/                       # ← Служебные скрипты
│
├── build.gradle                   # ← Root build конфигурация Gradle
├── settings.gradle                # ← Конфигурация модулей проекта
├── gradle.properties              # ← Глобальные Gradle свойства
├── gradlew                        # ← Gradle wrapper (Linux/macOS)
├── gradlew.bat                    # ← Gradle wrapper (Windows)
├── .gitignore                     # ← Git исключения
├── local.properties               # ← Локальные пути (не коммитится)
│
├── README.md                      # ← Основная документация
├── ARCHITECTURE.md                # ← Документация архитектуры  
├── BUILD.md                       # ← Гайд по сборке
├── CONTRIBUTING.md                # ← Гайд для контрибьютеров
├── CHANGELOG.md                   # ← История версий
├── INDEX.md                       # ← Индекс документации
├── QUICKLINKS.md                  # ← Быстрые ссылки и команды
└── PROJECT_STRUCTURE.md           # ← Этот файл
```

## 📦 Модуль `app` — Android приложение

```
app/
├── build.gradle                   # Конфигурация сборки app модуля
├── proguard-rules.pro             # Правила ProGuard для обфускации
├── .gitignore                     # Локальные исключения Git
│
└── src/
    ├── main/
    │   ├── AndroidManifest.xml    # Манифест приложения
    │   │   • Декларация Activities
    │   │   • Permissions (интернет, etc)
    │   │   • Intent filters
    │   │
    │   ├── java/org/jimm/android/
    │   │   ├── MainActivity.java                    # Главное меню
    │   │   ├── LoadingActivity.java                # Экран авторизации
    │   │   ├── ContactListActivity.java            # Список контактов
    │   │   ├── ChatActivity.java                   # Экран чата
    │   │   ├── SearchActivity.java                 # Поиск контактов
    │   │   ├── SettingsActivity.java               # Настройки
    │   │   ├── EditInfoActivity.java               # Редактирование профиля
    │   │   │
    │   │   ├── AppState.java                       # Синглтон состояния приложения
    │   │   ├── JimmScreen.java                     # Базовый класс для экранов
    │   │   ├── JimmUI.java                         # Помощники UI
    │   │   │
    │   │   ├── net/
    │   │   │   ├── IcqGateway.java                 # ICQ сетевой слой (главный API)
    │   │   │   ├── IcqGatewayListener.java         # Интерфейс слушателя
    │   │   │   ├── SearchListener.java             # Слушатель поисковых результатов
    │   │   │   └── [другие сетевые компоненты]
    │   │   │
    │   │   ├── ui/
    │   │   │   ├── StatusSpriteProvider.java       # Менеджер иконок статусов
    │   │   │   ├── XStatusSpriteProvider.java      # Менеджер иконок Extended Status
    │   │   │   ├── MiconSpriteProvider.java        # Менеджер иконок меню
    │   │   │   ├── StatusTextListAdapter.java      # Адаптер для списка статусов
    │   │   │   ├── ContactListAdapter.java         # Адаптер контактов
    │   │   │   ├── SearchResultAdapter.java        # Адаптер результатов поиска
    │   │   │   └── [другие UI компоненты]
    │   │   │
    │   │   ├── model/
    │   │   │   ├── Contact.java                    # Модель контакта
    │   │   │   ├── ContactList.java                # Коллекция контактов
    │   │   │   ├── Message.java                    # Модель сообщения
    │   │   │   ├── User.java                       # Модель пользователя
    │   │   │   └── [другие модели данных]
    │   │   │
    │   │   ├── util/
    │   │   │   ├── Constants.java                  # Константы приложения
    │   │   │   ├── Logger.java                     # Логирование
    │   │   │   ├── PreferenceManager.java          # Управление настройками
    │   │   │   └── [другие утилиты]
    │   │   │
    │   │   └── [корневые компоненты]
    │   │
    │   ├── res/
    │   │   ├── drawable/                           # Векторные иконки (XML SVG)
    │   │   │   ├── ic_menu_disconnect.xml          # Иконка Disconnect
    │   │   │   ├── ic_menu_about.xml               # Иконка About
    │   │   │   ├── ic_menu_search.xml              # Иконка поиска
    │   │   │   ├── ic_status_online.xml            # Иконка онлайн статуса
    │   │   │   ├── ic_status_away.xml              # Иконка Away статуса
    │   │   │   └── [другие иконки]
    │   │   │
    │   │   ├── drawable-nodpi/                     # PNG иконки Extended Status
    │   │   │   ├── xstatus_1.png                   # None
    │   │   │   ├── xstatus_2.png                   # Angry
    │   │   │   ├── xstatus_3.png                   # Duck
    │   │   │   ├── ...
    │   │   │   └── xstatus_37.png                  # Diary
    │   │   │
    │   │   ├── drawable-hdpi/                      # Иконки большого размера
    │   │   ├── drawable-mdpi/                      # Иконки среднего размера
    │   │   ├── drawable-ldpi/                      # Иконки маленького размера
    │   │   │
    │   │   ├── layout/                             # XML разметки экранов
    │   │   │   ├── activity_main.xml               # Разметка главного меню
    │   │   │   ├── activity_loading.xml            # Разметка авторизации
    │   │   │   ├── activity_contact_list.xml       # Разметка списка контактов
    │   │   │   ├── activity_chat.xml               # Разметка чата
    │   │   │   ├── activity_search.xml             # Разметка поиска
    │   │   │   ├── list_item_contact.xml           # Элемент в списке контактов
    │   │   │   ├── dialog_add_contact.xml          # Диалог добавления контакта
    │   │   │   └── [другие разметки]
    │   │   │
    │   │   ├── values/                             # Ресурсы для всех локалей
    │   │   │   ├── strings.xml                     # Строки на английском (дефолт)
    │   │   │   ├── colors.xml                      # Цветовая схема
    │   │   │   ├── dimens.xml                      # Размеры
    │   │   │   ├── styles.xml                      # Стили и темы
    │   │   │   └── [другие ресурсы]
    │   │   │
    │   │   ├── values-ru/                          # Ресурсы для русского языка
    │   │   │   ├── strings.xml                     # Строки на русском
    │   │   │   └── [локализованные ресурсы]
    │   │   │
    │   │   ├── values-dark/                        # Темные тема ресурсы
    │   │   │
    │   │   ├── menu/                               # Меню приложения
    │   │   │   ├── main_menu.xml                   # Главное меню
    │   │   │   ├── context_menu.xml                # Контекстное меню
    │   │   │   └── [другие меню]
    │   │   │
    │   │   ├── anim/                               # Анимации
    │   │   │   ├── slide_in.xml                    # Анимация входа
    │   │   │   └── [другие анимации]
    │   │   │
    │   │   └── raw/                                # Сырые ресурсы
    │   │       ├── sounds/                         # Звуки уведомлений
    │   │       └── [другие сырые файлы]
    │   │
    │   └── assets/                                 # Статические ассеты
    │       ├── fonts/                              # Шрифты
    │       ├── config/                             # Конфигурационные файлы
    │       └── [другие ассеты]
    │
    ├── test/                                       # Unit тесты (JUnit, Mockito)
    │   └── java/org/jimm/android/
    │       ├── StatusSpriteProviderTest.java
    │       ├── IcqGatewayTest.java
    │       └── [другие тесты]
    │
    └── androidTest/                                # Instrumented тесты для устройства
        └── java/org/jimm/android/
            ├── NavigationTest.java
            ├── ChatActivityTest.java
            └── [другие тесты]
```

## 📚 Модуль `legacy-core` — Наследованная логика J2ME

```
legacy-core/
├── build.gradle                   # Конфигурация for library
├── .gitignore
│
└── src/
    └── main/
        ├── AndroidManifest.xml    # Манифест библиотеки
        │
        └── java/org/jimm/
            ├── legacy/
            │   ├── transport/
            │   │   ├── FlapSocketTransport.java    # FLAP протокол
            │   │   ├── SnacPacket.java             # SNAC пакеты
            │   │   └── [другие транспорт компоненты]
            │   │
            │   ├── comm/
            │   │   ├── Action.java                 # Базовый класс для действий
            │   │   ├── ActionListener.java         # Интерфейс слушателя
            │   │   ├── DirectConnectionAction.java # Прямое соединение
            │   │   ├── FileTransfer.java           # Трансфер файлов
            │   │   └── [другие компоненты]
            │   │
            │   ├── session/
            │   │   ├── AuthorizationAction.java    # Авторизация
            │   │   ├── MainSession.java            # Основная сессия
            │   │   └── [другие компоненты сессии]
            │   │
            │   ├── model/
            │   │   ├── Contact.java
            │   │   ├── Message.java
            │   │   └── [другие модели]
            │   │
            │   └── util/
            │       ├── ByteArray.java
            │       ├── Logger.java
            │       └── [другие утилиты]
            │
            └── android/ (если есть Android-специфичного кода)
                └── [Android адаптеры]
```

## 📋 Gradle конфигурация

```
gradle/
├── wrapper/
│   ├── gradle-wrapper.jar          # JAR файл wrapper
│   └── gradle-wrapper.properties    # Конфи wrapper (версия Gradle)
│
└── [другие файлы]
```

```
gradlew                             # Gradle wrapper скрипт (Linux/macOS)
gradlew.bat                         # Gradle wrapper скрипт (Windows)
```

## ⚙️ Конфигурационные файлы

```
build.gradle                        # Root конфигурация (applies plugins)
settings.gradle                     # Конфигурация модулей:
                                    # include(":app")
                                    # include(":legacy-core")

gradle.properties                   # Глобальные настройки:
                                    # org.gradle.jvmargs=-Xmx2048m
                                    # org.gradle.offline=false

local.properties                    # Локальные пути (НЕ коммитится):
                                    # sdk.dir=/path/to/sdk
                                    # ndk.dir=/path/to/ndk

.gitignore                          # Git исключения для проекта
.git/                               # Git репозиторий (скрыт)
.gradle/                            # Gradle cachе (скрыт)
build/                              # Выходные артефакты (скрыт)
```

## 📊 Выходные артефакты (генерируется при сборке)

```
build/
├── intermediates/                  # Промежуточные компилированные файлы
├── outputs/
│   └── apk/
│       ├── debug/
│       │   └── app-debug.apk       # Debug APK
│       │
│       └── release/
│           └── app-release.apk     # Release APK
│
└── reports/                        # Отчеты о сборке
    └── [тесты, анализ покрытия]
```

## 📚 Документация

```
README.md                           # Основная информация о проекте
ARCHITECTURE.md                     # Архитектура приложения
BUILD.md                           # Гайд по сборке
CONTRIBUTING.md                     # Гайд для контрибьютеров
CHANGELOG.md                        # История версий
INDEX.md                           # Индекс документации
QUICKLINKS.md                      # Быстрые ссылки и команды
PROJECT_STRUCTURE.md               # Этот файл
```

## 🔍 Соглашения именования

### Пакеты (Java packages)
```
org.jimm.android.*                  # Основной код Android
org.jimm.android.ui.*               # UI компоненты
org.jimm.android.net.*              # Сетевые компоненты
org.jimm.android.model.*            # Модели данных
org.jimm.android.util.*             # Утилиты

org.jimm.legacy.*                   # Наследованный код J2ME
org.jimm.legacy.transport.*         # Протокол
org.jimm.legacy.comm.*              # Коммуникации
```

### Файлы ресурсов
```
drawable/ic_*.xml                   # Иконки (@drawable/ic_menu_disconnect)
drawable-nodpi/xstatus_*.png        # Extended Status (@drawable/xstatus_1)
layout/activity_*.xml               # Activity разметки
layout/dialog_*.xml                 # Dialog разметки
layout/list_item_*.xml              # List item разметки
values/strings.xml                  # Строки дефолт (English)
values-ru/strings.xml               # Строки русские
menu/main_menu.xml                  # Меню
```

## 📈 Иерархия классов

```
Activity (Android)
├── JimmScreen (базовый класс приложения)
│   ├── LoadingActivity
│   ├── MainActivity
│   ├── ContactListActivity
│   ├── ChatActivity
│   └── SearchActivity
│
Adapter (Android)
├── StatusTextListAdapter
├── ContactListAdapter
└── SearchResultAdapter
│
IcqGateway (основной API)
├── FlapSocketTransport (FLAP)
├── SnacPacket (SNAC)
└── FromIcqSrvPacket (парсер)
│
StatusSpriteProvider / XStatusSpriteProvider
└── Bitmap кэш
```

## 🎯 Типичные путхи

| Что | Путь |
|-----|------|
| Исходный код | `app/src/main/java/org/jimm/android/` |
| Ресурсы | `app/src/main/res/` |
| Тесты | `app/src/test/java/` |
| Иконки | `app/src/main/res/drawable/` |
| Разметки | `app/src/main/res/layout/` |
| Строки | `app/src/main/res/values/` |
| Debug APK | `app/build/outputs/apk/debug/` |
| Release APK | `app/build/outputs/apk/release/` |

## 🔧 При добавлении нового功能

1. **Новая Activity**:
   ```
   app/src/main/java/org/jimm/android/MyActivity.java
   app/src/main/res/layout/activity_my.xml
   app/src/main/res/values/strings.xml (добавить строки)
   AndroidManifest.xml (добавить декларацию)
   ```

2. **Новая иконка**:
   ```
   app/src/main/res/drawable/ic_my_icon.xml (вектор)
   или
   app/src/main/res/drawable-nodpi/my_icon.png (растр)
   ```

3. **Новый адаптер/компонент**:
   ```
   app/src/main/java/org/jimm/android/ui/MyAdapter.java
   app/src/main/res/layout/list_item_my.xml (для adapter items)
   app/src/test/java/org/jimm/android/ui/MyAdapterTest.java (тест)
   ```

## 📦 Размеры и статистика

```
Примерные размеры:
- app/build/outputs/apk/debug/: ~50 MB
- app/ исходный код: ~1 MB
- legacy-core/ исходный код: ~2 MB
- Всего документации: ~96 KB
- Всего ресурсов: ~20 MB

Примерное количество:
- Java файлов: 50+
- XML разметок: 20+
- PNG иконок: 50+
- Строк кода: 5000+
```

---

**Последнее обновление**: 2026-06-09  
**Версия проекта**: 0.1.0  
**Используется для**: Jimm Android ICQ Client
