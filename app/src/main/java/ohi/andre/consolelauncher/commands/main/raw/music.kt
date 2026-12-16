package ohi.andre.consolelauncher.commands.main.raw

import android.content.Intent
import ohi.andre.consolelauncher.managers.mediaplayer.MediaPlayerActivity
import ohi.andre.consolelauncher.R
import ohi.andre.consolelauncher.commands.CommandAbstraction
import ohi.andre.consolelauncher.commands.ExecutePack
import ohi.andre.consolelauncher.commands.main.MainPack
import ohi.andre.consolelauncher.commands.main.specific.ParamCommand
import ohi.andre.consolelauncher.managers.music.MusicManager2
import ohi.andre.consolelauncher.tuils.Tuils
import ohi.andre.consolelauncher.managers.music.ExternalMusicControl
import java.util.Locale
import ohi.andre.consolelauncher.managers.media.MediaLibrary
import ohi.andre.consolelauncher.managers.xml.XMLPrefsManager
import ohi.andre.consolelauncher.managers.xml.options.Behavior

/**
 * No songs found. When they were meant to come from songs_folder, say how to add the folder instead: builds without
 * storage access (Play Store, Android 13+) cannot list it, and media -add works without that permission.
 */
private fun emptyLibrary(pack: ExecutePack): String {
    val fromFolder = XMLPrefsManager.get(Behavior.songs_folder).isNotEmpty() &&
        !XMLPrefsManager.getBoolean(Behavior.songs_from_mediastore) && MediaLibrary.folders(pack.context).isEmpty()
    return pack.context.getString(if (fromFolder) R.string.music_songs_folder_hint else R.string.no_songs)
}

