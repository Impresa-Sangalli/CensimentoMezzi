package it.impresasangalli.censimentomezzi

import org.json.JSONArray
import org.json.JSONObject

/**
 * Dati in più della scheda del mezzo (app 1.10), come sul portale: verbale, traino, tonnellate, uscita,
 * immatricolazione e stato del veicolo. Tutti facoltativi sul tablet.
 * Sul telefono stanno in un'unica colonna JSON ("extra") con le stesse chiavi dell'API del portale;
 * lo stato del veicolo sta sotto la chiave "scheda". Il proprietario non passa mai dal telefono.
 */
enum class TipoCampo { TESTO, DATA, ORA, INTERO, DECIMALE, SINO, ELENCO }

data class CampoExtra(val chiave: String, val etichetta: String, val tipo: TipoCampo, val elenco: String? = null)

data class SezioneExtra(val titolo: String, val campi: List<CampoExtra>)

object SchedaExtra {
    /** Campi della permanenza e del mezzo (chiavi dell'API) */
    private val FISSI = listOf(
        SezioneExtra("Verbale e provvedimento", listOf(
            CampoExtra("verbale_data", "Data del verbale", TipoCampo.DATA),
            CampoExtra("verbale_ora", "Ora del verbale", TipoCampo.ORA),
            CampoExtra("comune", "Comune del provvedimento", TipoCampo.TESTO),
            CampoExtra("stato_giuridico", "Stato giuridico", TipoCampo.ELENCO, "stato_giuridico"),
            CampoExtra("stato_procedimento", "Stato del procedimento", TipoCampo.ELENCO, "stato_procedimento"),
            CampoExtra("tipologia", "Tipologia (fascia di tariffa)", TipoCampo.ELENCO, "tipologia"))),
        SezioneExtra("Traino e custodia", listOf(
            CampoExtra("trasportatore", "Trasportatore", TipoCampo.ELENCO, "trasportatore"),
            CampoExtra("intervento", "Intervento", TipoCampo.ELENCO, "intervento"),
            CampoExtra("trasporto", "Trasporto", TipoCampo.ELENCO, "trasporto"),
            CampoExtra("km", "Km percorsi (andata e ritorno)", TipoCampo.INTERO),
            CampoExtra("luogo_intervento", "Luogo dell'intervento", TipoCampo.TESTO),
            CampoExtra("tipo_custodia", "Tipo di custodia", TipoCampo.ELENCO, "tipo_custodia"),
            CampoExtra("custodia_temporanea", "Custodia temporanea", TipoCampo.SINO),
            CampoExtra("ton_custodia", "Tonnellate oltre 3,5 (custodia, a vuoto)", TipoCampo.DECIMALE),
            CampoExtra("ton_recupero", "Tonnellate oltre 3,5 (recupero, a pieno carico)", TipoCampo.DECIMALE))),
        SezioneExtra("Immatricolazione e telaio", listOf(
            CampoExtra("telaio", "Telaio", TipoCampo.TESTO),
            CampoExtra("data_immatricolazione", "Data di 1ª immatricolazione", TipoCampo.DATA),
            CampoExtra("paese_immatricolazione", "Paese di immatricolazione", TipoCampo.TESTO))),
        SezioneExtra("Uscita", listOf(
            CampoExtra("motivo_uscita", "Motivo di uscita", TipoCampo.ELENCO, "motivo_uscita"))),
    )

    /** Chiavi della permanenza ricevute e inviate al portale (esclusa la scheda) */
    val CHIAVI: List<String> = FISSI.flatMap { s -> s.campi.map { it.chiave } }

    /** Sezioni da mostrare: quelle fisse più lo stato del veicolo, con le voci ricevute dal portale */
    fun sezioni(cfg: ServerConfig): List<SezioneExtra> {
        val stato = cfg.campiScheda().map { (k, lab, tipo) ->
            when (tipo) {
                "sino" -> CampoExtra("scheda.$k", lab, TipoCampo.SINO)
                "num" -> CampoExtra("scheda.$k", lab, TipoCampo.INTERO)
                "testo" -> CampoExtra("scheda.$k", lab, TipoCampo.TESTO)
                else -> CampoExtra("scheda.$k", lab, TipoCampo.ELENCO, tipo)
            }
        }
        val out = FISSI.toMutableList()
        if (stato.isNotEmpty()) out.add(2, SezioneExtra("Stato del veicolo", stato))
        return out
    }

