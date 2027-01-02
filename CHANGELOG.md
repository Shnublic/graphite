# Graphite 1.0.2 · 19

- Handwritten notebook and page titles, including Continue, using Caveat (OFL 1.1).
- Removed duplicate PDF import/export actions from the notebook menu; page buttons remain.
- Lasso has explicit Copy/Move, confirm and cancel controls; pending selections are not silently discarded when switching tools or leaving the page.
- Kept the local record format, pencil engine and existing paper textures.

## Русский — 1.0.2

- Рукописные названия блокнотов, листов и раздела «Продолжить».
- В меню блокнота убраны дубли импорта и экспорта PDF; кнопки страницы сохранены.
- У лассо явный режим копирования/переноса, подтверждение и отмена. Незавершённое выделение не теряется молча при смене инструмента или выходе.
- Формат локальных записей, карандашный движок и три исходные фактуры сохранены.

# Graphite 1.0.1 · 18

- Local release. Removed network and boot permissions, login, sync service and Play Services Auth dependency. No online integration in the published source or APK.
- New library navigation, covers, ruling previews, settings, pen calibration, compact tool selection and save feedback. Full-height forms keep their action reachable while scrolling.
- Restored records are staged before installation. Ordinary installation errors trigger cleanup of new files. Record format remains v1.
- Added opt-in Android View checks with Robolectric and local storage regression tests.

# Changelog

## 1.0.0

- Added notebook library, editable local pages, recovery, ZIP copies and a launcher shortcut.
- Added pen calibration, synthetic sound, freehand pigment selection and background layers.
- Added PDF and image import and flattened PDF export. The experimental online integration was not part of a public release.
- Kept Jetpack Ink 1.1.0-alpha14 and original pencil and transfer models.
- Internal development version. See TEST-REPORT.md and CHECKLIST.md.

## 0.6.8 — public repository preparation

- English default localization and Russian localization based on the device language.
- Localized accessibility descriptions and locale-aware instrumentation tests.
- Public package name separated from the private development build.
- Added English documentation, attribution and build instructions.
- Kept the 0.6.7 drawing engine; removed unused legacy assets.

## 0.6.7 — graphite transfer

- Directional smudging carries material beyond the original line.
- Improved pressure-dependent graphite removal and transfer.
- Undo/redo for sheet edits and clear operations.
- Desktop synthetic benchmark: the 320-point blending scenario improved from approximately 96 ms to 60 ms; this is not Android latency. Physical stylus validation remains pending.

## Русский

### 1.0.1 — первый полноценный локальный релиз

- Библиотека блокнотов, обложки и шаблоны, папки, избранное, поиск, корзина, продолжение последнего листа и быстрая заметка.
- Калибровка пера, лассо, импорт фото/PDF, экспорт PNG/PDF и резервные копии ZIP.
- Переработанный адаптивный интерфейс на русском и английском. Приложение не требует интернета или учётной записи; облачная интеграция исключена.
- 47 автоматических тестов прошли, Lint без ошибок; инструментальные тесты скомпилированы, дальнейшая проверка на реальных устройствах приветствуется.

### 0.6.8 — подготовка к открытой публикации

- Английская локализация по умолчанию и русская по языку устройства.
- Локализованы подсказки для специальных возможностей и инструментальные тесты.
- Идентификатор открытой сборки отделён от частной.
- Документация, атрибуция и инструкции сборки на двух языках.
- Движок рисования 0.6.7 сохранён, неиспользуемые старые материалы убраны.

### 0.6.7 — перенос графита

Направленная растушёвка, нажим ластика, отмена и повтор. На синтетическом ПК-стенде 320 точек растушёвки ускорились с 96 до примерно 60 мс; это не измерение задержки Android.
