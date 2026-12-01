package ru.circuitforge.project

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.slf4j.LoggerFactory
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

/**
 * Репозиторий для управления компонентами.
 * Формат файла: <slug>.cfcomp (например, resistor-0603.cfcomp).
 * Slug генерируется из name: lowercase, пробелы в '-', только a-z0-9-.
 */
object ComponentRepository {
    private val logger = LoggerFactory.getLogger(ComponentRepository::class.java)
    private const val CFCOMP_EXT = ".cfcomp"
    private val json =
        Json {
            prettyPrint = true
            ignoreUnknownKeys = true
        }

    /**
     * Генерирует уникальный slug из имени компонента.
     * Формат: lowercase, пробелы в '-', только a-z0-9-.
     */
    fun generateSlug(name: String): String {
        val base =
            name.lowercase()
                .replace(' ', '-')
                .replace(Regex("[^a-z0-9-]"), "")
                .replace(Regex("-+"), "-")
                .removePrefix("-")
                .removeSuffix("-")

        return if (base.isBlank()) "component" else base
    }

    /**
     * Создаёт новый компонент и сохраняет в файл.
     * @return slug созданного компонента
     */
    fun createComponent(
        projectDir: Path,
        name: String,
        description: String,
        refPrefix: String,
        refDes: String = "",
        componentClass: String = "",
        kind: String = "base",
        ports: List<Port> = emptyList(),
        mainProperties: List<Property> = emptyList(),
        extraProperties: List<Property> = emptyList(),
    ): String {
        val slug = generateUniqueSlug(projectDir, name)
        val component =
            Component(
                schemaVersion = 1,
                componentClass = componentClass,
                name = name,
                description = description,
                refPrefix = refPrefix,
                refDes = refDes,
                kind = kind,
                ports = ports,
                mainProperties = mainProperties,
                extraProperties = extraProperties,
            )
        val path = projectDir.resolve("components").resolve("${slug}$CFCOMP_EXT")
        save(path, component)
        logger.info("Component created: ${slug}$CFCOMP_EXT")
        return slug
    }

    /**
     * Создаёт копию существующего компонента с новым id и новым именем файла.
     * Имя копии: "<name> copy", при конфликте — "<name> copy-1", "<name> copy-2", ...
     * @return slug созданной копии
     */
    fun duplicateComponent(
        projectDir: Path,
        sourceSlug: String,
    ): String {
        val sourcePath = projectDir.resolve("components").resolve("${sourceSlug}$CFCOMP_EXT")
        val source = load(sourcePath)

        val copyName = "${source.name} copy"
        val newSlug = generateUniqueSlug(projectDir, copyName)
        val newPath = projectDir.resolve("components").resolve("${newSlug}$CFCOMP_EXT")

        val copy =
            source.copy(
                id = java.util.UUID.randomUUID().toString(),
                name = copyName,
            )
        save(newPath, copy)
        logger.info("Component duplicated: $sourceSlug -> $newSlug")
        return newSlug
    }

    /**
     * Сохраняет существующий компонент. Проверяет уникальность name,
     * переименовывает файл при смене slug.
     * @return актуальный slug
     */
    fun saveComponent(
        projectDir: Path,
        originalSlug: String,
        name: String,
        description: String,
        refPrefix: String,
        refDes: String = "",
        componentClass: String = "",
        kind: String = "base",
        ports: List<Port>,
        mainProperties: List<Property> = emptyList(),
        extraProperties: List<Property> = emptyList(),
    ): String {
        val componentsDir = projectDir.resolve("components")
        val oldPath = componentsDir.resolve("${originalSlug}$CFCOMP_EXT")

        // 1. Читаем старый ID (если файл существует)
        val existingId =
            if (Files.exists(oldPath)) {
                try {
                    load(oldPath).id
                } catch (e: Exception) {
                    java.util.UUID.randomUUID().toString() // Fallback
                }
            } else {
                java.util.UUID.randomUUID().toString()
            }

        // 2. Генерируем новое имя файла
        // Загружаем компонент и сравниваем имя — если имя не изменилось, сохраняем текущий slug
        val oldName = runCatching { load(oldPath).name }.getOrNull()
        val generatedSlug = generateSlug(name)
        val newSlug =
            if (oldName != null && oldName.trim() == name.trim()) {
                // Имя компонента не изменилось — пользователь мог переименовать файл вручную
                // Сохраняем текущий slug (originalSlug)
                originalSlug
            } else {
                // Имя изменилось — генерируем новый slug
                generateUniqueSlug(projectDir, name, originalSlug)
            }
        val newPath = componentsDir.resolve("${newSlug}$CFCOMP_EXT")

        // 3. Создаем объект с сохраненным ID
        val component =
            Component(
                schemaVersion = 1,
                id = existingId,
                componentClass = componentClass,
                name = name,
                description = description,
                refPrefix = refPrefix,
                refDes = refDes,
                kind = kind,
                ports = ports,
                mainProperties = mainProperties,
                extraProperties = extraProperties,
            )

        // 4. Сначала сохраняем данные в новый файл
        save(newPath, component)

        // 5. После успешного сохранения — удаляем старый файл при необходимости
        if (originalSlug != newSlug && Files.exists(oldPath)) {
            Files.delete(oldPath)
            logger.info("Component file renamed: $originalSlug -> $newSlug")
        }
        return newSlug
    }

    /**
     * Загружает компонент по slug из директории проекта.
     */
    fun loadComponent(
        projectDir: Path,
        slug: String,
    ): Component {
        val path = projectDir.resolve("components").resolve("${slug}$CFCOMP_EXT")
        return load(path)
    }

