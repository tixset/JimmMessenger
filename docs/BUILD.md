# Гайд по сборке Jimm Android

## 🛠️ Требования

### Минимальные требования
- **Java Development Kit (JDK)**: версия 17 или выше
  ```bash
  java -version
  # openjdk version "17.0.x" или выше expected
  ```

- **Android SDK**: платформа API 35 для сборки. Минимальная версия устройства — API 24.
  - SDK Platform API 35
  - Android SDK Build-Tools
  - Android Emulator (опционально)

- **Git**: Для управления версиями
  ```bash
  git --version
  ```

### Установка JDK

#### Linux (Ubuntu/Debian)
```bash
sudo apt update
sudo apt install openjdk-17-jdk
```

#### Linux (Fedora/RHEL)
```bash
sudo dnf install java-17-openjdk-devel
```

#### macOS
```bash
brew install openjdk@17
```

#### Windows
Загрузите с https://adoptium.net/ или используйте chocolatey:
```bash
choco install temurin17
```

### Установка Android SDK

#### Через Android Studio (рекомендуется)
1. Загрузите https://developer.android.com/studio
2. Установите Android Studio
3. Откройте SDK Manager (Tools > SDK Manager)
4. Установите:
   - Android SDK Platform 35
   - Android SDK Build-Tools (последнюю версию)
   - Android Emulator (если нужен)

#### Через command-line tools
```bash
# Загрузите command-line tools с developer.android.com
# Распакуйте в ~/Android/cmdline-tools/

mkdir -p ~/Android/cmdline-tools/latest
cd ~/Android/cmdline-tools/latest

# Установите SDK
sdkmanager "platforms;android-35" "build-tools;34.0.0" "platform-tools"
```

### Переменные окружения

Убедитесь, что установлены переменные:

```bash
# Linux/macOS - добавьте в ~/.bash_profile или ~/.zshrc
export JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64  # Linux
export JAVA_HOME=/usr/libexec/java_home -v 17        # macOS
export ANDROID_HOME=$HOME/Android/Sdk
export PATH=$JAVA_HOME/bin:$ANDROID_HOME/tools:$ANDROID_HOME/platform-tools:$PATH

# Windows - установите через System Properties > Environment Variables
JAVA_HOME=C:\Program Files\OpenJDK\jdk-17
ANDROID_HOME=C:\Users\YourUser\AppData\Local\Android\Sdk
```

Проверьте:
```bash
echo $JAVA_HOME
echo $ANDROID_HOME
adb --version
```

## 🏗️ Структура проекта

```
android/
├── app/                        # Основное Android приложение
│   ├── build.gradle           # Конфигурация сборки app
│   ├── src/
│   │   ├── main/
│   │   │   ├── java/          # Java исходный код
│   │   │   ├── res/           # Android ресурсы
│   │   │   └── AndroidManifest.xml
│   │   └── test/              # Unit тесты
│   └── proguard-rules.pro      # ProGuard конфигурация
│
├── legacy-core/               # Библиотека с J2ME логикой
│   ├── build.gradle
│   └── src/
│
├── gradle/                     # Gradle wrapper
├── build.gradle              # Root build конфигурация
├── settings.gradle           # Конфигурация модулей
├── gradle.properties         # Глобальные свойства
├── gradlew                   # Gradle wrapper (Linux/macOS)
├── gradlew.bat              # Gradle wrapper (Windows)
└── local.properties         # Локальные настройки (не коммитится)
```

## 📋 Конфигурация

### SDK и Gradle

Запускай команды из корня репозитория. Gradle Wrapper использует Gradle 8.7. Укажи путь к SDK через `ANDROID_HOME` или в локальном файле `local.properties`.

```properties
sdk.dir=/absolute/path/to/Android/Sdk
```

## Команды сборки

```bash
./gradlew :app:assembleDebug
./gradlew :legacy-core:test
./gradlew :app:assembleRelease
```

- Debug APK со стандартной отладочной подписью — `app/build/outputs/apk/debug/app-debug.apk`.
- Release APK без подписи — `app/build/outputs/apk/release/app-release-unsigned.apk`.
- Первый запуск Gradle загружает AndroidX, Room и остальные зависимости. Флаг `--offline` работает с заполненным локальным кэшем.

