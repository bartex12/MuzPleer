package com.example.muzpleer

import com.example.muzpleer.util.panelColor
import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.MenuItem
import android.view.View
import android.widget.ImageView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.AppCompatTextView
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.core.os.bundleOf
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.GravityCompat
import androidx.drawerlayout.widget.DrawerLayout
import androidx.navigation.NavController
import androidx.navigation.findNavController
import androidx.navigation.fragment.NavHostFragment
import androidx.navigation.ui.AppBarConfiguration
import androidx.navigation.ui.navigateUp
import androidx.navigation.ui.setupActionBarWithNavController
import androidx.navigation.ui.setupWithNavController
import androidx.viewpager.widget.ViewPager
import com.bumptech.glide.Glide
import com.bumptech.glide.load.DataSource
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.load.engine.GlideException
import com.bumptech.glide.request.RequestListener
import com.example.muzpleer.databinding.ActivityMainBinding
import com.example.muzpleer.model.PlaybackSource
import com.example.muzpleer.model.Song
import com.example.muzpleer.model.SourceType
import com.example.muzpleer.ui.local.TabLocalFragment
import com.example.muzpleer.ui.local.helper.IPreferenceHelper
import com.example.muzpleer.ui.local.helper.PreferenceHelperImpl
import com.example.muzpleer.ui.local.viewmodel.SharedViewModel
import com.example.muzpleer.ui.local.viewmodel.AlbumsViewModel
import com.example.muzpleer.ui.local.viewmodel.ArtistsViewModel
import com.example.muzpleer.ui.local.viewmodel.FoldersViewModel
import com.example.muzpleer.ui.local.viewmodel.PlaylistsViewModel
import com.example.muzpleer.ui.player.PlayerViewModel
import com.example.muzpleer.util.isContentProviderUri
import com.example.muzpleer.util.isContentProviderUriPicker
import com.example.muzpleer.util.toast
import com.google.android.material.navigation.NavigationView
import com.google.android.material.snackbar.Snackbar
import org.koin.androidx.viewmodel.ext.android.viewModel
import java.io.File

class MainActivity : AppCompatActivity() {

    private lateinit var appBarConfiguration: AppBarConfiguration
    private lateinit var binding: ActivityMainBinding
    private var doubleBackToExitPressedOnce = false
    private lateinit var navController:NavController
    private val viewModel: SharedViewModel by viewModel()

    private val playerViewModel: PlayerViewModel by viewModel()
    private val albumsViewModel: AlbumsViewModel by viewModel()
    private val artistsViewModel: ArtistsViewModel by viewModel()
    private val foldersViewModel: FoldersViewModel by viewModel()
    private val playlistsViewModel: PlaylistsViewModel by viewModel()
    private val favoritesViewModel: com.example.muzpleer.ui.local.viewmodel.FavoritesViewModel by viewModel()

    //сохранение плейлистов и избранного в файл и загрузка из файла (пункты шторки)
    private val dataBackup = com.example.muzpleer.backup.DataBackupController(this) { result, _ ->
        playlistsViewModel.loadPlaylists()
        favoritesViewModel.loadFavoriteSongs()
        //в режиме «Заменить» плейлисты удалены: если музыка играла из одного из них, плеер остановится
        result.deletedPlaylistIds.forEach { playlistsViewModel.onPlaylistDeleted?.invoke(it) }
    }
    private lateinit var playerLayout: ConstraintLayout
    private lateinit var title: AppCompatTextView
    private lateinit var artist: TextView
    private lateinit var artWork: ImageView
    private lateinit var previous: ImageView
    private lateinit var playPause: ImageView
    private lateinit var next: ImageView
    private lateinit var rewindBack: ImageView
    private lateinit var rewindForward: ImageView
    private lateinit var tvTotalTimeMain: TextView
    private lateinit var tvCurrentTimeMain: TextView
    private lateinit var seekBarMain:SeekBar

    private lateinit var appPreferences: IPreferenceHelper
    private var currentSong: Song? = null
    private var viewPager: ViewPager? = null

