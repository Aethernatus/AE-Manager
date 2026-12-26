package com.example.core.tools

import android.media.MediaMetadataRetriever
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.util.Locale

data class MetadataField(
    val key: String,
    val value: String
)

data class MediaExifReport(
    val fileName: String,
    val filePath: String,
    val fileSizeBytes: Long,
    val isImage: Boolean,
    val isAudioOrVideo: Boolean,
    val fields: List<MetadataField>
)

object MediaMetadataAndExifEngine {

    private val imageExts = setOf("jpg", "jpeg", "png", "webp", "heic", "heif", "dng", "tif", "tiff")
    private val mediaExts = setOf("mp3", "m4a", "aac", "ogg", "opus", "flac", "wav", "mp4", "mkv", "mov", "webm", "avi", "3gp")

    private val exifTags: List<Pair<String, String>> = listOf(
        ExifInterface.TAG_MAKE to "Merek Perangkat",
        ExifInterface.TAG_MODEL to "Model Perangkat",
        ExifInterface.TAG_DATETIME_ORIGINAL to "Tanggal Ambil",
        ExifInterface.TAG_DATETIME to "Tanggal Ubah",
        ExifInterface.TAG_IMAGE_WIDTH to "Lebar (px)",
        ExifInterface.TAG_IMAGE_LENGTH to "Tinggi (px)",
        ExifInterface.TAG_ORIENTATION to "Orientasi",
        ExifInterface.TAG_F_NUMBER to "Aperture (f/)",
        ExifInterface.TAG_EXPOSURE_TIME to "Shutter Speed (s)",
        ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY to "ISO",
        ExifInterface.TAG_FOCAL_LENGTH to "Focal Length",
        ExifInterface.TAG_FLASH to "Flash",
        ExifInterface.TAG_WHITE_BALANCE to "White Balance",
        ExifInterface.TAG_GPS_LATITUDE to "GPS Latitude",
        ExifInterface.TAG_GPS_LONGITUDE to "GPS Longitude",
        ExifInterface.TAG_GPS_ALTITUDE to "GPS Altitude",
        ExifInterface.TAG_SOFTWARE to "Software",
        ExifInterface.TAG_ARTIST to "Artist / Author",
        ExifInterface.TAG_COPYRIGHT to "Copyright"
    )

    private val strippableExifTags: List<String> = listOf(
        ExifInterface.TAG_MAKE,
        ExifInterface.TAG_MODEL,
        ExifInterface.TAG_DATETIME,
        ExifInterface.TAG_DATETIME_ORIGINAL,
        ExifInterface.TAG_DATETIME_DIGITIZED,
        ExifInterface.TAG_SUBSEC_TIME,
        ExifInterface.TAG_SUBSEC_TIME_ORIGINAL,
        ExifInterface.TAG_SUBSEC_TIME_DIGITIZED,
        ExifInterface.TAG_GPS_LATITUDE,
        ExifInterface.TAG_GPS_LATITUDE_REF,
        ExifInterface.TAG_GPS_LONGITUDE,
        ExifInterface.TAG_GPS_LONGITUDE_REF,
        ExifInterface.TAG_GPS_ALTITUDE,
        ExifInterface.TAG_GPS_ALTITUDE_REF,
        ExifInterface.TAG_GPS_TIMESTAMP,
        ExifInterface.TAG_GPS_DATESTAMP,
        ExifInterface.TAG_GPS_PROCESSING_METHOD,
        ExifInterface.TAG_GPS_SPEED,
        ExifInterface.TAG_GPS_IMG_DIRECTION,
        ExifInterface.TAG_SOFTWARE,
        ExifInterface.TAG_ARTIST,
        ExifInterface.TAG_COPYRIGHT,
        ExifInterface.TAG_USER_COMMENT,
        ExifInterface.TAG_IMAGE_DESCRIPTION,
        ExifInterface.TAG_CAMERA_OWNER_NAME,
        ExifInterface.TAG_BODY_SERIAL_NUMBER,
        ExifInterface.TAG_LENS_MAKE,
        ExifInterface.TAG_LENS_MODEL,
        ExifInterface.TAG_LENS_SERIAL_NUMBER
    )

