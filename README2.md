# IkariFiles — Guia para Desenvolvedores (`README2.md`)

Documentação técnica para quem for manter, auditar ou expandir o **IkariFiles** (`com.mazokazorb.ikarifiles`, `v2.32.0`, `versionCode = 78`).

---

## 1. Stack e configuração do projeto

| Item | Valor |
| --- | --- |
| Linguagem | Kotlin |
| UI | Jetpack Compose + Material 3 |
| SDK | `minSdk = 26`, `targetSdk = 35`, `compileSdk = 35` |
| Build | Gradle 8.9 (sem flavors — variante única `debug` / `release`) |
| Minificação | R8 com `proguard-android-optimize.txt` + `proguard-rules.pro` |
| Java | OpenJDK 17 |

### Comandos essenciais
```bash
# Testes unitários + build release (offline se dependências já estiverem em cache)
JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64 \
ANDROID_HOME=/home/spark/android-sdk \
/home/spark/tools/gradle/bin/gradle testDebugUnitTest assembleRelease --offline --no-daemon

# Verificar assinatura do APK release
$ANDROID_HOME/build-tools/35.0.0/apksigner verify --print-certs \
  app/build/outputs/apk/release/app-release.apk
```

> **Atenção:** Sempre valide o APK e qualquer `.zip` de distribuição com `zipfile.ZipFile(...).testzip() is None` para evitar `classes.dex` corrompido.

---

## 2. Arquitetura e mapa de pacotes

Todos os fontes estão em `app/src/main/java/com/mazokazorb/ikarifiles/`:

- **`MainActivity.kt`**: navegação por `AppRoute` (sealed class), roteamento central de intents (`ACTION_VIEW`, `ACTION_SEND`), seletor de pastas compartilhadas e resolução de formato para abrir cada arquivo no visualizador interno correto.
- **`IkariFilesApp.kt`**: `Application`, captura global de exceções (`UncaughtExceptionHandler`) e buffer circular de logs em memória (`CopyOnWriteArrayList`, `SimpleDateFormat` isolado via `ThreadLocal`).
- **`archive/`**:
  - `ArchiveManager.kt`: leitura/extração/edição de ZIP, 7Z, TAR (gz/bz2/xz/lz4), RAR, ARJ e split archives. Edições/remoções em ZIP e TAR usam substituição atômica via `.bak` temporário.
  - `IsoReader.kt`, `ArchiveSplitHelper.kt`, `ArchiveStreamHelpers.kt`: leitura ISO-9660 e helpers de stream com checagem de Zip Slip (`canonicalPath`).
- **`audio/`**: `MusicPlaybackService.kt` (foreground service `mediaPlayback`, playlists M3U, fila) e `QueueMath.kt`.
- **`data/`**: `PrefsStore.kt` (preferências, marcadores de PDF, última posição de leitura/vídeo, histórico FTP) e `AnnotationStore.kt` (traços/grifos em PDF).
- **`ftp/`**:
  - `FtpServer.kt` + `FtpServerService.kt`: servidor FTP embutido com bloqueio de path traversal (`isInsideRoot`), validação de host/porta em `PORT`, `REST`, `MLSD`, `PASV`/`EPSV` e backoff em falhas de login.
  - `FtpClient.kt`, `FtpClientSession.kt`, `FtpDiscovery.kt`, `FtpStreamProxy.kt`, `FtpTransferLog.kt`, `MediaHttpServer.kt`, `QrHelper.kt`.
- **`storage/`**:
  - `TrashManager.kt`: lixeira em `filesDir/trash/` com manifesto JSON. Todas as operações são `@Synchronized`; falha ao apagar original após cópia desfaz a cópia, e falha no `emptyTrash` mantém o item no manifesto.
  - `StorageTools.kt`: cálculo de tamanho, busca e utilitários de armazenamento.
