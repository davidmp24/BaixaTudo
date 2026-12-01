# Documentação Técnica e Arquitetural — Snaptube (`com.snaptube.premium`)

> **Escopo e Metodologia**: Este documento descreve a arquitetura, os módulos, os protocolos e a lógica interna observada por análise estática do artefato `Snaptube.apk` (sem execução dinâmica do aplicativo). Todas as afirmações de código, pacotes, classes, símbolos nativos, permissões e endpoints foram extraídas diretamente do manifesto binário, dos 6 arquivos DEX, dos recursos em `assets/` e das bibliotecas nativas `.so`.

---

## 1. Identidade do Artefato e Ambiente de Build

| Atributo | Valor Observado |
| :--- | :--- |
| **Package Name** | `com.snaptube.premium` |
| **Application Class** | `com.snaptube.premium.app.PhoenixApplication` |
| **Versão (`versionName` / `versionCode`)** | `7.69.0.76950110` / `76950110` |
| **SDKs (`minSdk` / `targetSdk` / `compileSdk`)** | `21` (Android 5.0) / `36` (Android 16) / `36` |
| **Canal de Distribuição (`assets/channel.mf`)** | `tube_snaptubecom` |
| **Build System (`kotlin-tooling-metadata.json`)** | Gradle `8.7`, Kotlin `2.0.21`, JVM target `17` |
| **SHA-256 do APK** | `0c72383597b791ad858fe08abde8a624c457db1ecde5d08104f2668eebe6dcd3` |
| **Composição DEX** | 6 arquivos (`classes.dex` .. `classes6.dex`), **50.965 classes** no total (~44,6 MB) |
| **Ofuscação** | R8/ProGuard com achatamento de pacotes (`o/*` contém 17.640 classes) |

---

## 2. Arquitetura Geral e Modelo Multi-Processo

O Snaptube opera como uma plataforma modular que combina **navegador/agregador de mídia**, **motor de extração dinâmica (plugins + JS Rhino)**, **gerenciador de downloads multi-thread/DASH/HLS com transcodificação FFmpeg**, **player Media3**, **limpador de dispositivo/WhatsApp com detecção perceptual de imagens**, **cofre de mídia (Safebox)** e **ecossistema próprio + mediação de anúncios**.

```mermaid
flowchart TD
    UI["Camada de UI & Navegação\n(ExploreActivity, VideoWebViewActivity, MixedSearchActivity)"] --> Ext["Motor de Extração & Plugins\n(PluginProvider, ExtractorWrapper, Rhino JS)"]
    UI --> Clip["ClipMonitorService & LinkHandleActivity\n(Captura de URLs / Deep Links)"]
    Clip --> Ext
    Ext --> YT["Stack YouTube\n(InnerTube Proto, UMP/SABR, DataAdapter)"]
    Ext --> Social["Extratores Multi-Site\n(Facebook, Instagram, TikTok/Kwai, Google Drive, Jsoup)"]
    Ext --> TaskMgr["TaskManager & Download Engine\n(mtdownload Dispatcher, m3u8download, DownloadService)"]
    TaskMgr --> NativeAV["Camada Nativa C/C++\n(libvideo_v1.so FFmpeg, libmp3cvt.so, libfastmd5_v1.so)"]
    UI --> Player["Player & PiP\n(Media3 ExoPlayer, PlayerService, WindowPlaybackService)"]
    UI --> Clean["Cleaner & Safebox\n(com.dayuwuxian.clean, safebox, libimagehash.so)"]
    App["PhoenixApplication (Processo Principal)"] -.-> Msg["Processo :message\n(FCM / MessageProcessProvider)"]
    App -.-> Keep["Processo :keeper\n(KeeperService, libdaemon_api20/21.so)"]
```

### Processos Declarados no `AndroidManifest.xml`
1. **Processo Principal (`com.snaptube.premium`)**: UI, extratores, player, gerenciador de downloads, cleaner, banco Room (`AppGenericDatabase`), MMKV e provedores internos (`MainProcessProvider`, `SnaptubeContentProvider`, `SnaptubeExportedProvider`, `UDIDProvider`).
2. **Processo `:message`**: Isola o recebimento de push notifications via `FirebaseInstanceIdReceiverBridge` e comunicação IPC via `MessageProcessProvider`.
3. **Processo `:keeper`**: Processo dedicado de persistência/keep-alive (`KeeperService`, `KeeperReceiver`), apoiado por `RebirthJobService` e pelas bibliotecas nativas `libdaemon_api20.so` e `libdaemon_api21.so` (`NativeDaemonAPI20.doDaemon` / `NativeDaemonAPI21.doDaemon`).

---

## 3. Pipeline de Extração de Mídia (YouTube & Redes Sociais)

