# Экспорт в KiCAD

## Обзор

Модуль экспорта в KiCAD обеспечивает генерацию файлов проекта для импорта в систему проектирования печатных плат KiCAD версии 10. Поддерживает экспорт метаданных проекта, пустой платы и netlist для размещения компонентов.

---

## Концепция

### Стандартный workflow KiCAD

CircuitForge генерирует:
1. **Пустой `.kicad_pcb`** — файл платы с настройками слоёв
2. **`.kicad_pro`** — метаданные проекта
3. **`.net`** — netlist для загрузки в KiCAD

Компоненты размещаются через `File → Load Netlist` в KiCAD, что позволяет:
- Использовать стандартные библиотеки посадочных мест
- Назначать footprint через GUI KiCAD
- Избегать проблем с кастомными библиотеками

### Почему не вставлять компоненты напрямую?

- Модули с кастомными библиотеками (JLCPCB, Espressif) не загружаются
- Нужны библиотеки в `fp-lib-table`
- Стандартный workflow KiCAD предполагает загрузку netlist
- Гибкость назначения footprint в KiCAD

---

## Форматы файлов

### Project File (.kicad_pro)

JSON-файл с метаданными проекта KiCAD:

```json
{
  "title": "MyProject",
  "general": {
    "legacy_gerbers": false
  },
  "design_settings": {
    "defaults": {
      "trace_width": "0.8",
      "pcb_text_styles": {
        "reference": {
          "layer": "F.SilkS",
          "size": {"w": "0.4", "h": "0.5"}
        },
        "value": {
          "layer": "F.Fab",
          "size": {"w": "0.4", "h": "0.5"}
        }
      }
    },
    "layers": [
      {"num": 0, "type": "standard", "name": "F.Cu"},
      {"num": 31, "type": "standard", "name": "B.Cu"}
    ]
  },
  "net_class_settings": {
    "classes": [
      {
        "name": "default",
        "constraints": {
          "gap": {"min": "0.16"},
          "width": {"min": "0.2"}
        }
      }
    ]
  }
}
```

### Board File (.kicad_pcb)

Текстовый файл формата KiCAD 10:

```
(kicad_pcb
    (version 20241021)
    (generator "circuitforge")

    (general
        (thickness 1.6)
        (legacy_teardrops no)
    )
    (paper "A4")

    (layers
        (0 "F.Cu" signal)
        (1 "F.Adhes" user "F.Adhesive")
        ...
        (31 "B.Cu" signal)
    )

    (setup
        (pad_to_mask_clearance 0)
        (solder_mask_min_width 0.25)
        (layer_range (0 31))
    )

    (nets
        (net 0 "")
        (net 1 "GND")
        (net 2 "VCC")
    )

    (graphic lines
        (gr_line (start 0 0) (end 210 0) (layer "Edge.Cuts") (width 0.15))
        ...
    )
)
```

### Netlist (.net)

S-expression формат, совместимый с KiCAD 5-10:

```
(export (version D)
  (design
    (source "project.cfproj")
    (date "")
    (tool "CircuitForge")
  )

  (components
    (comp (ref R1)
      (value "10k")
      (footprint "Resistor_SMD:R_0603")
      (libsource (lib "") (part ""))
      (sheetpath (names /) (tstamps /))
      (tstamp "")
    )
  )

  (nets
    (net (code 1) (name "GND")
      (node (ref "R1") (pin "1"))
      (node (ref "C2") (pin "1"))
    )
  )
)
```

---

## Выбор файлов для экспорта

### Модальное окно

При нажатии кнопки KiCAD открывается диалог выбора файлов:

#### Чекбоксы

- ☑ Project file (.kicad_pro)
- ☑ Board file (.kicad_pcb)
- ☑ Netlist (.net)

#### Кнопки

- **Export** — начать экспорт
- **Cancel** — отмена

#### Валидация

- Хотя бы один файл должен быть выбран
- Если ничего не выбрано → предупреждение

---

## Генерация файлов

### .kicad_pro

#### Содержимое

- Название проекта
- Настройки по умолчанию
- Определение слоёв
- Net class settings

#### Параметры

- `trace_width` — ширина дорожки по умолчанию (0.8 mm)
- `pcb_text_styles` — стили текста на плате
- `layers` — F.Cu и B.Cu

### .kicad_pcb

#### Версия формата

- `version 20241021` — KiCAD 10
- `generator "circuitforge"` — указание генератора

#### General

- `thickness 1.6` — толщина платы (мм)
- `legacy_teardrops no` — без tear drops

#### Слои

**KiCAD 10 ограничения**: только слои 0-4, 27-31

| Номер | Название | Тип |
|-------|----------|-----|
| 0 | F.Cu | Стандартный |
| 1 | F.Adhes | Пользовательский |
| 2 | B.Adhes | Пользовательский |
| 3 | F.Paste | Пользовательский |
| 4 | B.Paste | Пользовательский |
| 5 | F.SilkS | Пользовательский |
| 6 | B.SilkS | Пользовательский |
| 7 | F.Mask | Пользовательский |
| 8 | B.Mask | Пользовательский |
| 9-12 | Dwgs.User, Cmts.User, Eco1.User, Eco2.User | Пользовательские |
| 13 | Edge.Cuts | Стандартный |
| 14-26 | User.1 - User.9 | **Запрещены в .kicad_pcb** |
| 27 | User.9 | Пользовательский |
| 28 | Dwgs.User | Пользовательский |
| 29 | Cmts.User | Пользовательский |
| 30 | User.10 | Пользовательский |
| 31 | B.Cu | Стандартный |

