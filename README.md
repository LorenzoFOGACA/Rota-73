# Rota 73 – Comandas (app Android nativo)

## 1. Firebase
1. console.firebase.google.com > crie um projeto.
2. "Firestore Database" > Criar banco de dados > modo de teste.
3. Engrenagem > Configurações do projeto > "Seus apps" > ícone do ANDROID.
   Nome do pacote: com.rota73.comandas (exatamente assim). Registre e baixe o google-services.json.

## 2. GitHub (repositório novo)
Envie estes arquivos (todos na raiz, sem pastas): MainActivity.kt, Menu.kt, AndroidManifest.xml, app-build.gradle.kts, build.gradle.kts, settings.gradle.kts, gradle.properties e o google-services.json que você baixou.
Depois "Add file > Create new file", nome: .github/workflows/build-apk.yml (digite as barras), cole o conteúdo do arquivo de mesmo nome deste zip e salve.

## 3. APK
Aba Actions > Build APK > Run workflow. Em ~10 min baixe "rota73-apk" (Artifacts), extraia o zip e instale o app-debug.apk.

Atenção: o modo de teste do Firestore é aberto e expira em 30 dias; depois ajuste as regras.
