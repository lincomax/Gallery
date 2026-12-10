package org.fossify.gallery.dialogs

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.widget.LinearLayout
import androidx.appcompat.app.AlertDialog
import androidx.exifinterface.media.ExifInterface
import org.fossify.commons.R
import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.dialogs.BasePropertiesDialog
import org.fossify.commons.dialogs.ConfirmationDialog
import org.fossify.commons.extensions.*
import org.fossify.commons.helpers.PERMISSION_WRITE_STORAGE
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.commons.helpers.isNougatPlus
import org.fossify.commons.helpers.isRPlus
import org.fossify.commons.models.FileDirItem
import org.fossify.commons.views.MyTextView
import org.fossify.gallery.extensions.fixDateTaken
import org.fossify.gallery.extensions.mediaDB
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import org.fossify.gallery.R as GalleryR

/**
 * Single file properties dialog, like the one in Commons, but "Date taken" and "Last modified" can be tapped to change them.
 */
class EditablePropertiesDialog(activity: BaseSimpleActivity, private val path: String) : BasePropertiesDialog(activity) {
    private val activity = activity
    private val canWrite = !path.startsWith("content://") && activity.isPathOnInternalStorage(path) && hasWriteAccess()
    private val canEditDateTaken = canWrite && path.canModifyEXIF()
    private var lastModified = 0L
    private var dateTaken = 0L

    init {
        if (!activity.getDoesFilePathExist(path) && !path.startsWith("content://")) {
            activity.toast(String.format(activity.getString(R.string.source_file_doesnt_exist), path))
        } else {
            addProperties()

            val builder = activity.getAlertDialogBuilder()
                .setPositiveButton(R.string.ok, null)

            if (canEditDateTaken) {
                builder.setNeutralButton(R.string.remove_exif, null)
            }

            builder.apply {
                activity.setupDialogStuff(mDialogView.root, this, R.string.properties) { alertDialog ->
                    alertDialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener {
                        removeEXIF()
                    }
                }
            }
        }
    }

    private fun hasWriteAccess() = (isRPlus() && Environment.isExternalStorageManager()) || (!isRPlus() && activity.hasPermission(PERMISSION_WRITE_STORAGE))

    private fun addProperties() {
        val fileDirItem = FileDirItem(path, path.getFilenameFromPath(), false)
        addProperty(R.string.name, fileDirItem.name)
        addProperty(R.string.path, fileDirItem.getParentPath())
        addProperty(R.string.size, "…", R.id.properties_size)

        ensureBackgroundThread {
            val size = fileDirItem.getProperSize(activity, false).formatSize()
            activity.runOnUiThread {
                setValue(R.id.properties_size, size)
            }

            // the file's own date comes first, the media index can be outdated after a date change
            var modified = File(path).lastModified()
            if (modified == 0L) {
                val projection = arrayOf(MediaStore.Images.Media.DATE_MODIFIED)
                val uri = MediaStore.Files.getContentUri("external")
                val selection = "${MediaStore.MediaColumns.DATA} = ?"
                val selectionArgs = arrayOf(path)
                try {
                    activity.contentResolver.query(uri, projection, selection, selectionArgs, null)?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            modified = cursor.getLongValue(MediaStore.Images.Media.DATE_MODIFIED) * 1000L
                        }
                    }
                } catch (ignored: Exception) {
                }
            }

            if (modified == 0L) {
                modified = fileDirItem.getLastModified(activity)
            }

            activity.runOnUiThread {
                lastModified = modified
                setValue(R.id.properties_last_modified, modified.formatDate(activity))
            }

            val exif = getExif() ?: return@ensureBackgroundThread
            val latLon = FloatArray(2)
            if (exif.getLatLong(latLon)) {
                activity.runOnUiThread {
                    addProperty(R.string.gps_coordinates, "${latLon[0]}, ${latLon[1]}")
                }
            }