### Installation на устройство

#### Подключение устройства через ADB

```bash
# Включите USB Debug на устройстве:
# Settings > Developer options > USB Debugging = ON

# Например, для Samsung A56:
# Settings > About phone > Software information
# Нажмите "Build number" 7 раз
# Settings > Developer options > USB Debugging

# Подключите через USB кабель и проверьте:
adb devices
# Output:
# List of attached devices
# 12AB3XCD4EF5G6HI    device

# Если видите "unauthorized", подтвердите на устройстве
```

#### Установка Debug версии
```bash
./gradlew :app:installDebug
adb shell am start -n org.jimm.android/.MainActivity  # Запустить
```

#### Переустановка (если уже установлено)
```bash
# Обновление установленного debug APK с той же подписью
./gradlew :app:installDebug
```

При конфликте подписей используй ключ установленной сборки. Удаление приложения стирает локальные настройки и переписку.

#### Просмотр логов
```bash
# Все логи:
adb logcat

# Только логи приложения:
adb logcat --pid=$(adb shell ps | grep org.jimm.android | awk '{print $2}')

# Сохранить в файл:
adb logcat > jimm_log.txt

# Отфильтровать по тегу:
adb logcat | grep "JIMM\|AppState\|IcqGateway"

# Очистить логи:
adb logcat -c
```

### Запуск в эмуляторе

#### Создание и запуск Android Virtual Device (AVD)

```bash
# Список установленных образов
emulator -list-avds

# Создать новый AVD
avdmanager create avd -n "Pixel4" \
  --package "system-images;android-35;google_apis;x86_64" \
  --device "pixel_4"

# Запустить эмулятор
emulator -avd Pixel4 &

# Дождиться загрузки (2-3 минуты)
adb wait-for-device

# Проверить статус
adb devices
```

#### Установка на эмуляторе
```bash
# Убедитесь, что эмулятор запущен
adb devices  # должен быть виден

# Установите приложение
./gradlew installDebug

# Запустите
adb shell am start -n org.jimm.android/.MainActivity
```

## Подпись Release APK

Для обновления установленного релиза используй его существующий ключ и увеличь `versionCode` в `app/build.gradle`. Храни ключ и пароли вне репозитория. Пароль можно вводить по запросу `apksigner`.

```bash
./gradlew :app:assembleRelease

build_tools="$ANDROID_HOME/build-tools/34.0.0"
release_dir="app/build/outputs/apk/release"

"$build_tools/zipalign" -f -v 4 \
  "$release_dir/app-release-unsigned.apk" "$release_dir/app-release-aligned.apk"

"$build_tools/apksigner" sign --ks /path/to/release.jks --ks-key-alias jimm \
  --out "$release_dir/app-release.apk" "$release_dir/app-release-aligned.apk"

"$build_tools/apksigner" verify --verbose --print-certs "$release_dir/app-release.apk"
```

Для первого релиза создай ключ через Android Studio или `keytool` и сохрани резервную копию ключа в защищённом месте. Подпись debug APK предназначена для локальной разработки.

## Обновление схемы Room и выпуск версии

1. При изменении таблиц увеличь версию `HistoryDatabase` и зарегистрируй миграцию в `Room.databaseBuilder`. Сохраняй идентификаторы сообщений, область аккаунта и отметку первичного импорта.
2. Проверь обновление с предыдущей подписанной версии на копии данных. Обычная установка обновления с тем же ключом сохраняет базу приложения.
3. Обнови `versionCode` и `versionName`, собери release, выровняй и подпиши APK, проверь подпись и сохрани итоговый артефакт вместе с версией исходников.

## 🔨 Продвинутые техники

### Кастомные Gradle таски

#### Просмотр вариантов сборки
```bash
./gradlew tasks

# Вывод:
# Build tasks
# -----------
# assemble - Assemble all variants
# build - Assemble and test all variants
# bundleDebug - Assemble Debug bundles
# ...
```