    fun isImageFile(file: File): Boolean = file.extension.lowercase(Locale.ROOT) in imageExts
    fun isAudioOrVideoFile(file: File): Boolean = file.extension.lowercase(Locale.ROOT) in mediaExts

    fun readReport(file: File): MediaExifReport {
        val ext = file.extension.lowercase(Locale.ROOT)
        val isImg = ext in imageExts
        val isMedia = ext in mediaExts
        val fields = mutableListOf<MetadataField>()

        if (isImg && file.isFile) {
            runCatching {
                val exif = ExifInterface(file.absolutePath)
                for ((tag, label) in exifTags) {
                    val value = exif.getAttribute(tag)
                    if (!value.isNullOrBlank()) {
                        fields.add(MetadataField(label, value))
                    }
                }
                val latLong = exif.latLong
                if (latLong != null) {
                    fields.add(
                        MetadataField(
                            "Koordinat GPS (Desimal)",
                            String.format(Locale.US, "%.6f, %.6f", latLong[0], latLong[1])
                        )
                    )
                }
            }.onFailure {
                fields.add(MetadataField("Catatan EXIF", it.message ?: "Tidak dapat membaca EXIF"))
            }
        }

        if (isMedia && file.isFile) {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(file.absolutePath)
                val mapping = listOf(
                    MediaMetadataRetriever.METADATA_KEY_TITLE to "Judul",
                    MediaMetadataRetriever.METADATA_KEY_ARTIST to "Artis",
                    MediaMetadataRetriever.METADATA_KEY_ALBUM to "Album",
                    MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST to "Artis Album",
                    MediaMetadataRetriever.METADATA_KEY_GENRE to "Genre",
                    MediaMetadataRetriever.METADATA_KEY_YEAR to "Tahun",
                    MediaMetadataRetriever.METADATA_KEY_DURATION to "Durasi",
                    MediaMetadataRetriever.METADATA_KEY_BITRATE to "Bitrate",
                    MediaMetadataRetriever.METADATA_KEY_MIMETYPE to "MIME Type",
                    MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH to "Lebar Video",
                    MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT to "Tinggi Video",
                    MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION to "Rotasi Video",
                    MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE to "Frame Rate",
                    MediaMetadataRetriever.METADATA_KEY_LOCATION to "Lokasi Media",
                    MediaMetadataRetriever.METADATA_KEY_DATE to "Tanggal Media"
                )
                for ((key, label) in mapping) {
                    val raw = retriever.extractMetadata(key) ?: continue
                    if (raw.isBlank()) continue
                    val formatted = when (key) {
                        MediaMetadataRetriever.METADATA_KEY_DURATION -> formatDurationMs(raw.toLongOrNull() ?: 0L)
                        MediaMetadataRetriever.METADATA_KEY_BITRATE -> "${(raw.toLongOrNull() ?: 0L) / 1000} kbps"
                        else -> raw
                    }
                    fields.add(MetadataField(label, formatted))
                }
            } catch (e: Exception) {
                fields.add(MetadataField("Catatan Media", e.message ?: "Tidak dapat membaca metadata media"))
            } finally {
                runCatching { retriever.release() }
            }
        }

        return MediaExifReport(
            fileName = file.name,
            filePath = file.absolutePath,
            fileSizeBytes = if (file.isFile) file.length() else 0L,
            isImage = isImg,
            isAudioOrVideo = isMedia,
            fields = fields
        )
    }

    /**
     * Strips identifying EXIF/GPS/camera tags in place for supported JPEG/PNG/WebP/HEIC images.
     */
    fun stripExif(file: File): Result<Int> = runCatching {
        require(file.isFile) { "File tidak ditemukan" }
        val exif = ExifInterface(file.absolutePath)
        var removedCount = 0
        for (tag in strippableExifTags) {
            if (exif.getAttribute(tag) != null) {
                exif.setAttribute(tag, null)
                removedCount++
            }
        }
        exif.saveAttributes()
        removedCount
    }

    fun formatDurationMs(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val hours = totalSec / 3600L
        val minutes = (totalSec % 3600L) / 60L
        val seconds = totalSec % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }
}
