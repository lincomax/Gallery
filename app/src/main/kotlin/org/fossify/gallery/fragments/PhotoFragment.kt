package org.fossify.gallery.fragments

import android.annotation.SuppressLint
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.PointF
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.PictureDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.ViewConfiguration
import android.util.DisplayMetrics
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.PathInterpolator
import androidx.core.graphics.drawable.toBitmapOrNull
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat.Type
import androidx.core.view.updateLayoutParams
import androidx.exifinterface.media.ExifInterface.ORIENTATION_ROTATE_180
import androidx.exifinterface.media.ExifInterface.ORIENTATION_ROTATE_270
import androidx.exifinterface.media.ExifInterface.ORIENTATION_ROTATE_90
import androidx.exifinterface.media.ExifInterface.ORIENTATION_TRANSPOSE
import androidx.exifinterface.media.ExifInterface.ORIENTATION_TRANSVERSE
import androidx.exifinterface.media.ExifInterface.TAG_ORIENTATION
import com.alexvasilkov.gestures.GestureController
import com.alexvasilkov.gestures.State
import com.bumptech.glide.Glide
import com.bumptech.glide.Priority
import com.bumptech.glide.load.DataSource
import com.bumptech.glide.load.DecodeFormat
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.load.engine.GlideException
import com.bumptech.glide.load.resource.bitmap.Rotate
import com.bumptech.glide.request.RequestListener
import com.bumptech.glide.request.RequestOptions
import com.bumptech.glide.request.target.Target
import com.davemorrissey.labs.subscaleview.DecoderFactory
import com.davemorrissey.labs.subscaleview.ImageDecoder
import com.davemorrissey.labs.subscaleview.ImageRegionDecoder
import com.davemorrissey.labs.subscaleview.SubsamplingScaleImageView
import com.github.penfeizhou.animation.apng.APNGDrawable
import com.github.penfeizhou.animation.avif.AVIFDrawable
import com.github.penfeizhou.animation.webp.WebPDrawable
import com.squareup.picasso.Callback
import com.squareup.picasso.Picasso
import it.sephiroth.android.library.exif2.ExifInterface
import org.apache.sanselan.common.byteSources.ByteSourceInputStream
import org.apache.sanselan.formats.jpeg.JpegImageParser
import org.fossify.commons.extensions.beGone
import org.fossify.commons.extensions.beVisible
import org.fossify.commons.extensions.beVisibleIf
import org.fossify.commons.extensions.fadeIn
import org.fossify.commons.extensions.fadeOut
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getFilenameFromPath
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.getRealPathFromURI
import org.fossify.commons.extensions.isExternalStorageManager
import org.fossify.commons.extensions.isPathOnOTG
import org.fossify.commons.extensions.isVisible
import org.fossify.commons.extensions.isWebP
import org.fossify.commons.extensions.onGlobalLayout
import org.fossify.commons.extensions.portrait
import org.fossify.commons.extensions.realScreenSize
import org.fossify.commons.extensions.toast
import org.fossify.commons.helpers.DEFAULT_ANIMATION_DURATION
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.commons.helpers.isRPlus
import org.fossify.gallery.R
import org.fossify.gallery.activities.BaseViewerActivity
import org.fossify.gallery.activities.PhotoActivity
import org.fossify.gallery.activities.PhotoVideoActivity
import org.fossify.gallery.activities.ViewPagerActivity
import org.fossify.gallery.adapters.PortraitPhotosAdapter
import org.fossify.gallery.databinding.PagerPhotoItemBinding
import org.fossify.gallery.extensions.config
import org.fossify.gallery.extensions.getBottomActionsHeight
import org.fossify.gallery.extensions.isTiff
import org.fossify.gallery.extensions.sendFakeClick
import org.fossify.gallery.helpers.FileRevisions
import org.fossify.gallery.helpers.ColorModeHelper
import org.fossify.gallery.helpers.HIGH_TILE_DPI
import org.fossify.gallery.helpers.LOW_TILE_DPI
import org.fossify.gallery.helpers.MAX_ZOOM_EQUALITY_TOLERANCE
import org.fossify.gallery.helpers.MEDIUM
import org.fossify.gallery.helpers.MyGlideImageDecoder
import org.fossify.gallery.helpers.NORMAL_TILE_DPI
import org.fossify.gallery.helpers.PicassoRegionDecoder
import org.fossify.gallery.helpers.SHOULD_INIT_FRAGMENT
import org.fossify.gallery.helpers.WEIRD_TILE_DPI
import org.fossify.gallery.models.Medium
import org.fossify.gallery.svg.SvgSoftwareLayerSetter
import pl.droidsonroids.gif.InputSource
import java.io.File
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import org.fossify.gallery.helpers.MotionPhotoHelper
import org.fossify.gallery.helpers.TiffBitmapDecoder
import java.io.FileOutputStream
import java.util.Locale
import kotlin.math.abs
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos

class PhotoFragment : ViewPagerFragment() {
    private val DEFAULT_DOUBLE_TAP_ZOOM = 2f
    private val ZOOMABLE_VIEW_LOAD_DELAY = 100L
    private val QUICK_VIEW_IDLE_DELAY = 60L
    private val SAME_ASPECT_RATIO_THRESHOLD = 0.01

    // motion previews end at the moment the photo was taken, slowing down and fading into the photo
    private val MOTION_PREVIEW_MAX_LENGTH_US = 750_000L
    private val MOTION_PREVIEW_STRETCH = 1.1f
    private val MOTION_PREVIEW_FADE_LEAD = 100L
    private val MOTION_PREVIEW_FADE_DURATION = 400L
    private val MOTION_PREVIEW_MIN_SLOPE = 0.1f

    // devices with good displays, but the rest of the hardware not good enough for them
    private val WEIRD_DEVICES = arrayListOf(
        "motorola xt1685",
        "google nexus 5x"
    )

    var mCurrentRotationDegrees = 0
    private var mIsFragmentVisible = false
    private var mIsFullscreen = false
    private var mWasInit = false
    private var mIsPanorama = false
    private var mIsSubsamplingVisible = false    // checking view.visibility is unreliable, use an extra variable for it
    private var mShouldResetImage = false
    private var mCurrentPortraitPhotoPath = ""
    private var mOriginalPath = ""
    private var mLoadedStamp = Triple(0L, 0L, 0)
    private var mImageOrientation = -1
    private var mLoadZoomableViewHandler = Handler()
    private var mScreenWidth = 0
    private var mScreenHeight = 0
    private var mCurrentGestureViewZoom = 1f
    private var mInitialZoom = 1f
    private var mHasInitialZoom = false

