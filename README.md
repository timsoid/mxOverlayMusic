<p align="center">
  <img src="icon.png" width="128" alt="mxOverlayMusic icon" />
</p>

<h1 align="center">mxOverlayMusic</h1>

<p align="center">
  <a href="https://github.com/timsoid/mxOverlayMusic/releases"><img alt="Version" src="https://img.shields.io/badge/version-0.2-blue" /></a>
  <img alt="Platform" src="https://img.shields.io/badge/Android-7.0%2B-green" />
  <img alt="Kotlin" src="https://img.shields.io/badge/Kotlin-2.2.10-blueviolet" />
</p>

<p align="center">
  <a href="https://github.com/timsoid/mxOverlayMusic/releases/latest/download/mxOverlayMusic_0.2.apk"><img src="https://img.shields.io/badge/Download_APK-4CAF50?style=for-the-badge&logo=android&logoColor=white" alt="Download APK" /></a>
</p>

<p align="center">
  <a href="#english">🇬🇧 English</a> &nbsp;·&nbsp; <a href="#russian">🇷🇺 Русский</a>
</p>

---

<a id="english"></a>

## 🇬🇧 English

mxOverlayMusic is a convenient floating widget that shows the currently playing track
on top of any open app. A great choice for Android head units and in-car tablets: you
always see the song title and artist without minimizing your navigation or other apps.

### ✨ Features

- 🎵 **Music always in sight** — track info smoothly appears over maps and other windows.
- 🎨 **Customizable appearance** — pick a style, from compact minimalism to a card with
  playback buttons. Adjust text, cover and button sizes, and widget transparency.
- ⏱ **Smart auto-hide** — set a timer (e.g. 5 seconds) and the widget disappears on its
  own after the song changes. Widget in the way? Just tap it — it hides until the next
  track.
- 🖐 **Drag to move** — long-press and drag the widget anywhere on the screen.
- ❤️ **Music controls** — like, skip tracks and control playback right from the widget.
- 🚀 **Universal** — reads data directly from system notifications, so it works with
  almost any popular player: Yandex Music, VK Music, SberZvuk, Spotify and system
  players.

### 📱 Screenshots

<p align="center">
  <img src="screenshots/01.png" width="190" alt="Main screen" />
  <img src="screenshots/02.png" width="190" alt="Widget over other apps" />
  <img src="screenshots/03.png" width="190" alt="Appearance settings" />
  <img src="screenshots/04.png" width="190" alt="Diagnostics" />
</p>

### 📲 Installation