    fun leggi(s: String?): JSONObject = try { if (s.isNullOrBlank()) JSONObject() else JSONObject(s) } catch (e: Exception) { JSONObject() }

    /** Valore come testo ("" se assente): per "scheda.x" legge dentro la scheda */
    fun valore(extra: JSONObject, chiave: String): String {
        if (chiave.startsWith("scheda.")) {
            val sc = extra.optJSONObject("scheda") ?: return ""
            return if (sc.isNull(chiave.substring(7))) "" else sc.optString(chiave.substring(7))
        }
        return if (extra.isNull(chiave)) "" else extra.optString(chiave)
    }

    /** Dati in più ricevuti dal portale (permanenza) → JSON del telefono */
    fun daPortale(p: JSONObject): String? {
        val o = JSONObject()
        for (k in CHIAVI) {
            if (p.isNull(k) || !p.has(k)) continue
            val v = p.get(k)
            o.put(k, if (k == "custodia_temporanea" && v is Boolean) (if (v) "si" else "no") else v)
        }
        p.optJSONObject("scheda")?.let { if (it.length() > 0) o.put("scheda", it) }
        return if (o.length() == 0) null else o.toString()
    }

    /** Dati in più da aggiungere al corpo dell'entrata inviata al portale */
    fun nelCorpo(extra: String?, corpo: JSONObject) {
        val o = leggi(extra)
        val it = o.keys()
        while (it.hasNext()) { val k = it.next(); corpo.put(k, o.get(k)) }
    }

    /** Differenze tra due versioni (correzione): campi cambiati, null = svuotato; la scheda solo con le voci cambiate */
    fun differenze(prima: JSONObject, dopo: JSONObject): JSONObject {
        val j = JSONObject()
        for (k in CHIAVI) {
            val a = valore(prima, k); val b = valore(dopo, k)
            if (a != b) j.put(k, if (b.isEmpty()) JSONObject.NULL else dopo.get(k))
        }
        val sa = prima.optJSONObject("scheda") ?: JSONObject(); val sb = dopo.optJSONObject("scheda") ?: JSONObject()
        val chiavi = (sa.keys().asSequence() + sb.keys().asSequence()).toSet()
        val ds = JSONObject()
        for (k in chiavi) { val a = sa.optString(k, ""); val b = sb.optString(k, ""); if (a != b) ds.put(k, if (b.isEmpty()) JSONObject.NULL else sb.get(k)) }
        if (ds.length() > 0) j.put("scheda", ds)
        return j
    }

    /** Righe leggibili per la scheda del mezzo nell'elenco */
    fun righe(cfg: ServerConfig, extra: String?): List<String> {
        val o = leggi(extra)
        val out = ArrayList<String>()
        for (s in sezioni(cfg)) for (c in s.campi) {
            var v = valore(o, c.chiave)
            if (v.isEmpty()) continue
            if (c.tipo == TipoCampo.SINO) v = if (v == "si") "sì" else "no"
            if (c.tipo == TipoCampo.DATA && v.length >= 10) v = v.substring(8, 10) + "/" + v.substring(5, 7) + "/" + v.substring(0, 4)
            out.add("${c.etichetta}: $v")
        }
        return out
    }
}

/** Elenchi e voci della scheda ricevuti dal portale (config), usati anche senza rete */
fun ServerConfig.voci(elenco: String): List<String> = try {
    val a = JSONObject(elenchiJson ?: "{}").optJSONArray(elenco) ?: JSONArray()
    (0 until a.length()).map { a.getString(it) }
} catch (e: Exception) { emptyList() }

fun ServerConfig.campiScheda(): List<Triple<String, String, String>> = try {
    val o = JSONObject(campiSchedaJson ?: "{}")
    o.keys().asSequence().map { k -> val c = o.getJSONObject(k); Triple(k, c.optString("etichetta", k), c.optString("tipo", "testo")) }.toList()
} catch (e: Exception) { emptyList() }