#### Сборка с дополнительными опциями
```bash
# Параллельная сборка (быстрее)
./gradlew build --parallel

# С daemon (еще быстрее при повторных сборках)
./gradlew build --daemon

# Отключить daemon
./gradlew build --no-daemon

# С высокой детализацией
./gradlew build --info

# Максимальная детализация (debug)
./gradlew build --debug

# Определить на что уходит время
./gradlew build --profile
# Результат в: build/reports/profile/
```

### Отладка на устройстве

#### Android Studio Debugger
```bash
# В Android Studio:
# 1. Run > Debug 'app' (или Shift+F9)
# 2. Выберите устройство/эмулятор
# 3. Установите breakpoints в коде
# 4. Пошаговая отладка
```

#### Logcat в Android Studio
```bash
# Встроенный Logcat:
# View > Tool Windows > Logcat
```

#### Native debugging (если используется NDK)
```bash
./gradlew assembleDebug --with-debug

# Используйте Android Studio для отладки native кода
# Run > Debug 'app' > Debugger > Native Debug
```

### Оптимизация сборки

#### Включение Build Cache
```bash
# В ~/.gradle/gradle.properties добавьте:
org.gradle.caching=true

# Or в командной строке:
./gradlew build --build-cache
```

#### Увеличение Gradle памяти
```bash
# В gradle.properties:
org.gradle.jvmargs=-Xmx4096m -XX:MaxMetaspaceSize=1024m
```

#### Параллельная сборка модулей
```bash
# В gradle.properties:
org.gradle.parallel=true
org.gradle.workers.max=4  # Количество worker потоков
```

### Анализ выходного файла

#### Размер APK
```bash
# Используйте Android Studio Analyzer:
# Build > Analyze APK...

# Или через apkanalyzer:
apkanalyzer summary total-size app-debug.apk
apkanalyzer summary files total-size app-debug.apk
```

#### ProGuard/R8 отображение
```bash
# После release сборки:
# app/build/outputs/mapping/release/mapping.txt
# Используется для deobfuscation crash логов
```

## 🐛 Troubleshooting

### build

 не находит Java
```bash
# Решение 1: Установите JAVA_HOME
export JAVA_HOME=/path/to/java17
./gradlew clean build

# Решение 2: Используйте встроенный JDK из Android Studio
# В gradle.properties убедитесь что не установлены неправильные пути
```

### Ошибка "compileSdk not specified"
```bash
# Обновите app/build.gradle:
android {
    namespace 'org.jimm.android'
    compileSdk 35  # Убедитесь что установлена версия
}
```

### Out of Memory при сборке
```bash
# Увеличьте Gradle память в gradle.properties:
org.gradle.jvmargs=-Xmx4096m
```

### "SDK location not found"
```bash
# Создайте local.properties:
echo "sdk.dir=$ANDROID_HOME" > local.properties

# Или установите ANDROID_HOME:
export ANDROID_HOME=/path/to/sdk
```

### Конфликт зависимостей
```bash
# Повторно разрешить зависимости:
./gradlew :app:assembleDebug --refresh-dependencies
```

### APK не устанавливается на устройство
```bash
# Проверьте минимальную версию Android:
adb shell getprop ro.build.version.sdk

# Должна быть >= 24 (Android 7.0)

# Или попробуйте переустановку:
adb uninstall org.jimm.android
./gradlew installDebug
```

### Потеря соединения с устройством
```bash
# Перезагрузите ADB:
adb kill-server
adb start-server
adb devices

# Переподключите устройство через USB
# Подтвердите USB Debug на устройстве
```

## 📊 Статистика сборки

### Типичные времена сборки

- **Чистая сборка (clean build)**: 45-60 секунд
- **Инкрементальная сборка**: 5-15 секунд
- **Установка на устройство**: 3-10 секунд

На разных ПК время может различаться в зависимости от мощности и типа диска (HDD vs SSD).

## 📚 Ссылки

- [Official Android Gradle Plugin Documentation](https://developer.android.com/studio/write/add-kotlin)
- [Gradle User Manual](https://docs.gradle.org/current/userguide/userguide.html)
- [Android Build Configuration](https://developer.android.com/studio/build)
- [ADB Documentation](https://developer.android.com/studio/command-line/adb)
