# IkariFiles

Gerenciador de arquivos nativo para **Android** e **Android TV**, desenvolvido em **Kotlin**, **Jetpack Compose** e **Material 3**. Leve, rápido, offline-first e com suporte completo a controle remoto (D-pad).

![Platform](https://img.shields.io/badge/Platform-Android%20%7C%20Android%20TV-00897B?style=flat-square)
![Version](https://img.shields.io/badge/Version-2.32.0-26A69A?style=flat-square)
![Kotlin](https://img.shields.io/badge/Kotlin-Compose%20%2B%20M3-7F52FF?style=flat-square)
![License](https://img.shields.io/badge/License-MIT-blue?style=flat-square)

---

## Principais recursos

### Gerenciamento de arquivos
- Navegação rápida em lista ou grade com miniaturas em cache (LRU de 16 MB com `RGB_565` para fotos JPEG/BMP)
- Seleção múltipla, copiar, mover, renomear, criar pastas, favoritos, tags, histórico e busca com filtros
- **Botão rápido de Desfazer (Undo)** via Snackbar ao renomear arquivos, mover itens em lote ou enviar para a Lixeira
- Lixeira interna com restauração individual ou esvaziamento seguro (operações em background)
- Comparação de pastas, buscador de arquivos duplicados, analisador de armazenamento e limpador de cache
- Gerenciador de aplicativos instalados e localizador de APKs (com suporte a instalação de split APKs)

### Compactados e pacotes
- Navegação, extração e criação de arquivos **ZIP**, **7Z**, **TAR**, **TAR.GZ**, **TAR.BZ2**, **TAR.XZ**, **TAR.LZ4**, **RAR**, **ISO** e **ARJ**
- Suporte a arquivos divididos (split archives) e verificação de integridade
- Opção **"Abrir como compactado"** no menu de contexto para pacotes `.apk`, `.apks`, `.xapk` e `.apkm`
- Substituição atômica com backup `.bak` ao editar/remover itens de ZIP e TAR, evitando perda de dados

### Leitores e visualizadores internos
- **PDF**: cache LRU de 5 páginas, pré-carregamento assíncrono das vizinhas, `Mutex` para renderização segura, anotações/grifos com exportação, marcadores e salvamento automático da última página lida
- **EPUB**: extração rápida de HTML com regex pré-compiladas e decodificador de entidades comuns e numéricas
- **Documentos Office e ODF**: visualização em modo leitura de `.docx`, `.docm`, `.dotx`, `.dotm`, `.xlsx`, `.xlsm`, `.xltx`, `.xltm`, `.pptx`, `.pptm`, `.potx`, `.potm`, `.ppsx`, `.ppsm`, `.odt`, `.ods`, `.odp` e `.rtf`
- **Imagens**: zoom por pinça/duplo toque, rotação de visualização, SVG seguro (WebView sem JS), e **navegação contínua (Anterior/Próxima)** entre todas as imagens da mesma pasta via botões ou D-pad
- **Quadrinhos (`CBZ`/`CBR`)**: ordenação numérica natural, cache LRU de 6 páginas, pré-carregamento de vizinhas e navegação por controle
- **Extras integrados**:
  - Banco de dados **SQLite** (somente leitura, conexão persistente em IO e filtro rápido na página)
  - Visualizador **Hexadecimal** em streaming de 4 KB com `RandomAccessFile` persistente e paginação por controle
  - Tabelas **CSV/TSV**, árvore expansível **JSON/XML**, preview seguro de **Markdown** e **HTML**
  - Contatos **VCF**, eventos **ICS**, legendas **SRT/VTT/ASS/SSA**, playlists **M3U/M3U8/PLS**
  - E-books **FB2**, fontes **TTF/OTF**, certificados **X.509** e metadados de **`.torrent`** (Bencode)
- **Mídia**: player de vídeo e música em segundo plano com fila, playlists M3U, capítulos e suporte a legendas

### Servidor e Cliente FTP
- Servidor FTP embutido com QR Code de conexão, autenticação configurável ou anônima, suporte a `UTF8`, `MLSD`, `REST` e proteção contra path traversal e SSRF em `PORT`
- Cliente FTP com download múltiplo, seletor de destino, copiar/colar recursivo, retomada (`REST`), diálogo de conflito, envio direto do explorador, busca recursiva, sincronização simples de pastas e fila com velocidade/ETA em tempo real

### Android TV e Acessibilidade
- Suporte completo a Leanback/Android TV (`LEANBACK_LAUNCHER` e banner próprio)
- Destaque visual de foco (`tvFocusHighlight`) em botões, chips e listas
- Navegação por D-pad (`DirectionLeft`/`DirectionRight`/`PageUp`/`PageDown`) nos visualizadores de imagem, quadrinhos, Office e hexadecimal
- Interface bilíngue (Português e Inglês) com temas Claro e Escuro

---

## Requisitos
- **Android 8.0 (API 26)** ou superior
- Permissões de armazenamento para gerenciar arquivos locais (incluindo `MANAGE_EXTERNAL_STORAGE` no Android 11+)
- Permissão de câmera (opcional) apenas para leitura de QR Code FTP

---

## Como compilar

```bash
git clone https://github.com/SEU_USUARIO/IkariFiles.git
cd IkariFiles
./gradlew testDebugUnitTest assembleRelease
```

O APK de release será gerado em `app/build/outputs/apk/release/app-release.apk`.

---

## Licença

Distribuído sob a licença **MIT**. Veja o arquivo `LICENSE` para mais detalhes.
