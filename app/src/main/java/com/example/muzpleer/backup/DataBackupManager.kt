package com.example.muzpleer.backup

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.room.withTransaction
import com.example.muzpleer.room.AppDatabase
import com.example.muzpleer.room.dao.FavoriteDao
import com.example.muzpleer.room.dao.PlaylistDao
import com.example.muzpleer.room.dao.SongDao
import com.example.muzpleer.room.entity.FavoriteSong
import com.example.muzpleer.room.entity.PlaylistFile
import com.example.muzpleer.room.entity.PlaylistSongCrossRef
import com.example.muzpleer.room.entity.SongFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.abs

/**
 * Перенос плейлистов и избранного между установками в один JSON-файл.
 *
 * В базе плейлисты и избранное связаны с песнями по id записи в медиатеке телефона, а он после переустановки
 * или на другом телефоне другой. Поэтому в файл пишется описание песни (путь, название, исполнитель, длительность,
 * размер), а при загрузке песня ищется среди треков, уже найденных приложением на телефоне.
 * Обложки не переносятся.
 */
class DataBackupManager(
    private val context: Context,
    private val database: AppDatabase,
    private val songDao: SongDao,
    private val playlistDao: PlaylistDao,
    private val favoriteDao: FavoriteDao
) {

    /** Песня в файле. */
    data class TrackRef(
        val title: String,
        val artist: String,
        val duration: Long,
        val size: Long,
        val path: String
    ) {
        /** Как показывать песню в списке «не найдено». */
        fun displayName(): String {
            val t = title.ifBlank { File(path).nameWithoutExtension }
            return if (artist.isBlank() || artist == "Неизвестно" || artist == "null") t else "$artist - $t"
        }
    }

    data class PlaylistRef(val name: String, val createdAt: Long, val tracks: List<TrackRef>)

    /** Разобранный файл. */
    data class BackupData(val playlists: List<PlaylistRef>, val favorites: List<TrackRef>) {
        val songsInPlaylists: Int get() = playlists.sumOf { it.tracks.size }
    }

    enum class ImportMode { ADD, REPLACE }

    data class ImportResult(
        val playlistsCreated: Int,
        val playlistsMerged: Int,
        val songsAdded: Int,
        val favoritesAdded: Int,
        /** Песни из файла, которых нет на этом телефоне (без повторов). */
        val missing: List<String>,
        /** id плейлистов, удалённых в режиме «Заменить». */
        val deletedPlaylistIds: List<Long>
    )

    class BackupFormatException(message: String) : Exception(message)

    // ---------------------------------------------------------------- экспорт

    /** Пишет плейлисты и избранное в файл по [uri]. Возвращает (число плейлистов, число избранных песен). */
    suspend fun export(uri: Uri): Pair<Int, Int> = withContext(Dispatchers.IO) {
        val songCache = HashMap<Long, SongFile?>()
        suspend fun track(songId: Long): TrackRef? {
            val f = songCache.getOrPut(songId) { songDao.getById(songId) } ?: return null
            return TrackRef(f.title.orEmpty(), f.artist.orEmpty(), f.duration, f.size, f.path)
        }

        val playlistsJson = JSONArray()
        var playlistCount = 0
        for (p in playlistDao.getAllPlaylists()) {
            val tracks = JSONArray()
            for (ref in playlistDao.getPlaylistSongs(p.id)) track(ref.songId)?.let { tracks.put(it.toJson()) }
            playlistsJson.put(JSONObject().apply {
                put("name", p.playlistName)
                put("createdAt", p.createdAt)
                put("songs", tracks)
            })
            playlistCount++
        }

        val favoritesJson = JSONArray()
        var favoriteCount = 0
        for (fav in favoriteDao.getAllOrdered()) {
            track(fav.songId)?.let { favoritesJson.put(it.toJson()); favoriteCount++ }
        }

        val root = JSONObject().apply {
            put("app", APP_TAG)
            put("format", FORMAT_VERSION)
            put("exportedAt", System.currentTimeMillis())
            put("playlists", playlistsJson)
            put("favorites", favoritesJson)
        }
        val out = context.contentResolver.openOutputStream(uri, "wt")
            ?: throw BackupFormatException("Не удалось открыть файл для записи")
        out.use { it.write(root.toString(2).toByteArray(Charsets.UTF_8)) }
        Log.d(TAG, "DataBackupManager export playlists = $playlistCount favorites = $favoriteCount")
        playlistCount to favoriteCount
    }

    // ---------------------------------------------------------------- чтение файла

    /** Читает и проверяет файл; базу не меняет. */
    suspend fun read(uri: Uri): BackupData = withContext(Dispatchers.IO) {
        val text = context.contentResolver.openInputStream(uri)?.use { String(it.readBytes(), Charsets.UTF_8) }
            ?: throw BackupFormatException("Не удалось открыть файл")
        val root = try {
            JSONObject(text.removePrefix("\uFEFF"))
        } catch (e: Exception) {
            throw BackupFormatException("Это не файл с данными приложения")
        }
        if (root.optString("app") != APP_TAG) throw BackupFormatException("Это не файл с данными приложения")
        if (root.optInt("format", 0) > FORMAT_VERSION) {
            throw BackupFormatException("Файл создан в более новой версии приложения. Обновите приложение")
        }
        val playlists = mutableListOf<PlaylistRef>()
        root.optJSONArray("playlists")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val name = o.optString("name").trim()
                if (name.isEmpty()) continue
                playlists.add(PlaylistRef(name, o.optLong("createdAt", System.currentTimeMillis()), o.optJSONArray("songs").toTracks()))
            }
        }
        BackupData(playlists, root.optJSONArray("favorites").toTracks())
    }

    // ---------------------------------------------------------------- загрузка в базу

    /** Сколько песен сейчас найдено на телефоне (если ноль, сопоставлять не с чем). */
    suspend fun libraryIsEmpty(): Boolean = withContext(Dispatchers.IO) { songDao.getAllIds().isEmpty() }

    suspend fun import(data: BackupData, mode: ImportMode): ImportResult = withContext(Dispatchers.IO) {
        val matcher = TrackMatcher(songDao.getAllFiles())
        val missing = LinkedHashSet<String>()
        var created = 0
        var merged = 0
        var songsAdded = 0
        var favoritesAdded = 0
        val deleted = mutableListOf<Long>()

        database.withTransaction {
            if (mode == ImportMode.REPLACE) {
                for (p in playlistDao.getAllPlaylists()) {
                    deleted.add(p.id)
                    playlistDao.deleteById(p.id) //песни плейлиста удаляются каскадом
                }
                favoriteDao.deleteAll()
            }

            val existing = playlistDao.getAllPlaylists().toMutableList()
            var nextPlaylistOrder = (playlistDao.getMaxPlaylistOrder() ?: -1) + 1

            for (p in data.playlists) {
                var target = if (mode == ImportMode.ADD) existing.firstOrNull { it.playlistName.equals(p.name, ignoreCase = true) } else null
                if (target == null) {
                    val id = playlistDao.insert(
                        PlaylistFile(
                            playlistName = p.name,
                            songCount = 0,
                            createdAt = p.createdAt,
                            updatedAt = System.currentTimeMillis(),
                            sortOrder = nextPlaylistOrder++
                        )
                    )
                    target = playlistDao.getPlaylistById(id)!!
                    existing.add(target)
                    created++
                } else {
                    merged++
                }
                val inPlaylist = playlistDao.getSongIdsInPlaylist(target.id).toMutableSet()
                var order = (playlistDao.getMaxSongOrderInPlaylist(target.id) ?: -1) + 1
                for (t in p.tracks) {
                    val song = matcher.find(t)
                    if (song == null) { missing.add(t.displayName()); continue }
                    if (!inPlaylist.add(song.mediaStoreId)) continue //песня уже в плейлисте
                    playlistDao.insertSong(PlaylistSongCrossRef(target.id, song.mediaStoreId, order++, System.currentTimeMillis()))
                    songsAdded++
                }
                playlistDao.update(target.copy(songCount = playlistDao.getSongCount(target.id), updatedAt = System.currentTimeMillis()))
            }

            var favOrder = (favoriteDao.getMaxSortOrder() ?: -1) + 1
            for (t in data.favorites) {
                val song = matcher.find(t)
                if (song == null) { missing.add(t.displayName()); continue }
                if (favoriteDao.isFavorite(song.mediaStoreId)) continue
                favoriteDao.insert(FavoriteSong(songId = song.mediaStoreId, sortOrder = favOrder++))
                favoritesAdded++
            }
        }
        Log.d(TAG, "DataBackupManager import mode = $mode created = $created merged = $merged songs = $songsAdded fav = $favoritesAdded missing = ${missing.size}")
        ImportResult(created, merged, songsAdded, favoritesAdded, missing.toList(), deleted)
    }

    // ---------------------------------------------------------------- сопоставление песен

    /**
     * Ищет песню из файла среди песен телефона: по пути, затем по размеру и названию (или имени файла),
     * затем по названию, исполнителю и длительности (с запасом 2 секунды).
     */
    private class TrackMatcher(files: List<SongFile>) {
        private val byPath = HashMap<String, SongFile>()
        private val bySizeName = HashMap<String, SongFile>()
        private val byTitle = HashMap<String, MutableList<SongFile>>()

        init {
            for (f in files) {
                byPath.putIfAbsent(f.path, f)
                if (f.size > 0) {
                    bySizeName.putIfAbsent("${f.size}|${norm(f.title.orEmpty())}", f)
                    bySizeName.putIfAbsent("${f.size}|${norm(File(f.path).nameWithoutExtension)}", f)
                }
                byTitle.getOrPut(norm(f.title.orEmpty())) { mutableListOf() }.add(f)
            }
        }

        fun find(t: TrackRef): SongFile? {
            byPath[t.path]?.let { return it }
            if (t.size > 0) {
                bySizeName["${t.size}|${norm(t.title)}"]?.let { return it }
                bySizeName["${t.size}|${norm(File(t.path).nameWithoutExtension)}"]?.let { return it }
            }
            val title = norm(t.title)
            if (title.isEmpty()) return null
            val artist = norm(t.artist)
            return byTitle[title]?.firstOrNull { f ->
                (artist.isEmpty() || norm(f.artist.orEmpty()) == artist) && abs(f.duration - t.duration) <= 2000
            }
        }

        private fun norm(s: String) = s.lowercase().filter { it.isLetterOrDigit() }
    }

    // ---------------------------------------------------------------- JSON

    private fun TrackRef.toJson() = JSONObject().apply {
        put("title", title)
        put("artist", artist)
        put("duration", duration)
        put("size", size)
        put("path", path)
    }

    private fun JSONArray?.toTracks(): List<TrackRef> {
        if (this == null) return emptyList()
        val list = mutableListOf<TrackRef>()
        for (i in 0 until length()) {
            val o = optJSONObject(i) ?: continue
            list.add(TrackRef(o.optString("title"), o.optString("artist"), o.optLong("duration"), o.optLong("size"), o.optString("path")))
        }
        return list
    }

    companion object {
        private const val TAG = "33333"
        private const val APP_TAG = "MuzPleer"
        private const val FORMAT_VERSION = 1
    }
}
