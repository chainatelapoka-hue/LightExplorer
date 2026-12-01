package com.example.lightexplorer

import android.graphics.Color
import android.text.format.Formatter
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.lightexplorer.databinding.ItemFileBinding
import com.example.lightexplorer.databinding.ItemGridBinding
import java.io.File

/** Shows files as a list or a thumbnail grid, with multi-select. */
class FileAdapter(
    private val onClick: (FileItem) -> Unit,
    private val onLong: (FileItem) -> Unit
) : ListAdapter<FileItem, RecyclerView.ViewHolder>(DIFF) {

    private var grid = false
    private val selected = HashSet<File>()
    private val selectedColor = Color.argb(70, 56, 189, 248) // sky blue, translucent

    private class ListVH(val b: ItemFileBinding) : RecyclerView.ViewHolder(b.root)
    private class GridVH(val b: ItemGridBinding) : RecyclerView.ViewHolder(b.root)

    fun setGrid(value: Boolean) {
        grid = value
        notifyDataSetChanged()
    }

    fun toggle(f: File) {
        if (!selected.add(f)) selected.remove(f)
        notifyDataSetChanged()
    }

    fun selectedFiles(): List<File> = selected.toList()

    fun clearSelection() {
        selected.clear()
        notifyDataSetChanged()
    }

    override fun getItemViewType(position: Int) = if (grid) 1 else 0

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return if (viewType == 1) {
            GridVH(ItemGridBinding.inflate(inflater, parent, false))
        } else {
            ListVH(ItemFileBinding.inflate(inflater, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val item = getItem(position)
        val isSelected = item.file in selected
        val folderRes = R.drawable.ic_folder
        val fileRes = R.drawable.ic_file

        when (holder) {
            is ListVH -> {
                holder.b.fileName.text = item.name
                holder.b.fileMeta.text =
                    if (item.isDirectory) "Folder" else Formatter.formatFileSize(holder.itemView.context, item.size)
                holder.b.fileIcon.setImageResource(if (item.isDirectory) folderRes else fileRes)
            }
            is GridVH -> {
                holder.b.gridName.text = item.name
                ThumbnailLoader.load(item.file, holder.b.gridThumb, if (item.isDirectory) folderRes else fileRes)
            }
        }
        holder.itemView.setBackgroundColor(if (isSelected) selectedColor else Color.TRANSPARENT)
        holder.itemView.setOnClickListener { onClick(item) }
        holder.itemView.setOnLongClickListener { onLong(item); true }
    }

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<FileItem>() {
            override fun areItemsTheSame(a: FileItem, b: FileItem) = a.file == b.file
            override fun areContentsTheSame(a: FileItem, b: FileItem) = a == b
        }
    }
}
