# Deal Connect для Android

Kotlin и Compose, ядро Xray. Android 6 и новее, процессоры arm64-v8a и armeabi-v7a.

## Собрать

Нужны JDK 17, Android SDK 37 и Gradle 9.9.

```bash
scripts/fetch-core.sh
gradle :app:assembleRelease
```

Первая команда скачает официальное ядро и сверит его. Без ключа подписи APK получится неподписанным: телефон такой не поставит. Чтобы попробовать свою сборку, возьмите `gradle :app:assembleDebug`.

Свой ключ подписи кладут рядом с проектом, в `../deal-android-signing/keystore.properties` (`file`, `alias`, `password`). Тогда `scripts/release.sh` прогонит тесты и соберёт готовый APK в `out/`.

## Проверить

```bash
gradle :app:testDebugUnitTest
gradle :app:connectedDebugAndroidTest
```

Первая проверяет разбор подписки и настройки ядра. Вторая отдаёт эти настройки самому ядру на устройстве, соединений не открывает.

Отладочная сборка умеет показывать экраны без подписки, с придуманными данными:

```bash
adb shell am start -n com.dealands.connect/.MainActivity --es sample active --es state on --es page Servers --es theme Dark
```

## Где что лежит

| Папка | Что внутри |
|---|---|
| `app/src/main/java/.../model` | Подписка, разбор ссылок, пинг, хранение, настройки |
| `app/src/main/java/.../vpn` | Служба VPN и настройки ядра |
| `app/src/main/java/.../ui` | Экраны |
| `app/src/main/assets/geo` | Списки адресов для маршрутизации |
| `scripts` | Ядро, флаги, списки адресов, выпуск |