A lógica de extração é desacoplada do núcleo do APK para permitir atualizações rápidas sem reinstalação do aplicativo.

### 3.1. Arquitetura de Plugins Dinâmicos (`com.snaptube.plugin.*` & `com.snaptube.extractor.pluginlib.*`)
- **Gerenciamento de Ciclo de Vida**: `PluginId`, `PluginInfoCache`, `PluginStatus`, `PluginInstallationStatus` e `PluginProvider` gerenciam o download, cache e carregamento dinâmico de módulos de extração hospedados em `https://plugins.thejeu.com`.
- **Ponte de Extração**: `ExtractorWrapper` encapsula a chamada aos extratores (locais ou de plugin), normalizando resultados em `VideoInfo`, `Format`, `Formats`, `AudioTrack`, `VideoMeta` e `PlaylistItem`.
- **Seleção de Formato**: `ChoiceContainerActivity`, `ChooseFormatVideoInfoStore`, `SingleAllFormatFragment`, `AudioTrackChoiceFragment` e `LanguageChoiceViewModel` permitem ao usuário escolher resolução, faixa de áudio (multi-idioma) e legendas (`LyricMetaConfig`, `SubtitleStatus`).

### 3.2. Stack Especializada para YouTube
1. **InnerTube & Protobuf (`com.youtube.proto.*`)**: Contém 705 classes geradas para comunicação direta com a API interna do YouTube (`youtubei/v1/browse`, `charts.youtube.com`, `music.youtube.com`).
2. **YouTube UMP / SABR (`com.mobiuspace.youtube.ump.*` & `SabrPlaybackDataSource`)**:
   - Implementa o **Universal Media Protocol (UMP)** e **SABR (Server-Adaptive Bitrate)** do YouTube com modelos Protobuf dedicados: `InnertubeRequest`, `ClientAbrState`, `FormatInitializationMetadata`, `MediaHeader`, `MediaPacket`, `BufferedRange`, `NextRequestPolicy` e `AuthorizedFormat`.
3. **YouTube DataAdapter (`com.snaptube.dataadapter.*`)**:
   - Interface `IYouTubeDataAdapter` / `IBaseYouTubeDataAdapter` e `YoutubeResponseParser` traduzem respostas JSON/Protobuf do YouTube em modelos de feed, canais, comentários (`CommentThread`), recomendações e busca.
   - `TraceProxy` e `AvailabilityChecker` registram telemetria de falhas de extração para `https://misc.api.thejeu.com/availability`.
4. **Execução JavaScript Embarcada (`org.mozilla.javascript.*` + `assets/`)**:
   - O APK embarca o motor **Mozilla Rhino** (495 classes) para executar scripts JS em runtime sem depender de WebView.
   - `assets/js/loader.js` (bundle Webpack) e `assets/youtube/getpo_precoded` (~34 KB) dão suporte à geração de **PO Token (Proof of Origin)** / decifração de assinaturas e desafios anti-bot do YouTube.

### 3.3. Extratores Multi-Site (`com.snaptube.video.videoextractor.*`)
- Implementa codecs e extratores específicos como `InstagramVideoExtractor`, `FacebookCodec`, `KwaiCodec`, `GoogleDriveCodec` e `MobiuspaceVideoExtractor`, além de fallback por scraping HTML via `org.jsoup.parser` (118 classes) e `VideoWebViewActivity` / `YoutubeVideoWebViewActivity` para captura assistida por WebView.

---

## 4. Pipeline de Download, Muxing e Transcodificação

### 4.1. Motor de Download (`com.wandoujia.mtdownload.*`, `com.wandoujia.m3u8download.*`, `com.snaptube.taskManager.*`)
- **Downloads HTTP / Multi-thread / DASH**: `com.wandoujia.mtdownload.Dispatcher` gerencia downloads segmentados em múltiplas threads e manifestos DASH MPD (`dashmpd`).
- **Downloads HLS (`.m3u8`)**: `com.wandoujia.m3u8download` interpreta `MasterPlaylist`, `MediaPlaylist`, `VariantStream`, `MediaSegment` e chaves de criptografia (`Key`), consolidando segmentos via `MediaRemuxer` e `MergeStrategy`.
- **Orquestração e Persistência**: `DownloadService`, `BackgroundDownloadService` e `TaskInfoDBUtils` (via `SnaptubeContentProvider` / SQLite/Room) mantêm o estado das tarefas (`TaskInfo`, `TaskMessageCenter`, `TaskTrace`).

### 4.2. Processamento Nativo de Áudio e Vídeo (JNI)
Para unir fluxos DASH (vídeo sem áudio + áudio separado) e converter formatos para MP3 com metadados, o Snaptube usa bibliotecas C/C++ nativas:

1. **`libvideo_v1.so` (FFmpeg Embarcado)**:
   - Expõe `Java_com_snaptube_taskManager_CombinTask_combvideo` junto de símbolos FFmpeg (`avcodec_*`, `avformat_*`, `ff_mpeg4video_split`, `ff_codec_movvideo_tags`).
   - Responsável por fazer o *muxing* (combinação) de faixas de vídeo e áudio em contêineres MP4/MOV/MKV.
2. **`libmp3cvt.so` (Conversor M4A/DASH -> MP3 & Metadados)**:
   - `Java_com_snaptube_taskManager_M4a2Mp3Task_convertM4aToMp3` e `cancelConvert`: converte áudio extraído (M4A/AAC/DASH) para MP3.
   - `Java_com_snaptube_taskManager_M4ANativeLib_*`: leitura/escrita de metadados e letras (`readM4aMetadata`, `writeM4aMetadata`, `readM4aMetadataByFD`, `writeM4aMetadataByFD`, `readM4aLyrics`, `writeM4aLyrics`, `isDashFormat`, `convertDASH2MPEG`).
   - Complementado em Java por `com.beaglebuddy.id3` (119 classes) para gravação de tags ID3 em arquivos MP3.
3. **`libfastmd5_v1.so`**:
   - `Java_com_twmacinta_util_MD5_Transform_1native`: cálculo acelerado de MD5 para verificação de integridade de downloads e plugins.

---

## 5. Reprodução de Mídia (`androidx.media3` & `com.snaptube.exoplayer`)

- Baseado em **AndroidX Media3 ExoPlayer** (`androidx.media3.exoplayer`, `androidx.media3.extractor`).
- Suporta três modos de reprodução:
  1. **Player Fullscreen/In-App**: `VideoPlaybackActivity`, `VideoPlayerView`, `VideoControllerView` (controle por gestos).
  2. **Modo Janela Flutuante (PiP)**: `WindowPlaybackService` (usa permissão `SYSTEM_ALERT_WINDOW`).
  3. **Reprodução em Segundo Plano**: `PlayerService` (`FOREGROUND_SERVICE_MEDIA_PLAYBACK`).

---

## 6. Módulos Utilitários: Cleaner, WhatsApp Tools e Safebox (Cofre)

### 6.1. Limpador e Otimizador (`com.dayuwuxian.clean.*`, `com.snaptube.premium.whatsapp.*`)
- **Escopo**: Limpeza de cache/lixo, arquivos grandes, mídias do WhatsApp (`animation_scan_whats_app_loading.lottie`), gerenciamento de pacotes instalados (`QUERY_ALL_PACKAGES`, `PACKAGE_USAGE_STATS`, `GET_PACKAGE_SIZE`, `REQUEST_DELETE_PACKAGES`, `KILL_BACKGROUND_PROCESSES`) e acesso amplo ao armazenamento (`MANAGE_EXTERNAL_STORAGE`).
- **Detecção de Fotos Duplicadas/Similares (`libimagehash.so`)**:
  - Interface JNI `com.dywx.imagehash.ImageHash` com funções `init`, `createBitmap`, `calcPHash` (Perceptual Hash), `calcDHash` (Difference Hash), `calcColor` e `distance` (distância de Hamming) para agrupar fotos visualmente semelhantes.

### 6.2. Safebox / Cofre Privado (`com.dayuwuxian.safebox.*`)
- Oculta vídeos, áudios e imagens locais atrás de autenticação (`PasswordFragment`, `SecurityEmailFragment`, `GoogleLoginWebViewFragment`), isolando arquivos da galeria padrão (`VaultSelectFragment`, `MediaListFragment`).

---

## 7. Monetização, Mediação de Anúncios e Ad-Blocking

### 7.1. Mediação e SDKs de Terceiros
O aplicativo integra múltiplas redes de anúncios e medição IAB (`com.iab.omid`):
- **ByteDance / Pangle** (`com.bytedance.sdk`, `com.bytedance.adsdk`, `com.bykv.vk`, `com.pgl.ssdk`): utiliza layout nativo Yoga (`libtt_ugen_layout.so`), mmap (`libbuffer_pgl.so`), lock (`libfile_lock_pgl.so`), `libnms.so` e criptografia/anti-fraude (`libpglarmor.so` -> `PglCryptUtils.bc`).
- **Mintegral** (`com.mbridge.msdk`), **InMobi** (`com.inmobi.media`), **Google Ads** (`com.google.ads`), **Vungle** (`com.vungle.ads`), **PubNative** (`net.pubnative.mediation`).