    // the quick version of the photo can be zoomed until the full quality one is loaded and takes over at the same zoom
    private var mIsFullQualityReady = false
    private var mIsFullQualityShown = false
    private var mIsTouchingQuickView = false
    private var mQuickViewX = 0f
    private var mQuickViewY = 0f
    private var mQuickViewChangedAt = 0L
    private val mShowFullQualityHandler = Handler(Looper.getMainLooper())
    private var mTiffPage = 0
    private var mTiffPageCount = 1
    var isMotionPhoto = false
        private set
    private var mMotionPlayer: ExoPlayer? = null
    private var mIsMotionHold = false
    private var mMotionHoldX = 0f
    private var mMotionHoldY = 0f
    private val mMotionHandler = Handler(Looper.getMainLooper())
    private var mMotionLoop = false
    private var mMotionGeneration = 0
    private var mMotionVideo: File? = null
    private var mIsMotionPreview = false
    private var mMotionPhotoTimestampUs = 0L
    private var mMotionPreviewFrame: Bitmap? = null
    private var mIsLoadingMotionPreviewFrame = false
    private var mMotionPreviewStartedAt = 0L
    private var mMotionPreviewTime = 0f
    private var mMotionPreviewProgress = 0f
    private val mMotionPreviewInterpolator = PathInterpolator(0f, 0f, 0.67f, 1f)
    private val mMotionPreviewRunnable = Runnable { updateMotionPreview() }
    private val mMotionHoldRunnable = Runnable {
        if (mIsMotionPreview) {
            cancelMotion()
        }

        if (mMotionPlayer == null) {
            mIsMotionHold = true
            startMotion(loop = false)
        }
    }

    private var mStoredShowExtendedDetails = false
    private var mStoredHideExtendedDetails = false
    private var mStoredAllowDeepZoomableImages = false
    private var mStoredShowHighestQuality = false
    private var mStoredExtendedDetails = 0

    private lateinit var mView: ViewGroup
    private lateinit var binding: PagerPhotoItemBinding
    private lateinit var mMedium: Medium

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val context = requireContext()
        val activity = requireActivity()
        val arguments = requireArguments()

        binding = PagerPhotoItemBinding.inflate(inflater, container, false)
        mView = binding.root
        if (!arguments.getBoolean(SHOULD_INIT_FRAGMENT, true)) {
            return mView
        }

        mMedium = arguments.getSerializable(MEDIUM) as Medium
        mOriginalPath = mMedium.path

        binding.apply {
            subsamplingView.setOnClickListener { photoClicked() }
            gesturesView.setOnClickListener { photoClicked() }
            gifView.setOnClickListener { photoClicked() }
            instantPrevItem.setOnClickListener { listener?.goToPrevItem() }
            instantNextItem.setOnClickListener { listener?.goToNextItem() }
            panoramaOutline.setOnClickListener { openPanorama() }
            tiffPagePrevious.setOnClickListener { showTiffPage(mTiffPage - 1) }
            tiffPageNext.setOnClickListener { showTiffPage(mTiffPage + 1) }

            instantPrevItem.parentView = container
            instantNextItem.parentView = container

            photoBrightnessController.initialize(activity, slideInfo, true, container, singleTap = { x, y ->
                mView.apply {
                    if (subsamplingView.isVisible()) {
                        subsamplingView.sendFakeClick(x, y)
                    } else {
                        gesturesView.sendFakeClick(x, y)
                    }
                }
            })

            gifView.setOnTouchListener { v, event ->
                if (context.config.allowDownGesture && gifViewFrame.controller.state.zoom == 1f) handleEvent(event)
                false
            }

            setupGesturesViewStateListener()
            gesturesView.setOnTouchListener { v, event ->
                handleMotionTouch(event)
                handleQuickViewTouch(event)
                val allowDownGesture = context.config.allowDownGesture
                if (allowDownGesture && abs(mCurrentGestureViewZoom - mInitialZoom) < MAX_ZOOM_EQUALITY_TOLERANCE) {
                    handleEvent(event)
                }
                false
            }

            subsamplingView.setOnTouchListener { v, event ->
                if (!mIsFullQualityShown) {
                    gesturesView.dispatchTouchEvent(event)
                    return@setOnTouchListener true
                }

                handleMotionTouch(event)
                if (subsamplingView.isZoomedOut() && context.config.allowDownGesture) handleEvent(event)
                false
            }
        }

        ViewCompat.setOnApplyWindowInsetsListener(binding.photoHolder) { _, insets ->
            val system = insets.getInsetsIgnoringVisibility(Type.systemBars())
            binding.bottomActionsDummy.updateLayoutParams<ViewGroup.LayoutParams> {
                height = resources.getBottomActionsHeight() + system.bottom
            }
            insets
        }

        checkScreenDimensions()
        storeStateVariables()
        if (!mIsFragmentVisible && activity is PhotoActivity) {
            mIsFragmentVisible = true
        }

        if (mMedium.path.startsWith("content://") && !mMedium.path.startsWith("content://mms/")) {
            mMedium.path = requireContext().getRealPathFromURI(Uri.parse(mOriginalPath)) ?: mMedium.path
            if (isRPlus() && !isExternalStorageManager() && mMedium.path.startsWith("/storage/") && mMedium.isHidden()) {
                mMedium.path = mOriginalPath
            }

            if (mMedium.path.isEmpty()) {
                var out: FileOutputStream? = null
                try {
                    var inputStream = requireContext().contentResolver.openInputStream(Uri.parse(mOriginalPath))
                    val exif = ExifInterface()
                    exif.readExif(inputStream, ExifInterface.Options.OPTION_ALL)
                    val tag = exif.getTag(ExifInterface.TAG_ORIENTATION)
                    val orientation = tag?.getValueAsInt(-1) ?: -1
                    inputStream = requireContext().contentResolver.openInputStream(Uri.parse(mOriginalPath))
                    val original = BitmapFactory.decodeStream(inputStream)
                    val rotated = rotateViaMatrix(original, orientation)
                    exif.setTagValue(ExifInterface.TAG_ORIENTATION, 1)
                    exif.removeCompressedThumbnail()

                    val file = File(requireContext().externalCacheDir, Uri.parse(mOriginalPath).lastPathSegment)
                    out = FileOutputStream(file)
                    rotated.compress(Bitmap.CompressFormat.JPEG, 100, out)
                    mMedium.path = file.absolutePath
                } catch (e: Exception) {
                    requireActivity().toast(org.fossify.commons.R.string.unknown_error_occurred)
                    return mView
                } finally {
                    out?.close()
                }
            }
        }

        mIsFullscreen = listener?.isFullScreen() == true
        if (mIsFullscreen) {
            binding.bottomActionsDummy.beGone()
        }
        mLoadedStamp = getFileStamp()
        loadImage()
        initExtendedDetails()
        checkIfMotionPhoto()
        checkTiffPages()
        mWasInit = true
        updateInstantSwitchWidths()

        // TODO: Implement panorama using a FOSS library
        // ensureBackgroundThread {
        //      checkIfPanorama()
        // }

