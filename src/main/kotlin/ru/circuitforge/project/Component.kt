package ru.circuitforge.project

import kotlinx.serialization.Serializable
import kotlinx.serialization.SerialName

/**
 * Компонент схемы с портами и префиксом ссылки.
 * slug — имя файла без .cfcomp, генерируется из name.
 */
@Serializable
data class Component(
    val schemaVersion: Int = 1,
    val id: String = java.util.UUID.randomUUID().toString(),
    @SerialName("class")
    val componentClass: String = "",
    val name: String = "",
    val description: String = "",
    val model3dPath: String? = null,
    val refPrefix: String = "",
    val refDes: String = "",
    val kind: String = "",
    val ports: List<Port> = emptyList(),
    val mainProperties: List<Property> = emptyList(),
    val extraProperties: List<Property> = emptyList(),
)

/**
 * Свойство компонента (ключ/описание/значение/единица измерения).
 */
@Serializable
data class Property(
    val key: String = "",
    val description: String = "",
    val value: String = "",
    val unit: String = "",
)

/**
 * Порт (вывод) компонента для соединений.
 * pinNumber может быть числовым ("1") или буквенным ("A1", "EP", "GND").
 */
@Serializable
data class Port(
    val number: Int = 0,
    val pinNumber: String = "",
    val name: String = "",
    val description: String = "",
)

/**
 * Сокращённая информация о компоненте для отображения в списках.
 */
@Serializable
data class ComponentSummary(
    val id: String,
    val slug: String,
    val componentClass: String = "",
    val name: String,
    val description: String,
    val refPrefix: String,
    val refDes: String = "",
    val portsCount: Int = 0,
    val mainPropertiesCount: Int = 0,
    val extraPropertiesCount: Int = 0,
)
