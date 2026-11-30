# План исправления: удаление class при сохранении компонента

## Проблема

В `ComponentsWindow.saveComponent()` метод `ComponentRepository.saveComponent()` вызывается с пустым `componentClass`:

```kotlin
ComponentRepository.saveComponent(dir, originalSlug, name, description, refPrefix, refDes, "", ...)
//                                                                                     ^^ пустая строка!
```

Валидация проходит (берёт `componentClassLabel.text`), но в файл записывается пустая строка.

## Решение

Заменить пустую строку `""` на реальное значение из `componentClassLabel`.

## Изменения

### Файл: `src/main/kotlin/ru/circuitforge/ui/components/ComponentsWindow.kt`

В методе `saveComponent()` (строки ~505–520), в блоке `call()`:

**Было:**
```kotlin
if (originalSlug != null) {
    newSlug = ComponentRepository.saveComponent(dir, originalSlug, name, description, refPrefix, refDes, "", portList.toList(), mainPropertyList.toList(), extraPropertyList.toList())
} else {
    newSlug = ComponentRepository.createComponent(dir, name, description, refPrefix, refDes, "", portList.toList(), mainPropertyList.toList(), extraPropertyList.toList())
}
```

**Стало:**
```kotlin
val componentClassValue = componentClassLabel.text.takeIf { it.isNotBlank() && it != "—" } ?: ""
if (originalSlug != null) {
    newSlug = ComponentRepository.saveComponent(dir, originalSlug, name, description, refPrefix, refDes, componentClassValue, portList.toList(), mainPropertyList.toList(), extraPropertyList.toList())
} else {
    newSlug = ComponentRepository.createComponent(dir, name, description, refPrefix, refDes, componentClassValue, portList.toList(), mainPropertyList.toList(), extraPropertyList.toList())
}
```

## Верификация

1. `./gradlew build` — сборка проходит
2. Загрузить компонент с class="Capacitor" → редактировать → сохранить → проверить файл: `"class": "Capacitor"` присутствует
