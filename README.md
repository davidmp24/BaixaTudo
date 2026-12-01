# BaixaTube (BaixaTudo)

Aplicativo Android nativo desenvolvido em **Kotlin + Jetpack Compose**, otimizado para dispositivos `arm64-v8a` (como o **Redmi Note 13 Pro**, Android 8.0+ / Target SDK 35).

O app reúne em uma única solução:
1. **Download de Vídeos Multi-Plataforma + Conversão Simultânea para MP3** (YouTube, Instagram, TikTok, Facebook, X, Kwai e +1000 sites).
2. **Editor e Cortador de MP3** com forma de onda real, zoom por pinça e pré-visualização antes de salvar.
3. **Criador de Figurinhas para WhatsApp** (com ou sem áudio) a partir de cenas de até 4 segundos.
4. **Biblioteca Integrada** com reprodução Media3 ExoPlayer, compartilhamento direto entre apps e exclusão física do armazenamento.

---

## Principais Recursos

### 1. Download Inteligente e Conversão Simultânea
- **Modos de Download**:
  - **Vídeo + MP3 (Simultâneo)**: baixa o vídeo MP4 uma única vez e extrai/converte automaticamente o áudio para MP3 com tags ID3 (`128`, `192` ou `320 kbps`).
  - **Somente Vídeo (MP4)**: seleção de resolução (`360p` até `1080p+`).
  - **Somente MP3**: extração direta com capa embutida e metadados.
- **Integração com Outros Apps**: recebe links compartilhados diretamente de YouTube, Instagram, TikTok, Facebook, X e navegadores via `ACTION_SEND`, além de detectar links copiados na área de transferência ao abrir o app.
- **Prévia Automática**: exibe mini miniatura, título, autor e duração assim que o link é colado.
- **Motor Atualizável**: baseado em `youtubedl-android` (`yt-dlp` + `FFmpeg` + `Aria2c`), com atualização automática em segundo plano e fallback `/embed/` para links públicos do Instagram.

### 2. Editor e Cortador de MP3 (`Cortar MP3`)
- **Forma de Onda Real**: extração de picos PCM via `libffmpeg.so` (`240` barras).
- **Ilha de Edição com Gestos**:
  - **Pinça com 2 dedos**: zoom contínuo (`1x` a `16x`).
  - **Arrastar horizontalmente**: navega pela janela ampliada ou posiciona o cursor.
  - **Ajuste fino**: botões `-1s` / `+1s`, marcação no ponto atual de reprodução e loop do trecho.
- **Modos de Corte**: *Manter Seleção* ou *Remover Meio*, com opções de **Fade In / Fade Out** e escolha de bitrate.
- **Aprovação Prévia**: exibe e reproduz apenas o trecho cortado para aprovação antes de salvar definitivamente em `Music/BaixaTube/Cuts/`.

### 3. Criador de Figurinhas para WhatsApp (`Figurinhas`)
- **Ilha de Edição de Cenas (até 4s)**: extrai quadros reais do vídeo com suporte a zoom por pinça (`1x` a `16x`), arraste horizontal, toque na linha do tempo e seleção de duração (`2s`, `3s`, `4s`).
- **Prévia em Loop 1:1** via Media3 `ExoPlayer`.
- **Figurinha com Áudio ou Clássica**:
  - **Com Áudio**: exporta MP4 quadrado `512x512` (`24 fps`, AAC `128k`).
  - **Sem Áudio**: exporta WebP animado `512x512` (`15 fps`, loop infinito).
- **Exportação Direta**: botão **Enviar ao WhatsApp** (`com.whatsapp`) ou compartilhamento com outros aplicativos.

### 4. Biblioteca
- Filtros por **Todos**, **MP3**, **Vídeos** e **Cortes**.
- Mini-player integrado com **AndroidX Media3 ExoPlayer** e suporte a Audio Focus.
- Botões diretos para **Cortar MP3**, **Criar Figurinha**, **Compartilhar** (WhatsApp, Telegram, etc.) e **Excluir** (remove o registro e o arquivo físico do dispositivo).

---

## Arquitetura & Stack

- **Linguagem**: Kotlin (`2.0.21`) / JVM Target `17`
- **UI**: Jetpack Compose + Material 3 Dark (`DESIGN.md`)
- **Injeção de Dependência**: Hilt (`2.53.1`)
- **Persistência**: Room (`2.6.1`) + Scoped Storage (`MediaStore`)
- **Execução em Segundo Plano**: WorkManager (`2.10.0`) com Foreground Service (`dataSync`)
- **Mídia & Extração**:
  - `androidx.media3:media3-exoplayer` (`1.5.1`)
  - `io.github.junkfood02.youtubedl-android` (`library`, `ffmpeg`, `aria2c` `0.18.1`)
  - `Coil` (`2.7.0`)

---

## Como Compilar

1. Configure o Android SDK no arquivo `local.properties`:
   ```properties
   sdk.dir=C\:\\Users\\<usuario>\\AppData\\Local\\Android\\Sdk
   ```
2. Gere o APK de debug ou release:
   ```powershell
   .\gradlew.bat assembleDebug
   # ou para release (configure seu keystore em app/build.gradle.kts)
   .\gradlew.bat assembleRelease
   ```
3. O APK gerado estará em `app/build/outputs/apk/debug/app-debug.apk` ou `app/build/outputs/apk/release/app-release.apk`.
