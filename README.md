# Rota 73 — aplicativo administrativo (Android + Supabase)

Esta versão mantém o aplicativo de comandas e o cardápio original (`Menu.kt`), mas troca o Firestore pelo Supabase. O aplicativo lê os adicionais cadastrados no painel do Supabase; o cadastro/edição deles é feito diretamente no banco, não por uma tela administrativa dentro do app.

## 1. Criar o banco Supabase

1. Crie um projeto em https://supabase.com/dashboard.
2. Em **Authentication > Users**, crie primeiro o usuário do proprietário e copie o e-mail exatamente como cadastrado.
3. Abra `supabase/schema.sql` e substitua todas as ocorrências de `EMAIL_DO_PROPRIETARIO_AQUI` pelo e-mail do proprietário.
4. Abra **SQL Editor > New query**, cole o SQL já ajustado e execute.
5. Em **Project Settings > API**, copie a **Project URL** e a **Publishable key**. Não use `service_role` / secret key no aplicativo.

As tabelas criadas são:

- `itens`: itens ativos das comandas (comanda, nome, preço, quantidade, opções, adicionais, observação, status, origem e data).
- `adicionais`: adicionais disponíveis. `categoria` deve ser `comidas` ou `bebidas`; `ativo` controla se aparece no aplicativo.

## 2. Criar o acesso do proprietário

1. O usuário do proprietário já deve ter sido criado antes de executar o SQL.
2. Em **Authentication > Providers > Email**, desative novos cadastros públicos/sign-ups. O usuário deve ser criado pelo painel, não pelo aplicativo.
3. O app exige login e usa a sessão autenticada. As políticas RLS do SQL permitem somente o e-mail do proprietário informado no script e bloqueiam acesso anônimo (`anon`) e outros usuários autenticados.

Guarde a senha do proprietário com segurança. O app não possui fluxo de recuperação de senha; a redefinição pode ser feita pelo painel Supabase.

## 3. Configurar para compilar localmente

Na raiz do projeto, crie `local.properties` (não envie esse arquivo ao GitHub) com:

```properties
SUPABASE_URL=https://SEU-PROJETO.supabase.co
SUPABASE_PUBLISHABLE_KEY=sua_publishable_key
```

Abra o projeto no Android Studio e aguarde a sincronização do Gradle. Depois execute o app em um dispositivo Android ou emulador. O `minSdk` é 24.

## 4. Gerar APK pelo GitHub Actions

No repositório GitHub, abra **Settings > Secrets and variables > Actions > New repository secret** e crie:

- `SUPABASE_URL` — Project URL.
- `SUPABASE_PUBLISHABLE_KEY` — Publishable key.

Faça push para `main` ou execute manualmente **Actions > Build APK > Run workflow**. Baixe o artefato `rota73-apk` quando a execução terminar.

## 5. Cadastrar e alterar adicionais

No Supabase, abra **Table Editor > adicionais** e insira uma linha por adicional:

| categoria | nome | preco | ativo | ordem |
|---|---|---:|---|---:|
| comidas | Exemplo de adicional | 3.00 | true | 1 |
| bebidas | Exemplo de adicional | 2.00 | true | 1 |

Os nomes acima são apenas exemplos: substitua pelos adicionais reais do restaurante. Para esconder um adicional sem apagar seu histórico, mude `ativo` para `false`. O app atualiza os dados automaticamente por consulta periódica (aproximadamente a cada 4 segundos).

## 6. Migração dos dados que estavam no Firebase

**Não apague nem desative o projeto Firebase ainda.** O ZIP original não contém uma exportação dos documentos do Firestore; por isso, o SQL cria a estrutura nova, mas não inventa nem copia registros antigos.

Para migrar os dados existentes:

1. No Firebase Console, exporte/consulte os documentos da coleção `itens` e os documentos `configuracoes/adicionais_comidas` e `configuracoes/adicionais_bebidas`.
2. No Supabase Table Editor, importe os itens para `itens`. Mapeie `comanda`, `nome`, `preco`, `qtd`, `opcoes`, `adicionais`, `obs`, `status`, `origem` e `criadoEm` para `criado_em`. Deixe `id` vazio para o Supabase gerar UUIDs. Valores de `opcoes` e `adicionais` devem ser arrays PostgreSQL, por exemplo `{"Sem gás"}`.
3. Para cada objeto dentro do array `adicionais` do Firebase, crie uma linha em `adicionais`: use `categoria=comidas` para `adicionais_comidas` e `categoria=bebidas` para `adicionais_bebidas`; copie `nome`, `preco` e `ativo`.
4. Entre no app com o usuário do proprietário e confira comandas, quantidades e adicionais.
5. Só depois de validar tudo, decida com o responsável pelo banco se o Firebase pode ser arquivado. Mantenha um backup da exportação.

O formato de arrays/CSV pode variar conforme a ferramenta usada para exportar o Firestore. Confira a prévia da importação antes de confirmar.

## 7. Observações técnicas

- O cardápio e os preços fixos permanecem em `Menu.kt`.
- As comandas são consultadas e atualizadas pela API REST do Supabase.
- A atualização automática é feita por consulta periódica, não por WebSocket/Realtime.
- O app usa a Publishable key junto com o token de login. Nunca coloque a `service_role` key em APK, código Android ou GitHub.
- A estrutura recebida não tinha Gradle Wrapper; o workflow usa Gradle 8.9 instalado no runner do GitHub Actions.

## Estrutura

- `app/src/main/java/com/rota73/comandas/MainActivity.kt`
- `app/src/main/java/com/rota73/comandas/Menu.kt`
- `app/src/main/java/com/rota73/comandas/SupabaseRepository.kt`
- `app/src/main/AndroidManifest.xml`
- `supabase/schema.sql`
