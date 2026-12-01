package it.impresasangalli.censimentomezzi

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

/**
 * Allegati di un mezzo (app 1.11): verbali, documenti del mezzo, altri file.
 *  - "Documento del mezzo" (livello "mezzo") vale per tutte le entrate della targa;
 *  - "Verbale" e "Altro" (livello "entrata") appartengono a questa entrata.
 * Gli allegati del portale arrivano con la permanenza (JSON nella colonna "allegati"); quelli aggiunti dal tablet
 * restano in filesDir/allegati_coda finché il portale non li riceve (operazione ALLEGATO in coda).
 */
object Allegati {
    data class Voce(
        val id: Long?,            // id sul portale; null = ancora in coda sul telefono
        val uuid: String,
        val categoria: String,
        val livello: String,      // "mezzo" | "entrata"
        val nome: String,
        val mime: String,
        val byte: Long,
        val caricatoIl: String?,
        val caricatoDa: String?,
        val percorsoLocale: String? = null,   // solo per quelli in coda
    ) { val inCoda: Boolean get() = id == null }

    val CATEGORIE_PREDEFINITE = listOf("verbale" to "Verbale", "documento" to "Documento del mezzo", "altro" to "Altro")
    val TIPI_PREDEFINITI = listOf("pdf", "jpg", "jpeg", "png", "heic", "doc", "docx", "xls", "xlsx", "odt", "ods", "txt")
    const val MAX_MB_PREDEFINITO = 15

    private val MIME = mapOf(
        "pdf" to "application/pdf", "jpg" to "image/jpeg", "jpeg" to "image/jpeg", "png" to "image/png", "heic" to "image/heic",
        "doc" to "application/msword", "docx" to "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        "xls" to "application/vnd.ms-excel", "xlsx" to "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        "odt" to "application/vnd.oasis.opendocument.text", "ods" to "application/vnd.oasis.opendocument.spreadsheet",
        "txt" to "text/plain",
    )

    fun estensione(nome: String): String = nome.substringAfterLast('.', "").lowercase(Locale.ROOT)
    fun mimeDa(nome: String): String = MIME[estensione(nome)] ?: "application/octet-stream"
    fun mimeDiTipi(tipi: List<String>): Array<String> = tipi.mapNotNull { MIME[it] }.distinct().toTypedArray()

    /** Livello dalla categoria: il documento del mezzo vale per tutte le entrate. */
    fun livelloDi(categoria: String) = if (categoria == "documento") "mezzo" else "entrata"

    fun dimensione(byte: Long): String = when {
        byte >= 1_048_576 -> String.format(Locale.ITALY, "%.1f MB", byte / 1_048_576.0)
        byte >= 1024 -> "${byte / 1024} KB"
        else -> "$byte byte"
    }

    /** Nome usabile come file (niente separatori o "..": vedi FilesProvider). */
    fun nomeSicuro(nome: String): String =
        nome.replace(Regex("[^A-Za-z0-9._ -]"), "_").replace("..", "_").trim().ifEmpty { "allegato" }.take(120)

    fun daJson(s: String?): List<Voce> = try {
        val a = JSONArray(s ?: "[]")
        (0 until a.length()).map { a.getJSONObject(it) }.map { o ->
            fun t(k: String) = if (o.isNull(k)) null else o.optString(k).ifEmpty { null }
            val cat = o.optString("categoria", "altro")
            Voce(o.getLong("id"), o.optString("uuid"), cat, t("livello") ?: livelloDi(cat), o.optString("nome", "allegato"),
                t("mime") ?: mimeDa(o.optString("nome")), o.optLong("byte"), t("caricato_il"), t("caricato_da"))
        }
    } catch (e: Exception) { emptyList() }

    /** Allegato aggiunto sul tablet e non ancora ricevuto dal portale. */
    fun daOperazione(o: Operazione): Voce {
        val d = o.dati
        val cat = d.optString("categoria", "altro")
        val p = d.optString("percorso")
        return Voce(null, d.optString("allegato_uuid"), cat, livelloDi(cat), d.optString("nome", "allegato"),
            d.optString("mime", "application/octet-stream"), File(p).length(), null, null, p)
    }

    fun codaDir(ctx: Context): File = File(ctx.filesDir, "allegati_coda").apply { mkdirs() }
    fun cacheDir(ctx: Context): File = File(ctx.cacheDir, "allegati").apply { mkdirs() }

    /** Cancella i file in coda che nessuna operazione usa più (operazioni scartate o già inviate). */
    fun pulisciCoda(ctx: Context, db: Db) {
        val usati = db.percorsiAllegatiInCoda()
        codaDir(ctx).listFiles()?.forEach { if (it.absolutePath !in usati) it.delete() }
    }

    fun datiOperazione(allegatoUuid: String, categoria: String, nome: String, mime: String, percorso: String): JSONObject =
        JSONObject().put("allegato_uuid", allegatoUuid).put("categoria", categoria).put("nome", nome).put("mime", mime).put("percorso", percorso)
}
