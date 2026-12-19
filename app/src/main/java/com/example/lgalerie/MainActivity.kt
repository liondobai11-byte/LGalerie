package com.example.lgalerie

import android.Manifest
import android.app.Dialog
import android.content.ContentUris
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import android.widget.VideoView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView

class MainActivity : AppCompatActivity() {

    data class MediaItem(
        val id: Long,
        val uri: Uri,
        val name: String,
        val bucket: String,
        val sizeBytes: Long,
        val isVideo: Boolean,
        val dateAdded: Long
    )

    private lateinit var recyclerView: RecyclerView
    private lateinit var filterRow: LinearLayout
    private lateinit var countText: TextView

    private val allItems = mutableListOf<MediaItem>()
    private val filteredItems = mutableListOf<MediaItem>()
    private var activeFilter = "Alle"
    private var searchQuery = ""
    private var sortMode = "Neueste" // Neueste, Älteste, Name, Größe
    private var gridColumns = 3
    private lateinit var searchInput: android.widget.EditText
    private lateinit var sortBtn: TextView
    private val prefs by lazy { getSharedPreferences("lgalerie_prefs", MODE_PRIVATE) }

    private fun getFavorites(): Set<String> =
        prefs.getStringSet("favorites", emptySet()) ?: emptySet()

    private fun toggleFavorite(uri: Uri): Boolean {
        val current = getFavorites().toMutableSet()
        val key = uri.toString()
        val added = if (current.contains(key)) {
            current.remove(key)
            false
        } else {
            current.add(key)
            true
        }
        prefs.edit().putStringSet("favorites", current).apply()
        return added
    }

    override fun onResume() {
        super.onResume()
        if (::recyclerView.isInitialized && allItems.isNotEmpty()) {
            loadMedia()
        }
    }

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val granted = result.values.any { it }
        if (granted) {
            loadMedia()
        } else {
            Toast.makeText(this, "Berechtigung benötigt, um Bilder/Videos anzuzeigen", Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0B0D12"))
        }

        // Top-Bar mit Titel + Update-Button
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(40, 44, 28, 24)
            setBackgroundColor(Color.parseColor("#222736"))
        }

        val titleBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val header = TextView(this).apply {
            text = "LGalerie"
            setTextColor(Color.WHITE)
            textSize = 22f
            setTypeface(null, Typeface.BOLD)
        }

        countText = TextView(this).apply {
            text = "Lade Medien..."
            setTextColor(Color.parseColor("#94A3B8"))
            textSize = 12f
        }

        titleBox.addView(header)
        titleBox.addView(countText)

