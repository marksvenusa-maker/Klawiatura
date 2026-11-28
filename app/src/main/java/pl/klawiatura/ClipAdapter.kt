package pl.klawiatura

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView

/** Lista wpisów schowka: dotknięcie wkleja, przytrzymanie pokazuje opcje. */
class ClipAdapter(private val cb: Callbacks) : ListAdapter<ClipEntry, ClipAdapter.Holder>(Diff) {

    interface Callbacks {
        fun onPaste(entry: ClipEntry)
        fun onTogglePin(entry: ClipEntry)
        fun onDelete(entry: ClipEntry)
        fun onFeedback()
    }

    private var expandedId: Long = NONE

    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val text: TextView = view.findViewById(R.id.clipText)
        val pin: ImageView = view.findViewById(R.id.clipPin)
        val actions: View = view.findViewById(R.id.clipActions)
        val btnPin: TextView = view.findViewById(R.id.clipBtnPin)
        val btnDelete: TextView = view.findViewById(R.id.clipBtnDelete)
        val btnCancel: TextView = view.findViewById(R.id.clipBtnCancel)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
        Holder(LayoutInflater.from(parent.context).inflate(R.layout.item_clip, parent, false))

    override fun onBindViewHolder(h: Holder, position: Int) {
        val e = getItem(position)
        h.text.text = preview(e.text)
        h.pin.visibility = if (e.pinned) View.VISIBLE else View.GONE
        h.itemView.setBackgroundResource(
            if (e.pinned) R.drawable.clip_item_pinned_bg else R.drawable.clip_item_bg
        )
        val expanded = e.id == expandedId
        h.actions.visibility = if (expanded) View.VISIBLE else View.GONE
        h.btnPin.text = if (e.pinned) "Odepnij" else "Przypnij"

        h.itemView.setOnClickListener {
            cb.onFeedback()
            if (expandedId != NONE) collapse() else cb.onPaste(e)
        }
        h.itemView.setOnLongClickListener {
            cb.onFeedback()
            expand(e.id)
            true
        }
        h.btnPin.setOnClickListener { cb.onFeedback(); collapse(); cb.onTogglePin(e) }
        h.btnDelete.setOnClickListener { cb.onFeedback(); collapse(); cb.onDelete(e) }
        h.btnCancel.setOnClickListener { cb.onFeedback(); collapse() }
    }

    fun collapse() = expand(NONE)

    private fun expand(id: Long) {
        val old = expandedId
        expandedId = id
        listOf(old, id).filter { it != NONE }.forEach { target ->
            val idx = currentList.indexOfFirst { it.id == target }
            if (idx >= 0) notifyItemChanged(idx)
        }
    }

    private fun preview(t: String): String {
        val s = if (t.length > 500) t.substring(0, 500) + "…" else t
        return s.trim()
    }

    private object Diff : DiffUtil.ItemCallback<ClipEntry>() {
        override fun areItemsTheSame(a: ClipEntry, b: ClipEntry) = a.id == b.id
        override fun areContentsTheSame(a: ClipEntry, b: ClipEntry) = a == b
    }

    companion object {
        private const val NONE = -1L
    }
}