        return mView
    }

    override fun onPause() {
        super.onPause()
        cancelMotion()
        activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        storeStateVariables()
    }

    override fun onResume() {
        super.onResume()
        val config = requireContext().config
        if (mWasInit && (config.showExtendedDetails != mStoredShowExtendedDetails || config.extendedDetails != mStoredExtendedDetails)) {
            initExtendedDetails()
        }

        if (mWasInit && !reloadIfFileChanged()) {
            if (config.allowZoomingImages != mStoredAllowDeepZoomableImages || config.showHighestQuality != mStoredShowHighestQuality) {
                mIsSubsamplingVisible = false
                binding.subsamplingView.beGone()
                loadImage()
            } else if (mMedium.isGIF()) {
                loadGif()
            } else if (mIsSubsamplingVisible && mShouldResetImage) {
                binding.subsamplingView.onGlobalLayout {
                    binding.subsamplingView.resetView()
                }
            }
            mShouldResetImage = false
        }

        val keepScreenOn = config.keepScreenOn
        val allowPhotoGestures = config.allowPhotoGestures
        val allowInstantChange = config.allowInstantChange

        binding.apply {
            photoBrightnessController.beVisibleIf(allowPhotoGestures)
            instantPrevItem.beVisibleIf(allowInstantChange)
            instantNextItem.beVisibleIf(allowInstantChange)
        }

        if (keepScreenOn) {
            activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }

        reapplyColorModeIfNeeded()
        storeStateVariables()
        if (mIsFragmentVisible && isMotionOn()) {
            onMotionPhotoShown()
        }
        prepareMotionPreview()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        cancelMotion()
        mShowFullQualityHandler.removeCallbacksAndMessages(null)
        if (activity?.isDestroyed == false) {
            binding.subsamplingView.recycle()

            try {
                if (context != null) {
                    Glide.with(requireContext()).clear(binding.gesturesView)
                }
            } catch (ignored: Exception) {
            }
        }

        mLoadZoomableViewHandler.removeCallbacksAndMessages(null)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (!mWasInit) {
            return
        }

        // avoid GIFs being skewed, played in wrong aspect ratio
        if (mMedium.isGIF()) {
            mView.onGlobalLayout {
                if (activity != null) {
                    measureScreen()
                    Handler().postDelayed({
                        binding.gifViewFrame.controller.resetState()
                        loadGif()
                    }, 50)
                }
            }
        } else {
            hideZoomableView()
            loadImage()
        }

        measureScreen()
        initExtendedDetails()
        updateInstantSwitchWidths()
        mShouldResetImage = true
    }

    override fun setMenuVisibility(menuVisible: Boolean) {
        super.setMenuVisibility(menuVisible)
        mIsFragmentVisible = menuVisible
        if (menuVisible) {
            onMotionPhotoShown()
        } else {
            cancelMotion()
        }

        if (mWasInit) {
            val isNotAnimatedContent =
                !mMedium.isGIF() && !mMedium.isApng() && !mMedium.isAvif() && !mMedium.isWebP()
            if (isNotAnimatedContent) {
                photoFragmentVisibilityChanged(menuVisible)
            }
        }
    }

    private fun getFileStamp(): Triple<Long, Long, Int> {
        val file = File(mMedium.path)
        return Triple(file.lastModified(), file.length(), FileRevisions.get(mMedium.path))
    }

    // the photo can be changed by an editor or a saved rotation while its page stays loaded
    fun reloadIfFileChanged(): Boolean {
        if (!mWasInit || view == null) {
            return false
        }

        val stamp = getFileStamp()
        if (stamp.first == 0L || stamp == mLoadedStamp) {
            return false
        }

        // changed outside of the app, make sure thumbnails get updated too
        if (stamp.third == mLoadedStamp.third) {
            FileRevisions.bump(mMedium.path)
        }

        mLoadedStamp = getFileStamp()
        cancelMotion()
        isMotionPhoto = false
        mMotionVideo = null
        mMotionPhotoTimestampUs = 0L
        mMotionPreviewFrame = null
        mTiffPage = 0
        mTiffPageCount = 1
        binding.tiffPagesHolder.beGone()
        mCurrentRotationDegrees = 0
        mImageOrientation = -1
        mLoadZoomableViewHandler.removeCallbacksAndMessages(null)
        mShowFullQualityHandler.removeCallbacksAndMessages(null)
        mIsSubsamplingVisible = false
        binding.subsamplingView.recycle()
        binding.subsamplingView.beGone()
        binding.gesturesView.controller.resetState()
        loadImage()
        initExtendedDetails()
        checkIfMotionPhoto()
        checkTiffPages()
        (activity as? org.fossify.gallery.activities.ViewPagerActivity)?.refreshMenuItems()
        return true
    }

    private fun storeStateVariables() {
        requireContext().config.apply {
            mStoredShowExtendedDetails = showExtendedDetails
            mStoredHideExtendedDetails = hideExtendedDetails
            mStoredAllowDeepZoomableImages = allowZoomingImages
            mStoredShowHighestQuality = showHighestQuality
            mStoredExtendedDetails = extendedDetails
        }
    }

    private fun checkScreenDimensions() {
        if (mScreenWidth == 0 || mScreenHeight == 0) {
            measureScreen()
        }
    }

    private fun measureScreen() {
        val metrics = DisplayMetrics()
        activity?.windowManager?.defaultDisplay?.getRealMetrics(metrics)
        mScreenWidth = metrics.widthPixels
        mScreenHeight = metrics.heightPixels
    }

    private fun photoFragmentVisibilityChanged(isVisible: Boolean) {
        if (isVisible) {
            applyProperColorMode(binding.gesturesView.drawable)
            scheduleZoomableView()
        } else {
            hideZoomableView()
            ColorModeHelper.resetColorMode(activity)
        }
    }

    private fun degreesForRotation(orientation: Int) = when (orientation) {
        ORIENTATION_ROTATE_270, ORIENTATION_TRANSPOSE -> 270
        ORIENTATION_ROTATE_180 -> 180
        ORIENTATION_ROTATE_90, ORIENTATION_TRANSVERSE -> 90
        else -> 0
    }

    private fun rotateViaMatrix(original: Bitmap, orientation: Int): Bitmap {
        val degrees = degreesForRotation(orientation).toFloat()
        return if (degrees == 0f) {
            original
        } else {
            val matrix = Matrix()
            matrix.setRotate(degrees)
            Bitmap.createBitmap(original, 0, 0, original.width, original.height, matrix, true)
        }
    }

    private fun loadImage() {
        mHasInitialZoom = false
        checkScreenDimensions()

        if (mMedium.isPortrait() && context != null) {
            showPortraitStripe()
        }

        ensureBackgroundThread {
            mImageOrientation = getImageOrientation()
            activity?.runOnUiThread {
                when {
                    mMedium.isGIF() -> loadGif()
                    mMedium.isSVG() -> loadSVG()
                    mMedium.isApng() -> loadAPNG()
                    mMedium.isAvif() -> loadAVIF()
                    else -> loadBitmap()
                }
            }
        }
    }

    private fun loadGif() {
        try {
            val pathToLoad = getPathToLoad(mMedium)
            val source = if (pathToLoad.startsWith("content://") || pathToLoad.startsWith("file://")) {
                InputSource.UriSource(requireContext().contentResolver, Uri.parse(pathToLoad))
            } else {
                InputSource.FileSource(pathToLoad)
            }

            binding.apply {
                gesturesView.beGone()
                gifViewFrame.beVisible()
                ensureBackgroundThread {
                    gifView.setInputSource(source)
                }
            }
        } catch (e: Exception) {
            loadBitmap()
        } catch (e: OutOfMemoryError) {
            loadBitmap()
        }
    }

    private fun loadSVG() {
        if (context != null) {
            Glide.with(requireContext())
                .`as`(PictureDrawable::class.java)
                .listener(SvgSoftwareLayerSetter())
                .load(mMedium.path)
                .into(binding.gesturesView)
        }
    }

    private fun loadAPNG() {
        if (context != null) {
            val drawable = APNGDrawable.fromFile(mMedium.path)
            binding.gesturesView.setImageDrawable(drawable)
        }
    }

    private fun loadAVIF() {
        if (context != null) {
            val drawable = AVIFDrawable.fromFile(mMedium.path)
            if (drawable.intrinsicWidth == 0 || drawable.intrinsicHeight == 0) {
                loadBitmap()
                return
            }

            binding.gesturesView.setImageDrawable(drawable)
        }
    }

    private fun loadBitmap(addZoomableView: Boolean = true) {
        mHasInitialZoom = false
        if (context == null) return
        val path = getFilePathToShow()
        if (path.isWebP()) {
            val drawable = WebPDrawable.fromFile(path)
            if (drawable.intrinsicWidth == 0) {
                loadWithGlide(path, addZoomableView)
            } else {
                binding.gesturesView.setImageDrawable(drawable)
            }
        } else {
            loadWithGlide(path, addZoomableView)
        }
    }

    private fun loadWithGlide(path: String, addZoomableView: Boolean) {
        val priority = if (mIsFragmentVisible) Priority.IMMEDIATE else Priority.NORMAL
        val options = RequestOptions()
            .signature(mMedium.getKey())
            .format(DecodeFormat.PREFER_ARGB_8888)
            .priority(priority)
            .diskCacheStrategy(DiskCacheStrategy.RESOURCE)
            .fitCenter()
            .run {
                if (path.isTiff()) set(TiffBitmapDecoder.PAGE, mTiffPage) else this
            }
            .run {
                if (mCurrentRotationDegrees != 0) {
                    transform(Rotate(mCurrentRotationDegrees))
                        .diskCacheStrategy(DiskCacheStrategy.NONE)
                } else {
                    this
                }
            }

        Glide.with(requireContext())
            .load(path)
            .apply(options)
            .listener(object : RequestListener<Drawable> {
                override fun onLoadFailed(e: GlideException?, model: Any?, target: Target<Drawable>, isFirstResource: Boolean): Boolean {
                    resetColorModeIfVisible()
                    if (activity != null && !activity!!.isDestroyed && !activity!!.isFinishing) {
                        tryLoadingWithPicasso(addZoomableView)
                    }
                    return false
                }

                override fun onResourceReady(
                    resource: Drawable,
                    model: Any,
                    target: Target<Drawable>,
                    dataSource: DataSource,
                    isFirstResource: Boolean
                ): Boolean {
                    applyProperColorMode(resource)
                    if (mIsFragmentVisible && addZoomableView) {
                        scheduleZoomableView()
                    }
                    return false
                }
            }).into(binding.gesturesView)
    }

    private fun tryLoadingWithPicasso(addZoomableView: Boolean) {
        var pathToLoad = if (getFilePathToShow().startsWith("content://")) getFilePathToShow() else "file://${getFilePathToShow()}"
        pathToLoad = pathToLoad.replace("%", "%25").replace("#", "%23")

        try {
            val picasso = Picasso.get()
                .load(pathToLoad)
                .centerInside()
                .stableKey(mMedium.getSignature())
                .resize(mScreenWidth, mScreenHeight)

            if (mCurrentRotationDegrees != 0) {
                picasso.rotate(mCurrentRotationDegrees.toFloat())
            } else {
                degreesForRotation(mImageOrientation).toFloat()
            }

            picasso.into(binding.gesturesView, object : Callback {
                override fun onSuccess() {
                    applyProperColorMode(binding.gesturesView.drawable)
                    if (mIsFragmentVisible && addZoomableView) {
                        scheduleZoomableView()
                    }
                }

                override fun onError(e: Exception?) {
                    resetColorModeIfVisible()
                    if (mMedium.path != mOriginalPath) {
                        mMedium.path = mOriginalPath
                        loadImage()
                        // TODO: Implement panorama using a FOSS library
                        // checkIfPanorama()
                    } else {
                        binding.errorMessageHolder.errorMessage.apply {
                            setTextColor(if (context.config.blackBackground) Color.WHITE else context.getProperTextColor())
                            fadeIn()
                        }
                    }
                }
            })
        } catch (ignored: Exception) {
        }
    }

    private fun setupGesturesViewStateListener() {
        binding.gesturesView.controller.addOnStateChangeListener(object : GestureController.OnStateChangeListener {
            override fun onStateChanged(state: State) {
                val settings = binding.gesturesView.controller.settings
                if (settings.hasImageSize() && settings.hasViewportSize() && !mHasInitialZoom) {
                    val zoomByWidth = settings.viewportWidth.toFloat() / settings.imageWidth
                    val zoomByHeight = settings.viewportHeight.toFloat() / settings.imageHeight
                    val fitZoom = maxOf(zoomByWidth, zoomByHeight)
                    mInitialZoom = state.zoom
                    var target = fitZoom
                    if (abs(target - mInitialZoom) < MAX_ZOOM_EQUALITY_TOLERANCE) {
                        target = mInitialZoom * DEFAULT_DOUBLE_TAP_ZOOM
                    }
                    settings.doubleTapZoom = target.coerceAtMost(settings.maxZoom)
                    mHasInitialZoom = true
                }

                mCurrentGestureViewZoom = state.zoom
                mQuickViewX = state.x
                mQuickViewY = state.y
                mQuickViewChangedAt = SystemClock.uptimeMillis()
            }
        })
    }

    private fun showPortraitStripe() {
        val files = File(mMedium.parentPath).listFiles()?.toMutableList() as? ArrayList<File>
        if (files != null) {
            val screenWidth = requireContext().realScreenSize.x
            val itemWidth =
                resources.getDimension(R.dimen.portrait_photos_stripe_height).toInt() + resources.getDimension(org.fossify.commons.R.dimen.one_dp)
                    .toInt()
            val sideWidth = screenWidth / 2 - itemWidth / 2
            val fakeItemsCnt = ceil(sideWidth / itemWidth.toDouble()).toInt()

            val paths = fillPhotoPaths(files, fakeItemsCnt)
            var curWidth = itemWidth
            while (curWidth < screenWidth) {
                curWidth += itemWidth
            }

            val sideElementWidth = curWidth - screenWidth
            val adapter = PortraitPhotosAdapter(requireContext(), paths, sideElementWidth) { position, x ->
                if (mIsFullscreen) {
                    return@PortraitPhotosAdapter
                }

                binding.photoPortraitStripe.smoothScrollBy((x + itemWidth / 2) - screenWidth / 2, 0)
                if (paths[position] != mCurrentPortraitPhotoPath) {
                    mCurrentPortraitPhotoPath = paths[position]
                    hideZoomableView()
                    loadBitmap()
                }
            }

            binding.photoPortraitStripe.adapter = adapter

            val coverIndex = getCoverImageIndex(paths)
            if (coverIndex != -1) {
                mCurrentPortraitPhotoPath = paths[coverIndex]
                setupStripeUpListener(adapter, screenWidth, itemWidth)

                binding.photoPortraitStripe.onGlobalLayout {
                    binding.photoPortraitStripe.scrollBy((coverIndex - fakeItemsCnt) * itemWidth, 0)
                    adapter.setCurrentPhoto(coverIndex)
                    binding.photoPortraitStripeWrapper.beVisible()
                    if (mIsFullscreen) {
                        binding.photoPortraitStripeWrapper.alpha = 0f
                    }
                }
            }
        }
    }

    private fun fillPhotoPaths(files: ArrayList<File>, fakeItemsCnt: Int): ArrayList<String> {
        val paths = ArrayList<String>()
        for (i in 0 until fakeItemsCnt) {
            paths.add("")
        }

        files.forEach {
            paths.add(it.absolutePath)
        }

        for (i in 0 until fakeItemsCnt) {
            paths.add("")
        }
        return paths
    }

    private fun getCoverImageIndex(paths: ArrayList<String>): Int {
        var coverIndex = -1
        paths.forEachIndexed { index, path ->
            if (path.contains("cover", true)) {
                coverIndex = index
            }
        }

        if (coverIndex == -1) {
            paths.forEachIndexed { index, path ->
                if (path.isNotEmpty()) {
                    coverIndex = index
                }
            }
        }
        return coverIndex
    }

    private fun setupStripeUpListener(adapter: PortraitPhotosAdapter, screenWidth: Int, itemWidth: Int) {
        binding.photoPortraitStripe.setOnTouchListener { v, event ->
            if (event.action == MotionEvent.ACTION_UP || event.action == MotionEvent.ACTION_CANCEL) {
                var closestIndex = -1
                var closestDistance = Integer.MAX_VALUE
                val center = screenWidth / 2
                for ((key, value) in adapter.views) {
                    val distance = Math.abs(value.x.toInt() + itemWidth / 2 - center)
                    if (distance < closestDistance) {
                        closestDistance = distance
                        closestIndex = key
                    }
                }

                Handler().postDelayed({
                    adapter.performClickOn(closestIndex)
                }, 100)
            }
            false
        }
    }

    private fun getFilePathToShow() = if (mMedium.isPortrait()) mCurrentPortraitPhotoPath else getPathToLoad(mMedium)

    private fun openPanorama() {
        TODO("Panorama is not yet implemented.")
    }

    private fun scheduleZoomableView() {
        mLoadZoomableViewHandler.removeCallbacksAndMessages(null)
        mLoadZoomableViewHandler.postDelayed({
            if (mIsFragmentVisible && context?.config?.allowZoomingImages == true && (mMedium.isImage() || mMedium.isPortrait()) && !mIsSubsamplingVisible && !mMedium.path.isTiff()) {
                addZoomableView()
            }
        }, ZOOMABLE_VIEW_LOAD_DELAY)
    }

    private fun handleQuickViewTouch(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                mIsTouchingQuickView = true
                mShowFullQualityHandler.removeCallbacksAndMessages(null)
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                mIsTouchingQuickView = false
                // leave time for a double tap
                showFullQualityDelayed(ViewConfiguration.getDoubleTapTimeout().toLong())
            }
        }
    }

    private fun showFullQualityDelayed(delay: Long) {
        mShowFullQualityHandler.removeCallbacksAndMessages(null)
        mShowFullQualityHandler.postDelayed({ tryShowingFullQuality() }, delay)
    }

    private fun tryShowingFullQuality() {
        if (!mIsFullQualityReady || mIsFullQualityShown || mIsTouchingQuickView) {
            return
        }

        if (abs(mCurrentGestureViewZoom - mInitialZoom) < MAX_ZOOM_EQUALITY_TOLERANCE) {
            showFullQuality()
            return
        }

        // wait until the quick version stops moving
        if (SystemClock.uptimeMillis() - mQuickViewChangedAt < QUICK_VIEW_IDLE_DELAY) {
            showFullQualityDelayed(QUICK_VIEW_IDLE_DELAY)
            return
        }

        val settings = binding.gesturesView.controller.settings
        if (!settings.hasImageSize() || !settings.hasViewportSize()) {
            showFullQuality()
            return
        }

        // move the full quality version to the same spot while it is still hidden, then show it
        binding.subsamplingView.apply {
            val isSideways = orientation % 180 != 0
            val fullWidth = if (isSideways) sHeight else sWidth
            val fullHeight = if (isSideways) sWidth else sHeight
            val center = PointF(
                (settings.viewportWidth / 2f - mQuickViewX) / (mCurrentGestureViewZoom * settings.imageWidth) * fullWidth,
                (settings.viewportHeight / 2f - mQuickViewY) / (mCurrentGestureViewZoom * settings.imageHeight) * fullHeight
            )
            val fullScale = (mCurrentGestureViewZoom * settings.imageWidth / fullWidth).coerceAtMost(maxScale)
            AnimationBuilder(center, fullScale).apply {
                duration = 1L
                start()
            }
        }

        mShowFullQualityHandler.removeCallbacksAndMessages(null)
        mShowFullQualityHandler.postDelayed({ showFullQuality() }, QUICK_VIEW_IDLE_DELAY)
    }

    private fun showFullQuality() {
        mShowFullQualityHandler.removeCallbacksAndMessages(null)
        mIsFullQualityShown = true
        binding.subsamplingView.alpha = 1f
        binding.gesturesView.controller.resetState()
    }

    private fun addZoomableView() {
        val rotation = degreesForRotation(mImageOrientation)
        mIsSubsamplingVisible = true
        mIsFullQualityReady = false
        mIsFullQualityShown = false
        val config = requireContext().config
        val showHighestQuality = config.showHighestQuality
        val minTileDpi = if (showHighestQuality) -1 else getMinTileDpi()

        val bitmapDecoder = object : DecoderFactory<ImageDecoder> {
            override fun make() = MyGlideImageDecoder(rotation, mMedium.getKey())
        }

        val regionDecoder = object : DecoderFactory<ImageRegionDecoder> {
            override fun make() = PicassoRegionDecoder(showHighestQuality, mScreenWidth, mScreenHeight, minTileDpi)
        }

        var newOrientation = (rotation + mCurrentRotationDegrees) % 360
        if (newOrientation < 0) {
            newOrientation += 360
        }

        binding.subsamplingView.apply {
            setMaxTileSize(if (showHighestQuality) Integer.MAX_VALUE else 4096)
            setMinimumTileDpi(minTileDpi)
            background = ColorDrawable(Color.TRANSPARENT)
            bitmapDecoderFactory = bitmapDecoder
            regionDecoderFactory = regionDecoder
            maxScale = 10f
            alpha = 0f
            beVisible()
            rotationEnabled = config.allowRotatingWithGestures
            isOneToOneZoomEnabled = config.allowOneToOneZoom
            orientation = newOrientation
            setImage(getFilePathToShow())

            onImageEventListener = object : SubsamplingScaleImageView.OnImageEventListener {
                override fun onReady() {
                    background = ColorDrawable(
                        if (config.blackBackground) {
                            Color.BLACK
                        } else {
                            context.getProperBackgroundColor()
                        }
                    )

                    val useWidth = if (mImageOrientation == ORIENTATION_ROTATE_90 || mImageOrientation == ORIENTATION_ROTATE_270) sHeight else sWidth
                    val useHeight = if (mImageOrientation == ORIENTATION_ROTATE_90 || mImageOrientation == ORIENTATION_ROTATE_270) sWidth else sHeight
                    doubleTapZoomScale = getDoubleTapZoomScale(useWidth, useHeight)
                    mIsFullQualityReady = true
                    showFullQualityDelayed(0L)
                }

                override fun onImageLoadError(e: Exception) {
                    background = ColorDrawable(Color.TRANSPARENT)
                    mIsSubsamplingVisible = false
                    beGone()
                }

                override fun onImageRotation(degrees: Int) {
                    val fullRotation = (rotation + degrees) % 360
                    val useWidth = if (fullRotation == 90 || fullRotation == 270) sHeight else sWidth
                    val useHeight = if (fullRotation == 90 || fullRotation == 270) sWidth else sHeight
                    doubleTapZoomScale = getDoubleTapZoomScale(useWidth, useHeight)
                    mCurrentRotationDegrees = (mCurrentRotationDegrees + degrees) % 360
                    loadBitmap(false)

                    // ugly, but it works
                    (activity as? ViewPagerActivity)?.refreshMenuItems()
                    (activity as? PhotoVideoActivity)?.refreshMenuItems()
                }

                override fun onUpEvent() {
                    mShouldResetImage = false
                }
            }
        }
    }

    private fun getMinTileDpi(): Int {
        val metrics = resources.displayMetrics
        val averageDpi = (metrics.xdpi + metrics.ydpi) / 2
        val device = "${Build.BRAND} ${Build.MODEL}".lowercase(Locale.getDefault())
        return when {
            WEIRD_DEVICES.contains(device) -> WEIRD_TILE_DPI
            averageDpi > 400 -> HIGH_TILE_DPI
            averageDpi > 300 -> NORMAL_TILE_DPI
            else -> LOW_TILE_DPI
        }
    }

    private fun checkIfPanorama() {
        mIsPanorama = try {
            if (mMedium.path.startsWith("content:/")) {
                requireContext().contentResolver.openInputStream(Uri.parse(mMedium.path))
            } else {
                File(mMedium.path).inputStream()
            }.use {
                val imageParser = JpegImageParser().getXmpXml(ByteSourceInputStream(it, mMedium.name), HashMap<String, Any>())
                imageParser.contains("GPano:UsePanoramaViewer=\"True\"", true) ||
                    imageParser.contains("<GPano:UsePanoramaViewer>True</GPano:UsePanoramaViewer>", true) ||
                    imageParser.contains("GPano:FullPanoWidthPixels=") ||
                    imageParser.contains("GPano:ProjectionType>Equirectangular")
            }
        } catch (e: Exception) {
            false
        } catch (e: OutOfMemoryError) {
            false
        }

        activity?.runOnUiThread {
            binding.panoramaOutline.beVisibleIf(mIsPanorama)
            if (mIsFullscreen) {
                binding.panoramaOutline.alpha = 0f
            }
        }
    }

    // multi-page TIFFs get a page control, swiping still moves between files
    private fun checkTiffPages() {
        val path = mMedium.path
        if (!path.isTiff() || path.startsWith("content://")) {
            return
        }

        ensureBackgroundThread {
            val pageCount = TiffBitmapDecoder.getPageCount(path)
            activity?.runOnUiThread {
                if (pageCount > 1 && isAdded && view != null) {
                    mTiffPageCount = pageCount
                    binding.tiffPagesHolder.apply {
                        beVisible()
                        alpha = if (mIsFullscreen) 0f else 1f
                    }
                    updateTiffPageControl()
                }
            }
        }
    }

    private fun showTiffPage(page: Int) {
        if (page < 0 || page >= mTiffPageCount || page == mTiffPage) {
            return
        }

        mTiffPage = page
        updateTiffPageControl()
        loadBitmap(false)
    }

    private fun updateTiffPageControl() {
        binding.apply {
            tiffPageLabel.text = "${mTiffPage + 1} / $mTiffPageCount"
            tiffPagePrevious.alpha = if (mTiffPage > 0) 1f else 0.4f
            tiffPageNext.alpha = if (mTiffPage < mTiffPageCount - 1) 1f else 0.4f
        }
    }

    private fun checkIfMotionPhoto() {
        val path = mMedium.path
        if (!mMedium.isImage() || !MotionPhotoHelper.isPossibleMotionPhoto(path)) {
            return
        }

        val context = context?.applicationContext ?: return
        ensureBackgroundThread {
            // copy the video out right away, so it can start as soon as the photo is shown
            val video = MotionPhotoHelper.extractVideo(context, path)
            val timestampUs = if (video != null) MotionPhotoHelper.getPhotoTimestampUs(path) else 0L
            activity?.runOnUiThread {
                if (video != null && isAdded && view != null) {
                    mMotionVideo = video
                    mMotionPhotoTimestampUs = timestampUs
                    isMotionPhoto = true
                    if (mIsFragmentVisible) {
                        (activity as? org.fossify.gallery.activities.ViewPagerActivity)?.refreshMenuItems()
                        onMotionPhotoShown()
                    } else {
                        prepareMotionPreview()
                    }
                }
            }
        }
    }

    // Motion is switched on and off with the top bar button and stays on while swiping, until the viewer is closed
    private fun isMotionOn() = (activity as? org.fossify.gallery.activities.ViewPagerActivity)?.isMotionOn == true

    private fun canPreviewMotion(): Boolean {
        return isMotionPhoto && mMotionPhotoTimestampUs >= 1000L && mCurrentRotationDegrees == 0 &&
            !isMotionOn() && context?.config?.showMotionPreviews == true
    }

    private fun getMotionPreviewStartUs() = (mMotionPhotoTimestampUs - MOTION_PREVIEW_MAX_LENGTH_US).coerceAtLeast(0L)

    /** Covers a photo that isn't on the screen yet with the first frame of its preview, so swiping to it goes right into the clip. */
    fun prepareMotionPreview() {
        if (!::binding.isInitialized || view == null || mIsFragmentVisible || mMotionPlayer != null) {
            return
        }

        if (!canPreviewMotion()) {
            hideMotionVideo()
            return
        }

        val frame = mMotionPreviewFrame
        if (frame != null) {
            binding.motionPreviewFrame.setImageBitmap(frame)
            binding.motionPreviewFrame.beVisible()
            binding.motionVideoHolder.apply {
                animate().cancel()
                setBackgroundColor(getViewerBackgroundColor())
                alpha = 1f
                beVisible()
            }
            return
        }

        val video = mMotionVideo ?: return
        if (mIsLoadingMotionPreviewFrame) {
            return
        }

        mIsLoadingMotionPreviewFrame = true
        val startUs = getMotionPreviewStartUs()
        ensureBackgroundThread {
            val newFrame = MotionPhotoHelper.getVideoFrame(video, startUs)
            mMotionHandler.post {
                mIsLoadingMotionPreviewFrame = false
                // skip if the file was changed in the meantime
                if (newFrame != null && video == mMotionVideo && isAdded) {
                    mMotionPreviewFrame = newFrame
                    prepareMotionPreview()
                }
            }
        }
    }

    private fun getViewerBackgroundColor(): Int {
        val context = requireContext()
        return if (context.config.blackBackground) Color.BLACK else context.getProperBackgroundColor()
    }

    // with Motion on the clip loops, otherwise its last moments before the photo was taken play once as a preview
    private fun onMotionPhotoShown() {
        if (!isMotionPhoto || !mIsFragmentVisible || mMotionPlayer != null) {
            return
        }

        if (isMotionOn()) {
            startMotion(loop = true)
        } else if (canPreviewMotion()) {
            startMotion(loop = false, preview = true)
        } else {
            hideMotionVideo()
        }
    }

    /** Called when the Motion button in the top bar is tapped. */
    fun motionToggled(isOn: Boolean) {
        if (!isMotionPhoto) {
            return
        }

        if (isOn) {
            if (mIsMotionPreview) {
                cancelMotion()
            }

            val player = mMotionPlayer
            if (player != null) {
                // the clip is already playing, just keep it going
                mIsMotionHold = false
                mMotionLoop = true
                player.repeatMode = Player.REPEAT_MODE_ONE
            } else {
                startMotion(loop = true)
            }
        } else {
            cancelMotion()
        }
    }

    // touching and holding the photo plays the clip until the finger is lifted
    private fun handleMotionTouch(event: MotionEvent) {
        if (!isMotionPhoto) {
            return
        }

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                mMotionHandler.removeCallbacks(mMotionHoldRunnable)
                if ((mMotionPlayer == null || mIsMotionPreview) && !isMotionOn()) {
                    mMotionHoldX = event.x
                    mMotionHoldY = event.y
                    mMotionHandler.postDelayed(mMotionHoldRunnable, ViewConfiguration.getLongPressTimeout().toLong())
                }
            }

            MotionEvent.ACTION_MOVE -> {
                val touchSlop = ViewConfiguration.get(requireContext()).scaledTouchSlop
                if (abs(event.x - mMotionHoldX) > touchSlop || abs(event.y - mMotionHoldY) > touchSlop) {
                    mMotionHandler.removeCallbacks(mMotionHoldRunnable)
                }
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                // zooming, show the full quality still instead
                cancelMotion()
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                mMotionHandler.removeCallbacks(mMotionHoldRunnable)
                if (mIsMotionHold) {
                    mIsMotionHold = false
                    stopMotionVideo()
                }
            }
        }
    }

    private fun cancelMotion() {
        mMotionHandler.removeCallbacks(mMotionHoldRunnable)
        mIsMotionHold = false
        mMotionGeneration++
        stopMotionVideo(false)
        hideMotionVideo()
    }

    private fun startMotion(loop: Boolean, preview: Boolean = false) {
        if (mMotionPlayer != null) {
            return
        }

        mMotionLoop = loop
        mIsMotionPreview = preview
        val generation = ++mMotionGeneration
        val readyVideo = mMotionVideo
        if (readyVideo?.exists() == true && isAdded && view != null && mIsFragmentVisible) {
            startMotionVideo(readyVideo)
            return
        }

        val context = context?.applicationContext ?: return
        val path = mMedium.path
        ensureBackgroundThread {
            val video = MotionPhotoHelper.extractVideo(context, path)
            activity?.runOnUiThread {
                // skip if the photo was swiped away or the request was cancelled in the meantime
                if (video != null && generation == mMotionGeneration && isAdded && view != null && mIsFragmentVisible && mMotionPlayer == null) {
                    startMotionVideo(video)
                } else if (video == null && generation == mMotionGeneration) {
                    hideMotionVideo()
                }
            }
        }
    }

    private fun startMotionVideo(video: File) {
        val isPreview = mIsMotionPreview
        val previewStartUs = getMotionPreviewStartUs()
        if (!isPreview) {
            binding.motionPreviewFrame.beGone()
        }

        binding.motionVideoHolder.apply {
            animate().cancel()
            // the first frame of the preview can already be shown
            alpha = if (isPreview && isVisible() && binding.motionPreviewFrame.isVisible()) 1f else 0f
            setBackgroundColor(if (isPreview) getViewerBackgroundColor() else Color.TRANSPARENT)
            beVisible()
        }

        // motion photos are silent: skip the audio track, and don't take audio focus from other apps
        mMotionPlayer = ExoPlayer.Builder(requireContext()).build().apply {
            trackSelectionParameters = trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)
                .build()
            volume = 0f
            repeatMode = if (mMotionLoop || mIsMotionHold) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
            setVideoTextureView(binding.motionVideoSurface)
            addListener(object : Player.Listener {
                override fun onVideoSizeChanged(videoSize: VideoSize) {
                    setMotionVideoSize(videoSize)
                }

                override fun onRenderedFirstFrame() {
                    if (isPreview) {
                        startMotionPreviewTimer()
                    } else {
                        binding.motionVideoHolder.animate().alpha(1f).setDuration(150).start()
                    }
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    // a preview stays on its last frame until it's faded out
                    if (playbackState == Player.STATE_ENDED && !isPreview) {
                        stopMotionVideo()
                    }
                }

                override fun onPlayerError(error: PlaybackException) {
                    stopMotionVideo()
                }
            })
            val mediaItem = MediaItem.Builder().setUri(Uri.fromFile(video))
            if (isPreview) {
                mediaItem.setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(previewStartUs / 1000L)
                        .setEndPositionMs(mMotionPhotoTimestampUs / 1000L + 1L)
                        .build()
                )
            }
            setMediaItem(mediaItem.build())
            prepare()
            playWhenReady = true
        }
    }

    private fun startMotionPreviewTimer() {
        binding.motionVideoHolder.alpha = 1f
        binding.motionPreviewFrame.beGone()
        mMotionPreviewStartedAt = SystemClock.uptimeMillis()
        mMotionPreviewTime = 0f
        mMotionPreviewProgress = 0f
        binding.motionVideoHolder.removeCallbacks(mMotionPreviewRunnable)
        binding.motionVideoHolder.postOnAnimation(mMotionPreviewRunnable)
    }

    // starts a bit faster than normal, almost stops at the moment the photo was taken and fades into the photo meanwhile
    private fun updateMotionPreview() {
        val player = mMotionPlayer ?: return
        if (!mIsMotionPreview) {
            return
        }

        val elapsed = SystemClock.uptimeMillis() - mMotionPreviewStartedAt
        val length = (mMotionPhotoTimestampUs - getMotionPreviewStartUs()) / 1000L
        val time = (elapsed / (length * MOTION_PREVIEW_STRETCH)).coerceAtMost(1f)
        if (time > mMotionPreviewTime) {
            val progress = mMotionPreviewInterpolator.getInterpolation(time)
            val slope = (progress - mMotionPreviewProgress) / (time - mMotionPreviewTime)
            mMotionPreviewTime = time
            mMotionPreviewProgress = progress
            if (slope >= MOTION_PREVIEW_MIN_SLOPE) {
                player.setPlaybackSpeed(slope / MOTION_PREVIEW_STRETCH)
            }
        }

        val fadeStart = (length - MOTION_PREVIEW_FADE_LEAD).coerceAtLeast(0L)
        val fade = ((elapsed - fadeStart) / MOTION_PREVIEW_FADE_DURATION.toFloat()).coerceIn(0f, 1f)
        if (fade == 1f) {
            stopMotionVideo(false)
            return
        }

        binding.motionVideoHolder.alpha = ((1 + cos(fade * PI)) / 2).toFloat()
        binding.motionVideoHolder.postOnAnimation(mMotionPreviewRunnable)
    }

    private fun hideMotionVideo() {
        if (!::binding.isInitialized) {
            return
        }

        binding.motionVideoHolder.apply {
            removeCallbacks(mMotionPreviewRunnable)
            animate().cancel()
            beGone()
        }
        binding.motionPreviewFrame.beGone()
    }

    private fun setMotionVideoSize(videoSize: VideoSize) {
        if (videoSize.width == 0 || videoSize.height == 0) {
            return
        }

        val holder = binding.motionVideoHolder
        val maxWidth = if (holder.width > 0) holder.width else mScreenWidth
        val maxHeight = if (holder.height > 0) holder.height else mScreenHeight
        val videoRatio = videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height
        val holderRatio = maxWidth.toFloat() / maxHeight

        binding.motionVideoSurface.updateLayoutParams<ViewGroup.LayoutParams> {
            if (videoRatio > holderRatio) {
                width = maxWidth
                height = (maxWidth / videoRatio).toInt()
            } else {
                width = (maxHeight * videoRatio).toInt()
                height = maxHeight
            }
        }
    }

    private fun stopMotionVideo(withAnimation: Boolean = true) {
        val player = mMotionPlayer ?: return
        mMotionPlayer = null
        mIsMotionPreview = false
        player.release()

        if (!::binding.isInitialized) {
            return
        }

        binding.motionPreviewFrame.beGone()
        binding.motionVideoHolder.apply {
            animate().cancel()
            if (withAnimation && isAdded) {
                animate().alpha(0f).setDuration(150).withEndAction { beGone() }.start()
            } else {
                beGone()
            }
        }
    }

    private fun getImageOrientation(): Int {
        val defaultOrientation = -1
        var orient = defaultOrientation

        try {
            val path = getFilePathToShow()
            orient = if (path.startsWith("content:/")) {
                val inputStream = requireContext().contentResolver.openInputStream(Uri.parse(path))
                val exif = ExifInterface()
                exif.readExif(inputStream, ExifInterface.Options.OPTION_ALL)
                val tag = exif.getTag(ExifInterface.TAG_ORIENTATION)
                tag?.getValueAsInt(defaultOrientation) ?: defaultOrientation
            } else {
                val exif = androidx.exifinterface.media.ExifInterface(path)
                exif.getAttributeInt(TAG_ORIENTATION, defaultOrientation)
            }

            if (orient == defaultOrientation || requireContext().isPathOnOTG(getFilePathToShow())) {
                val uri = if (path.startsWith("content:/")) Uri.parse(path) else Uri.fromFile(File(path))
                val inputStream = requireContext().contentResolver.openInputStream(uri)
                val exif2 = ExifInterface()
                exif2.readExif(inputStream, ExifInterface.Options.OPTION_ALL)
                orient = exif2.getTag(ExifInterface.TAG_ORIENTATION)?.getValueAsInt(defaultOrientation) ?: defaultOrientation
            }
        } catch (ignored: Exception) {
        } catch (ignored: OutOfMemoryError) {
        }
        return orient
    }

    private fun getDoubleTapZoomScale(width: Int, height: Int): Float {
        val bitmapAspectRatio = height / width.toFloat()
        val screenAspectRatio = mScreenHeight / mScreenWidth.toFloat()

        return if (context == null || Math.abs(bitmapAspectRatio - screenAspectRatio) < SAME_ASPECT_RATIO_THRESHOLD) {
            DEFAULT_DOUBLE_TAP_ZOOM
        } else if (requireContext().portrait && bitmapAspectRatio <= screenAspectRatio) {
            mScreenHeight / height.toFloat()
        } else if (requireContext().portrait && bitmapAspectRatio > screenAspectRatio) {
            mScreenWidth / width.toFloat()
        } else if (!requireContext().portrait && bitmapAspectRatio >= screenAspectRatio) {
            mScreenWidth / width.toFloat()
        } else if (!requireContext().portrait && bitmapAspectRatio < screenAspectRatio) {
            mScreenHeight / height.toFloat()
        } else {
            DEFAULT_DOUBLE_TAP_ZOOM
        }
    }

    fun rotateImageViewBy(degrees: Int) {
        if (mIsSubsamplingVisible) {
            if (mIsFullQualityReady && !mIsFullQualityShown) {
                showFullQuality()
            }
            binding.subsamplingView.rotateBy(degrees)
        } else {
            mCurrentRotationDegrees = (mCurrentRotationDegrees + degrees) % 360
            mLoadZoomableViewHandler.removeCallbacksAndMessages(null)
            mIsSubsamplingVisible = false
            loadBitmap()
        }
    }

    private fun initExtendedDetails() {
        if (requireContext().config.showExtendedDetails) {
            ensureBackgroundThread {
                val details = getMediumExtendedDetails(mMedium)
                activity?.runOnUiThread {
                    binding.photoDetails.apply {
                        text = details
                        beVisibleIf(text.isNotEmpty())
                        val hideExtendedDetails = context?.config?.hideExtendedDetails == true
                        alpha = if (!hideExtendedDetails || !mIsFullscreen) 1f else 0f
                        (activity as? BaseViewerActivity)?.applyProperHorizontalInsets(this)
                    }
                }
            }
        } else {
            binding.photoDetails.beGone()
        }
    }

    private fun hideZoomableView() {
        if (context?.config?.allowZoomingImages == true) {
            mShowFullQualityHandler.removeCallbacksAndMessages(null)
            if (mIsSubsamplingVisible && !mIsFullQualityShown) {
                binding.gesturesView.controller.resetState()
            }
            mIsSubsamplingVisible = false
            binding.subsamplingView.recycle()
            binding.subsamplingView.beGone()
            mLoadZoomableViewHandler.removeCallbacksAndMessages(null)
        }
    }

    private fun photoClicked() {
        listener?.fragmentClicked()
    }

    private fun updateInstantSwitchWidths() {
        binding.instantPrevItem.layoutParams.width = mScreenWidth / 7
        binding.instantNextItem.layoutParams.width = mScreenWidth / 7
    }

    override fun fileRenamed(newPath: String) {
        if (mOriginalPath == mMedium.path) {
            mOriginalPath = newPath
        }
        mMedium.path = newPath
        mMedium.name = newPath.getFilenameFromPath()
        mLoadedStamp = getFileStamp()
        initExtendedDetails()
    }

    override fun fullscreenToggled(isFullscreen: Boolean) {
        this.mIsFullscreen = isFullscreen
        binding.apply {
            photoDetails.apply {
                if (mStoredShowExtendedDetails && isVisible() && context != null && resources != null) {
                    if (mStoredHideExtendedDetails) {
                        animate().alpha(if (isFullscreen) 0f else 1f).start()
                    }
                }
            }

            if (isFullscreen) {
                bottomActionsDummy.fadeOut(DEFAULT_ANIMATION_DURATION)
            } else {
                bottomActionsDummy.beVisible()
            }

            if (mIsPanorama) {
                panoramaOutline.animate().alpha(if (isFullscreen) 0f else 1f).start()
                panoramaOutline.isClickable = !isFullscreen
            }

            if (mTiffPageCount > 1) {
                tiffPagesHolder.animate().alpha(if (isFullscreen) 0f else 1f).start()
                tiffPagePrevious.isClickable = !isFullscreen
                tiffPageNext.isClickable = !isFullscreen
            }

            if (mWasInit && mMedium.isPortrait()) {
                photoPortraitStripeWrapper.animate().alpha(if (isFullscreen) 0f else 1f).start()
            }
        }
    }

    private fun applyProperColorMode(resource: Drawable?) {
        if (mIsFragmentVisible && activity != null) {
            ColorModeHelper.setColorModeForImage(
                activity = requireActivity(),
                bitmap = (resource as? BitmapDrawable)?.bitmap ?: resource?.toBitmapOrNull(),
                ultraHdr = context?.config?.ultraHdrRendering ?: true
            )
        }
    }

    private fun resetColorModeIfVisible() {
        if (mIsFragmentVisible) {
            ColorModeHelper.resetColorMode(activity)
        }
    }

    private fun reapplyColorModeIfNeeded() {
        if (mWasInit && mIsFragmentVisible) {
            val drawable = binding.gesturesView.drawable
            if (drawable != null && binding.gesturesView.isVisible()) {
                applyProperColorMode(drawable)
            } else {
                resetColorModeIfVisible()
            }
        }
    }
}
