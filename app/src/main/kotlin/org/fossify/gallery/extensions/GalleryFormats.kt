package org.fossify.gallery.extensions

import org.fossify.commons.extensions.isImageFast
import org.fossify.commons.extensions.isMediaFile
import org.fossify.commons.helpers.photoExtensions
import java.io.File

// image formats this app shows on top of the ones listed in Fossify Commons
val tiffExtensions = arrayOf(".tif", ".tiff")

val galleryPhotoExtensions: Array<String>
    get() = photoExtensions + tiffExtensions

fun String.isTiff() = tiffExtensions.any { endsWith(it, true) }

fun String.isGalleryImage() = isImageFast() || isTiff()

fun String.isGalleryMediaFile() = isMediaFile() || isTiff()

fun File.isGalleryImage() = absolutePath.isGalleryImage()

fun File.isGalleryMediaFile() = absolutePath.isGalleryMediaFile()
