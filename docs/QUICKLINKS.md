# 🔗 Быстрые ссылки

Полезные ссылки и команды для работы с проектом Jimm Android.

## 📚 Документация

### Основное
- **[README.md](README.md)** — Обзор проекта
- **[INDEX.md](INDEX.md)** — Индекс всей документации
- **[ARCHITECTURE.md](ARCHITECTURE.md)** — Архитектура приложения
- **[BUILD.md](BUILD.md)** — Гайд по сборке
- **[CONTRIBUTING.md](CONTRIBUTING.md)** — Гайд для контрибьютеров
- **[CHANGELOG.md](CHANGELOG.md)** — История версий

## 🚀 Быстрые команды

### Сборка
```bash
# Чистая сборка
./gradlew clean build

# Debug APK
./gradlew assembleDebug

# Release APK 
./gradlew assembleRelease

# Установить и запустить
./gradlew installDebugRun
```

### Отладка
```bash
# Подключилить устройство
adb devices

# Логи приложения
adb logcat | grep "JIMM\|AppState\|IcqGateway"

# Удалит приложение
adb uninstall org.jimm.android

# Перезагрузить ADB
adb kill-server && adb start-server
```

### Git
```bash
# Новая ветка для функции
git checkout -b feature/my-feature

# Коммит
git commit -m "feat(module): description"

# Push
git push origin feature/my-feature

# Создать PR (на GitHub/GitLab)
```

## 🛠️ Инструменты

### IDE
- [Android Studio](https://developer.android.com/studio) — основной IDE
- [VS Code](https://code.visualstudio.com/) + Android extensions
- [Intellij IDEA](https://www.jetbrains.com/idea/) Community Edition

### Утилиты
- **ADB** — Android Debug Bridge (входит в Android SDK)
- **Gradle** — Build system (встроен в проект)
- **Git** — Version control (требуется установить)
- **ImageMagick** — Конвертация иконок (опционально)

### Online сервисы
- [Git репозиторий](https://github.com/tixset/JimmMessenger) — Удаленный репозиторий
- [JDK Download](https://adoptium.net/) — Java Development Kit
- [Android SDK](https://developer.android.com/studio) — Android SDK

## 🔧 Конфигурация

### Переменные окружения
```bash
# Linux/macOS
export JAVA_HOME=/path/to/jdk17
export ANDROID_HOME=$HOME/Android/Sdk
export PATH=$PATH:$ANDROID_HOME/tools:$ANDROID_HOME/platform-tools

# Windows: используйте System Properties > Environment Variables
```

### Файлы конфигурации
- **local.properties** — Локальные пути (SDK, NDK, Java)
- **gradle.properties** — Gradle настройки
- **settings.gradle** — Конфигурация модулей
- **.gitignore** — Git исключения

## 🌍 Ресурсы

### Документация
- [Android Developers Guide](https://developer.android.com/guide)
- [Gradle Documentation](https://docs.gradle.org/)
- [Git Book](https://git-scm.com/book)
- [Oracle Java Docs](https://docs.oracle.com/javase/17/)

### Учебники
- [Android Architecture Components](https://developer.android.com/topic/architecture)
- [App Architecture](https://developer.android.com/jetpack/guide)
- [Testing Guide](https://developer.android.com/training/testing)

### Сообщество
- [Android Stack Overflow](https://stackoverflow.com/questions/tagged/android)
- [Google Developer Community](https://developers.google.com/community)
- [XDA Developers](https://www.xda-developers.com/) — ROM/модификация форум

## 📱 Устройства

### Поддерживаемые
- **Android 7.0+** (API 24+) — Минимум
- **Android 15** (API 35) — Цель
- Все ARM64 устройства
- Samsung Galaxy A56 — Тестировано ✅

### Эмуляторы
- **Android Emulator** — Встроен в Android Studio
- **Genymotion** — Альтернативный эмулятор
- **BlueStacks** — Для тестирования

## 🐛 Решение проблем

### Частые проблемы
| Проблема | Решение | Ссылка |
|----------|---------|--------|
| Gradle не находит Java | Установите JAVA_HOME | [BUILD.md](BUILD.md#-требования) |
| APK не устанавливается | Проверьте минимальную версию API | [BUILD.md](BUILD.md#-troubleshooting) |
| ADB не видит устройство | Включите USB Debug | [BUILD.md](BUILD.md#-troubleshooting) |
| Медленная сборка | Включите Gradle daemon | [BUILD.md](BUILD.md#-оптимизация-сборки) |

### Логирование
```bash
# Сохранить логи в файл
adb logcat > logcat.log

# Отфильтровать ошибки
adb logcat *:E

# Очистить логи
adb logcat -c

# Real-time grep
adb logcat | grep -E "ERROR|Exception|ConnectionReset"
```

## 👥 Контакты и поддержка

### Проект
- **Репозиторий**: https://github.com/tixset/JimmMessenger
- **Issues**: https://github.com/tixset/JimmMessenger/issues
- **Pull Requests**: https://github.com/tixset/JimmMessenger/pulls

### Помощь
- Прочитайте [CONTRIBUTING.md](CONTRIBUTING.md#-вопросы)
- Создайте [Issue](https://github.com/tixset/JimmMessenger/issues)
- Проверьте [Troubleshooting](BUILD.md#-troubleshooting)

## 📊 Полезные команды

### Информация о проекте
```bash
# Размер APK
du -h app/build/outputs/apk/debug/app-debug.apk

# Количество строк кода
find . -name "*.java" | xargs wc -l | tail -1

# Git статус
git status

# Последние коммиты
git log --oneline -10
```

### Performance анализ
```bash
# Время сборки
time ./gradlew build

# Зависимости проекта
./gradlew dependencies

# Размер дерева зависимостей
./gradlew app:dependencyReport
```

### Развертывание
```bash
# Скопировать APK со скриптом
adb pull app/build/outputs/apk/debug/app-debug.apk ~/jimm.apk

# Установить внешний APK
adb install ~/jimm.apk

# Запустить через файловый менеджер устройства
# Откройте файловый менеджер и коснитесь APK файла
```

## 💾 Резервная копия

### Исходный код
```bash
# Клонировать репозиторий
git clone https://github.com/tixset/JimmMessenger.git

# Создать локальный архив
tar czf jimm_backup.tar.gz android/

# Создать zip архив
zip -r jimm_backup.zip android/
```

## 🎯 Что дальше?

- [ ] Прочитайте [README.md](README.md)
- [ ] Установите требования из [BUILD.md](BUILD.md#-требования)
- [ ] Соберите проект `./gradlew build`
- [ ] Установите на устройство `./gradlew installDebug`
- [ ] Изучите [ARCHITECTURE.md](ARCHITECTURE.md)
- [ ] Сделайте первый коммит
- [ ] Создайте pull request!

---

**Последнее обновление**: 2026-06-09  
**Версия**: 0.1.0  
**Ссылка на репо**: https://github.com/tixset/JimmMessenger
