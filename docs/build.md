# Сборка и проверка

Исходники приложения для RuStore находятся в `app/`. Пакет приложения — `ru.omgtka.keyboard.rustore`, пространство имён Kotlin — `ru.omgtka.keyboard`. Модуль `deviceqa/` содержит отдельный тестовый редактор. Он не входит в APK клавиатуры.

## Подготовка

Установите JDK 17, Android SDK Platform 35 и Android SDK Build Tools 35. Укажите расположение SDK в Android Studio или через `ANDROID_HOME`. В проекте зафиксированы Gradle 8.9, Android Gradle Plugin 8.7.3 и Kotlin 2.0.21. Для первой загрузки зависимостей требуется сеть. Рисунки, шрифты и словари уже есть в репозитории.

В корне проекта выполните следующие команды. В Windows PowerShell замените `./gradlew` на `.\gradlew.bat`.

```sh
./gradlew :app:testDebugUnitTest :app:assembleDebug
./gradlew :app:assembleDebugAndroidTest :deviceqa:assembleDebug
./gradlew :app:assembleRelease
```

Команда `assembleRelease` создаёт неподписанный APK. Закрытый ключ отсутствует. Для установки готового выпуска используйте [подписанный файл 0.16](../releases/0.16/Keyboard-omg_tka-0.16-RuStore.apk). Не устанавливайте тестовые пакеты на основной телефон.

## Как проверить выпуск 0.16

Контрольная сумма установщика указана в [SHA256SUMS](../releases/0.16/SHA256SUMS). Команды для Linux и Windows PowerShell соответственно

```sh
(cd releases/0.16 && sha256sum -c SHA256SUMS)
```

```powershell
Get-FileHash -Algorithm SHA256 .\releases\0.16\Keyboard-omg_tka-0.16-RuStore.apk
```

Для проверки подписи используйте `apksigner` из Android SDK Build Tools. Сравните результат со [сведениями о выпуске](../releases/0.16/README.md).

```sh
apksigner verify --verbose --print-certs releases/0.16/Keyboard-omg_tka-0.16-RuStore.apk
```

Сценарии проверки ресурсов используют стандартную библиотеку Python 3.10 или новее. Запускайте их без флагов оптимизации Python, чтобы сохранялись проверки `assert`.

```sh
python tools/validate-release-assets.py releases/0.16/Keyboard-omg_tka-0.16-RuStore.apk outputs/validation/fluent.json
python tools/verify-t9-release.py releases/0.16/Keyboard-omg_tka-0.16-RuStore.apk outputs/validation/t9.json
python tools/check-staged.py
```

Последняя команда читает непосредственно индекс Git. Она проверяет перечень файлов, отсутствие известных признаков секретов, контрольную сумму Gradle Wrapper, манифест рисунков и соответствие ресурсов текущему подписанному APK. Она не устанавливает приложение и не отправляет данные в сеть. Перед отправкой изменений проверьте также `git diff --cached --stat` и изменения исходников. При изменении ресурсов для следующего выпуска обновите версию, подписанный APK, отчёты и контрольную сумму вместе. Старые установщики не перезаписывайте.

## Из чего собран проект

- `app/src/main/java/` содержит клавиатуру, настройки, жесты, орфографию и Т9.
- `app/src/main/assets/` содержит словари, контекстные подсказки, Fluent 3D, шрифт Noto, текст политики и лицензии. В этой версии все они берутся из одного каталога.
- `app/src/test/` содержит тесты JUnit и Robolectric и контрольные выборки. `app/src/androidTest/` проверяет клавиатуру в тестовых полях Android.
- `tools/prepare-t9.py` и `tools/prepare-t9-evaluation.py` нужны только при повторной подготовке словарей и оценке исправлений. Входные файлы и контрольные суммы указаны в [t9-inputs.json](../tools/t9-inputs.json).
- `tools/prepare-fluent-emoji.py` использует Pillow, сеть и зафиксированный список исходных файлов Microsoft. Проверочный [манифест](../reference/fluent/manifest.json) содержит SHA-256 каждого готового изображения.
- [Описание для RuStore](rustore/README.md), [публичная страница](https://omgtka-keyboard-privacy.omg-tkaa.chatgpt.site/) и её [исходник](privacy/index.html) соответствуют выпуску 0.16.