### 7.2. Ad Server Próprio & Monitoramento (`com.snaptube.ads.*`)
- **Self-Build Ads (`com.snaptube.ads.selfbuild.*`)**: `AdRedirectService`, `assets/ads_guide.json` (mapeia posições como `start_download_interstitial`, `batch_download_reward`, `youtube_feedstream` para guias de instalação de APK/Play Store) e `StaticAppInstalledReceiver` (monitora `PACKAGE_ADDED`, `PACKAGE_REPLACED`, `PACKAGE_REMOVED`, `PACKAGE_FIRST_LAUNCH` para atribuição de instalação).
- **Anomalias & Keep-Alive**: `AdCloseTaskMonitorService` monitora fechamento de anúncios; `ClipMonitorService` monitora a área de transferência para sugerir downloads instantâneos.
- **Ad-Blocker no Navegador Interno**: `assets/ad_block_host` (38 KB) e atualização remota via `https://static.snaptube.in/ad-config/hosts.txt` filtram requisições em `VideoWebViewActivity`.

---

## 8. Infraestrutura de Backend, Telemetria e Auto-Atualização

### 8.1. Principais Endpoints Observados
| Domínio / Endpoint | Finalidade Inferida / Observada |
| :--- | :--- |
| `https://api.thejeu.com` (`/v2/video`, `/v2/video/search`, `/adapter/v1/`) | API principal de catálogo, busca e adaptadores |
| `https://online-config.thejeu.com/v2/onlineConfig` | Configuração remota dinâmica (feature flags, experimentos) |
| `https://plugins.thejeu.com` | Distribuição de plugins de extração |
| `https://upgrade.thejeu.com` & `dl-master.snaptube.app` | Verificação e download de APK para auto-atualização (`InstallActivity` + `REQUEST_INSTALL_PACKAGES`) |
| `https://misc.api.thejeu.com/availability` | Telemetria de disponibilidade/falha de extratores |
| `https://push.thejeu.com` | Serviço de push próprio complementar ao FCM |
| `http://callback.ad.snaptube.app/v1/event` | Callback de eventos de anúncios |
| `https://static.snaptube.in/ad-config/hosts.txt` | Lista de hosts para bloqueio de anúncios no browser |

### 8.2. Armazenamento, Compressão e Telemetria
- **Persistência**: **MMKV** (`libmmkv.so`) para chave-valor de alta performance, **Room** (`AppGenericDatabase`) e **AndroidX DataStore**.
- **Compressão**: `libzstd-jni-1.5.7-11.so` (Zstandard) para payloads/dicionários (ex.: pacotes de idiomas `assets/lang.st` com ~1,96 MB).
- **APM & Analytics**: **SensorsData** (`com.sensorsdata.analytics`), **Firebase** (Analytics, Remote Config, Perf, Messaging, Crashlytics com `libcrashlytics*.so`), **Tencent Matrix** (`com.tencent.matrix`, `libmatrix-hookcommon.so`, `libmatrix-pthreadhook.so`) e **ByteDance APM Insight** (`com.apm.insight`).
- **Suporte ao Usuário**: Integração com **Zendesk** (`com.wandoujia.zendesk.*`) e **Intercom** (`IntercomFcmMessengerService`).

---

## 9. Resumo de Permissões Sensíveis (`AndroidManifest.xml`)

Das 26 permissões declaradas, destacam-se pelo impacto arquitetural e de segurança:
- `REQUEST_INSTALL_PACKAGES` / `REQUEST_DELETE_PACKAGES`: fluxo de auto-atualização e instalação/remoção de APKs (incluindo anúncios de apps).
- `MANAGE_EXTERNAL_STORAGE`, `READ_EXTERNAL_STORAGE`, `WRITE_EXTERNAL_STORAGE`: gerenciador de arquivos, downloads e módulo Cleaner.
- `QUERY_ALL_PACKAGES`, `PACKAGE_USAGE_STATS`, `GET_PACKAGE_SIZE`, `KILL_BACKGROUND_PROCESSES`: inventário de apps instalados, limpeza e otimização de memória.
- `SYSTEM_ALERT_WINDOW`: player flutuante (PiP) e overlays.
- `FOREGROUND_SERVICE_*` (`DATA_SYNC`, `MEDIA_PLAYBACK`, `SPECIAL_USE`) e `RECEIVE_BOOT_COMPLETED`: manutenção de downloads, reprodução em background e persistência de serviços.

---

## 10. Limitações da Análise Estática
- **Ofuscação (`o/*`)**: 17.640 classes estão achatadas/ofuscadas no pacote `o`, exigindo decompilação pontual (ex.: via JADX) para mapear implementações internas específicas não expostas por nomes de classes públicos.
- **Plugins Remotos**: A lógica exata de extração atualizada em produção pode ser baixada dinamicamente de `plugins.thejeu.com` após a instalação.
- **Sem Execução Dinâmica**: Fluxos de rede reais, headers de autenticação e payloads criptografados (ex.: `libpglarmor.so`) não foram interceptados em runtime.