    private val storagePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            scanForMusic()
        } else {
            handlePermissionDenied()
        }
        requestNotificationPermissionIfNeeded()
    }

    //Android 13+: без этого разрешения служба играет, но уведомление с кнопками не показывается
    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* результат не нужен: без разрешения музыка просто играет без уведомления */ }

    private var notificationPermissionAsked = false

    private fun requestNotificationPermissionIfNeeded() {
        if (notificationPermissionAsked || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        notificationPermissionAsked = true
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private val manageStorageLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        if (hasStoragePermission()) {
            scanForMusic()
        } else {
            handlePermissionDenied()
        }
        requestNotificationPermissionIfNeeded()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Установить заставку ДО setContentView
        val splashScreen = installSplashScreen()
        // Установить основную тему (переключаемся на обычную тему после заставки)
        setTheme(R.style.Theme_MuzPleer_NoActionBar)
        com.example.muzpleer.util.ThemeManager.apply(this) //цвет акцента из настроек
        super.onCreate(savedInstanceState)

        binding = ActivityMainBinding.inflate(layoutInflater)

        //таймер остановки: возвращаем после перезапуска и показываем значок в нижнем плеере
        com.example.muzpleer.util.SleepTimer.restore(this)
        com.example.muzpleer.util.SleepTimer.remaining.observe(this) { left ->
            val badge = binding.appBarMain.contentMain.timerBadge
            val end = com.example.muzpleer.util.SleepTimer.endWall
            badge.visibility = if (left != null && end != null) android.view.View.VISIBLE else android.view.View.GONE
            if (end != null) binding.appBarMain.contentMain.timerBadgeText.text = com.example.muzpleer.util.SleepTimer.formatEnd(end)
        }
        setContentView(binding.root)
        //фон за экранами из настроек темы (окно, чтобы он был за всеми экранами и мини-плеером)
        window.setBackgroundDrawable(com.example.muzpleer.util.AppBackground.drawable(this, com.example.muzpleer.util.AppBackground.load(this)))
        com.example.muzpleer.util.ThemeManager.playCrossfade(this) //плавный переход после смены темы
        navController = findNavController(R.id.nav_host_fragment_content_main)
        readImportIntent(intent)

        appPreferences =PreferenceHelperImpl(this.application)
        // Находим ViewPager через findViewById
        viewPager = findViewById(R.id.view_pager_local)

        //получаем разрешения
        checkPermissions()
    }

    private fun scanForMusic() {

        initViews()
        startMediaScan()

        //поддержка экшенбара
        setSupportActionBar(binding.appBarMain.toolbar)
        //отключаем показ заголовка тулбара, так как там свой макет с main_title
        supportActionBar?.setDisplayShowTitleEnabled(false)
        //текстовое поле в тулбаре
        with(binding.appBarMain.toolbar.findViewById<TextView>(R.id.main_title)){
            textSize = 16f
            setTextColor(Color.WHITE)
        }
        val drawerLayout: DrawerLayout = binding.drawerLayout
        val navView: NavigationView = binding.navView
        // Passing each menu ID as a set of Ids because each
        // menu should be considered as top level destinations.
        appBarConfiguration = AppBarConfiguration(
            setOf(
                R.id.tabLocalFragment), drawerLayout
        )
        setupActionBarWithNavController(navController, appBarConfiguration)
        //заголовок экранов из шторки ставим по месту назначения: так он верный и при переходе, и при возврате кнопкой Назад
        navController.addOnDestinationChangedListener { _, destination, _ ->
            val titleRes = when (destination.id) {
                R.id.favoritesFragment -> R.string.favorites
                R.id.downloadFragment -> R.string.download_track
                R.id.settingsFragment -> R.string.settings
                R.id.helpFragment -> R.string.help
                R.id.themeFragment -> R.string.change_theme
                R.id.backgroundFragment -> R.string.change_background
                R.id.generateBackgroundFragment -> R.string.gen_bg_title
                R.id.duplicatesFragment -> R.string.duplicates_title
                R.id.splashImageFragment -> R.string.splash_image_title
                else -> null
            }
            titleRes?.let { viewModel.setAppBarTitle(getString(it)) }
        }
        //автоматически связывает пункты меню с destinations в NavGraph
        navView.setupWithNavController(navController)
        //слушатель меню шторки - нужен для дополнительной кастомной логики
        //разделы шторки не складываются в цепочку: повторный выбор не плодит копии экрана,
        //а «Назад» с любого раздела ведёт на вкладки
        val drawerNavOptions = androidx.navigation.navOptions {
            launchSingleTop = true
            popUpTo(R.id.tabLocalFragment) { inclusive = false }
        }
        navView.setNavigationItemSelectedListener(object : NavigationView.OnNavigationItemSelectedListener{
            override fun onNavigationItemSelected(item: MenuItem): Boolean {
                // Выделяем выбранный пункт меню в шторке
                //item.isChecked = true
                binding.drawerLayout.closeDrawer(GravityCompat.START)

                return when (item.itemId) {
                    R.id.nav_update -> {
                        Log.d(TAG, "MainActivity onNavigationItemSelected nav_update")
                        //заново сканируем телефон (раньше этот пункт был в меню вкладки «Все треки»)
                        val currentSong = viewModel.getCurrentSong()
                        viewModel.refreshLibrary(onScanned = { albumsViewModel.syncAlbums(); artistsViewModel.syncArtist(); foldersViewModel.syncFolders(); playlistsViewModel.loadPlaylists() }) {
                            currentSong?.let { viewModel.reloadCurrentSong(it.id) }
                            toast(getString(R.string.data_updated))
                        }
                        true
                    }
                    R.id.nav_download -> {
                        Log.d(TAG, "MainActivity onNavigationItemSelected nav_download")
                        navController.navigate(R.id.downloadFragment, null, drawerNavOptions)
                        true
                    }
                    R.id.nav_export_data -> {
                        dataBackup.startExport()
                        true
                    }
                    R.id.nav_import_data -> {
                        dataBackup.startImport()
                        true
                    }
                    R.id.nav_equalizer -> {
                        navController.navigate(R.id.equalizerFragment, null, drawerNavOptions)
                        true
                    }
                    R.id.nav_theme -> {
                        navController.navigate(R.id.themeFragment, null, drawerNavOptions)
                        true
                    }
                    R.id.nav_setting -> {
                        Log.d(TAG, "MainActivity onNavigationItemSelected nav_setting")
                        navController.navigate(R.id.settingsFragment, null, drawerNavOptions)
                        true
                    }
                    R.id.nav_help ->{
                        Log.d(TAG, "MainActivity onNavigationItemSelected nav_help")
                        navController.navigate(R.id.helpFragment, null, drawerNavOptions)
                        true
                    }
                    R.id.nav_share -> {
                        Log.d(TAG, "MainActivity onNavigationItemSelected nav_share")
                        //поделиться - передаём ссылку на приложение в RuStore
                        shareApp()
                        true
                    }
                    R.id.nav_rate -> {
                        Log.d(TAG, "MainActivity onNavigationItemSelected nav_send")
                        //оценить приложение - открываем страницу приложения в RuStore
                        rateApp()
                        true
                    }
                    else -> false
                }
            }

        })

        //плеер сообщает о смене трека, а список песен и текущая песня хранятся в SharedViewModel
        playerViewModel.onTrackChangedListener = { track -> viewModel.onTrackChanged(track) }

        //удалили плейлист, из которого играет песня: его песни дальше играть не должны
        playlistsViewModel.onPlaylistDeleted = { deletedId ->
            val source = appPreferences.getPlaybackSource()
            if (source?.type == SourceType.PLAYLIST && source.id == deletedId) {
                playerViewModel.stopAndClear()
                viewModel.clearCurrentSong()
                appPreferences.savePlaybackSource(PlaybackSource(SourceType.SONGS))
                Toast.makeText(this, R.string.playlist_deleted_playing, Toast.LENGTH_LONG).show()
            }
        }

        playerViewModel.currentPosition.observe(this) { position ->
            tvCurrentTimeMain.text = formatTime(position)
            seekBarMain.progress = position.toInt()
        }

        playerViewModel.duration.observe(this) { duration ->
            tvTotalTimeMain.text = formatTime(duration)
            seekBarMain.max = duration.toInt()
            //позиция приходит раньше длительности и обрезается по старому max (на паузе новых значений нет)
            playerViewModel.currentPosition.value?.let { seekBarMain.progress = it.toInt() }
        }

        playerViewModel.isPlaying.observe(this) { isPlaying ->
            com.example.muzpleer.util.NowPlaying.isPlaying.value = isPlaying //для эквалайзера в строках списков
            playPause.setImageResource(
                if (isPlaying) R.drawable.ic_pause_accent else R.drawable.ic_play_accent
            )
        }

        viewModel.songAndPlaylist.observe(this) { songAndPlaylist ->
            //находим индекс трека в плейлисте
            val indexOfTrack =
                songAndPlaylist.playlist.indexOfFirst { it.mediaUri == songAndPlaylist.song.mediaUri }

            Log.d(TAG, "###MainActivity scanForMusic " +
                    "indexOfTrack = $indexOfTrack " +
                    "songAndPlaylist.playlist.size = ${songAndPlaylist.playlist.size}" +
                    " currentSong title= ${songAndPlaylist.song.title} ")

            playerViewModel.setPlaylistForHandler(songAndPlaylist.playlist, indexOfTrack)
        }

        viewModel.currentSong.observe(this) {songCurrent->
            currentSong = songCurrent

            if (songCurrent != null) {
                title.text=songCurrent.title
                artist.text=songCurrent.artist
            } else {
                //музыка остановлена, очередь очищена
                title.text = ""
                artist.text = ""
            }

            songCurrent?.artUri?.let{artUri->
                Log.d(TAG,"### MainActivity currentSong.observe uri = $artUri")
                // Загружаем изображение
                try {
                    if (isContentProviderUri(artUri)){
                        // Загрузка обложки из  content:/com.android.providers.downloads
                        showImageWithGlide(binding.root.context, artUri, artWork, songCurrent, binding)
                    }else  if (isContentProviderUriPicker(artUri.toString())){
                        val  photoPickerUri =artUri.toString().toUri()
                        showImageWithGlide(binding.root.context, photoPickerUri, artWork, songCurrent, binding)
                    }else{
                        // Загрузка обложки из кэша приложения
                        showImageWithGlide(binding.root.context, File(artUri), artWork, songCurrent, binding)
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "❌ MainActivity exception when loading: ${e.message}")
                    //при ошибке грузим картинку ошибки
                    artWork.setImageResource(R.drawable.muz_player3)
                }
            }?: artWork.setImageResource(R.drawable.muz_player3)  //если artUri = null
        }
           //управление видимостью нижнего плеера из фрагмента:
            playerViewModel.playerVisibility.observe(this) { isVisible ->
                playerLayout.visibility = if (isVisible) View.VISIBLE else View.GONE
            }

        viewModel.coverImageUri.observe(this) { uri ->
            val selectedSong = viewModel.getSelectedSong()
            val currentSong = viewModel.getCurrentSong()
            if (currentSong != null && currentSong.id == selectedSong?.id) {
                // Раньше здесь грузилась старая обложка currentSong.artUri, а не новая uri,
                // поэтому нижний плеер не обновлялся после замены обложки
                if (uri == null) {
                    artWork.setImageResource(R.drawable.muz_player3)
                } else {
                    val artUri = uri.toString()
                    currentSong.artUri = artUri
                    Log.d(TAG, "3*** MainActivity coverImageUri.observe " +
                            "currentSong.artUri =  ${currentSong.artUri} title = ${currentSong.title}")
                    try {
                        if (isContentProviderUri(artUri)) {
                            // Загрузка обложки из  content:/com.android.providers.downloads
                            showImageWithGlide(binding.root.context, artUri, artWork, currentSong, binding)
                        } else if (isContentProviderUriPicker(artUri)) {
                            showImageWithGlide(binding.root.context, artUri.toUri(), artWork, currentSong, binding)
                        } else {
                            // Загрузка обложки из кэша приложения
                            showImageWithGlide(binding.root.context, File(artUri), artWork, currentSong, binding)
                        }
                    } catch (e: Exception) {
                        Log.e(TAG, "❌Security exception when loading: ${e.message}")
                        //при ошибке грузим картинку ошибки
                        artWork.setImageResource(R.drawable.muz_player3)
                    }
                }
            }
        }

        viewModel.appBarTitle.observe(this){title->
           binding.appBarMain.mainTitle.text = title
        }

       //initMenu() нельзя - иначе двоится меню тулбара
    }
    fun updateToolbarTitle(title: String) {
        Log.d(TAG, "### ### MainActivity updateToolbarTitle title = $title ")
        binding.appBarMain.mainTitle.text = title
    }

    /** Временный показ цвета панелей (экран «Сменить тему»); null - вернуть цвет из темы. */
    fun previewPanelColor(color: Int?) {
        val c = color ?: panelColor()
        binding.appBarMain.toolbar.setBackgroundColor(c)
        binding.appBarMain.contentMain.playerBottom.setBackgroundColor(c)
    }

    fun getCurrentTitle(): String {
        return binding.appBarMain.mainTitle.text.toString()
    }

    // Для сброса к заголовку вкладки
    fun   resetToTabTitle() {
        // Получаем текущий фрагмент из NavController
        val currentFragment = navController.currentDestination?.let { destination ->
            when (destination.id) {
                R.id.tabLocalFragment -> {
                    // Получаем TabLocalFragment из NavHost
                    val navHostFragment = supportFragmentManager.findFragmentById(R.id.nav_host_fragment_content_main) as? NavHostFragment
                    val childFragment = navHostFragment?.childFragmentManager?.fragments?.firstOrNull()
                    (childFragment as? TabLocalFragment)
                }
                else -> null
            }
        }
        if (currentFragment is TabLocalFragment) {
            //название текущей вкладки и число строк в её списке
            val tabTitle = currentFragment.currentToolbarTitle() ?: "Музыка на ладони"
            binding.appBarMain.mainTitle.text = tabTitle
        } else {
            // Если не на вкладках, ставим стандартный заголовок
            binding.appBarMain.mainTitle.text = "Музыка на ладони"
        }
    }

    private fun formatTime(millis: Long): String {
        val seconds = (millis / 1000) % 60
        val minutes = (millis / (1000 * 60)) % 60
        return String.format("%02d:%02d", minutes, seconds)
    }

    private fun initViews() {
        playerLayout = binding.appBarMain.contentMain.playerBottom

        title=binding.appBarMain.contentMain.title
        artist=binding.appBarMain.contentMain.artist
        artWork=binding.appBarMain.contentMain.artwork
        previous=binding.appBarMain.contentMain.previous
        playPause=binding.appBarMain.contentMain.playPause
        next=binding.appBarMain.contentMain.next
        rewindBack = binding.appBarMain.contentMain.rewindBack
        rewindForward = binding.appBarMain.contentMain.rewindForward
        seekBarMain = binding.appBarMain.contentMain.seekBarMain
        tvCurrentTimeMain = binding.appBarMain.contentMain.tvCurrentTimeMain
        tvTotalTimeMain = binding.appBarMain.contentMain.tvTotalTimeMain

        previous.setOnClickListener { playerViewModel.playPrevious() }
        playPause.setOnClickListener { playerViewModel.togglePlayPause() }
        next.setOnClickListener { playerViewModel.playNext() }
        rewindBack.setOnClickListener {playerViewModel.seekRelative(-5000) } // -5 секунд
        rewindForward.setOnClickListener {  playerViewModel.seekRelative(15000) } // +15 секунд

        //экрану плеера нужна текущая песня: без неё (очередь очищена) переходить некуда
        val openPlayerScreen: () -> Unit = { if (currentSong != null) navController.navigate(R.id.playerFragment) }
        artWork.setOnClickListener { openPlayerScreen() }
        title.setOnClickListener { openPlayerScreen() }
        artist.setOnClickListener { openPlayerScreen() }

        ///перемещение прогресса в нижнем плеере
        seekBarMain.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    playerViewModel.seekTo(progress.toLong())
                }
            }
            override fun onStartTrackingTouch(seekBar: SeekBar) {}
            override fun onStopTrackingTouch(seekBar: SeekBar) {}
        })
    }

    private var playbackSourceOpened = false

    //трек, добавленный через «Поделиться» из другого приложения: после обновления данных открываем его папку
    private var pendingImport: Pair<String, Long>? = null

    private fun readImportIntent(i: Intent?) {
        val folder = i?.getStringExtra(ImportActivity.EXTRA_FOLDER) ?: return
        pendingImport = folder to i.getLongExtra(ImportActivity.EXTRA_SONG_ID, -1L)
        i.removeExtra(ImportActivity.EXTRA_FOLDER)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readImportIntent(intent)
        if (pendingImport != null) {
            viewModel.refreshLibrary(onScanned = { albumsViewModel.syncAlbums(); artistsViewModel.syncArtist(); foldersViewModel.syncFolders(); playlistsViewModel.loadPlaylists() }) {
                openImported()
            }
        }
    }

    private fun openImported() {
        val (path, songId) = pendingImport ?: return
        pendingImport = null
        playbackSourceOpened = true
        navController.popBackStack(R.id.tabLocalFragment, false)
        (supportFragmentManager.findFragmentById(R.id.nav_host_fragment_content_main)
            ?.childFragmentManager?.primaryNavigationFragment as? TabLocalFragment)
            ?.takeIf { it.isAdded && it.view != null }
            ?.viewPager?.currentItem = SourceType.FOLDER.tab
        navController.navigate(
            R.id.songListFolderFragment,
            bundleOf("folderPath" to path, "folderName" to java.io.File(path).name, "scrollToSongId" to songId)
        )
    }

    /**
     * При запуске приложения открывает экран со списком песен (плейлист, альбом, исполнитель, папка) или вкладку
     * (песни, избранное), из которых была выбрана играющая песня. Один раз за запуск и только с главного экрана.
     */
    private fun openPlaybackSource() {
        if (playbackSourceOpened) return
        playbackSourceOpened = true
        if (navController.currentDestination?.id != R.id.tabLocalFragment) return
        val source = appPreferences.getPlaybackSource() ?: return
        val tabs = supportFragmentManager.findFragmentById(R.id.nav_host_fragment_content_main)
            ?.childFragmentManager?.primaryNavigationFragment as? TabLocalFragment ?: return
        if (!tabs.isAdded || tabs.view == null) return

        when (source.type) {
            SourceType.SONGS, SourceType.FAVORITES -> tabs.viewPager.currentItem = source.type.tab
            SourceType.PLAYLIST -> {
                //плейлиста могло уже не быть
                playlistsViewModel.setCurrentPlaylistByPlaylistId(source.id) { playlist ->
                    if (playlist != null && navController.currentDestination?.id == R.id.tabLocalFragment) {
                        tabs.viewPager.currentItem = source.type.tab
                        navController.navigate(
                            R.id.songPlaylistFragment,
                            bundleOf("playlistId" to source.id, "playlistName" to source.name)
                        )
                    }
                }
            }
            SourceType.ALBUM, SourceType.ARTIST, SourceType.FOLDER -> {
                //экран списка берёт для щелчка по песне общий список из SharedViewModel: восстанавливаем его
                val songs = viewModel.songsFromIds(appPreferences.getQueueIds())
                if (songs.isEmpty()) return
                viewModel.setPlaylist(songs)
                tabs.viewPager.currentItem = source.type.tab
                when (source.type) {
                    SourceType.ALBUM -> navController.navigate(
                        R.id.songListAlbumFragment, bundleOf("albumId" to source.id, "albumName" to source.name))
                    SourceType.ARTIST -> navController.navigate(
                        R.id.songListArtistFragment, bundleOf("artistId" to source.id, "artistName" to source.name))
                    else -> navController.navigate(
                        R.id.songListFolderFragment, bundleOf("folderPath" to source.key, "folderName" to source.name))
                }
            }
        }
    }

    private fun startMediaScan() {

        //сначала сканируем телефон, затем обновляем остальные вкладки (внутри refreshLibrary)
        viewModel.refreshLibrary(onScanned = { albumsViewModel.syncAlbums(); artistsViewModel.syncArtist(); foldersViewModel.syncFolders(); playlistsViewModel.loadPlaylists() }) {
            // Восстанавливаем последнюю песню
            //если музыка уже играет в фоне, текущий трек известен плееру: возвращать сохранённый (старый) трек нельзя
            val savedSongId = appPreferences.getCurrentSongId()
            if (savedSongId != -1L && !playerViewModel.hasCurrentTrack()) {
                viewModel.restoreLastSong(savedSongId, appPreferences.getQueueIds())
            }

            //Обновляем обложки принудительно очень медленно грузится всё//todo
            //viewModel.refreshArtworks()

            //восстанавливаем заголовок тулбара
            resetToTabTitle()
            //песня играет или стоит на паузе: открываем список, из которого она выбрана
            if (pendingImport != null) openImported()
            else if (playerViewModel.hasCurrentTrack()) openPlaybackSource()

            Log.d(TAG, "###MainActivity startMediaScan savedSongId = $savedSongId CurrentSong =  ${ viewModel.getCurrentSong()?.title}")
        }
    }

    override fun onSupportNavigateUp(): Boolean {
        val navController = findNavController(R.id.nav_host_fragment_content_main)
        return navController.navigateUp(appBarConfiguration) || super.onSupportNavigateUp()
    }

    override fun onStop() {
        super.onStop()
        // Сохраняем текущую песню при закрытии
        currentSong?.let { appPreferences.saveCurrentSongId(it.id)  }
        //сохраняем индекс текущей песни в списке вкладки песен
        appPreferences.saveIndexOfCurrentSong(viewModel.getIndexOfCurrentSong())
        Log.d(TAG, "###MainActivity onStop " +
                "currentSong id =  ${currentSong?.id} индекс = ${viewModel.getIndexOfCurrentSong()}")
    }

    override fun onDestroy() {
        super.onDestroy()
        playerViewModel.onTrackChangedListener = null
        playlistsViewModel.onPlaylistDeleted = null
        Log.d(TAG, "###MainActivity onDestroy currentSong id =  ${currentSong?.id} индекс = ${viewModel.getIndexOfCurrentSong()}")
    }

    private fun checkPermissions() {
        when {
            hasStoragePermission() -> {
                scanForMusic()
                requestNotificationPermissionIfNeeded()
            }
            shouldShowRequestPermissionRationale(getRequiredPermission()) -> {
                showPermissionRationale()
            }
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !Environment.isExternalStorageManager() -> {
                requestManageExternalStorage()
            }
            else -> {
                requestStoragePermission()
            }
        }
    }

    private fun hasStoragePermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager() ||
                    ContextCompat.checkSelfPermission(
                        this,
                        Manifest.permission.READ_MEDIA_AUDIO
                    ) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.READ_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
        }
    }

    private fun getRequiredPermission(): String {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
    }

    private fun requestStoragePermission() {
        storagePermissionLauncher.launch(getRequiredPermission())
    }

    private fun requestManageExternalStorage() {
        try {
            val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION)
            intent.data = "package:$packageName".toUri()
            manageStorageLauncher.launch(intent)
        } catch (e: Exception) {
            val intent = Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
            manageStorageLauncher.launch(intent)
        }
    }

    private fun showPermissionRationale() {
        AlertDialog.Builder(this)
            .setTitle("Требуется разрешение")
            .setMessage("Для поиска музыкальных треков приложению нужен доступ к вашим аудиофайлам")
            .setPositiveButton("Разрешить") { _, _ ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    requestManageExternalStorage()
                } else {
                    requestStoragePermission()
                }
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun handlePermissionDenied() {
        if (!shouldShowRequestPermissionRationale(getRequiredPermission())) {
            showOpenSettingsDialog()
        } else {
            Toast.makeText(
                this,
                "Разрешение отклонено. Функционал ограничен",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun showOpenSettingsDialog() {
        AlertDialog.Builder(this)
            .setTitle("Требуется разрешение")
            .setMessage("Вы запретили доступ к медиафайлам. Хотите открыть настройки и предоставить разрешение?")
            .setPositiveButton("Настройки") { _, _ ->
                openAppSettings()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun openAppSettings() {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
        intent.data = Uri.fromParts("package", packageName, null)
        startActivity(intent)
    }

    //при нажатии на кнопку Назад если фрагмент реализует BackButtonListener, вызываем метод backPressed
    //при этом если мы в homeFragment   - выходим из приложения по двойному щелчку,
    // а если в другом экране - делаем то, что там прописано
    override fun onBackPressed() {
        //если мы в homeFragment, то при нажатии Назад показываем Snackbar и при повторном
        //нажати в течении 2 секунд закрываем приложение
        Log.d(TAG,"MainActivity onBackPressed  Destination = ${navController.currentDestination?.label}")
        if( navController.currentDestination?.id  == R.id.tabLocalFragment){
            Log.d(TAG, "MainActivity onBackPressed  это TabLocalFragment")
            //если флаг = true - а это при двойном щелчке - закрываем программу
            if (doubleBackToExitPressedOnce) {
                super.onBackPressed()
                return
            }
            doubleBackToExitPressedOnce = true //выставляем флаг = true
            //закрываем шторку, если была открыта
            if (binding.drawerLayout.isDrawerOpen(GravityCompat.START)) {
                binding.drawerLayout.closeDrawer(GravityCompat.START)
            }
            //показываем Snackbar: Для выхода нажмите  НАЗАД  ещё раз
            Snackbar.make(
                findViewById(android.R.id.content), this.getString(R.string.forExit),
                Snackbar.LENGTH_SHORT
            ).show()
            //запускаем поток, в котором через 2 секунды меняем флаг
            Handler(Looper.getMainLooper())
                .postDelayed({ doubleBackToExitPressedOnce = false }, 2000)
        }else{
            Log.d(TAG, "MainActivity onBackPressed  это НЕ TabLocalFragment ")
            super.onBackPressed()
            // После возврата нельзя делать resetToTabTitle() - всё сделано
            // через запоминание предыдущего заголовка
        }
    }

    companion object{
        const val TAG = "33333"
    }

    //страница приложения в RuStore (идентификатор приложения совпадает с адресом в каталоге)
    private fun rustoreUrl() = "https://www.rustore.ru/catalog/app/$packageName"

    private fun shareApp() {
        try {
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, getString(R.string.app_name))
                putExtra(Intent.EXTRA_TEXT,
                    "Скачайте музыкальный плеер «${getString(R.string.app_name)}» в RuStore: ${rustoreUrl()}")
            }
            startActivity(Intent.createChooser(shareIntent, "Поделиться приложением"))
        } catch (e: Exception) {
            Toast.makeText(this, "Не удалось поделиться приложением", Toast.LENGTH_SHORT).show()
            Log.e(TAG, "Ошибка при отправке ссылки на приложение: ${e.message}")
        }
    }

    private fun rateApp() {
        val uri = rustoreUrl().toUri()
        try {
            //сначала пробуем открыть страницу в приложении RuStore
            startActivity(Intent(Intent.ACTION_VIEW, uri).apply { setPackage("ru.vk.store") })
        } catch (e: ActivityNotFoundException) {
            //RuStore не установлен или не принял ссылку - открываем страницу в браузере
            try {
                startActivity(Intent(Intent.ACTION_VIEW, uri))
            } catch (e2: Exception) {
                Toast.makeText(this, "Не удалось открыть страницу приложения", Toast.LENGTH_SHORT).show()
            }
        } catch (e: Exception) {
            Toast.makeText(this, "Ошибка при открытии магазина", Toast.LENGTH_SHORT).show()
            Log.e(TAG, "Ошибка при открытии магазина: ${e.message}")
        }
    }


    fun showImageWithGlide(context:Context, artUri:Any, imageView: ImageView,
                           track: Song, binding: ActivityMainBinding){
        // Загрузка обложки
        Glide.with(context)
            .load(artUri)
            .placeholder(R.drawable.muz_player3)
            .error(R.drawable.muz_player3)
            .diskCacheStrategy(DiskCacheStrategy.AUTOMATIC)
            .addListener(object : RequestListener<Drawable> {
                override fun onLoadFailed(
                    e: GlideException?,
                    model: Any?,
                    target: com.bumptech.glide.request.target.Target<Drawable?>,
                    isFirstResource: Boolean
                ): Boolean {
                    Log.d(TAG, "❌MainActivity Glide load failed for" +
                            " track title = ${track.title} URI: $artUri")
                    artWork.setImageResource(R.drawable.muz_player3)
                    return false
                }

                override fun onResourceReady(
                    resource: Drawable,
                    model: Any,
                    target: com.bumptech.glide.request.target.Target<Drawable?>?,
                    dataSource: DataSource,
                    isFirstResource: Boolean
                ): Boolean {
                    Log.d(TAG, "✅Glide load success in MainActivity  for URI: $artUri")
                    Log.d(TAG, "✅ DataSource in MainActivity : $dataSource target = ${target.toString()}") // 👈 Важно! Покажет откуда загружено
                    return false
                }
            })
            .into(imageView)
    }
}
