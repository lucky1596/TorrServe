package ru.yourok.torrserve.ui

import android.content.Context
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.doOnNextLayout
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import ru.yourok.torrserve.R
import ru.yourok.torrserve.server.api.SiloApi
import java.util.Locale

/**
 * Список файлов раздачи с вкладками по типам: Видео / Аудио / Субтитры / Остальные.
 * Используется и в карточке торрента, и в окне добавления magnet-ссылки.
 *
 * Файлы принудительно сортируются по имени ([FileOrder]): сервер не гарантирует порядок
 * `file_stats`. Пустые вкладки не показываются. Если группа одна - вкладка остаётся
 * как подпись, но фокус на неё не встаёт (иначе приходится жать лишнюю кнопку).
 */
class FilesSection(
    private val context: Context,
    private val tabs: LinearLayout,
    private val list: RecyclerView,
    private val onFileClick: (SiloApi.TorrentFile) -> Unit,
    private val onFileLongClick: ((SiloApi.TorrentFile) -> Unit)? = null,
    private val singleGroupSummary: TextView? = null,
) {

    enum class Kind { VIDEO, AUDIO, SUBTITLES, OTHER }

    private val adapter = Adapter()
    private var groups: Map<Kind, List<SiloApi.TorrentFile>> = emptyMap()
    private var selected: Kind? = null
    private var lastFocusedId: Int? = null
    private var lastPlayedId: Int? = null
    private var focusGeneration = 0

    init {
        list.layoutManager = LinearLayoutManager(context)
        list.adapter = adapter
        list.isFocusable = false
        list.descendantFocusability = android.view.ViewGroup.FOCUS_AFTER_DESCENDANTS
    }

    /** Текущая выбранная вкладка (может быть null, если файлов нет). */
    fun currentKind(): Kind? = selected

    /** Файлы выбранной вкладки. */
    fun currentFiles(): List<SiloApi.TorrentFile> = groups[selected].orEmpty()

    /** Все видеофайлы раздачи (для плейлиста плеера). */
    fun videoFiles(): List<SiloApi.TorrentFile> = groups[Kind.VIDEO].orEmpty()

    /**
     * Обновляет данные. [preferredFileId] - файл, на который нужно поставить фокус
     * (обычно последний просмотренный/воспроизведённый).
     * Возвращает true, если набор файлов изменился и список перерисован.
     */
    fun submit(files: List<SiloApi.TorrentFile>, preferredFileId: Int? = null): Boolean {
        val newGroups = buildGroups(files)
        if (preferredFileId != null) lastPlayedId = preferredFileId
        if (newGroups == groups) {
            if (preferredFileId != null) lastFocusedId = preferredFileId
            return false
        }
        val oldIds = groups.values.flatten().map { it.id }
        val newIds = newGroups.values.flatten().map { it.id }
        if (oldIds != newIds) lastFocusedId = null
        groups = newGroups
        if (selected !in groups.keys) {
            selected = when {
                groups.containsKey(Kind.VIDEO) -> Kind.VIDEO
                else -> groups.keys.firstOrNull()
            }
        }
        if (preferredFileId != null) lastFocusedId = preferredFileId
        rebuildTabs()
        adapter.submit(groups[selected].orEmpty())
        return true
    }

    /** Обновляет отметку «просмотрено» у файла без пересоздания списка. */
    fun setViewed(fileId: Int, viewed: Boolean) {
        var changed = false
        groups = groups.mapValues { (_, files) ->
            if (files.none { it.id == fileId }) {
                files
            } else {
                files.map { file ->
                    if (file.id == fileId) {
                        changed = true
                        file.copy(viewed = viewed)
                    } else {
                        file
                    }
                }
            }
        }
        if (changed) adapter.setViewed(fileId, viewed)
    }

    /** Прокручивает список и ставит фокус на следующую непросмотренную серию (или на последнюю). */
    fun focusNextToWatch() {
        val index = FileOrder.nextToWatchIndex(currentFiles(), lastPlayedId)
        if (index >= 0) scrollAndFocus(index)
    }

    /** Ставит фокус на последний выбранный файл, иначе на следующую непросмотренную серию. */
    fun focusPreferred(preferredId: Int? = null) {
        if (preferredId != null) lastFocusedId = preferredId
        val files = currentFiles()
        if (files.isEmpty()) return
        val index = files.indexOfFirst { it.id == lastFocusedId }
        if (index >= 0) scrollAndFocus(index) else focusNextToWatch()
    }

    /** Есть ли вкладки (файлы разных типов). */
    fun hasTabs(): Boolean = groups.size > 1

    /**
     * Сначала прокручивает RecyclerView к [index] (раньше фокус искал только среди уже
     * видимых строк и срывался на первую), затем после раскладки ставит на строку фокус.
     */
    private fun scrollAndFocus(index: Int) {
        if (index !in 0 until adapter.itemCount) return
        val gen = ++focusGeneration
        list.post {
            if (gen != focusGeneration) return@post
            list.descendantFocusability = android.view.ViewGroup.FOCUS_AFTER_DESCENDANTS
            list.isFocusable = false
            val lm = list.layoutManager as? LinearLayoutManager
            if (lm != null) {
                lm.scrollToPositionWithOffset(index, if (index == 0) 0 else dp(ROW_CONTEXT_DP))
            } else {
                list.scrollToPosition(index)
            }
            list.doOnNextLayout {
                if (gen != focusGeneration) return@doOnNextLayout
                val manager = list.layoutManager as? LinearLayoutManager
                // У последней строки не оставляем пустоту снизу - докручиваем до конца списка
                val lastView = manager?.findViewByPosition(adapter.itemCount - 1)
                if (lastView != null) {
                    val gap = list.height - list.paddingBottom - lastView.bottom
                    if (gap > 0) list.scrollBy(0, gap)
                }
                val target = list.findViewHolderForAdapterPosition(index)?.itemView
                    ?: manager?.findViewByPosition(index)
                if (target?.requestFocus() != true) target?.requestFocusFromTouch()
            }
        }
    }

    private fun rebuildTabs() {
        tabs.removeAllViews()
        val summary = singleGroupSummary
        if (groups.isEmpty()) {
            tabs.visibility = View.GONE
            summary?.visibility = View.GONE
            return
        }
        // Единственная группа в окне раздачи - подписью под названием, без плашки
        if (groups.size == 1 && summary != null) {
            tabs.visibility = View.GONE
            val (kind, files) = groups.entries.first()
            summary.text = context.getString(labelRes(kind)) + " " + files.size
            summary.visibility = View.VISIBLE
            return
        }
        summary?.visibility = View.GONE
        val many = groups.size > 1
        tabs.visibility = View.VISIBLE
        groups.forEach { (kind, files) ->
            // Вкладки - тот же компонент выбора, что и плашки действий (docs/STYLE.md)
            val tab = SiloChip(context).apply {
                useCompactPadding()
                bind(context.getString(labelRes(kind)) + " " + files.size, kind == selected)
                // Одна группа - вкладка-подпись, фокус не ставим
                isFocusable = many
                isClickable = many
                if (many) {
                    setOnClickListener { select(kind) }
                    setOnKeyListener { _, keyCode, event ->
                        if (event.action == android.view.KeyEvent.ACTION_DOWN &&
                            keyCode == android.view.KeyEvent.KEYCODE_DPAD_DOWN
                        ) {
                            focusPreferred()
                            true
                        } else {
                            false
                        }
                    }
                }
            }
            val params = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { marginEnd = dp(8) }
            tabs.addView(tab, params)
        }
    }

    private fun select(kind: Kind) {
        selected = kind
        rebuildTabs()
        adapter.submit(groups[kind].orEmpty())
        tabs.getChildAt(0)?.post { focusPreferred() }
    }

    private fun buildGroups(all: List<SiloApi.TorrentFile>): Map<Kind, List<SiloApi.TorrentFile>> {
        val result = LinkedHashMap<Kind, List<SiloApi.TorrentFile>>()
        Kind.values().forEach { kind ->
            val items = all.filter { kindOf(it.name) == kind }.sortedWith(FileOrder.comparator)
            if (items.isNotEmpty()) result[kind] = items
        }
        return result
    }

    fun kindOf(name: String): Kind {
        val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return when (ext) {
            in VIDEO_EXT -> Kind.VIDEO
            in AUDIO_EXT -> Kind.AUDIO
            in SUBTITLE_EXT -> Kind.SUBTITLES
            else -> Kind.OTHER
        }
    }

    private fun labelRes(kind: Kind): Int = when (kind) {
        Kind.VIDEO -> R.string.tab_video
        Kind.AUDIO -> R.string.tab_audio
        Kind.SUBTITLES -> R.string.tab_subtitles
        Kind.OTHER -> R.string.tab_other
    }

    private fun dp(value: Int): Int = (value * context.resources.displayMetrics.density).toInt()

    private inner class Adapter : RecyclerView.Adapter<Adapter.VH>() {
        private val data = mutableListOf<SiloApi.TorrentFile>()

        fun submit(items: List<SiloApi.TorrentFile>) {
            val sameIds = data.size == items.size && data.map { it.id } == items.map { it.id }
            if (sameIds) {
                items.forEachIndexed { index, file ->
                    if (data[index] != file) {
                        data[index] = file
                        notifyItemChanged(index)
                    }
                }
                return
            }
            data.clear()
            data.addAll(items)
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: android.view.ViewGroup, viewType: Int): VH =
            VH(android.view.LayoutInflater.from(parent.context)
                .inflate(R.layout.item_file, parent, false))

        fun setViewed(fileId: Int, viewed: Boolean) {
            val index = data.indexOfFirst { it.id == fileId }
            if (index >= 0 && data[index].viewed != viewed) {
                data[index] = data[index].copy(viewed = viewed)
                notifyItemChanged(index)
            }
        }

        override fun getItemCount() = data.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            val file = data[position]
            holder.name.text = file.name
            holder.info.text = TorrentsFragment.humanSize(file.length)
            holder.dot.visibility = if (file.viewed) View.VISIBLE else View.INVISIBLE
            holder.itemView.isFocusableInTouchMode = false
            holder.itemView.setOnClickListener {
                lastFocusedId = file.id
                onFileClick(file)
            }
            holder.itemView.setOnLongClickListener {
                onFileLongClick?.invoke(file)
                onFileLongClick != null
            }
            holder.itemView.setOnKeyListener { _, keyCode, event ->
                val pos = holder.bindingAdapterPosition
                when {
                    keyCode == android.view.KeyEvent.KEYCODE_DPAD_UP &&
                        event.action == android.view.KeyEvent.ACTION_DOWN &&
                        pos == 0 && groups.size > 1 -> {
                        tabs.getChildAt(0)?.requestFocus()
                        true
                    }
                    keyCode == android.view.KeyEvent.KEYCODE_MENU &&
                        event.action == android.view.KeyEvent.ACTION_DOWN &&
                        onFileLongClick != null && pos != RecyclerView.NO_POSITION -> {
                        onFileLongClick.invoke(data[pos])
                        true
                    }
                    else -> false
                }
            }
        }

        inner class VH(v: View) : RecyclerView.ViewHolder(v) {
            val name: TextView = v.findViewById(R.id.file_name)
            val info: TextView = v.findViewById(R.id.file_info)
            val dot: View = v.findViewById(R.id.file_viewed_dot)
        }
    }

    companion object {
        /** Сколько места оставляем сверху при прокрутке, чтобы была видна предыдущая серия. */
        private const val ROW_CONTEXT_DP = 68

        private val VIDEO_EXT = setOf(
            "mkv", "mp4", "m4v", "avi", "mov", "wmv", "webm", "ts", "m2ts", "mpg", "mpeg",
            "flv", "3gp", "ogv", "divx", "vob", "rmvb", "mts", "asf",
        )
        private val AUDIO_EXT = setOf(
            "mp3", "flac", "aac", "m4a", "ogg", "oga", "wav", "wma", "opus", "ape", "ac3",
            "dts", "mka", "alac", "aiff",
        )
        private val SUBTITLE_EXT = setOf("srt", "ass", "ssa", "sub", "vtt", "idx", "smi", "sup", "ttml")
    }
}
