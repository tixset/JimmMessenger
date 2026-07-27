# Гайд для контрибьютеров Jimm Android

Спасибо за интерес к проекту! Этот документ описывает как методы разработки, так и процесс внесения вклада.

## ✨ Типы вкладов

Мы приветствуем следующие типы вкладов:

1. **Bug fixes** - исправление найденных ошибок
2. **Feature requests** - новая функциональность
3. **Documentation** - улучшение документации
4. **Performance** - оптимизация кода
5. **Refactoring** - улучшение качества кода
6. **Локализация** - добавление поддержки новых языков
7. **Тестирование** - добавление и улучшение тестов

## 🎯 Процесс разработки

### 1. Подготовка к разработке

Убедитесь что у вас установлены:
- JDK 17+
- Android SDK API 24-35
- Git
- Android Studio или другой IDE

Локальная настройка:
```bash
# Клонируйте репозиторий
git clone https://github.com/tixset/JimmMessenger.git
cd jimm/android

# Создайте ветку для вашей функции
git checkout -b feature/my-feature
# или для исправления ошибки:
git checkout -b fix/issue-description

# Установите зависимости
./gradlew build
```

### 2. Соглашения по кодированию

#### Именование

**Java классы:**
- PascalCase: `MainActivity.java`, `ContactListActivity.java`
- Содержательные имена: `UserSearchDialog` вместо `SearchDialog`

**Методы:**
- camelCase: `getUserContacts()`, `isOnline()`
- Глаголы для действий: `connect()`, `search()`, `update()`
- Булевы методы начинаются с `is/has`: `isConnected()`, `hasHistory()`

**Переменные:**
- camelCase: `contactList`, `messageCount`
- Константы: ALL_CAPS: `CACHE_SIZE`, `MAX_RETRY_COUNT`
- Приватные поля с `m` префиксом (опционально): `mContext`, `mAdapter`

**XML ресурсы:**
- snake_case: `ic_menu_disconnect.xml`, `activity_main.xml`
- Префиксы:
  - `ic_` для иконок: `ic_menu_about.xml`, `ic_status_online.xml`
  - `activity_` для layouts: `activity_main.xml`, `activity_chat.xml`
  - `dialog_` для диалогов: `dialog_add_contact.xml`

#### Стиль кода

```java
// ✓ Правильно: явные типы, понятные имена
private static final int INITIAL_CAPACITY = 16;
private List<Contact> contacts = new ArrayList<>();

public void addContact(Contact contact) {
    if (contact != null) {
        contacts.add(contact);
        notifyListeners();
    }
}

// ✗ Неправильно: неясные имена, неполная обработка ошибок
private static final int IC = 16;
void addC(Contact c) {
    contacts.add(c);
}
```

**Форматирование:**
- Используйте 4 пробела для отступа (не табуляция)
- Максимальная длина строки 100 символов
- Один пробел после ключевых слов (if, for, while)
- Фигурные скобки в Egyptian style (K&R):
  ```java
  if (condition) {
      // code
  } else {
      // code
  }
  ```

**JavaDoc комментарии:**
```java
/**
 * Поиск контакта по UIN.
 * 
 * @param uin уникальный идентификатор контакта
 * @return контакт с указанным UIN или null если не найден
 * @throws IllegalArgumentException если UIN <= 0
 */
public Contact findContactByUin(long uin) {
    if (uin <= 0) {
        throw new IllegalArgumentException("UIN должен быть > 0");
    }
    // ...
}
```

#### Обработка ошибок

```java
// ✓ Хороший пример
try {
    socket.connect();
} catch (SocketTimeoutException e) {
    logger.warn("Connection timeout, retrying...", e);
    retry();
} catch (IOException e) {
    logger.error("Failed to connect", e);
    notifyError("Connection failed: " + e.getMessage());
}

// ✗ Плохой пример
try {
    socket.connect();
} catch (Exception e) {
    e.printStackTrace();  // Никогда так не делайте!
}
```

### 3. Процесс коммитирования

#### Сообщения коммитов

Используйте conventional commits:
```
<type>(<scope>): <subject>

<body>

<footer>
```

**Типы:**
- `feat` - новая функция
- `fix` - исправление ошибки
- `docs` - документация
- `refactor` - рефакторинг кода
- `perf` - улучшение производительности
- `test` - добавление тестов
- `chore` - прочие изменения (build, deps, etc)

**Примеры:**
```bash
# Новая функция
git commit -m "feat(search): add context menu for search results" \
  -m "- Long-press on search result shows context menu
- Menu contains 'Add contact' and 'User info' options
- Fetches full user details on demand"

# Исправление ошибки
git commit -m "fix(ui): restore Close button responsiveness on error"

# Рефакторинг
git commit -m "refactor(gateway): simplify xstatus mapping logic"

# Документация
git commit -m "docs: update architecture documentation"
```

**Правила:**
- Используйте повелительное наклонение ("add" не "added")
- Не капитализируйте первый символ в теме
- Не используйте точку в конце темы
- Ограничьте тему 50 символами
- Тело оборачивайте в 72 символа
- Объясняйте ЧТО и ПОЧЕМУ, не КАК

### 4. Pull Request процесс