class music : ParamCommand() {
    private enum class Param : ohi.andre.consolelauncher.commands.main.Param {
        `open` {
            override fun exec(pack: ExecutePack): String? {
                if ((pack as MainPack).player == null) {
                    // Built-in player off: open the other player instead (preferred_music_app, else the one playing).
                    return if (ExternalMusicControl.open(pack.context)) null else pack.context.getString(R.string.player_music_off)
                }
                pack.context.startActivity(Intent(pack.context, MediaPlayerActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return null
            }
        },
        next {
            override fun exec(pack: ExecutePack): String? {
                if (followActive(pack as MainPack, ExternalMusicControl.Action.NEXT)) return null
                if (pack.player == null) {
                    execute(pack, ExternalMusicControl.Action.NEXT)
                    return null
                }

                pack.player!!.useLocalSongs()
                val title = pack.player!!.playNext()
                // An empty library answers with its own message, which is not a song title.
                if (title == pack.context.getString(R.string.no_songs)) return emptyLibrary(pack)
                if (title != null) return pack.context.getString(R.string.output_playing) + Tuils.SPACE + title
                return null
            }
        },
        previous {
            override fun exec(pack: ExecutePack): String? {
                if (followActive(pack as MainPack, ExternalMusicControl.Action.PREVIOUS)) return null
                if (pack.player == null) {
                    execute(pack, ExternalMusicControl.Action.PREVIOUS)
                    return null
                }

                pack.player!!.useLocalSongs()
                val title = pack.player!!.playPrev()
                // An empty library answers with its own message, which is not a song title.
                if (title == pack.context.getString(R.string.no_songs)) return emptyLibrary(pack)
                if (title != null) return pack.context.getString(R.string.output_playing) + Tuils.SPACE + title
                return null
            }
        },
        ls {
            override fun exec(pack: ExecutePack): String? {
                if ((pack as MainPack).player == null) return pack.context.getString(R.string.player_music_off)

                return pack.player!!.lsSongs()
            }
        },
        play {
            override fun exec(pack: ExecutePack): String? {
                if (followActive(pack as MainPack, ExternalMusicControl.Action.PLAY_PAUSE)) return null
                if (pack.player == null) {
                    execute(pack, ExternalMusicControl.Action.PLAY_PAUSE)
                    return null
                }

                pack.player!!.useLocalSongs()
                val title = pack.player!!.play()
                if (title == null) return if (pack.player!!.songs.isNullOrEmpty() && pack.player!!.currentSong() == null) emptyLibrary(pack) else null
                return pack.context.getString(R.string.output_playing) + Tuils.SPACE + title
            }
        },
        stop {
            override fun exec(pack: ExecutePack): String? {
                if ((pack as MainPack).player == null) {
                    execute(pack, ExternalMusicControl.Action.STOP)
                    return null
                }

                pack.player!!.stop()
                return null
            }
        },
        select {
            override fun args(): IntArray? {
                return intArrayOf(CommandAbstraction.SONG)
            }

            override fun exec(pack: ExecutePack): String? {
                if ((pack as MainPack).player == null) return pack.context.getString(R.string.player_music_off)

                val s = pack.getString()
                pack.player!!.useLocalSongs()
                pack.player!!.select(s)
                return null
            }

            override fun onArgNotFound(pack: ExecutePack, indexNotFound: Int): String? {
                return pack.context.getString(R.string.output_songnotfound)
            }
        },
        info {
            override fun exec(pack: ExecutePack): String? {
                val context = pack.context
                val m: MusicManager2? = (pack as MainPack).player
                val song = m?.currentSong()
                if (m == null || song == null) {
                    // The built-in player is off or idle: report the other music app instead (#36).
                    val other = ExternalMusicControl.nowPlaying(context)
                        ?: return context.getString(if (m == null) R.string.player_music_off else R.string.output_songnotfound)
                    val builder = StringBuilder(context.getString(R.string.command_music_name_b3f69)).append(other.title ?: "-")
                    other.artist?.let { builder.append(Tuils.NEWLINE).append(it) }
                    builder.append(Tuils.NEWLINE).append(Tuils.NEWLINE).append(progress(context, other.position.toInt(), other.duration.toInt()))
                    return builder.toString()
                }

                val builder = StringBuilder()
                builder.append(context.getString(R.string.command_music_name_b3f69)).append(song.getTitle()).append(Tuils.NEWLINE)
                if (song.getID() == -1L) builder.append(context.getString(R.string.command_music_path_e97fe)).append(song.getPath())
                    .append(Tuils.NEWLINE)
                builder.append(Tuils.NEWLINE)
                builder.append(progress(context, m.getCurrentPosition(), m.getDuration()))
                return builder.toString()
            }
        },
        seekto {
            override fun args(): IntArray? {
                return intArrayOf(CommandAbstraction.INT)
            }

            override fun exec(pack: ExecutePack): String? {
                if ((pack as MainPack).player == null) return pack.context.getString(R.string.player_music_off)

                pack.player!!.seekTo(pack.getInt() * 1000)
                return null
            }

            override fun onArgNotFound(pack: ExecutePack, indexNotFound: Int): String? {
                return pack.context.getString(R.string.invalid_integer)
            }
        };

        override fun label(): String? {
            return Tuils.MINUS + name
        }

        override fun onArgNotFound(pack: ExecutePack, indexNotFound: Int): String? {
            return null
        }

        override fun onNotArgEnough(pack: ExecutePack, n: Int): String? {
            return pack.context.getString(R.string.help_music)
        }

        override fun args(): IntArray? {
            return IntArray(0)
        }

        companion object {
            fun get(p: String): Param? {
                var p = p
                p = p.lowercase(Locale.ROOT)
                val ps = entries.toTypedArray()
                for (p1 in ps) if (p.endsWith(p1.label()!!)) return p1
                return null
            }

            fun labels(): Array<String?> {
                val ps = entries.toTypedArray()
                val ss = arrayOfNulls<String>(ps.size)

                for (count in ps.indices) {
                    ss[count] = ps[count].label()
                }

                return ss
            }
        }
    }

    override fun paramForString(
        pack: MainPack,
        param: String
    ): ohi.andre.consolelauncher.commands.main.Param? {
        return Param.Companion.get(param)
    }

    override fun priority(): Int {
        return 4
    }

    override fun helpRes(): Int {
        return R.string.help_music
    }

    public override fun params(): Array<String?> {
        return Param.Companion.labels()
    }

    override fun doThings(pack: ExecutePack): String? {
        return null
    }

    companion object {
        /**
         * The same rule as the music widget's buttons: a podcast or another app that is playing gets the key, not the
         * built-in library. True when it was handled that way.
         */
        private fun followActive(pack: MainPack, action: ExternalMusicControl.Action): Boolean {
            when (ohi.andre.consolelauncher.managers.modules.home.MusicModule.activeSource) {
                ohi.andre.consolelauncher.managers.music.MusicService.SOURCE_PODCAST -> when (action) {
                    ExternalMusicControl.Action.NEXT -> pack.podcastManager.next()
                    ExternalMusicControl.Action.PREVIOUS -> pack.podcastManager.previous()
                    else -> pack.podcastManager.toggle()
                }
                ohi.andre.consolelauncher.managers.music.MusicService.SOURCE_EXTERNAL ->
                    // The widget can still name the other app after it has gone.
                    if (pack.player != null && ExternalMusicControl.nowPlaying(pack.context) != null) ExternalMusicControl.send(pack.context, action)
                    else return false
                else -> return false
            }
            return true
        }

        private fun execute(pack: ExecutePack, action: ExternalMusicControl.Action) {
            ExternalMusicControl.send(pack.context, action)
        }

        /** "1.05 of 3.20 (32.8%)", or just the position when the length is unknown. */
        private fun progress(context: android.content.Context, positionMs: Int, durationMs: Int): String {
            fun time(ms: Int): String {
                val total = ms / 1000
                return if (total >= 60) (total / 60).toString() + "." + total % 60 else total.toString() + "s"
            }
            if (durationMs <= 0) return time(positionMs)
            return time(positionMs) + context.getString(R.string.command_music_of_607f2) + time(durationMs) +
                " (" + Tuils.percentage(positionMs.toDouble(), durationMs.toDouble()) + "%)"
        }
    }
}
