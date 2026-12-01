package com.example.lightexplorer

import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.example.lightexplorer.databinding.ActivityConnectionsBinding

class ConnectionsActivity : AppCompatActivity() {

    private lateinit var b: ActivityConnectionsBinding
    private lateinit var labels: ArrayAdapter<String>

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityConnectionsBinding.inflate(layoutInflater)
        setContentView(b.root)

        labels = ArrayAdapter(this, android.R.layout.simple_list_item_1, ArrayList<String>())
        b.list.adapter = labels
        b.list.emptyView = b.emptyText
        b.list.setOnItemClickListener { _, _, pos, _ ->
            startActivity(Intent(this, RemoteBrowserActivity::class.java).putExtra(RemoteBrowserActivity.EXTRA_INDEX, pos))
        }
        b.list.setOnItemLongClickListener { _, _, pos, _ ->
            AlertDialog.Builder(this)
                .setMessage("Delete this connection?")
                .setPositiveButton("Delete") { _, _ -> ConnectionStore.remove(this, pos); reload() }
                .setNegativeButton("Cancel", null)
                .show()
            true
        }
        b.fabAdd.setOnClickListener { showAddDialog() }
        reload()
    }

    private fun reload() {
        val list = ConnectionStore.all(this)
        labels.clear()
        labels.addAll(list.map { "${it.name}  •  ${it.type.name}  •  ${it.host}" })
        labels.notifyDataSetChanged()
    }

    private fun showAddDialog() {
        val pad = (16 * resources.displayMetrics.density).toInt()
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, 0)
        }

        fun field(hint: String, password: Boolean = false, number: Boolean = false): EditText {
            val e = EditText(this)
            e.hint = hint
            e.inputType = when {
                password -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                number -> InputType.TYPE_CLASS_NUMBER
                else -> InputType.TYPE_CLASS_TEXT
            }
            form.addView(e)
            return e
        }

        val name = field("Name (e.g. Office PC)")
        val type = Spinner(this)
        type.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, ConnType.values().map { it.name })
            .also { it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
        form.addView(type)
        val host = field("Host / IP (WebDAV: full URL)")
        val port = field("Port (optional)", number = true)
        val user = field("Username")
        val pass = field("Password", password = true)
        val folder = field("Start folder (optional, e.g. Share/Photos)")

        AlertDialog.Builder(this)
            .setTitle("New connection")
            .setView(form)
            .setPositiveButton("Save") { _, _ ->
                val t = ConnType.values()[type.selectedItemPosition]
                val h = host.text.toString().trim()
                if (h.isEmpty()) {
                    Toast.makeText(this, "Host is required", Toast.LENGTH_SHORT).show()
                } else {
                    val p = port.text.toString().toIntOrNull() ?: t.defaultPort
                    val cfg = ConnectionConfig(
                        name = name.text.toString().trim().ifEmpty { h },
                        type = t,
                        host = h,
                        port = p,
                        user = user.text.toString().trim(),
                        password = pass.text.toString(),
                        basePath = folder.text.toString().trim('/', ' ')
                    )
                    ConnectionStore.add(this, cfg)
                    reload()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }
}