    /**
     * Удаляет компонент по slug.
     */
    fun deleteComponent(
        projectDir: Path,
        slug: String,
    ) {
        val path = projectDir.resolve("components").resolve("${slug}$CFCOMP_EXT")
        delete(path)
    }

    /**
     * Сканирует директорию и возвращает список ComponentSummary.
     */
    fun listComponents(projectDir: Path): List<ComponentSummary> {
        val componentsDir = projectDir.resolve("components")
        val components = mutableListOf<ComponentSummary>()
        try {
            Files.list(componentsDir).use { stream ->
                stream.filter { it.fileName.toString().endsWith(CFCOMP_EXT) }
                    .forEach { path ->
                        try {
                            val comp = load(path)
                            // Имя файла без расширения — это наш "slug" для UI
                            val fileSlug = path.fileName.toString().removeSuffix(CFCOMP_EXT)

                            val summary =
                                ComponentSummary(
                                    id = comp.id,
                                    slug = fileSlug,
                                    componentClass = comp.componentClass,
                                    name = comp.name,
                                    description = comp.description,
                                    refPrefix = comp.refPrefix,
                                    refDes = comp.refDes,
                                    portsCount = comp.ports.size,
                                    mainPropertiesCount = comp.mainProperties.size,
                                    extraPropertiesCount = comp.extraProperties.size,
                                )
                            components.add(summary)
                        } catch (e: Exception) {
                            logger.warn("Failed to load component from $path, skipping", e)
                        }
                    }
            }
        } catch (e: Exception) {
            logger.error("Failed to scan directory $componentsDir", e)
        }
        return components
    }

    /** Генерирует уникальный slug с учётом существующих файлов. */
    private fun generateUniqueSlug(
        projectDir: Path,
        name: String,
        excludeSlug: String? = null,
    ): String {
        val baseSlug = generateSlug(name)
        val componentsDir = projectDir.resolve("components")
        var candidate = baseSlug
        var counter = 1

        while (true) {
            // Если кандидат совпадает с исключением — это наш текущий файл, он "свободен"
            if (candidate == excludeSlug) {
                return candidate
            }

            val candidatePath = componentsDir.resolve("${candidate}$CFCOMP_EXT")
            if (!Files.exists(candidatePath)) {
                return candidate
            }
            candidate = "$baseSlug-$counter"
            counter++
        }
    }

    /** Сохраняет компонент в указанный файл. */
    fun save(
        path: Path,
        component: Component,
    ) {
        try {
            Files.createDirectories(path.parent)
            val jsonStr = json.encodeToString(Component.serializer(), component)
            Files.writeString(path, jsonStr)
            logger.info("Component saved to $path")
        } catch (e: Exception) {
            logger.error("Failed to save component to $path", e)
            throw e
        }
    }

    /** Загружает компонент из файла. */
    fun load(path: Path): Component {
        return try {
            val content = Files.readString(path)
            json.decodeFromString(Component.serializer(), content)
        } catch (e: Exception) {
            logger.error("Failed to load component from $path", e)
            throw e
        }
    }

    /** Удаляет компонент. */
    fun delete(path: Path) {
        try {
            Files.deleteIfExists(path)
            logger.info("Component deleted: $path")
        } catch (e: Exception) {
            logger.error("Failed to delete component $path", e)
            throw e
        }
    }

    /**
     * Переименовывает файл компонента.
     * Сохраняет все данные, меняет только имя файла.
     */
    fun renameComponent(
        projectDir: Path,
        oldSlug: String,
        newSlug: String,
    ): Boolean {
        val oldPath = projectDir.resolve("components").resolve("${oldSlug}$CFCOMP_EXT")
        val newPath = projectDir.resolve("components").resolve("${newSlug}$CFCOMP_EXT")

        if (!Files.exists(oldPath)) {
            logger.warn("Component file not found: $oldPath")
            return false
        }

        if (Files.exists(newPath)) {
            logger.warn("Target file already exists: $newPath")
            return false
        }

        try {
            Files.move(oldPath, newPath, StandardCopyOption.REPLACE_EXISTING)
            logger.info("Component file renamed: $oldSlug -> $newSlug")
            return true
        } catch (e: Exception) {
            logger.error("Failed to rename component: $oldSlug -> $newSlug", e)
            return false
        }
    }

    /**
     * Находит компонент по его UUID, сканируя папку components.
     * Возвращает null, если компонент не найден.
     * Использует lazy evaluation для экономии памяти.
     */
    fun loadComponentById(
        projectDir: Path,
        componentId: String,
    ): Component? {
        return findComponentPathById(projectDir, componentId)?.let { load(it) }
    }

    /**
     * Находит путь к файлу компонента по его UUID.
     * Возвращает null, если компонент не найден.
     */
    fun findComponentPathById(
        projectDir: Path,
        componentId: String,
    ): Path? {
        val componentsDir = projectDir.resolve("components")
        if (!Files.exists(componentsDir)) return null
        return try {
            var found: Path? = null
            Files.list(componentsDir).use { stream ->
                stream.filter { it.fileName.toString().endsWith(CFCOMP_EXT) }
                    .forEach { path ->
                        if (found != null) return@forEach
                        runCatching { load(path) }.getOrNull()
                            ?.takeIf { it.id == componentId }
                            ?.also { found = path }
                    }
            }
            found
        } catch (e: Exception) {
            logger.error("Failed to find component path by id: $componentId", e)
            null
        }
    }
}
