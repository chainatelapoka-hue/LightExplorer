package com.example.lightexplorer

import android.text.format.Formatter
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.lightexplorer.databinding.ItemFileBinding

class FileAdapter(
    private val onClick: (FileItem) -> Unit
) : ListAdapter<FileItem, FileAdapter.VH>(DIFF) {

    class VH(val binding: ItemFileBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(ItemFileBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = getItem(position)
        val ctx = holder.itemView.context

        holder.binding.fileName.text = item.name
        holder.binding.fileMeta.text =
            if (item.isDirectory) "Folder" else Formatter.formatFileSize(ctx, item.size)
        holder.binding.fileIcon.setImageResource(
            if (item.isDirectory) R.drawable.ic_folder else R.drawable.ic_file
        )
        holder.itemView.setOnClickListener { onClick(item) }
    }

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<FileItem>() {
            override fun areItemsTheSame(a: FileItem, b: FileItem) = a.file == b.file
            override fun areContentsTheSame(a: FileItem, b: FileItem) = a == b
        }
    }
}
