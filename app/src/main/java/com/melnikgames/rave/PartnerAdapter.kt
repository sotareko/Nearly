package com.melnikgames.rave
import android.content.Intent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.melnikgames.rave.databinding.ItemPartnerBinding
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
class PartnerAdapter : RecyclerView.Adapter<PartnerAdapter.VH>() {
    private var items: List<Partner> = emptyList()
    private val dateFormat = SimpleDateFormat("dd.MM.yyyy", Locale.getDefault())
    var onDelete: ((Partner) -> Unit)? = null
    fun submit(list: List<Partner>) {
        items = list
        notifyDataSetChanged()
    }
    class VH(val b: ItemPartnerBinding) : RecyclerView.ViewHolder(b.root)
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        return VH(ItemPartnerBinding.inflate(LayoutInflater.from(parent.context), parent, false))
    }
    override fun onBindViewHolder(holder: VH, position: Int) {
        val p = items[position]
        AdminCrown.set(holder.b.txtName, p.name, p.uid)
        holder.b.txtName.tag = p.uid
        holder.b.txtInfo.text = "🍿 Вместе: " + Util.formatDuration(p.ms) +
            "\n🕚 Последний раз " + dateFormat.format(Date(p.last))
        Avatars.bind(holder.b.imgAvatar, p.uid, p.name)
        Profiles.get(p.uid) { prof ->
            if (holder.b.txtName.tag == p.uid && prof.name.isNotEmpty()) {
                AdminCrown.set(holder.b.txtName, prof.name, p.uid)
            }
        }
        holder.itemView.isClickable = true
        holder.itemView.setOnClickListener {
            val intent = Intent(it.context, ProfileActivity::class.java)
                .putExtra(ProfileActivity.EXTRA_UID, p.uid)
            it.context.startActivity(intent)
        }
        holder.b.btnDelete.visibility = View.VISIBLE
        holder.b.btnDelete.setOnClickListener { onDelete?.invoke(p) }
    }
    override fun getItemCount(): Int = items.size
}
