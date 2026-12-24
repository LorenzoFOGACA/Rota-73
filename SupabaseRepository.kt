package com.rota73.comandas

import android.os.Handler
import android.os.Looper
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.Executors

/** Cliente REST do Supabase usando a chave pública e o papel anon (sem login). */
class SupabaseRepository {
    private val client = OkHttpClient()
    private val executor = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val jsonType = "application/json; charset=utf-8".toMediaType()

    private val baseUrl = BuildConfig.SUPABASE_URL.trim().trimEnd('/')
    private val apiKey = BuildConfig.SUPABASE_PUBLISHABLE_KEY.trim()
    fun isConfigured(): Boolean = baseUrl.startsWith("https://") && apiKey.isNotBlank()

    fun refresh(callback: (Snapshot?, String?) -> Unit) {
        executor.execute {
            try {
                val items = requestJson("GET", "/rest/v1/itens?status=eq.aberto&select=*&order=criado_em.asc") as? JSONArray
                    ?: JSONArray()
                val adds = requestJson("GET", "/rest/v1/adicionais?ativo=eq.true&select=*&order=categoria.asc,nome.asc") as? JSONArray
                    ?: JSONArray()
                val lines = (0 until items.length()).mapNotNull { i ->
                    val o = items.optJSONObject(i) ?: return@mapNotNull null
                    Line(
                        o.optString("id"), o.optInt("comanda"), o.optString("nome"), o.optDouble("preco"),
                        o.optInt("qtd"), jsonStringList(o.optJSONArray("opcoes")),
                        jsonStringList(o.optJSONArray("adicionais")), o.optString("obs")
                    )
                }
                val food = mutableListOf<Adicional>()
                val drinks = mutableListOf<Adicional>()
                for (i in 0 until adds.length()) {
                    val o = adds.optJSONObject(i) ?: continue
                    val a = Adicional(o.optString("nome"), o.optDouble("preco"), o.optBoolean("ativo", true))
                    when (o.optString("categoria")) {
                        "comidas" -> food.add(a)
                        "bebidas" -> drinks.add(a)
                    }
                }
                main.post { callback(Snapshot(lines, food, drinks), null) }
            } catch (e: Exception) {
                main.post { callback(null, e.message ?: "Falha ao consultar o Supabase.") }
            }
        }
    }

    fun addLine(comanda: Int, nome: String, preco: Double, qtd: Int, opcoes: List<String>, adicionais: List<String>, obs: String, callback: (String?) -> Unit) = async(callback) {
        val body = JSONObject()
            .put("comanda", comanda).put("nome", nome).put("preco", preco).put("qtd", qtd)
            .put("opcoes", JSONArray(opcoes)).put("adicionais", JSONArray(adicionais)).put("obs", obs)
            .put("status", "aberto").put("origem", "celular").put("criado_em", System.currentTimeMillis())
        requestJson("POST", "/rest/v1/itens", body)
        null
    }

    fun changeQuantity(line: Line, delta: Int, callback: (String?) -> Unit) = async(callback) {
        val next = line.q + delta
        if (next <= 0) requestJson("DELETE", "/rest/v1/itens?id=eq.${line.id}")
        else requestJson("PATCH", "/rest/v1/itens?id=eq.${line.id}", JSONObject().put("qtd", next))
        null
    }

    private fun requestJson(method: String, path: String, payload: JSONObject? = null): Any? {
        val builder = Request.Builder().url(baseUrl + path)
            .addHeader("apikey", apiKey)
            .addHeader("Accept", "application/json")
        when (method) {
            "GET" -> builder.get()
            "POST" -> builder.post((payload ?: JSONObject()).toString().toRequestBody(jsonType)).addHeader("Prefer", "return=minimal")
            "PATCH" -> builder.patch((payload ?: JSONObject()).toString().toRequestBody(jsonType)).addHeader("Prefer", "return=minimal")
            "DELETE" -> builder.delete().addHeader("Prefer", "return=minimal")
        }
        val response = client.newCall(builder.build()).execute()
        val code = response.code
        val text = response.body?.string().orEmpty()
        response.close()
        if (code !in 200..299) {
            val detail = try { JSONObject(text).optString("message", text) } catch (_: Exception) { text }
            throw IOException("Supabase $code: ${detail.ifBlank { "Erro na API" }}")
        }
        if (text.isBlank()) return null
        return if (text.trimStart().startsWith("[")) JSONArray(text) else JSONObject(text)
    }

    private fun <T> async(callback: (T) -> Unit, task: () -> T) {
        executor.execute {
            try { val value = task(); main.post { callback(value) } }
            catch (e: Exception) {
                val message = e.message ?: "Erro de conexão."
                @Suppress("UNCHECKED_CAST")
                val errorValue = message as T
                main.post { callback(errorValue) }
            }
        }
    }

    private fun jsonStringList(a: JSONArray?): List<String> = if (a == null) emptyList() else
        (0 until a.length()).mapNotNull { a.optString(it).takeIf(String::isNotBlank) }
}

data class Snapshot(val lines: List<Line>, val foodExtras: List<Adicional>, val drinkExtras: List<Adicional>)
