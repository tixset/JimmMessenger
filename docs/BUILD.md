# Сборка и выпуск Jimm Messenger

## Инструменты

- JDK 17. Gradle Wrapper использует Gradle 8.7, проект — Android Gradle Plugin 8.5.2.
- Установите Android SDK Platform 35, Platform Tools и Build Tools. Для установки и запуска нужен Android 7.0 (API 24) или новее.
- Укажите путь к SDK через `ANDROID_HOME` или локальный файл `local.properties` с `sdk.dir`. На Windows используйте `gradlew.bat`.

## Команды и артефакты

Из корня репозитория:

```bash
./gradlew :app:assembleDebug :app:assembleRelease
./gradlew :legacy-core:test
adb devices
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n org.jimm.android/.MainActivity
adb logcat -s Jimm
```

| Вариант | Файл |
|---|---|
| Debug | `app/build/outputs/apk/debug/app-debug.apk` |
| Release без подписи | `app/build/outputs/apk/release/app-release-unsigned.apk` |

Если Gradle не видит SDK, проверьте `ANDROID_HOME`, `sdk.dir` и установленные пакеты. Для установки обновления требуется та же подпись. Gradle может предупреждать, что AGP 8.5.2 проверялся с API до 34, хотя проект собирается с API 35.

## Подпись релиза

Используйте существующий ключ при выпуске обновления и увеличьте `versionCode` в [app/build.gradle](../app/build.gradle). Ключ и пароли храните вне репозитория. `apksigner` может запросить пароль интерактивно.

```bash
release_dir=app/build/outputs/apk/release
apksigner sign --ks /path/to/release.jks --ks-key-alias jimm \
  --out "$release_dir/app-release.apk" "$release_dir/app-release-unsigned.apk"
apksigner verify --verbose --print-certs "$release_dir/app-release.apk"
```

Здесь `apksigner` — утилита из установленного пакета Android Build Tools. Для первого релиза создайте ключ в Android Studio или через `keytool` и сохраните резервную копию.

## Jenkins

Создайте задание **Pipeline** с источником **Pipeline script from SCM**, укажите адрес репозитория и [Jenkinsfile](../Jenkinsfile). Агент с меткой `android` должен иметь JDK 17, Android SDK Platform 35, Build Tools, принятые лицензии SDK и `ANDROID_HOME`. После первого запуска Jenkins проверяет SCM примерно раз в пять минут и архивирует оба APK. Подпись релиза выполняется отдельно.

## Изменение схемы Room

Схема `chat-history.db` описана в [HistoryDatabase.java](../app/src/main/java/org/jimm/android/state/HistoryDatabase.java). При изменении схемы увеличьте версию, добавьте и зарегистрируйте миграцию. Проверьте обновление поверх существующей базы с историей и отдельными профилями.
