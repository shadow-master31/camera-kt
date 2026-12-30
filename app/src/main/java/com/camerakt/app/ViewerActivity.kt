package com.camerakt.app

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.os.Bundle
import android.text.format.DateUtils
import android.util.Size
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import java.util.concurrent.Executors
import kotlin.math.abs

/** Full-screen viewer: swipe to browse, pinch or double-tap to zoom, tap to hide the bars. */
class ViewerActivity : AppCompatActivity() {
    private lateinit var image: ImageView
    private lateinit var video: VideoView
    private lateinit var play: ImageButton
    private lateinit var title: TextView
    private lateinit var position: TextView

    private var items = mutableListOf<Capture>()
    private var index = 0
    private val loader = Executors.newSingleThreadExecutor()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_viewer)
        image = findViewById(R.id.photo)
        video = findViewById(R.id.video)
        play = findViewById(R.id.play)
        title = findViewById(R.id.title)
        position = findViewById(R.id.position)
        index = savedInstanceState?.getInt("index") ?: 0

        findViewById<View>(R.id.back).setOnClickListener { finish() }
        findViewById<View>(R.id.share).setOnClickListener { share() }
        findViewById<View>(R.id.delete).setOnClickListener { confirmDelete() }
        play.setOnClickListener { playVideo() }
        video.setOnCompletionListener { show() }
        video.setOnClickListener { if (video.isPlaying) video.pause() else video.start() }
        setupGestures()
    }

    override fun onStart() {
        super.onStart()
        items = loadCaptures(this).toMutableList()
        show()
    }

    override fun onStop() {
        video.stopPlayback()
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("index", index)
    }

    override fun onDestroy() {
        loader.shutdownNow()
        super.onDestroy()
    }

    private fun show() {
        if (items.isEmpty()) return finish()
        index = index.coerceIn(0, items.lastIndex)
        val item = items[index]
        video.stopPlayback()
        video.visibility = View.GONE
        image.visibility = View.VISIBLE
        image.setImageDrawable(null)
        resetZoom()
        play.visibility = if (item.isVideo) View.VISIBLE else View.GONE
        title.text = DateUtils.formatDateTime(
            this, item.takenSeconds * 1000,
            DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH
        )
        position.text = "${index + 1} / ${items.size}"

        val screen = resources.displayMetrics
        val longest = maxOf(screen.widthPixels, screen.heightPixels) * 2
        loader.execute {
            val bitmap: Bitmap? = runCatching {
                if (item.isVideo) contentResolver.loadThumbnail(item.uri, Size(1280, 1280), null)
                else ImageDecoder.decodeBitmap(
                    ImageDecoder.createSource(contentResolver, item.uri)
                ) { decoder, info, _ ->
                    var sample = 1
                    while (maxOf(info.size.width, info.size.height) / sample > longest) sample *= 2
                    decoder.setTargetSampleSize(sample)
                }
            }.getOrNull()
            // Ignore the result if the user has already swiped on.
            runOnUiThread { if (items.getOrNull(index) === item) image.setImageBitmap(bitmap) }
        }
    }

    private fun playVideo() {
        val item = items.getOrNull(index) ?: return
        play.visibility = View.GONE
        image.visibility = View.GONE
        video.visibility = View.VISIBLE
        video.setVideoURI(item.uri)
        video.start()
    }

    private fun step(by: Int) {
        val next = index + by
        if (next in items.indices) {
            index = next
            show()
        }
    }

    private fun share() {
        val item = items.getOrNull(index) ?: return
        val send = Intent(Intent.ACTION_SEND)
            .setType(if (item.isVideo) "video/mp4" else "image/jpeg")
            .putExtra(Intent.EXTRA_STREAM, item.uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = ClipData.newRawUri(null, item.uri)
        startActivity(Intent.createChooser(send, "Share"))
    }

    private fun confirmDelete() {
        val item = items.getOrNull(index) ?: return
        AlertDialog.Builder(this)
            .setTitle(if (item.isVideo) "Delete this video?" else "Delete this photo?")
            .setMessage("It will be removed from your phone permanently.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Delete") { _, _ ->
                video.stopPlayback()
                val deleted = runCatching { contentResolver.delete(item.uri, null, null) }.getOrDefault(0)
                if (deleted > 0) {
                    items.remove(item)
                    show()
                } else {
                    Toast.makeText(this, "Could not delete it", Toast.LENGTH_SHORT).show()
                }
            }
            .show()
    }

    private fun resetZoom() {
        image.scaleX = 1f
        image.scaleY = 1f
        image.translationX = 0f
        image.translationY = 0f
    }

    private fun zoomTo(scale: Float) {
        if (scale <= 1f) return resetZoom()
        image.scaleX = scale
        image.scaleY = scale
        pan(0f, 0f)
    }

    private fun pan(dx: Float, dy: Float) {
        val maxX = image.width * (image.scaleX - 1) / 2
        val maxY = image.height * (image.scaleY - 1) / 2
        image.translationX = (image.translationX + dx).coerceIn(-maxX, maxX)
        image.translationY = (image.translationY + dy).coerceIn(-maxY, maxY)
    }

    private fun toggleBars() {
        val show = if (title.isShown) View.GONE else View.VISIBLE
        findViewById<View>(R.id.topBar).visibility = show
        findViewById<View>(R.id.bottomBar).visibility = show
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupGestures() {
        val touch = findViewById<View>(R.id.touch)
        val pinch = ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                zoomTo((image.scaleX * detector.scaleFactor).coerceIn(1f, 5f))
                return true
            }
        })
        val taps = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true

            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                toggleBars()
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                zoomTo(if (image.scaleX > 1f) 1f else 2.5f)
                return true
            }

            override fun onScroll(e1: MotionEvent?, e2: MotionEvent, distanceX: Float, distanceY: Float): Boolean {
                if (image.scaleX > 1f) pan(-distanceX, -distanceY)
                return true
            }

            override fun onFling(e1: MotionEvent?, e2: MotionEvent, velocityX: Float, velocityY: Float): Boolean {
                if (image.scaleX > 1f || abs(velocityX) < abs(velocityY) * 1.5f) return false
                step(if (velocityX < 0) 1 else -1)
                return true
            }
        })
        touch.setOnTouchListener { _, event ->
            pinch.onTouchEvent(event)
            if (!pinch.isInProgress) taps.onTouchEvent(event)
            true
        }
    }
}
