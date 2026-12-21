package com.example.aideskclock

import android.content.Context
import java.util.concurrent.Executors

data class Region(val code: String, val name: String)
data class VillageHit(
    val code: String, val village: String, val district: String,
    val city: String, val province: String
)

/** Membaca assets/wilayah.tsv ("kode<TAB>nama", terurut). Semua fungsi: panggil dari thread background. */
object RegionDb {
    val io = Executors.newSingleThreadExecutor()
    private const val FILE = "wilayah.tsv"
    private var upper: HashMap<String, String>? = null // tingkat 1-3 saja (~7.800 entri)

    class Tree(private val map: HashMap<String, List<Region>>) {
        fun children(parent: String): List<Region> = map[parent] ?: emptyList()
    }

    /** Memuat seluruh data ke memori selama dialog terbuka agar roda geser instan. Lepas setelah dialog ditutup. */
    fun loadTree(c: Context): Tree {
        val tmp = HashMap<String, ArrayList<Region>>()
        forEachLine(c) { code, name ->
            val key = code.substringBeforeLast('.', "")
            tmp.getOrPut(key) { ArrayList() }.add(Region(code, name))
        }
        val out = HashMap<String, List<Region>>(tmp.size * 2)
        for ((k, v) in tmp) out[k] = v.sortedBy { it.name.lowercase() }
        return Tree(out)
    }

    private inline fun forEachLine(c: Context, f: (String, String) -> Unit) {
        c.applicationContext.assets.open(FILE).bufferedReader(Charsets.UTF_8).useLines { seq ->
            for (line in seq) {
                val t = line.indexOf('\t')
                if (t > 0) f(line.substring(0, t), line.substring(t + 1))
            }
        }
    }

    private fun dots(s: String): Int {
        var n = 0
        for (ch in s) if (ch == '.') n++
        return n
    }

    /** parent = null → provinsi. Kode induk "32.76" → kecamatan, dst. */
    fun children(c: Context, parent: String?): List<Region> {
        val depth = if (parent == null) 0 else dots(parent) + 1
        val prefix = if (parent == null) "" else "$parent."
        val out = ArrayList<Region>()
        forEachLine(c) { code, name ->
            if (code.startsWith(prefix) && dots(code) == depth) out.add(Region(code, name))
        }
        return out.sortedBy { it.name.lowercase() }
    }

    @Synchronized
    private fun upperNames(c: Context): HashMap<String, String> {
        upper?.let { return it }
        val m = HashMap<String, String>()
        forEachLine(c) { code, name -> if (dots(code) < 3) m[code] = name }
        upper = m
        return m
    }

    fun searchVillages(c: Context, query: String, limit: Int = 60): List<VillageHit> {
        val q = query.trim().lowercase()
        if (q.length < 3) return emptyList()
        val names = upperNames(c)
        val raw = ArrayList<Region>()
        forEachLine(c) { code, name ->
            if (raw.size < 400 && dots(code) == 3 && name.lowercase().contains(q)) raw.add(Region(code, name))
        }
        return raw
            .sortedWith(compareBy({ !it.name.lowercase().startsWith(q) }, { it.name.lowercase() }))
            .take(limit)
            .map {
                VillageHit(
                    it.code, it.name,
                    names[it.code.substring(0, 8)] ?: "",
                    names[it.code.substring(0, 5)] ?: "",
                    names[it.code.substring(0, 2)] ?: ""
                )
            }
    }
}