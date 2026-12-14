# Система валидации компонентов

## Обзор

Система валидации обеспечивает проверку корректности компонентов проекта на основе JSON-правил. Поддерживает многоуровневую валидацию с настраиваемыми уровнями строгости (ok, warning, error).

---

## Концепция

### Rule-based Validation

Валидация управлявляется внешними JSON-файлами правил:

- **common.json** — общие правила для всех компонентов
- **Resistor.json** — правила для резисторов
- **Capacitor.json** — правила для конденсаторов
- **IC.json** — правила для интегральных схем

### Многоуровневая строгость

Каждое правило имеет уровень строгости:

| Уровень | Описание |
|---------|----------|
| `ok` | Проверка отключена |
| `warning` | Предупреждение (разрешить сохранение) |
| `error` | Ошибка (блокирует сохранение) |

### Стадии разработки (kind)

Уровни строгости зависят от стадии:

- **base** — базовый файл компонента (шаблон)
- **instance** — экземпляр компонента в проекте

---

## Модель данных правил

### RuleSchema (common.json)

Глобальная схема правил:

```json
{
  "schemaVersion": 1,
  "name": "common",
  "description": "Common rules for all components",
  "properties": {
    "T_A_min": {
      "section": "extraProperties",
      "type": "number",
      "unit": "°C",
      "applicability": "applicable",
      "mandatory": true,
      "description": "Minimum ambient temperature"
    }
  },
  "valueRules": {
    "number": "^[+-]?\\d+(\\.\\d+)?$",
    "tolerance": "^±\\d+$"
  },
  "absentValues": {
    "match": {"trim": true, "caseSensitive": true},
    "literals": [
      {"literal": "нет данных", "meaning": "no data"}
    ]
  },
  "validationPolicy": {
    "missingKind": "warning",
    "defaultKind": "instance",
    "onError": "blockSave",
    "onWarning": "pass"
  },
  "crossChecks": [
    {"left": "T_A_min", "op": "<=", "right": "T_A_max"}
  ]
}
```

### ClassRule (Resistor.json)

Правила для конкретного класса:

```json
{
  "schemaVersion": 1,
  "class": "Resistor",
  "displayName": "Резистор",
  "refPrefix": "R",
  "mainProperties": [
    {
      "key": "resistance",
      "type": "number",
      "unit": "Ω",
      "mandatory": true,
      "description": "Сопротивление"
    },
    {
      "key": "tolerance",
      "type": "tolerance",
      "mandatory": true,
      "description": "Допуск"
    }
  ],
  "extraProperties": [],
  "overrides": {
    "T_A_min": {
      "mandatory": false,
      "description": "Минимальная температура (опционально)"
    }
  }
}
```

---

## Типы свойств

### mainProperties

Основные свойства, определяющие тип компонента:

| Класс | Свойства |
|-------|----------|
| Resistor | resistance (Ω), tolerance |
| Capacitor | capacitance (pF), voltage |
| Inductor | inductance (μH), current |
| Diode | Vf (V), If (A) |
| Transistor | Hfe, Vce |
| IC | part number, supply voltage |

### extraProperties

Дополнительные свойства:

- T_A_min, T_A_max — температуры
- power — мощность
- manufacturer — производитель
- series — серия
- custom — любые пользовательские

---

## Типы значений

### number

Числовое значение:

- Поддержка целых и дробных
- Отрицательные значения
- Научная нотация (1e3)

### enum

Перечисление:

```json
{
  "key": "package",
  "type": "enum",
  "allowed": ["0402", "0603", "0805", "1206"]
}
```

### tolerance

Допуск:

- Формат: `±N` (±5, ±10)
- Регулярное выражение: `^±\d+$`

### range

Диапазон:

- Формат: `число..число`
- Пример: `-40..125`
- Регулярное выражение: `^[+-]?\d+(\.\d+)?\.\.[+-]?\d+(\.\d+)?$`

### string

Строковое значение:

- Без дополнительной проверки
- Только обязательность