#### Подготовка PR

```bash
# 1. Убедитесь что ваша ветка обновлена
git fetch origin
git rebase origin/master

# 2. Соберите и протестируйте локально
./gradlew clean build

# 3. Установите на устройство/эмулятор
./gradlew installDebug

# 4. Создайте свежий коммит
git add .
git commit -m "your commit message"

# 5. Отправьте в удаленный репозиторий
git push origin feature/my-feature
```

#### Описание PR

Создавайте PR с детальным описанием:

```markdown
## Описание
Краткое описание того, что делает этот PR.

## Связанные проблемы
Исправляет #123, связано с #456

## Тип изменений
- [x] Bug fix
- [ ] New feature
- [ ] Documentation
- [ ] Performance improvement

## Изменения
- Добавлена функция X
- Исправлена ошибка Y
- Обновлена документация Z

## Тестирование
Описание как вы тестировали изменения:
- [ ] Собрал locально
- [ ] Установил на устройство Samsung A56
- [ ] Протестировал сценарию X
- [ ] Проверил обратную совместимость

## Скришоты (если применимо)
[Перед и после]

## Чек-лист
- [ ] Мой код следует стилю проекта
- [ ] Я обновил документацию если нужно
- [ ] Я добавил тесты для новой функции
- [ ] Все тесты проходят
- [ ] Я проверил что нет регрессий
```

### 5. Ревью кода

Мы ищем следующее при ревью:

#### Функциональность
- [ ] Код выполняет заявленную функцию
- [ ] Нет логических ошибок
- [ ] Граничные случаи обработаны
- [ ] Обратная совместимость сохранена

#### Качество кода
- [ ] Переиспользован существующий код
- [ ] Нет дублирования
- [ ] Переменные имеют понятные имена
- [ ] Функции имеют одну ответственность
- [ ] Сложность нормальная (McCabe < 10)

#### Безопасность
- [ ] Нет утечек памяти
- [ ] Нет null pointer exceptions
- [ ] Правильная обработка исключений
- [ ] Пароли не логируются/сохраняются

#### Производительность
- [ ] Нет явных оптимизаций требуемых
- [ ] Сетевые операции асинхронные
- [ ] UI обновления в главном потоке

#### Документация
- [ ] Комментарии для ясности
- [ ] JavaDoc для публичных API
- [ ] README обновлен если нужно

## 🐛 Отчет об ошибках

### Шаблон Issue

```markdown
## Описание ошибки
Четкое описание что происходит.

## Шаги для воспроизведения
1. Откройте приложение
2. Нажмите на "Search"
3. Введите "тест"
4. [и т.д.]

## Полученный результат
Что происходит неправильно.

## Ожидаемый результат
Что должно происходить.

## Лог ошибки
```
[Вставьте logcat вывод]
```

## Окружение
- Устройство: Samsung A56
- ОС Android: 15
- Версия приложения: 0.1.0
- Версия Java: 17

## Снимки экрана
[Если применимо]

## Дополнительный контекст
[Любая другая информация]
```

## 📚 Направления разработки

### Приоритетные задачи

1. **Асинхронный поиск** - поиск контактов блокирует UI
2. **Улучшение производительности** - оптимизация кэширования иконок
3. **Новые языки** - локализация на украинский, немецкий
4. **Шифрование** - добавить поддержку TLS
5. **Файловые передачи** - реализовать Direct Transfer

### Известные проблемы

- Git push fails с "Connection reset" (видимо проблема инфраструктуры)
- Поиск контактов может быть медленным на больших списках
- Некоторые старые BOS серверы требуют специальной обработки

## 🔄 Жизненный цикл PR

```
1. Создайте PR с описанием
   ↓
2. Автоматические проверки (сборка, тесты)
   ↓
3. Ревью от мейнтейнеров
   ↓
4. Запросы на изменения (если нужны)
   ↓
5. Исправления и пуш изменений
   ↓
6. Финальное одобрение
   ↓
7. Merge в master
```

## 🚀 Выпуск новой версии

Только для мейнтейнеров:

```bash
# 1. Создайте release ветку
git checkout -b release/v0.2.0

# 2. Обновите версию в build.gradle
android {
    ...
    defaultConfig {
        ...
        versionCode 2
        versionName "0.2.0"
    }
}

# 3. Обновите CHANGELOG.md

# 4. Создайте коммит
git commit -m "chore: release v0.2.0"

# 5. Создайте tag
git tag -a v0.2.0 -m "Release version 0.2.0"

# 6. Упушите
git push origin release/v0.2.0
git push origin v0.2.0
```

## 📖 Дополнительные ресурсы

- [Git workflow](https://www.atlassian.com/git/tutorials/comparing-workflows/gitflow-workflow)
- [Conventional Commits](https://www.conventionalcommits.org/)
- [Google Java Style Guide](https://google.github.io/styleguide/javaguide.html)
- [Android Architecture Components](https://developer.android.com/topic/architecture)

## ❓ Вопросы?

- Посмотрите существующие issues и PRs
- Прочитайте документацию (README, ARCHITECTURE, BUILD)
- Создайте новый issue с вопросом

Спасибо за помощь в развитии Jimm Android! 🎉