            val altitude = exif.getAltitude(0.0)
            if (altitude != 0.0) {
                activity.runOnUiThread {
                    addProperty(R.string.altitude, "${altitude}m")
                }
            }
        }

        when {
            path.isImageSlow() -> {
                fileDirItem.getResolution(activity)?.let { addProperty(R.string.resolution, it.formatAsResolution()) }
            }

            path.isVideoSlow() -> {
                fileDirItem.getDuration(activity)?.let { addProperty(R.string.duration, it) }
                fileDirItem.getResolution(activity)?.let { addProperty(R.string.resolution, it.formatAsResolution()) }
                fileDirItem.getArtist(activity)?.let { addProperty(R.string.artist, it) }
                fileDirItem.getAlbum(activity)?.let { addProperty(R.string.album, it) }
            }

            path.isAudioSlow() -> {
                fileDirItem.getDuration(activity)?.let { addProperty(R.string.duration, it) }
                fileDirItem.getTitle(activity)?.let { addProperty(R.string.song_title, it) }
                fileDirItem.getArtist(activity)?.let { addProperty(R.string.artist, it) }
                fileDirItem.getAlbum(activity)?.let { addProperty(R.string.album, it) }
            }
        }

        addProperty(R.string.last_modified, "…", R.id.properties_last_modified)
        if (canWrite) {
            makeEditable(R.id.properties_last_modified) {
                pickDateTime(lastModified) { changeLastModified(it) }
            }
        }

        try {
            addExifProperties()
        } catch (e: Exception) {
            activity.showErrorToast(e)
        }
    }

    private fun getExif(): ExifInterface? {
        return try {
            when {
                isNougatPlus() && activity.isPathOnOTG(path) -> ExifInterface(activity.getFileInputStreamSync(path)!!)
                isNougatPlus() && path.startsWith("content://") -> ExifInterface(activity.contentResolver.openInputStream(Uri.parse(path))!!)
                activity.isRestrictedSAFOnlyRoot(path) -> ExifInterface(activity.contentResolver.openInputStream(activity.getAndroidSAFUri(path))!!)
                else -> ExifInterface(path)
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun addExifProperties() {
        val exif = getExif()
        dateTaken = exif?.let { parseExifDate(it) } ?: 0L
        if (dateTaken != 0L) {
            addProperty(R.string.date_taken, dateTaken.formatDate(activity), GalleryR.id.properties_date_taken)
        } else if (canEditDateTaken) {
            addProperty(R.string.date_taken, "-", GalleryR.id.properties_date_taken)
        }

        if (canEditDateTaken) {
            makeEditable(GalleryR.id.properties_date_taken) {
                pickDateTime(if (dateTaken != 0L) dateTaken else lastModified) { changeDateTaken(it) }
            }
        }

        if (exif == null) {
            return
        }

        val cameraModel = exif.getExifCameraModel()
        if (cameraModel.isNotEmpty()) {
            addProperty(R.string.camera, cameraModel)
        }

        val exifString = exif.getExifProperties()
        if (exifString.isNotEmpty()) {
            addProperty(R.string.exif, exifString)
        }
    }

    private fun parseExifDate(exif: ExifInterface): Long {
        val dateTime = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL) ?: exif.getAttribute(ExifInterface.TAG_DATETIME) ?: return 0L
        return try {
            SimpleDateFormat("yyyy:MM:dd kk:mm:ss", Locale.ENGLISH).parse(dateTime)?.time ?: 0L
        } catch (e: Exception) {
            0L
        }
    }

    private fun getRow(id: Int) = mPropertyView.findViewById<LinearLayout>(id)

    private fun setValue(id: Int, value: String) {
        getRow(id)?.findViewById<MyTextView>(R.id.property_value)?.text = value
    }

    private fun makeEditable(id: Int, onClick: () -> Unit) {
        val row = getRow(id) ?: return
        row.findViewById<MyTextView>(R.id.property_value)?.apply {
            val icon = resources.getColoredDrawableWithColor(R.drawable.ic_edit_vector, activity.getProperPrimaryColor())
            val iconSize = (textSize * 1.1f).toInt()
            icon.setBounds(0, 0, iconSize, iconSize)
            setCompoundDrawablesRelative(null, null, icon, null)
            compoundDrawablePadding = resources.getDimension(R.dimen.small_margin).toInt()
        }
        row.setOnClickListener { onClick() }
    }

    private fun pickDateTime(initial: Long, callback: (Long) -> Unit) {
        val calendar = Calendar.getInstance().apply {
            timeInMillis = if (initial > 0L) initial else System.currentTimeMillis()
            set(Calendar.MILLISECOND, 0)
        }

        DatePickerDialog(
            activity, activity.getDatePickerDialogTheme(), { _, year, month, day ->
                TimePickerDialog(
                    activity, activity.getTimePickerDialogTheme(), { _, hour, minute ->
                        calendar.set(year, month, day, hour, minute)
                        callback(calendar.timeInMillis)
                    }, calendar.get(Calendar.HOUR_OF_DAY), calendar.get(Calendar.MINUTE), activity.baseConfig.use24HourFormat
                ).show()
            }, calendar.get(Calendar.YEAR), calendar.get(Calendar.MONTH), calendar.get(Calendar.DAY_OF_MONTH)
        ).show()
    }

    private fun changeLastModified(timestamp: Long) {
        ensureBackgroundThread {
            activity.updateLastModified(path, timestamp)
            val success = Math.abs(File(path).lastModified() - timestamp) < 2000
            if (success) {
                try {
                    activity.mediaDB.updateLastModified(path, timestamp)
                } catch (ignored: Exception) {
                }

                // apps can't write the date into the media index, let Android pick it up from the file
                activity.rescanPaths(arrayListOf(path))
            }

            activity.runOnUiThread {
                if (success) {
                    lastModified = timestamp
                    setValue(R.id.properties_last_modified, timestamp.formatDate(activity))
                } else {
                    activity.toast(GalleryR.string.date_change_failed)
                }
            }
        }
    }

    private fun changeDateTaken(timestamp: Long) {
        ensureBackgroundThread {
            try {
                val oldLastModified = File(path).lastModified()
                val exifDate = SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.ENGLISH).format(timestamp)
                ExifInterface(path).apply {
                    setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, exifDate)
                    setAttribute(ExifInterface.TAG_DATETIME_DIGITIZED, exifDate)
                    setAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL, null)
                    setAttribute(ExifInterface.TAG_OFFSET_TIME_DIGITIZED, null)
                    setAttribute(ExifInterface.TAG_SUBSEC_TIME_ORIGINAL, null)
                    setAttribute(ExifInterface.TAG_SUBSEC_TIME_DIGITIZED, null)
                    saveAttributes()
                }

                // saving EXIF rewrites the file, keep its original last modified date
                if (oldLastModified != 0L) {
                    activity.updateLastModified(path, oldLastModified)
                }

                activity.runOnUiThread {
                    dateTaken = timestamp
                    setValue(GalleryR.id.properties_date_taken, timestamp.formatDate(activity))
                    activity.fixDateTaken(arrayListOf(path), false)
                }
            } catch (e: Exception) {
                activity.runOnUiThread {
                    activity.showErrorToast(e)
                }
            }
        }
    }

    private fun removeEXIF() {
        ConfirmationDialog(activity, "", R.string.remove_exif_confirmation) {
            try {
                ExifInterface(path).removeValues()
                activity.toast(R.string.exif_removed)
                mPropertyView.findViewById<LinearLayout>(R.id.properties_holder).removeAllViews()
                addProperties()
            } catch (e: Exception) {
                activity.showErrorToast(e)
            }
        }
    }
}