---

## Применимость свойств (Applicability)

### applicable

Свойство применимо и должно быть заполнено:

```json
{
  "applicability": "applicable",
  "mandatory": true
}
```

### not_applicable

Свойство не применимо, но должно быть указано:

```json
{
  "applicability": "not_applicable",
  "mandatory": true
}
```

**Требование**: Должно содержать плейсхолдер ("нет данных").

---

## Плейсхолдеры (Absent Values)

### Назначение

Для свойств со значением "нет данных":

```json
"absentValues": {
  "literals": [
    {"literal": "нет данных", "meaning": "no data"},
    {"literal": "N/A", "meaning": "not applicable"}
  ]
}
```

### Обработка

- "нет данных" → OK для applicable
- "нет данных" → Обязательно для not_applicable
- Настройка строгости через `treatment`

### Treatment Policy

```json
{
  "treatment": {
    "applicable": {
      "mandatory": {"base": "ok", "instance": "warning"},
      "optional": {"base": "ok", "instance": "ok"}
    },
    "not_applicable": "ok"
  }
}
```

---

## Кросс-чек (Cross-Checks)

### Структура правила

```json
{
  "left": "T_A_min",
  "op": "<=",
  "right": "T_A_max",
  "onlyIfBothApplicable": false
}
```

### Операторы

| Оператор | Описание |
|----------|----------|
| <= | Левое ≤ Правое |
| < | Левое < Правое |
| >= | Левое ≥ Правое |
| > | Левое > Правое |

### Примеры

#### Температурный диапазон

```json
{"left": "T_A_min", "op": "<=", "right": "T_A_max"}
```

Проверка: минимальная температура ≤ максимальной.

#### Напряжение и мощность

```json
{"left": "V_rating", "op": ">=", "right": "V_working"}
```

Проверка: напряжение ≥ рабочей напряжение.

---

## Политика валидации (ValidationPolicy)

### Основные параметры

```json
{
  "missingKind": "warning",
  "defaultKind": "instance",
  "onError": "blockSave",
  "onWarning": "pass"
}
```

### Описание

| Параметр | Значение | Описание |
|----------|----------|----------|
| `missingKind` | warning | Отсутствующий kind |
| `defaultKind` | instance | Стадия по умолчанию |
| `onError` | blockSave | Блокировать сохранение |
| `onWarning` | pass | Разрешить сохранение |

### DocumentPolicy

Проверка полей документа:

```json
{
  "documentPolicy": {
    "fields": {
      "id": {"required": "error"},
      "kind": {"required": "warning", "allowed": ["base", "instance"]},
      "class": {"required": "error"},
      "name": {"required": "error"},
      "description": {"required": "warning"},
      "refDes": {"required": "warning", "requiredOnKind": {"instance": "error"}},
      "ports": {
        "required": "error",
        "minItems": 1,
        "unique": true,
        "item": {
          "type": "integer",
          "required": "error"
        }
      }
    }
  }
}
```

---

## Алгоритм валидации

### Step 0: Document-level validation

Проверка обязательных полей документа:

1. **id** — UUID формат
2. **kind** — допустимые значения
3. **class** — не пустой
4. **name** — не пустой
5. **description** — не пустой
6. **refDes** — требуется для instance
7. **ports** — минимум 1, уникальные номера

### Step 1: Найти class rule

Поиск правила для класса компонента:

```kotlin
val classRule = rules.getClassRule(component.componentClass)
```

Если не найден → ошибка "Неизвестный класс компонента".

### Step 2: Resolve common with overrides

Слияние common правил с overrides из class rule:

```kotlin
val resolvedCommon = RuleRepository.resolveCommonForClass(common, classRule)
```

Override перекрывает common свойства.

### Step 3: Validate mainProperties

Проверка основных свойств:

1. Проверка на лишние ключи
2. Проверка на отсутствующие обязательные
3. Проверка описаний
4. Проверка значений (unit, type, enum)

