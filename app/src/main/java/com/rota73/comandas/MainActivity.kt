package com.rota73.comandas

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import java.text.Normalizer
import java.util.Locale

data class Line(val id: String, val c: Int, val n: String, val u: Double, val q: Int, val o: List<String>, val a: List<String>, val obs: String)
data class Grp(val t: String, val o: List<Pair<String, Double>>)
data class Adicional(val nome: String, val preco: Double, val ativo: Boolean = true)

val OPTS = mapOf(
    "su" to listOf(Grp("Base", listOf("Água" to 0.0, "Leite" to 1.0)), Grp("Tamanho", listOf("500ml" to 0.0, "1L" to 16.0))),
    "rf" to listOf(Grp("Tamanho", listOf("Lata" to 0.0, "1 Litro" to 5.0, "2 Litros" to 8.0))),
    "ag" to listOf(Grp("Tipo", listOf("Sem gás" to 0.0, "Com gás" to 0.0))),
    "fm" to listOf(Grp("Formato", listOf("Pastel" to 0.0, "Panqueca" to 0.0))),
    "ml" to listOf(Grp("Molho", listOf("Tomate" to 0.0, "Branco" to 0.0, "Rosé" to 0.0)))
)
fun money(v: Double) = String.format(Locale("pt", "BR"), "R$ %.2f", v)
fun norm(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{Mn}"), "").lowercase()
fun MI.label() = if (c == "Pastéis" && !n.startsWith("Pastel")) "Pastel $n" else if (c == "Panquecas") "Panqueca $n" else n

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val scheme = if (isSystemInDarkTheme()) darkColorScheme(primary = Color(0xFFFF7A45)) else lightColorScheme(primary = Color(0xFFC8481C))
            MaterialTheme(colorScheme = scheme) { Surface(Modifier.fillMaxSize()) { App() } }
        }
    }
}

@Composable
fun App() {
    val ctx = LocalContext.current
    val repo = remember { SupabaseRepository(ctx) }
    var signedIn by remember { mutableStateOf(repo.hasSession()) }
    var lines by remember { mutableStateOf(listOf<Line>()) }
    var adicionaisComidas by remember { mutableStateOf(listOf<Adicional>()) }
    var adicionaisBebidas by remember { mutableStateOf(listOf<Adicional>()) }
    var status by remember { mutableStateOf("conectando…") }
    var scr by remember { mutableIntStateOf(0) }
    var cur by remember { mutableIntStateOf(1) }

    if (!repo.isConfigured()) {
        Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center) {
            Text("Rota 73 — configuração necessária", style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(12.dp))
            Text("Configure SUPABASE_URL e SUPABASE_PUBLISHABLE_KEY no arquivo local.properties ou nos Secrets do GitHub Actions. Depois compile novamente.")
        }
        return
    }

    if (!signedIn) {
        LoginScreen(onLogin = { email, password, done -> repo.login(email, password, done) }) { signedIn = true }
        return
    }

    DisposableEffect(signedIn) {
        val handler = Handler(Looper.getMainLooper())
        var active = true
        lateinit var poll: Runnable
        poll = Runnable {
            if (active) {
                repo.refresh { snapshot, error ->
                    if (active) {
                        if (snapshot != null) {
                            lines = snapshot.lines
                            adicionaisComidas = snapshot.foodExtras
                            adicionaisBebidas = snapshot.drinkExtras
                            status = "● Supabase online"
                        } else {
                            status = "erro de conexão"
                            if (error?.contains("Sessão expirada", true) == true || error?.contains("Supabase 401", true) == true) {
                                repo.logout(); signedIn = false
                            }
                        }
                    }
                }
                handler.postDelayed(poll, 4000)
            }
        }
        poll.run()
        onDispose { active = false; handler.removeCallbacks(poll) }
    }

    BackHandler(scr != 0) { scr = if (scr == 2) 1 else 0 }
    val mine = lines.filter { it.c == cur }
    when (scr) {
        0 -> Home(lines, status, { cur = it; scr = 1 }) {
            repo.logout(); signedIn = false; lines = emptyList(); scr = 0
        }
        1 -> MenuScreen(cur, mine, adicionaisComidas, adicionaisBebidas, { scr = 0 }, { scr = 2 }) { n, u, q, o, a, obs ->
            repo.addLine(cur, n, u, q, o, a, obs) { error ->
                if (error != null) Toast.makeText(ctx, "Erro ao adicionar: $error", Toast.LENGTH_LONG).show()
                else repo.refresh { snapshot, _ -> if (snapshot != null) { lines = snapshot.lines; adicionaisComidas = snapshot.foodExtras; adicionaisBebidas = snapshot.drinkExtras } }
            }
        }
        else -> Acc(cur, mine, { scr = 1 }) { l, d ->
            repo.changeQuantity(l, d) { error ->
                if (error != null) Toast.makeText(ctx, "Erro ao atualizar: $error", Toast.LENGTH_LONG).show()
                else repo.refresh { snapshot, _ -> if (snapshot != null) lines = snapshot.lines }
            }
        }
    }
}

