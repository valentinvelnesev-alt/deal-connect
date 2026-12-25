<div align="center">

<img src="docs/images/banner-ru.webp" alt="Deal Connect — VPN для Android и Windows" width="100%">

Приложение для подписок [Deal VPN](https://dealands.com): одна ссылка, одна кнопка, весь код открыт.

[![Android](https://img.shields.io/badge/Android-1.2-1f5fff?style=flat-square&logo=android&logoColor=white)](https://github.com/valentinvelnesev-alt/deal-connect/releases/tag/android-v1.2)
[![Windows](https://img.shields.io/badge/Windows-0.2.0-1f5fff?style=flat-square)](https://github.com/valentinvelnesev-alt/deal-connect/releases/tag/windows-v0.2.0)
[![Сборка](https://img.shields.io/github/actions/workflow/status/valentinvelnesev-alt/deal-connect/build.yml?branch=main&style=flat-square&label=%D1%81%D0%B1%D0%BE%D1%80%D0%BA%D0%B0)](https://github.com/valentinvelnesev-alt/deal-connect/actions/workflows/build.yml)
[![Telegram](https://img.shields.io/badge/Telegram-%D0%BD%D0%BE%D0%B2%D0%BE%D1%81%D1%82%D0%B8-1f5fff?style=flat-square&logo=telegram&logoColor=white)](https://t.me/dealvpnews)

**Русский** · [English](README.en.md)

</div>

## Скачать

| Система | Файл | Что нужно |
|---|---|---|
| **Android** | [**Deal-Connect.apk**](https://github.com/valentinvelnesev-alt/deal-connect/releases/download/latest/Deal-Connect.apk) · 29 МБ | Android 6 и новее |
| **Windows** | [**DealConnect-setup.exe**](https://github.com/valentinvelnesev-alt/deal-connect/releases/download/latest/DealConnect-setup.exe) · 70 МБ | Windows 10 (1809 и новее) или 11, 64 бита, не ARM |

Эти ссылки всегда ведут на последнюю версию. Прошлые версии и описания лежат в [релизах](https://github.com/valentinvelnesev-alt/deal-connect/releases).

> [!IMPORTANT]
> Скачивайте Deal Connect только отсюда или с [dealands.com](https://dealands.com). Файл с другого сайта мог собрать кто угодно.

## Как подключиться

1. Возьмите ссылку подписки в [боте](https://t.me/dealvpnbot) или в [личном кабинете](https://lk.dealands.com).
2. Вставьте её в приложение. На телефоне можно навести камеру на QR-код.
3. Нажмите «Подключиться».

<details>
<summary><b>Установка на Android</b></summary>

Откройте скачанный файл. Телефон попросит разрешить установку из браузера или файлового менеджера: это обычный вопрос для приложений не из Google Play. Следующие версии приложение предложит само.

</details>

<details>
<summary><b>Установка на Windows: что за синее окно</b></summary>

У установщика нет платной цифровой подписи, поэтому Windows может показать окно «Система Windows защитила ваш компьютер» и написать «Неизвестный издатель». Нажмите «Подробнее», затем «Выполнить в любом случае».

Перед этим можно [сверить файл](#проверить-файл) с опубликованной контрольной суммой. Права администратора нужны один раз, при установке: они ставят службу, которая управляет VPN.

</details>

## Как выглядит

<img src="docs/images/android.webp" alt="Android: главный экран, серверы, подписка и статистика" width="100%">

<br>

<img src="docs/images/windows.webp" alt="Windows: главный экран и настройки" width="100%">

## Что умеет

| | Android | Windows |
|---|:---:|:---:|
| Весь трафик устройства через VPN | ✅ | ✅ |
| Автовыбор сервера и проверка пинга | ✅ | ✅ |
| Профиль «Россия без VPN»: Яндекс, ВКонтакте, банки и адреса .ru напрямую | ✅ | ✅ |
| Блокировка рекламных адресов | ✅ | ✅ |
| Свои профили маршрутизации | ✅ | ✅ |
| Срок подписки, трафик и список устройств | ✅ | ✅ |
| Статистика и скорость | ✅ | ✅ |
| Светлая и тёмная тема, русский и английский | ✅ | ✅ |
| VPN только для выбранных приложений | ✅ | — |
| Подписка по QR-коду | ✅ | — |
| Напоминание о конце подписки | ✅ | — |
| Запуск вместе с системой и значок у часов | — | ✅ |
| Запасной способ подключения, если первый не сработал | — | ✅ |

**Протоколы:** `VLESS` `Reality` `VMess` `Trojan` `Shadowsocks` `Hysteria2`

**Транспорты:** `TCP` `XHTTP` `WebSocket` `gRPC` `HTTPUpgrade`

## Почему этому можно верить

- **Код открыт.** В [`android`](android) и [`windows`](windows) лежит исходный код обоих приложений. Его можно прочитать и собрать самому.
- **Ядра официальные.** Скрипты берут их со страниц авторов и сверяют контрольные суммы: [Android](android/scripts/fetch-core.sh), [Windows](windows/scripts/fetch-core.sh).
- **Сборка на виду.** GitHub сам [прогоняет тесты и собирает оба приложения](https://github.com/valentinvelnesev-alt/deal-connect/actions/workflows/build.yml) из этого кода.
- **Нет рекламы и аналитики.** Приложения не подключают ни одной библиотеки для слежки или показа рекламы.

### Проверить файл

В каждом релизе есть `SHA256SUMS`. Посчитайте сумму скачанного файла и сравните:

```powershell
Get-FileHash .\DealConnect-setup.exe
```

```bash
sha256sum Deal-Connect.apk
```

Если строки совпали, файл именно тот, что опубликован здесь. Ещё его можно проверить любым антивирусом или на [virustotal.com](https://www.virustotal.com).

## Какие данные уходят в сеть

| Куда | Что | Зачем |
|---|---|---|
| Сервер подписок Deal VPN | Ссылка подписки, номер и модель устройства, версия системы | Получить серверы и посчитать устройства |
| `lk.dealands.com` | Ключ подписки и номер устройства | Показать и удалить устройства |
| `dealands.com` | Обычный запрос файла | Узнать о новой версии |
| `gstatic.com`, `cloudflare.com` | Пустой запрос | Проверить интернет и пинг |

Статистика и журнал остаются на устройстве. Адреса сайтов в журнал не пишутся, пока вы сами это не включите. Полный текст: [политика конфиденциальности](https://telegra.ph/Politika-konfidencialnosti-11-04-92).

<details>
<summary><b>Зачем приложению каждое разрешение Android</b></summary>

| Разрешение | Зачем |
|---|---|
| Интернет и состояние сети | Сам VPN |
| Работа в фоне | VPN не выключается, когда приложение свёрнуто |
| Уведомления | Состояние VPN, обрыв связи, конец подписки |
| Запуск после перезагрузки | Не потерять напоминание о конце подписки |
| Установка приложений | Обновление самого Deal Connect, только после вашего согласия |
| Камера | QR-код подписки |

</details>

## Собрать самому

- [Android](android/README.md): Kotlin и Compose, ядро Xray
- [Windows](windows/README.md): C# и Avalonia, ядра Xray и sing-box

## Сообщить о проблеме

Опишите её в [Issues](https://github.com/valentinvelnesev-alt/deal-connect/issues/new/choose) или напишите в [поддержку](https://t.me/dealsupbot). Ссылку подписки в Issues не публикуйте: по ней подключится кто угодно. Об уязвимостях пишите [сюда](SECURITY.md).

## Права

Название, логотип и космонавт принадлежат Deal VPN. Сторонние программы и их лицензии перечислены в [THIRD_PARTY.md](THIRD_PARTY.md). [Пользовательское соглашение](https://telegra.ph/Polzovatelskoe-soglashenie-11-04-48).
