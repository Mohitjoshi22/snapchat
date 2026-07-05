package com.example.snapchat


import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.io.File

class MediaPreviewActivity : AppCompatActivity() {

    private lateinit var imageView: ImageView
    private lateinit var videoView: VideoView
    private lateinit var recyclerView: RecyclerView
    private lateinit var btnBack: ImageButton
    private lateinit var btnDelete: ImageButton

    private var currentMediaPath: String? = null
    private var isVideo: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_media_preview)

        imageView = findViewById(R.id.imageView)
        videoView = findViewById(R.id.videoView)
        recyclerView = findViewById(R.id.recyclerView)
        btnBack = findViewById(R.id.btnBack)
        btnDelete = findViewById(R.id.btnDelete)

        val showGallery = intent.getBooleanExtra("showGallery", false)

        if (showGallery) {
            showGalleryView()
        } else {
            currentMediaPath = intent.getStringExtra("mediaPath")
            isVideo = intent.getBooleanExtra("isVideo", false)
            displayMedia()
        }

        btnBack.setOnClickListener {
            finish()
        }

        btnDelete.setOnClickListener {
            deleteCurrentMedia()
        }
    }

    private fun displayMedia() {
        currentMediaPath?.let { path ->
//            val contrast = 2f       // 1f = normal
//            val brightness = -180f  // 0f = normal
//
//            val colorMatrix = ColorMatrix(
//                floatArrayOf(
//                    contrast, 0f, 0f, 0f, brightness,
//                    0f, contrast, 0f, 0f, brightness,
//                    0f, 0f, contrast, 0f, brightness,
//                    0f, 0f, 0f, 1f, 0f
//                )
//            )

            if (isVideo) {
                imageView.visibility = View.GONE
                videoView.visibility = View.VISIBLE
                recyclerView.visibility = View.GONE

                videoView.setVideoURI(Uri.parse(path))
                videoView.setMediaController(MediaController(this))
                videoView.start()

            } else {
                imageView.visibility = View.VISIBLE
                videoView.visibility = View.GONE
                recyclerView.visibility = View.GONE

                imageView.setImageURI(Uri.parse(path))

                // ✔ Correct filter for ImageView
                //imageView.colorFilter = ColorMatrixColorFilter(colorMatrix)
//                val matrix = ColorMatrix()
//                matrix.setSaturation(0f)   // 0 = grayscale
//
//                imageView.colorFilter = ColorMatrixColorFilter(matrix)

            }
        }
    }


    private fun showGalleryView() {
        imageView.visibility = View.GONE
        videoView.visibility = View.GONE
        recyclerView.visibility = View.VISIBLE
        btnDelete.visibility = View.GONE

        val mediaFiles = getMediaFiles()
        val adapter = MediaAdapter(mediaFiles) { file ->
            currentMediaPath = file.absolutePath
            isVideo = file.extension == "mp4"
            displayMedia()
            btnDelete.visibility = View.VISIBLE
        }

        recyclerView.layoutManager = GridLayoutManager(this, 3)
        recyclerView.adapter = adapter
    }

    private fun getMediaFiles(): List<File> {
        val mediaDir = externalMediaDirs.firstOrNull()?.let {
            File(it, resources.getString(R.string.app_name))
        }

        return mediaDir?.listFiles()?.filter {
            it.extension == "jpg" || it.extension == "mp4"
        }?.sortedByDescending { it.lastModified() } ?: emptyList()
    }

    private fun deleteCurrentMedia() {
        currentMediaPath?.let { path ->
            val file = File(path)
            if (file.exists()) {
                file.delete()
                Toast.makeText(this, "Media deleted", Toast.LENGTH_SHORT).show()
                finish()
            }
        }
    }
}