**Важно**: Слои 5-26 (кроме 27-30) запрещены в формате `.kicad_pcb`.

#### Board outline

- Прямоугольник 210 x 297 мм (формат A4)
- Слой Edge.Cuts
- Ширина линии 0.15 мм

#### Nets

- Net 0 — пустой (общий)
- Net N — именованные цепи из проекта

### .net

#### Components

Каждый компонент из BOM:

```
(comp (ref R1)
  (value "10k")
  (footprint "Resistor_SMD:R_0603")
  (libsource (lib "") (part ""))
  (sheetpath (names /) (tstamps /))
  (tstamp "")
)
```

**Важно**: Компоненты без footprint пропускаются с предупреждением.

#### Nets

Каждая цепь с подключениями:

```
(net (code 1) (name "GND")
  (node (ref "R1") (pin "1"))
  (node (ref "C2") (pin "1"))
)
```

---

## Обработка компонентов

### Компоненты с footprint

1. Загрузка из BOM
2. Проверка наличия `kicadFootprint`
3. Добавление в netlist
4. RefDes берётся из BOM

### Компоненты без footprint

1. Пропуск генерации
2. Добавление предупреждения:
   ```
   BOM item #5 (uuid-123) has no KiCAD footprint assigned
   ```
3. Компонент не появляется в netlist

### Координаты

- Извлекаются из SchematicDocument
- Конвертируются из единиц схемы в мм
- `x_mm = x_schematic / 10.0`
- `y_mm = y_schematic / 10.0`

**Примечание**: Координаты используются для справки, компоненты размещаются в KiCAD вручную.

---

## Предупреждения системы

### Типы предупреждений

1. **Отсутствующий footprint**
   ```
   BOM item #N (uuid) has no KiCAD footprint assigned
   ```

2. **Кастомная библиотека**
   - Модули из JLCPCB, Espressif не загрузятся
   - Нужно добавить библиотеки в fp-lib-table

3. **Несоответствие пинов**
   - Количество пинов в footprint ≠ количество портов
   - Проверяется вручную в KiCAD

### Отображение предупреждений

- В статусной строке приложения
- В логах (logger.warn)
- В UI после экспорта

---

## Рабочий процесс экспорта

### В CircuitForge

1. Открыть проект
2. Убедиться, что все компоненты имеют footprint
3. Нажать кнопку **KiCAD** в ProjectsView
4. Выбрать файлы для экспорта
5. Нажать **Export**
6. Дождаться завершения
7. Проверить предупреждения

### В KiCAD 10

1. Открыть KiCAD Project Manager
2. `File → Open Document` → выбрать `.kicad_pcb`
3. `File → Load Netlist` → выбрать `.net`
4. В диалоге выбрать библиотеки footprint
5. Назначить компоненты на плату
6. Начать трассировку

---

## Структура экспорта

### Директория exports

```
project/
└── exports/
    ├── project.kicad_pro
    ├── project.kicad_pcb
    └── project.net
```

### Путь к файлам

- `exportsDir` — директория экспорта проекта
- Файлы создаются в `project/exports/`
- Имя файла = `projectName.extension`

---

## Особенности реализации

### Kotlin-классы

- `KiCadExportRepository` — генерация файлов
- `KiCadNetlistGenerator` — генерация netlist
- `ExportResult` — результат экспорта
- `KiCadExportDialog` — диалог выбора файлов

### Репозиторий

`KiCadExportRepository.export()`:

1. Загрузка BOM, Nets, Schematic
2. Построение маппинга componentId → Component
3. Фильтрация компонентов с footprint
4. Генерация выбранных файлов
5. Возврат `ExportResult`

### KiCadNetlistGenerator.generate()

1. Загрузка BOM и Nets
2. Генерация секции components
3. Генерация секции nets
4. Запись в `.net` файл

### ExportResult

```kotlin
data class ExportResult(
    val pcbPath: Path?,
    val proPath: Path?,
    val netPath: Path?,
    val warnings: List<String>,
    val componentCount: Int,
)
```

- Nullable Path — только выбранные файлы
- Warnings — список предупреждений
- ComponentCount — количество экспортированных компонентов

---

## Ограничения

### Формат KiCAD 10

- Только 2D (без 3D моделей)
- Без трассировки
- Слои 5-26 запрещены
- Только стандартные слои 0-4, 27-31

### Библиотеки

- Кастомные библиотеки требуют настройки
- JLCPCB, Espressif не работают без fp-lib-table
- Стандартные библиотеки KiCAD рекомендуются

### Размещение

- Компоненты не вставляются в `.kicad_pcb`
- Размещение только через Load Netlist
- Координаты из схемы — для справки

---

## Диагностика проблем

### Компоненты не загружаются

**Причина**: Нет в fp-lib-table

**Решение**:
1. Открыть KiCAD Preferences → Manage Symbol Libraries
2. Добавить путь к библиотеке
3. Сохранить fp-lib-table
4. Повторить импорт

### Предупреждения о footprint

**Причина**: Не все компоненты имеют footprint

**Решение**:
1. Открыть модуль Footprint
2. Назначить footprint отсутствующим
3. Повторить экспорт

### Ошибки формата

**Причина**: Несоответствие версии KiCAD

**Решение**:
- Использовать KiCAD 6.0+
- Проверить version в .kicad_pcb
