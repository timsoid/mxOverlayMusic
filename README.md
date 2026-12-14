# mxOverlayMusic

Виджет «сейчас играет» поверх всех окон для Android. Показывает название трека,
исполнителя и обложку из любого музыкального плеера, умеет управлять
воспроизведением и ставить лайк.

## Возможности

- Три стиля виджета: классический, компактный, с кнопками управления.
- Автоскрытие через заданное число секунд или режим «Всегда показывать».
- Короткий тап по виджету — скрыть его до следующего трека.
- Долгое нажатие — перетащить виджет на новое место.
- Кнопки «назад», «пауза/пуск», «вперёд» и «лайк».
- Экран «Диагностика» и экран «Поддержать автора».

## Установка

Опубликовано в RuStore: https://www.rustore.ru/catalog/app/ru.timsoid.mxoverlaymusic

### Установка на автомобиль (Android Head Unit)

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

## Сборка

Требуется JDK (например, из Android Studio):

```sh
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
./gradlew :app:assembleDebug      # отладочная сборка
./gradlew :app:assembleRelease    # подписанная release-сборка
```

Для подписи release-сборки нужен файл `keystore.properties` в корне проекта
(в git не коммитится) с полями `storeFile`, `storePassword`, `keyAlias`,
`keyPassword`.

## Разрешения

- Доступ к уведомлениям — чтение треков и MediaSession.
- Поверх других окон — отображение виджета.
- `POST_NOTIFICATIONS` (Android 13+) — необязательное уведомление
  «Слушаю музыку» (по умолчанию выключено).