### Step 4: Validate extraProperties

Проверка дополнительных свойств:

1. Сбор всех известных ключей
2. Проверка на неизвестные ключи (warning)
3. Проверка обязательных из class
4. Проверка обязательных из common
5. Проверка applicability
6. Проверка not_applicable с absent value

### Step 5: Cross-checks

Проверка кросс-связей:

1. Фильтрация onlyIfBothApplicable
2. Парсинг числовых значений
3. Применение операторов
4. Добавление ошибок

---

## Результат валидации

### ValidationIssue

```kotlin
data class ValidationIssue(
    val propertyKey: String,
    val section: String,
    val severity: Severity,
    val message: String,
)
```

### Severity

| Уровень | Описание |
|---------|----------|
| ERROR | Ошибка, блокирует сохранение |
| WARNING | Предупреждение, разрешает сохранение |

### ValidationResult

```kotlin
data class ValidationResult(
    val issues: List<ValidationIssue> = emptyList(),
    val isValid: Boolean = issues.none { it.severity == Severity.ERROR }
)
```

---

## Примеры правил

### Резистор (Resistor.json)

```json
{
  "class": "Resistor",
  "refPrefix": "R",
  "mainProperties": [
    {
      "key": "resistance",
      "type": "number",
      "unit": "Ω",
      "mandatory": true,
      "description": "Сопротивление"
    },
    {
      "key": "tolerance",
      "type": "tolerance",
      "mandatory": true,
      "description": "Допуск"
    }
  ]
}
```

### Конденсатор (Capacitor.json)

```json
{
  "class": "Capacitor",
  "refPrefix": "C",
  "mainProperties": [
    {
      "key": "capacitance",
      "type": "number",
      "unit": "pF",
      "mandatory": true,
      "description": "Ёмкость"
    },
    {
      "key": "voltage",
      "type": "number",
      "unit": "V",
      "mandatory": true,
      "description": "Напряжение"
    }
  ]
}
```

### IC с кросс-чеком

```json
{
  "class": "MCU",
  "refPrefix": "U",
  "mainProperties": [
    {
      "key": "supply_voltage",
      "type": "number",
      "unit": "V",
      "mandatory": true
    }
  ],
  "extraProperties": [
    {
      "key": "max_voltage",
      "type": "number",
      "unit": "V",
      "mandatory": true
    }
  ],
  "crossChecks": [
    {"left": "supply_voltage", "op": "<=", "right": "max_voltage"}
  ]
}
```

---

## Интеграция

### Components Module

- Валидация при сохранении
- Отображение ошибок в UI
- Блокировка сохранения при ошибках

### BOM Module

- Проверка компонентов перед добавлением
- Предупреждения о неполных данных

### KiCAD Export

- Проверка footprint
- Предупреждения о пропущенных компонентах

---

## Хранение правил

### Расположение

```
resources/rules/
├── common.json
├── Resistor.json
├── Capacitor.json
└── IC.json

project/rules/
└── custom_rules.json  (пользовательские правила)
```

### Загрузка

1. Загрузка common.json из ресурсов
2. Загрузка class rules из resources/rules/
3. Загрузка project rules из project/rules/
4. Слияние в RulesBundle

---

## Особенности реализации

### Kotlin-классы

- `ComponentValidator` — основной валидатор
- `ValidationResult` — результат проверки
- `ValidationIssue` — отдельная проблема
- `RuleSchema` — схема общих правил
- `ClassRule` — правила класса

### Репозиторий

`RuleRepository`:

- Загрузка JSON-файлов
- Парсинг правил
- Слияние common + overrides
- Кэширование RulesBundle

### Сериализация

- Kotlinx Serialization
- Кастомные сериализаторы (CrossCheckRuleOrString)
- ignoreUnknownKeys для совместимости

---

## Ограничения

- Правила требуют точного соответствия JSON
- Кастомные типы значений не поддерживаются
- Кросс-чеки только числовые
- Нет поддержки регулярных выражений в значениях