@Composable
fun LoginScreen(onLogin: (String, String, (String?) -> Unit) -> Unit, onSuccess: () -> Unit) {
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center) {
        Text("Rota 73", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
        Text("Acesso administrativo", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(24.dp))
        OutlinedTextField(email, { email = it; error = null }, Modifier.fillMaxWidth(), label = { Text("E-mail do proprietário") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email))
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(password, { password = it; error = null }, Modifier.fillMaxWidth(), label = { Text("Senha") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
        if (error != null) { Spacer(Modifier.height(8.dp)); Text(error!!, color = MaterialTheme.colorScheme.error) }
        Spacer(Modifier.height(16.dp))
        Button(onClick = {
            if (email.isBlank() || password.isBlank()) { error = "Informe e-mail e senha."; return@Button }
            loading = true
            onLogin(email.trim(), password) { result ->
                loading = false
                if (result == null) onSuccess() else error = result
            }
        }, Modifier.fillMaxWidth(), enabled = !loading) { Text(if (loading) "Entrando…" else "Entrar") }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Home(lines: List<Line>, status: String, onPick: (Int) -> Unit, onLogout: () -> Unit) {
    Scaffold(topBar = {
        TopAppBar(title = { Text("Rota 73") }, actions = {
            Text(status, Modifier.padding(end = 8.dp), style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = onLogout) { Text("Sair") }
        })
    }) { p ->
        Column(Modifier.padding(p).padding(12.dp)) {
            Text("Escolha a comanda", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            LazyVerticalGrid(GridCells.Fixed(4), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(24) { i ->
                    val n = i + 1
                    val l = lines.filter { it.c == n }
                    val body: @Composable () -> Unit = {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("$n", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                            Text(if (l.isNotEmpty()) money(l.sumOf { it.u * it.q }) else "livre", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    val m = Modifier.fillMaxWidth().height(72.dp)
                    if (l.isNotEmpty()) Button({ onPick(n) }, m) { body() } else FilledTonalButton({ onPick(n) }, m) { body() }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MenuScreen(cur: Int, mine: List<Line>, adicionaisComidas: List<Adicional>, adicionaisBebidas: List<Adicional>, onBack: () -> Unit, onView: () -> Unit,
               onAdd: (String, Double, Int, List<String>, List<String>, String) -> Unit) {
    var cat by remember { mutableStateOf("Pastéis") }
    var grp by remember { mutableStateOf("") }
    var q by remember { mutableStateOf("") }
    var pick by remember { mutableStateOf<MI?>(null) }
    val cats = remember { ITEMS.map { it.c }.distinct() }
    val gs = ITEMS.filter { it.c == cat }.map { it.g }.distinct()
    val shown = if (q.isBlank()) ITEMS.filter { it.c == cat && (grp.isEmpty() || it.g == grp) } else ITEMS.filter { norm(it.label()).contains(norm(q)) }
    Scaffold(topBar = {
        TopAppBar(title = { Text("Comanda $cur") }, navigationIcon = { TextButton(onBack) { Text("←") } },
            actions = { Button(onView, Modifier.padding(end = 8.dp)) { Text("Ver · ${mine.sumOf { it.q }} · ${money(mine.sumOf { it.u * it.q })}") } })
    }) { p ->
        Column(Modifier.padding(p)) {
            OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth().padding(horizontal = 12.dp), placeholder = { Text("Buscar no cardápio") }, singleLine = true)
            LazyRow(contentPadding = PaddingValues(12.dp, 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(cats) { c -> FilterChip(selected = q.isBlank() && c == cat, onClick = { cat = c; grp = ""; q = "" }, label = { Text(c) }) }
            }
            if (q.isBlank() && gs.size > 1) LazyRow(contentPadding = PaddingValues(12.dp, 0.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(listOf("") + gs) { g -> FilterChip(selected = g == grp, onClick = { grp = g }, label = { Text(g.ifEmpty { "Todos" }) }) }
            }
            LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(shown) { i ->
                    OutlinedButton({ pick = i }, Modifier.fillMaxWidth()) {
                        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                            Text(if (q.isBlank()) i.n else i.label(), Modifier.weight(1f))
                            Text((if ("v" in i.k) "a partir de " else "") + money(i.p), fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
    pick?.let { item ->
        val listaAdicionais = when {
            item.c == "Bebidas" && item.g == "Sem álcool" -> adicionaisBebidas
            item.c == "Bebidas" -> emptyList()
            else -> adicionaisComidas
        }
        ItemSheet(item, listaAdicionais, { pick = null }) { l, u, n, o, a, obs -> onAdd(l, u, n, o, a, obs); pick = null }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ItemSheet(item: MI, adicionais: List<Adicional>, onDismiss: () -> Unit, onAdd: (String, Double, Int, List<String>, List<String>, String) -> Unit) {
    val groups = remember { item.k.flatMap { OPTS[it] ?: emptyList() } }
    val sel = remember { mutableStateListOf<Int>().apply { repeat(groups.size) { add(0) } } }
    val adds = remember { mutableStateListOf<String>() }
    var qty by remember { mutableIntStateOf(1) }
    var step by remember { mutableIntStateOf(1) }
    var obs by remember { mutableStateOf("") }
    var pr by remember { mutableStateOf(item.p.toString()) }
    fun unit(): Double {
        var u = if ("v" in item.k) (pr.replace(',', '.').toDoubleOrNull() ?: 0.0) else item.p
        groups.forEachIndexed { i, g -> u += g.o[sel[i]].second }
        u += adicionais.filter { it.nome in adds }.sumOf { it.preco }
        return u
    }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(item.label(), style = MaterialTheme.typography.titleLarge)
            if (step == 1) {
                groups.forEachIndexed { i, g ->
                    Text(g.t, style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        g.o.forEachIndexed { j, o ->
                            FilterChip(selected = sel[i] == j, onClick = { sel[i] = j }, label = { Text(o.first + (if (o.second > 0) " +" + money(o.second) else "")) })
                        }
                    }
                }
                if ("v" in item.k) OutlinedTextField(pr, { pr = it }, label = { Text("Preço (a partir de)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                Row(Modifier.fillMaxWidth(), Arrangement.Center, Alignment.CenterVertically) {
                    FilledTonalButton({ if (qty > 1) qty-- }) { Text("−") }
                    Text("$qty", Modifier.padding(horizontal = 28.dp), style = MaterialTheme.typography.headlineMedium)
                    FilledTonalButton({ qty++ }) { Text("+") }
                }
                Button({ step = 2 }, Modifier.fillMaxWidth()) { Text("Continuar · ${money(unit() * qty)}") }
            } else {
                Text("Adicionais", style = MaterialTheme.typography.labelLarge)
                if (adicionais.isEmpty()) {
                    Text("Nenhum adicional cadastrado no Supabase.", style = MaterialTheme.typography.bodySmall)
                } else {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        adicionais.forEachIndexed { i, adicional ->
                            FilterChip(selected = adicional.nome in adds, onClick = { if (adicional.nome in adds) adds.remove(adicional.nome) else adds.add(adicional.nome) },
                                label = { Text(adicional.nome + (if (adicional.preco > 0) " +" + money(adicional.preco) else "")) })
                        }
                    }
                }
                OutlinedTextField(obs, { obs = it }, Modifier.fillMaxWidth(), label = { Text("Observação (opcional)") })
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                    OutlinedButton({ step = 1 }, Modifier.weight(1f)) { Text("Voltar") }
                    Button({
                        onAdd(item.label(), unit(), qty, groups.mapIndexed { i, g -> g.o[sel[i]].first }, adicionais.filter { it.nome in adds }.map { it.nome }, obs.trim())
                    }, Modifier.weight(2f)) { Text("Adicionar · ${money(unit() * qty)}") }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Acc(cur: Int, mine: List<Line>, onBack: () -> Unit, onQty: (Line, Int) -> Unit) {
    Scaffold(
        topBar = { TopAppBar(title = { Text("Comanda $cur") }, navigationIcon = { TextButton(onBack) { Text("←") } }) },
        bottomBar = {
            Column(Modifier.padding(12.dp)) {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                    Text("Total")
                    Text(money(mine.sumOf { it.u * it.q }), fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(8.dp))
                Button(onBack, Modifier.fillMaxWidth()) { Text("+ Itens") }
            }
        }
    ) { p ->
        LazyColumn(Modifier.padding(p).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (mine.isEmpty()) item { Text("Comanda vazia.") }
            items(mine) { l ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                            Text(l.n, Modifier.weight(1f), fontWeight = FontWeight.Bold)
                            Text(money(l.u * l.q))
                        }
                        val d = (l.o + l.a + l.obs).filter { it.isNotBlank() }.joinToString(" · ")
                        if (d.isNotEmpty()) Text(d, style = MaterialTheme.typography.bodySmall)
                        Row(Modifier.fillMaxWidth(), Arrangement.Center, Alignment.CenterVertically) {
                            OutlinedButton({ onQty(l, -1) }) { Text("−") }
                            Text("${l.q}", Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.titleLarge)
                            OutlinedButton({ onQty(l, 1) }) { Text("+") }
                        }
                    }
                }
            }
        }
    }
}
