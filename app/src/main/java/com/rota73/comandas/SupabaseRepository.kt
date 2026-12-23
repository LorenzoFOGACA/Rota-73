package com.rota73.comandas

import android.content.Context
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

/** REST client kept deliberately small: it uses Supabase Auth + the PostgREST Data API. */
class SupabaseRepository(context: Context) {
    private val prefs = context.getSharedPreferences("rota73_supabase", Context.MODE_PRIVATE)
    private val client = OkHttpClient()
    private val executor = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val jsonType = "application/json; charset=utf-8".toMediaType()

    private val baseUrl = BuildConfig.SUPABASE_URL.trim().trimEnd('/')
    private val apiKey = BuildConfig.SUPABASE_PUBLISHABLE_KEY.trim()
    @Volatile private var accessToken: String? = prefs.getString("access_token", null)
    @Volatile private var refreshToken: String? = prefs.getString("refresh_token", null)

    fun isConfigured(): Boolean = baseUrl.startsWith("https://") && apiKey.isNotBlank()
    fun hasSession(): Boolean = !accessToken.isNullOrBlank()
    fun logout() { accessToken = null; refreshToken = null; prefs.edit().remove("access_token").remove("refresh_token").apply() }

    fun login(email: String, password: String, callback: (String?) -> Unit) = async(callback) {
        val body = JSONObject().put("email", email).put("password", password)
        val request = Request.Builder()
            .url("$baseUrl/auth/v1/token?grant_type=password")
            .addHeader("apikey", apiKey)
            .post(body.toString().toRequestBody(jsonType)).build()
        val result = execute(request)
        val token = result.optString("access_token")
        if (token.isBlank()) throw IOException("Resposta de login sem token.")
        accessToken = token
        refreshToken = result.optString("refresh_token").takeIf { it.isNotBlank() }
        prefs.edit().putString("access_token", token).putString("refresh_token", refreshToken).apply()
        null
    }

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
        val token = accessToken ?: throw IOException("Sessão expirada. Entre novamente.")
        val builder = Request.Builder().url(baseUrl + path)
            .addHeader("apikey", apiKey)
            .addHeader("Authorization", "Bearer $token")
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
        if (code == 401 && refreshSession()) return requestJson(method, path, payload)
        if (code !in 200..299) {
            val detail = try { JSONObject(text).optString("message", text) } catch (_: Exception) { text }
            throw IOException("Supabase $code: ${detail.ifBlank { "Erro na API" }}")
        }
        if (text.isBlank()) return null
        return if (text.trimStart().startsWith("[")) JSONArray(text) else JSONObject(text)
    }

    private fun refreshSession(): Boolean {
        val oldRefresh = refreshToken ?: return false
        return try {
            val body = JSONObject().put("refresh_token", oldRefresh)
            val request = Request.Builder()
                .url("$baseUrl/auth/v1/token?grant_type=refresh_token")
                .addHeader("apikey", apiKey)
                .post(body.toString().toRequestBody(jsonType)).build()
            val result = execute(request)
            val newAccess = result.optString("access_token")
            val newRefresh = result.optString("refresh_token")
            if (newAccess.isBlank()) return false
            accessToken = newAccess
            if (newRefresh.isNotBlank()) refreshToken = newRefresh
            prefs.edit().putString("access_token", accessToken).putString("refresh_token", refreshToken).apply()
            true
        } catch (_: Exception) { false }
    }

    private fun execute(request: Request): JSONObject {
        client.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val detail = try { JSONObject(text).optString("msg", JSONObject(text).optString("message", text)) } catch (_: Exception) { text }
                throw IOException("Login ${response.code}: ${detail.ifBlank { response.message }}")
            }
            return JSONObject(text)
        }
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