        val updateBtn = TextView(this).apply {
            text = "⟳"
            setTextColor(Color.parseColor("#FACC15"))
            textSize = 24f
            setTypeface(null, Typeface.BOLD)
            setPadding(24, 12, 24, 12)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#161B26"))
                cornerRadius = 24f
            }
            setOnClickListener {
                UpdateManager.checkForUpdates(this@MainActivity, manual = true)
            }
        }

        val gridBtn = TextView(this).apply {
            text = "3×3"
            setTextColor(Color.parseColor("#CBD5E1"))
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setPadding(20, 18, 20, 18)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#161B26"))
                cornerRadius = 24f
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, 0, 12, 0) }
            setOnClickListener {
                gridColumns = when (gridColumns) {
                    3 -> 4
                    4 -> 2
                    else -> 3
                }
                text = "${gridColumns}×${gridColumns}"
                recyclerView.layoutManager = GridLayoutManager(this@MainActivity, gridColumns)
                recyclerView.adapter = MediaAdapter(filteredItems, gridColumns) { item ->
                    openFullscreenViewer(item)
                }
            }
        }

        topBar.addView(titleBox)
        val settingsBtn = TextView(this).apply {
            text = "⚙"
            setTextColor(Color.parseColor("#FACC15"))
            textSize = 20f
            setPadding(20, 12, 20, 12)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#161B26"))
                cornerRadius = 24f
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, 0, 12, 0) }
            setOnClickListener { showSettingsMenu() }
        }

        topBar.addView(gridBtn)
        topBar.addView(settingsBtn)
        topBar.addView(updateBtn)

        // Ordner-Filter-Leiste
        val filterScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            setBackgroundColor(Color.parseColor("#0B0D12"))
            setPadding(24, 20, 24, 12)
        }

        filterRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        filterScroll.addView(filterRow)

        recyclerView = RecyclerView(this).apply {
            layoutManager = GridLayoutManager(this@MainActivity, 3)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
            setPadding(8, 8, 8, 8)
            clipToPadding = false
        }

        val searchBarRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#0B0D12"))
            setPadding(24, 16, 24, 0)
        }

        searchInput = android.widget.EditText(this).apply {
            hint = "Dateiname suchen..."
            setHintTextColor(Color.parseColor("#64748B"))
            setTextColor(Color.WHITE)
            textSize = 14f
            setSingleLine(true)
            setPadding(30, 18, 30, 18)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#161B26"))
                cornerRadius = 32f
            }
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(0, 0, 16, 0)
            }
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: android.text.Editable?) {
                    searchQuery = s?.toString()?.trim() ?: ""
                    applyFilter()
                }
            })
        }

        sortBtn = TextView(this).apply {
            text = "↕ Neueste"
            setTextColor(Color.parseColor("#FACC15"))
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setPadding(24, 18, 24, 18)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#222736"))
                cornerRadius = 32f
            }
            setOnClickListener {
                val modes = arrayOf("Neueste", "Älteste", "Name", "Größe")
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("Sortieren nach")
                    .setItems(modes) { _, which ->
                        sortMode = modes[which]
                        sortBtn.text = "↕ $sortMode"
                        applyFilter()
                    }
                    .show()
            }
        }

        searchBarRow.addView(searchInput)
        searchBarRow.addView(sortBtn)

        root.addView(topBar)
        root.addView(searchBarRow)
        root.addView(filterScroll)
        root.addView(recyclerView)
        setContentView(root)

        buildFilterChips()
        checkPermissionAndLoad()
    }

    private fun buildFilterChips() {
        filterRow.removeAllViews()
        val filters = listOf("Alle", "Favoriten", "Kamera", "Screenshots", "MiniBrowser", "Videos")

        for (label in filters) {
            val isActive = label == activeFilter
            val chip = TextView(this).apply {
                text = label
                textSize = 13f
                setTypeface(null, if (isActive) Typeface.BOLD else Typeface.NORMAL)
                setTextColor(if (isActive) Color.parseColor("#0B0D12") else Color.parseColor("#CBD5E1"))
                setPadding(34, 18, 34, 18)
                background = GradientDrawable().apply {
                    setColor(
                        if (isActive) Color.parseColor("#FACC15")
                        else Color.parseColor("#222736")
                    )
                    cornerRadius = 40f
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { setMargins(0, 0, 16, 0) }
                setOnClickListener {
                    activeFilter = label
                    buildFilterChips()
                    applyFilter()
                }
            }
            filterRow.addView(chip)
        }
    }

    private fun checkPermissionAndLoad() {
        val needed = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_IMAGES) != PackageManager.PERMISSION_GRANTED) {
                needed.add(Manifest.permission.READ_MEDIA_IMAGES)
            }
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_VIDEO) != PackageManager.PERMISSION_GRANTED) {
                needed.add(Manifest.permission.READ_MEDIA_VIDEO)
            }
        } else {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                needed.add(Manifest.permission.READ_EXTERNAL_STORAGE)
            }
        }

        if (needed.isEmpty()) {
            loadMedia()
        } else {
            permissionLauncher.launch(needed.toTypedArray())
        }
    }

    private fun loadMedia() {
        Thread {
            val loaded = mutableListOf<MediaItem>()
            loaded.addAll(queryCollectionList(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, isVideo = false))
            loaded.addAll(queryCollectionList(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, isVideo = true))
            loaded.sortByDescending { it.dateAdded }

            runOnUiThread {
                allItems.clear()
                allItems.addAll(loaded)
                applyFilter()
            }
        }.start()
    }

    private fun queryCollectionList(collectionUri: Uri, isVideo: Boolean): List<MediaItem> {
        val result = mutableListOf<MediaItem>()
        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.BUCKET_DISPLAY_NAME,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.DATE_ADDED
        )
        val sortOrder = "${MediaStore.MediaColumns.DATE_ADDED} DESC"

        contentResolver.query(collectionUri, projection, null, null, sortOrder)?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
            val nameCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
            val bucketCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME)
            val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
            val dateCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_ADDED)

            while (cursor.moveToNext()) {
                val id = cursor.getLong(idCol)
                val name = cursor.getString(nameCol) ?: "Unbenannt"
                val bucket = cursor.getString(bucketCol) ?: ""
                val size = cursor.getLong(sizeCol)
                val date = cursor.getLong(dateCol)
                val uri = ContentUris.withAppendedId(collectionUri, id)
                result.add(MediaItem(id, uri, name, bucket, size, isVideo, date))
            }
        }
        return result
    }

    private fun queryCollection(collectionUri: Uri, isVideo: Boolean) {
        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.BUCKET_DISPLAY_NAME,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.DATE_ADDED
        )
        val sortOrder = "${MediaStore.MediaColumns.DATE_ADDED} DESC"

        contentResolver.query(
            collectionUri,
            projection,
            null,
            null,
            sortOrder
        )?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
            val nameCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
            val bucketCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME)
            val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
            val dateCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_ADDED)

            while (cursor.moveToNext()) {
                val id = cursor.getLong(idCol)
                val name = cursor.getString(nameCol) ?: "Unbenannt"
                val bucket = cursor.getString(bucketCol) ?: ""
                val size = cursor.getLong(sizeCol)
                val date = cursor.getLong(dateCol)
                val uri = ContentUris.withAppendedId(collectionUri, id)

                allItems.add(MediaItem(id, uri, name, bucket, size, isVideo, date))
            }
        }
    }

    private fun applyFilter() {
        filteredItems.clear()
        filteredItems.addAll(
            when (activeFilter) {
                "Favoriten" -> {
                    val favs = getFavorites()
                    allItems.filter { favs.contains(it.uri.toString()) }
                }
                "Kamera" -> allItems.filter {
                    it.bucket.contains("Camera", ignoreCase = true) ||
                    it.bucket.contains("DCIM", ignoreCase = true)
                }
                "Screenshots" -> allItems.filter {
                    it.bucket.contains("Screenshot", ignoreCase = true)
                }
                "MiniBrowser" -> allItems.filter {
                    it.bucket.contains("MiniBrowser", ignoreCase = true) ||
                    it.bucket.contains("LBrowser", ignoreCase = true)
                }
                "Videos" -> allItems.filter { it.isVideo }
                else -> allItems
            }
        )

        if (searchQuery.isNotBlank()) {
            filteredItems.retainAll { it.name.contains(searchQuery, ignoreCase = true) }
        }

        when (sortMode) {
            "Älteste" -> filteredItems.sortBy { it.dateAdded }
            "Name" -> filteredItems.sortBy { it.name.lowercase() }
            "Größe" -> filteredItems.sortByDescending { it.sizeBytes }
            else -> filteredItems.sortByDescending { it.dateAdded }
        }

        countText.text = "${filteredItems.size} Elemente · $activeFilter"
        recyclerView.adapter = MediaAdapter(filteredItems, gridColumns) { item ->
            openFullscreenViewer(item)
        }
    }

    private fun openFullscreenViewer(item: MediaItem) {
        val dialog = Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0B0D12"))
        }

        // Top-Bar im Vollbild
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(24, 36, 24, 20)
            setBackgroundColor(Color.parseColor("#161B26"))
        }

        val closeBtn = TextView(this).apply {
            text = "←"
            setTextColor(Color.WHITE)
            textSize = 22f
            setPadding(16, 8, 28, 8)
            setOnClickListener { dialog.dismiss() }
        }

        val nameTv = TextView(this).apply {
            text = item.name
            setTextColor(Color.WHITE)
            textSize = 15f
            maxLines = 1
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val currentIndex = filteredItems.indexOfFirst { it.uri == item.uri }
        val prevBtn = TextView(this).apply {
            text = "‹"
            setTextColor(if (currentIndex > 0) Color.WHITE else Color.parseColor("#475569"))
            textSize = 26f
            setPadding(20, 4, 20, 4)
            setOnClickListener {
                if (currentIndex > 0) {
                    dialog.dismiss()
                    openFullscreenViewer(filteredItems[currentIndex - 1])
                }
            }
        }
        val nextBtn = TextView(this).apply {
            text = "›"
            setTextColor(if (currentIndex in 0 until filteredItems.size - 1) Color.WHITE else Color.parseColor("#475569"))
            textSize = 26f
            setPadding(20, 4, 20, 4)
            setOnClickListener {
                if (currentIndex in 0 until filteredItems.size - 1) {
                    dialog.dismiss()
                    openFullscreenViewer(filteredItems[currentIndex + 1])
                }
            }
        }

        top.addView(closeBtn)
        top.addView(nameTv)
        top.addView(prevBtn)
        top.addView(nextBtn)

        // Inhalt: Bild oder Video
        val contentBox = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }

        if (item.isVideo) {
            val videoView = VideoView(this).apply {
                setVideoURI(item.uri)
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    Gravity.CENTER
                )
                setOnPreparedListener { mp ->
                    mp.isLooping = true
                    start()
                }
            }
            contentBox.addView(videoView)
        } else {
            val imgView = ImageView(this).apply {
                setImageURI(item.uri)
                scaleType = ImageView.ScaleType.FIT_CENTER
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            }
            contentBox.addView(imgView)
        }

        // Untere Aktionsleiste: Teilen, Info, Löschen
        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(24, 20, 24, 32)
            setBackgroundColor(Color.parseColor("#161B26"))
        }

        fun makeActionBtn(label: String, colorHex: String, onClick: () -> Unit): TextView {
            return TextView(this).apply {
                text = label
                setTextColor(Color.parseColor(colorHex))
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(28, 20, 28, 20)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    setMargins(8, 0, 8, 0)
                }
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#222736"))
                    cornerRadius = 24f
                }
                setOnClickListener { onClick() }
            }
        }

        val isFavInitially = getFavorites().contains(item.uri.toString())
        lateinit var favBtn: TextView
        favBtn = makeActionBtn(
            if (isFavInitially) "♥ Fav" else "♡ Fav",
            if (isFavInitially) "#F472B6" else "#94A3B8"
        ) {
            val nowFav = toggleFavorite(item.uri)
            favBtn.text = if (nowFav) "♥ Fav" else "♡ Fav"
            favBtn.setTextColor(Color.parseColor(if (nowFav) "#F472B6" else "#94A3B8"))
            if (activeFilter == "Favoriten") {
                applyFilter()
            }
        }
        actions.addView(favBtn)

        actions.addView(makeActionBtn("Teilen", "#FACC15") {
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = if (item.isVideo) "video/*" else "image/*"
                putExtra(Intent.EXTRA_STREAM, item.uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(shareIntent, "Medium teilen"))
        })

        actions.addView(makeActionBtn("Öffnen", "#A78BFA") {
            val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(item.uri, if (item.isVideo) "video/*" else "image/*")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            try {
                startActivity(Intent.createChooser(viewIntent, "Öffnen mit"))
            } catch (e: Exception) {
                Toast.makeText(this, "Keine passende App gefunden", Toast.LENGTH_SHORT).show()
            }
        })

        actions.addView(makeActionBtn("Info", "#FFFFFF") {
            val sizeMb = String.format("%.2f MB", item.sizeBytes / (1024.0 * 1024.0))
            val typeLabel = if (item.isVideo) "Video" else "Bild"
            AlertDialog.Builder(this)
                .setTitle("Datei-Info")
                .setMessage("Name: ${item.name}\nTyp: $typeLabel\nOrdner: ${item.bucket.ifBlank { "-" }}\nGröße: $sizeMb")
                .setPositiveButton("OK", null)
                .show()
        })

        actions.addView(makeActionBtn("Löschen", "#F87171") {
            AlertDialog.Builder(this)
                .setTitle("Wirklich löschen?")
                .setMessage("„${item.name}“ wird dauerhaft entfernt.")
                .setPositiveButton("Löschen") { _, _ ->
                    try {
                        contentResolver.delete(item.uri, null, null)
                        Toast.makeText(this, "Gelöscht", Toast.LENGTH_SHORT).show()
                        dialog.dismiss()
                        loadMedia()
                    } catch (e: Exception) {
                        Toast.makeText(this, "Fehler beim Löschen: ${e.message}", Toast.LENGTH_LONG).show()
                    }
                }
                .setNegativeButton("Abbrechen", null)
                .show()
        })

        root.addView(top)
        root.addView(contentBox)
        root.addView(actions)
        dialog.setContentView(root)
        dialog.show()
    }


    private fun showSettingsMenu() {
        val versionName = try {
            packageManager.getPackageInfo(packageName, 0).versionName ?: "1.0.1"
        } catch (_: Exception) {
            "1.0.1"
        }

        val items = arrayOf(
            "⟳ Nach Updates suchen (v$versionName)",
            "🗑 Thumbnail-Cache leeren",
            "🎨 Design: Dunkel / L-Gelb (#FACC15)",
            "📁 Standard-Ordner (bald verfügbar)",
            "🔒 App-Sperre (bald verfügbar)"
        )

        AlertDialog.Builder(this)
            .setTitle("Einstellungen")
            .setItems(items) { _, which ->
                when (which) {
                    0 -> UpdateManager.checkForUpdates(this, manual = true)
                    1 -> {
                        MediaAdapter.clearCache()
                        Toast.makeText(this, "Thumbnail-Cache geleert", Toast.LENGTH_SHORT).show()
                    }
                    2 -> Toast.makeText(this, "L-Ökosystem Design aktiv", Toast.LENGTH_SHORT).show()
                    else -> Toast.makeText(this, "Kommt in einem späteren Update!", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Schließen", null)
            .show()
    }

    private class MediaAdapter(
        private val items: List<MediaItem>,
        private val columns: Int = 3,
        private val onClick: (MediaItem) -> Unit
    ) : RecyclerView.Adapter<MediaAdapter.Holder>() {

        class Holder(val container: FrameLayout, val img: ImageView, val playBadge: TextView) :
            RecyclerView.ViewHolder(container)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val size = parent.measuredWidth / columns - 12
            val container = FrameLayout(parent.context).apply {
                layoutParams = ViewGroup.MarginLayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    if (size > 0) size else 320
                ).apply { setMargins(6, 6, 6, 6) }
                setBackgroundColor(Color.parseColor("#222736"))
            }

            val img = ImageView(parent.context).apply {
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
                scaleType = ImageView.ScaleType.CENTER_CROP
            }

            val playBadge = TextView(parent.context).apply {
                text = "▶"
                setTextColor(Color.WHITE)
                textSize = 18f
                gravity = Gravity.CENTER
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#99000000"))
                    shape = GradientDrawable.OVAL
                }
                layoutParams = FrameLayout.LayoutParams(72, 72, Gravity.CENTER)
                visibility = View.GONE
            }

            container.addView(img)
            container.addView(playBadge)
            return Holder(container, img, playBadge)
        }

        companion object {
            private val executor = java.util.concurrent.Executors.newFixedThreadPool(4)
            private val maxMemoryKb = (Runtime.getRuntime().maxMemory() / 1024).toInt()
            private val cacheSizeKb = (maxMemoryKb / 8).coerceAtLeast(4096)
            private val thumbCache = object : android.util.LruCache<String, android.graphics.Bitmap>(cacheSizeKb) {
                override fun sizeOf(key: String, bitmap: android.graphics.Bitmap): Int {
                    return bitmap.byteCount / 1024
                }
            }
            fun clearCache() {
                thumbCache.evictAll()
            }
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val item = items[position]
            val key = item.uri.toString()
            holder.img.tag = key
            holder.playBadge.visibility = if (item.isVideo) View.VISIBLE else View.GONE
            holder.container.setOnClickListener { onClick(item) }

            val cached = thumbCache.get(key)
            if (cached != null) {
                holder.img.setImageBitmap(cached)
                return
            }

            holder.img.setImageDrawable(null)
            val ctx = holder.img.context
            executor.execute {
                val bmp = try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        ctx.contentResolver.loadThumbnail(item.uri, android.util.Size(320, 320), null)
                    } else {
                        null
                    }
                } catch (_: Exception) {
                    null
                }
                if (bmp != null) {
                    thumbCache.put(key, bmp)
                }
                holder.img.post {
                    if (holder.img.tag == key) {
                        if (bmp != null) {
                            holder.img.setImageBitmap(bmp)
                        } else {
                            holder.img.setImageURI(item.uri)
                        }
                    }
                }
            }
        }

        override fun getItemCount(): Int = items.size
    }
}