Download the latest APK from **[Releases](https://github.com/timsoid/mxOverlayMusic/releases)**
and install it. Requires **Android 7.0+**. Also available on
[RuStore](https://www.rustore.ru/catalog/app/ru.timsoid.mxoverlaymusic).

#### Car head unit (Android Head Unit)

On head units the built-in permission screens are often unavailable, so grant the
permissions via ADB.

1. Install the APK:

   ```
   adb install -r mxOverlayMusic_0.2.apk
   ```

2. Grant "display over other apps":

   ```
   adb shell appops set ru.timsoid.mxoverlaymusic SYSTEM_ALERT_WINDOW allow
   ```

3. Grant notification access:

   ```
   adb shell cmd notification allow_listener ru.timsoid.mxoverlaymusic/ru.timsoid.mxoverlaymusic.MusicService
   ```

If the notification-access toggle is disabled in app properties, open
"Allow restricted settings" (Android 13+).

### 🔧 Build

```bash
./gradlew assembleRelease
```

Requires a JDK (e.g. the one bundled with Android Studio). To sign the release build,
create `keystore.properties` (not committed) with the fields `storeFile`,
`storePassword`, `keyAlias`, `keyPassword`. Without it the APK is built unsigned.

### 🔏 Signature verification

```bash
apksigner verify --print-certs mxOverlayMusic_<version>.apk
```

Release certificate SHA-256:

```
606ecf1d7fcf1be09be2f9e85d82d68a4b8766cc6b582d413da478bbdabbcbec
```

### 🔒 Permissions

- **Notification access** — reading tracks and MediaSession.
- **Display over other apps** — showing the widget.
- **`POST_NOTIFICATIONS`** (Android 13+) — optional "Now listening" notification
  (off by default).

---

<a id="russian"></a>

## 🇷🇺 Русский

<p align="center">
  <img src="icon.png" width="128" alt="Иконка mxOverlayMusic" />
</p>

<h3 align="center">mxOverlayMusic</h3>

<p align="center">
  <a href="https://github.com/timsoid/mxOverlayMusic/releases"><img alt="Версия" src="https://img.shields.io/badge/version-0.2-blue" /></a>
  <img alt="Платформа" src="https://img.shields.io/badge/Android-7.0%2B-green" />
  <img alt="Kotlin" src="https://img.shields.io/badge/Kotlin-2.2.10-blueviolet" />
</p>

<p align="center">
  <a href="https://github.com/timsoid/mxOverlayMusic/releases/latest/download/mxOverlayMusic_0.2.apk"><img src="https://img.shields.io/badge/Скачать_APK-4CAF50?style=for-the-badge&logo=android&logoColor=white" alt="Скачать APK" /></a>
</p>

mxOverlayMusic — это удобный плавающий виджет, который показывает текущий
музыкальный трек поверх любых других открытых приложений.

Это хорошее решение для Android-магнитол и планшетов в автомобиле: теперь вы
всегда будете видеть название песни и исполнителя, не сворачивая навигатор или
другие важные программы.

### ✨ Возможности

- 🎵 **Музыка всегда на виду** — информация о треке плавно появляется поверх карт и
  других окон.
- 🎨 **Настройка внешнего вида** — выбирайте стиль виджета, от компактного
  минимализма до карточки с кнопками переключения треков. Настраивайте размер
  текста, обложки, кнопок и прозрачность виджета.
- ⏱ **Умное автоскрытие** — настройте таймер (например, 5 секунд), и виджет будет
  автоматически исчезать после переключения песни. Мешает виджет? Просто коснитесь
  его — он скроется до следующего трека.
- 🖐 **Перенос** — зажмите виджет и перетащите его в удобное место.
- ❤️ **Управление музыкой** — ставьте лайк, переключайте треки и управляйте
  воспроизведением прямо из виджета.
- 🚀 **Универсальность** — приложение считывает данные напрямую из системных
  уведомлений, поэтому работает практически со всеми популярными плеерами — Яндекс
  Музыка, VK Музыка, СберЗвук, Spotify и системные проигрыватели.

### 📱 Скриншоты

<p align="center">
  <img src="screenshots/01.png" width="190" alt="Главный экран" />
  <img src="screenshots/02.png" width="190" alt="Виджет поверх приложений" />
  <img src="screenshots/03.png" width="190" alt="Настройка внешнего вида" />
  <img src="screenshots/04.png" width="190" alt="Диагностика" />
</p>

### 📲 Установка

Скачайте свежий APK из раздела **[Releases](https://github.com/timsoid/mxOverlayMusic/releases)**
и установите. Требуется **Android 7.0+**. Также доступно в
[RuStore](https://www.rustore.ru/catalog/app/ru.timsoid.mxoverlaymusic).

#### Установка на автомобиль (Android Head Unit)

На магнитолах штатные экраны настройки разрешений часто недоступны, поэтому права
выдаются через ADB.

1. Установите APK:

   ```
   adb install -r mxOverlayMusic_0.2.apk
   ```

2. Выдайте право «поверх других окон»:

   ```
   adb shell appops set ru.timsoid.mxoverlaymusic SYSTEM_ALERT_WINDOW allow
   ```

3. Выдайте доступ к уведомлениям:

   ```
   adb shell cmd notification allow_listener ru.timsoid.mxoverlaymusic/ru.timsoid.mxoverlaymusic.MusicService
   ```

Если в свойствах приложения переключатель доступа к уведомлениям неактивен,
откройте «Разрешить ограниченные настройки» (Android 13+).

### 🔧 Сборка

```bash
./gradlew assembleRelease
```

Требуется JDK (например, из Android Studio). Для подписи release-сборки создайте
файл `keystore.properties` (в git не коммитится) с полями `storeFile`,
`storePassword`, `keyAlias`, `keyPassword`. Без файла APK собирается неподписанным.

### 🔏 Проверка подписи

```bash
apksigner verify --print-certs mxOverlayMusic_<версия>.apk
```

SHA-256 сертификата релизов:

```
606ecf1d7fcf1be09be2f9e85d82d68a4b8766cc6b582d413da478bbdabbcbec
```

### 🔒 Разрешения

- **Доступ к уведомлениям** — чтение треков и MediaSession.
- **Поверх других окон** — отображение виджета.
- **`POST_NOTIFICATIONS`** (Android 13+) — необязательное уведомление
  «Слушаю музыку» (по умолчанию выключено).
