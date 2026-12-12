package com.phonecontrol.mcp

import android.util.Base64
import com.phonecontrol.Graph
import com.phonecontrol.control.ControlException
import com.phonecontrol.control.exec
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** fs_* tools. Default scope = the app workspace; anything else needs Settings ▸ "files outside workspace" and goes through the shell. */
object FileTools {
    private const val MAX_READ = 1_000_000
    private const val MAX_OUTSIDE_WRITE = 48_000

    val root: File by lazy {
        val base = Graph.app.getExternalFilesDir(null) ?: Graph.app.filesDir
        File(base, "workspace").also { it.mkdirs() }
    }

    private fun isOutside(p: String): Boolean {
        if (!p.startsWith("/")) return false
        val r = root.canonicalPath
        return !(p == r || p.startsWith("$r/"))
    }

    private fun inside(p: String): File {
        val rel = if (p.startsWith("/")) p else "/$p"
        val base = if (p.startsWith("/")) File(p) else File(root, rel.trimStart('/'))
        val f = base.canonicalFile
        val r = root.canonicalFile
        if (f != r && !f.path.startsWith(r.path + "/")) throw ControlException("Path escapes the workspace ('..' or symlink).")
        return f
    }

    private fun q(s: String) = "'" + s.replace("'", "'\\''") + "'"

    private suspend fun outside(p: String): com.phonecontrol.control.ShellRunner {
        if (!Graph.settings.state.value.fsOutside) throw ControlException("Access outside the workspace ($root) is disabled. The user can enable it in Settings.")
        if (p.contains("/../") || p.endsWith("/..")) throw ControlException("'..' is not allowed.")
        return Graph.engine.shell() ?: throw ControlException("Access outside the workspace needs Shizuku or Wireless debugging.")
    }

    fun needsConfirm(path: String, write: Boolean) = isOutside(path) || write

    suspend fun list(path: String): String {
        if (isOutside(path)) return outside(path).exec("ls -la ${q(path)}")
        val d = inside(path.ifBlank { "/" }.let { if (it == "/") root.path else it })
        if (!d.isDirectory) throw ControlException("Not a directory: $path")
        val arr = JSONArray()
        d.listFiles()?.sortedBy { it.name }?.take(500)?.forEach {
            arr.put(JSONObject().put("name", it.name).put("type", if (it.isDirectory) "dir" else "file").put("size", it.length()).put("modified", it.lastModified()))
        }
        return JSONObject().put("path", d.path).put("entries", arr).toString()
    }

    suspend fun stat(path: String): String {
        if (isOutside(path)) return outside(path).exec("stat ${q(path)}")
        val f = inside(path)
        if (!f.exists()) throw ControlException("Not found: $path")
        return JSONObject().put("path", f.path).put("exists", true).put("type", if (f.isDirectory) "dir" else "file").put("size", f.length()).put("modified", f.lastModified()).toString()
    }

    suspend fun read(path: String, asBase64: Boolean): String {
        val bytes: ByteArray = if (isOutside(path)) outside(path).execBytes("head -c $MAX_READ ${q(path)}")
        else { val f = inside(path); if (!f.isFile) throw ControlException("Not a file: $path"); if (f.length() > MAX_READ) throw ControlException("File is larger than 1 MB."); f.readBytes() }
        val utf8 = try { Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString() } catch (_: Exception) { null }
        return if (!asBase64 && utf8 != null) utf8 else "base64:" + Base64.encodeToString(bytes, Base64.NO_WRAP)
    }

    suspend fun write(path: String, content: String, base64: Boolean, append: Boolean): String {
        val bytes = if (base64) Base64.decode(content, Base64.DEFAULT) else content.toByteArray()
        if (bytes.size > 2_000_000) throw ControlException("Write is larger than 2 MB.")
        if (isOutside(path)) {
            if (bytes.size > MAX_OUTSIDE_WRITE) throw ControlException("Writes outside the workspace are limited to $MAX_OUTSIDE_WRITE bytes.")
            val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
            outside(path).exec("echo $b64 | base64 -d ${if (append) ">>" else ">"} ${q(path)}")
        } else {
            val f = inside(path); f.parentFile?.mkdirs()
            if (append) f.appendBytes(bytes) else f.writeBytes(bytes)
        }
        return "wrote ${bytes.size} bytes to $path"
    }

    suspend fun delete(path: String): String {
        if (isOutside(path)) {
            val depth = path.trim('/').split('/').size
            if (depth <= 2) throw ControlException("Refusing to delete a top-level directory.")
            outside(path).exec("rm -r ${q(path)}")
        } else {
            val f = inside(path)
            if (f == root.canonicalFile) throw ControlException("Cannot delete the workspace root.")
            if (!f.exists()) throw ControlException("Not found: $path")
            f.deleteRecursively()
        }
        return "deleted $path"
    }

    suspend fun mkdir(path: String): String {
        if (isOutside(path)) outside(path).exec("mkdir -p ${q(path)}") else inside(path).mkdirs()
        return "created $path"
    }
}
