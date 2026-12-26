package dev.natsu.gradle

import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.model.ObjectFactory

open class NatsuExtension(objects: ObjectFactory) {
    val sourceDirectory: DirectoryProperty = objects.directoryProperty()
    val mainFile: RegularFileProperty = objects.fileProperty()
}
