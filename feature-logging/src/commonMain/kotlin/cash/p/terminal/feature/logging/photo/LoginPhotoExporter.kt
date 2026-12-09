package cash.p.terminal.feature.logging.photo

import org.jetbrains.compose.resources.StringResource

enum class PhotoSaveResult { SAVED, FAILED, CANCELLED }

interface LoginPhotoExporter {
    /** Saves the photo to the user's storage. */
    suspend fun save(photo: LoginPhoto): PhotoSaveResult

    /** Names where [save] puts the photo, so the wording matches the platform. */
    val saveLabel: StringResource
    val savedMessage: StringResource
}