- **`util/`**:
  - `OfficeTextExtractor.kt`: extração pura em Kotlin (XML pull/ZIP) de DOCX, DOCM, DOTX, DOTM, XLSX, XLSM, XLTX, XLTM, PPTX, PPTM, POTX, POTM, PPSX, PPSM, ODT, ODS, ODP e RTF.
  - `ExtraFormatParsers.kt`: parsers puros para VCF, ICS, CSV/TSV, certificados X.509, playlists M3U/PLS, legendas SRT/VTT/ASS/SSA, FB2, Bencode `.torrent`, árvore JSON/XML e Markdown → HTML seguro.
  - `PdfTextExtractor.kt`: descompressão FlateDecode (buffer de 32 KB), CMap `ToUnicode` e extração de operadores de texto PDF.
  - `ThumbnailLoader.kt`: cache LRU de 16 MB; usa `RGB_565` para JPEG/BMP (2× mais miniaturas em cache), recicla bitmap original após rotação EXIF e só lê EXIF em formatos aplicáveis.
  - `TransferQueueManager.kt`: fila global serializada por `Mutex` com throttling de emissão `StateFlow` (~120 ms) para evitar excesso de recomposições.
  - `FormatUtils.kt`: formatação de bytes/datas (`ThreadLocal` para `SimpleDateFormat` e `DecimalFormat`), compartilhamento via `FileProvider` e `openExternal`.
- **`ui/screens/`**: telas Jetpack Compose (explorador, leitores PDF/EPUB/Office/extras, imagem, vídeo, música, FTP, ferramentas, configurações).
- **`ui/theme/`**: `Theme.kt` e `TvSupport.kt` (`tvFocusHighlight`).
- **`widget/`**: widgets Android para status/toggle FTP, mini player e atalhos de armazenamento.

---

## 3. Padrões e regras obrigatórias

1. **Zero `!!` em Kotlin**: sempre capture propriedades mutáveis/delegadas em `val` local e use `let`, `?:` ou `orEmpty()`.
2. **Sem I/O na main thread**: abertura de `SQLiteDatabase`, `RandomAccessFile`, `ZipFile`, leitura de diretórios e `TrashManager.moveToTrash` devem rodar em `withContext(Dispatchers.IO)`.
3. **Thread-safety**: nunca compartilhe `SimpleDateFormat` ou `DecimalFormat` sem `ThreadLocal`. Proteja acesso concorrente a `PdfRenderer` com `Mutex` e a `ZipFile`/`RandomAccessFile`/`SQLiteDatabase` com lock dedicado + fechamento em `DisposableEffect`.
4. **Regex pré-compiladas**: nunca instancie `Regex(...)` dentro de loops de célula, capítulo, legenda ou listagem FTP. Mantenha em constantes `private val` no topo da classe/arquivo.
5. **Segurança**:
   - WebViews de preview (SVG/HTML/Markdown) devem manter `javaScriptEnabled = false`, `domStorageEnabled = false`, `allowFileAccess = false` e `allowContentAccess = false`.
   - Toda extração de arquivo compactado deve validar `outFile.canonicalPath.startsWith(destCanonical)`.
6. **Escopo mantido fora do projeto**: não reintroduzir flavor Play Store, DLNA/Cast, Cofre Privado ou SMB/Samba.

---

## 4. Como adicionar um novo leitor/formato

1. Se o formato precisar de parsing estruturado, crie um método puro em `ExtraFormatParsers.kt` (ou um helper dedicado em `util/`).
2. Adicione a rota correspondente em `AppRoute` (`MainActivity.kt`) ou reutilize `StructuredDataViewerScreen` / `OfficeViewerScreen`.
3. Registre a extensão no roteamento de:
   - `MainActivity.kt` (abertura direta e intents `ACTION_VIEW` no `AndroidManifest.xml`)
   - `ExplorerScreen.kt`
   - `CategoryBrowserScreen.kt`
   - `FavoritesTagsScreen.kt`
4. Escreva testes unitários cobrindo casos válidos e edge cases em `app/src/test/java/com/mazokazorb/ikarifiles/IkariFilesUnitTests.kt`.
5. Atualize `versionCode` (+1), `versionName` (SemVer) em `app/build.gradle.kts`, rode `testDebugUnitTest assembleRelease` e verifique a assinatura + `testzip()`.

---

## 5. Testes unitários

Os testes em `IkariFilesUnitTests.kt` cobrem:
- Lógica de fila de música (`QueueMath`), regras FTP (`FtpClientRules`), regras do player de vídeo e `IsoReader`
- `OfficeTextExtractor` (todas as extensões Microsoft OOXML/template/macro/ODF/RTF + extração RTF)
- `ExtraFormatParsers` (CSV com aspas, VCF, ICS, legendas SRT/ASS, playlist M3U, Markdown seguro contra `<script>`, `.torrent` Bencode e FB2)
