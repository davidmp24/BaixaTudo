# Documentação Técnica e Arquitetural — `mp3-cutti.apk` (Aptoide Games `cm.aptoide.pt`)

> [!IMPORTANT]
> **Descoberta Crítica de Identidade**: Apesar do nome do arquivo ser `mp3-cutti.apk`, a análise estática do manifesto, certificado e bytecode DEX comprova que **não se trata de um editor/cortador de MP3**. O binário é o aplicativo oficial **Aptoide Games (`cm.aptoide.pt`, v10.0.0)** — uma loja de jogos/aplicativos Android com recursos de instalação de APKs/OBBs, assistente *in-game* (*GameGenie*), sistema de recompensas (*Play and Earn* / Catappult) e RTB próprio.

> **Escopo e Metodologia**: Documentação produzida por análise estática de `mp3-cutti.apk` (sem execução dinâmica). Todas as classes, pacotes, permissões, bibliotecas nativas e endpoints abaixo foram extraídos diretamente do `AndroidManifest.xml`, dos 2 arquivos DEX (`classes.dex` e `classes2.dex`), de `assets/` e dos metadados do pacote.

---

## 1. Identidade do Artefato e Stack de Build

| Atributo | Valor Observado |
| :--- | :--- |
| **Arquivo Analisado** | `mp3-cutti.apk` (13.074.189 bytes) |
| **SHA-256** | `cd3a042bb2135040024cdd4e7b0dfd5f2db950e6fc111f529b5e5887fbf7fc47` |
| **Package Name** | `cm.aptoide.pt` |
| **Application Class** | `com.aptoide.android.aptoidegames.AptoideApplication` |
| **Versão (`versionName` / `versionCode`)** | `10.0.0` / `13001` |
| **SDKs (`minSdk` / `targetSdk`)** | `26` (Android 8.0) / `35` (Android 15) |
| **Build System (`kotlin-tooling-metadata.json`)** | Gradle `9.1.0`, Kotlin `2.3.20`, JVM target `17` |
| **UI & Arquitetura** | **Jetpack Compose** + **Hilt (DI)** + **Single-Activity** (`MainActivity`) + **Clean/Feature Modules** |
| **Composição DEX** | `classes.dex` (11.167 classes) + `classes2.dex` (78 classes) = **11.245 classes** |
| **Bibliotecas Nativas (`.so`)** | `libandroidx.graphics.path.so`, `libdatastore_shared_counter.so`, `libapplovin-native-crash-reporter.so` (4 ABIs: `arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64`) |

---

## 2. Arquitetura Geral e Fluxo de Componentes

Diferente de arquiteturas legadas baseadas em múltiplas Activities e serviços nativos C/C++, o `cm.aptoide.pt` v10.0.0 adota uma arquitetura Kotlin moderna, fortemente modularizada por *features* (`feature_*`) com injeção de dependência via **Hilt** e execução em **processo único**.

```mermaid
flowchart TD
    Main["MainActivity (Jetpack Compose / Deep Links *.aptoide.com)"] --> Home["Descoberta & Catálogo\n(home, gamesfeed, feature_apps, search, categories, editorial)"]
    Main --> Apkfy["Apkfy\n(feature_apkfy / resolução de pacotes externos)"]
    Home --> Inst["Motor de Download & Instalação\n(InstallerWorker, ObbService, feature_updates, WifiWorker)"]
    Main --> PaE["Play & Earn + Wallet\n(PaEForegroundService, UsageStats, ExchangeViewModel, Catappult)"]
    Main --> Genie["GameGenie Overlay & Chatbot\n(GameGenieOverlayService, GameGenieDatabase, MediaProjection)"]
    Main --> RTB["Monetização & RTB\n(AppLovin MAX, feature_rtb, AdRedirectWebViewActivity)"]
    Inst --> PkgPerm["Permissões de Loja Android 14/15\n(REQUEST_INSTALL_PACKAGES, UPDATE_PACKAGES_WITHOUT_USER_ACTION)"]
```

### Principais Pontos de Entrada (`AndroidManifest.xml`)
- **`MainActivity` (`exported=true`)**: Launcher (`MAIN`) e receptor de deep links (`aptoide://`, `http(s)://*.aptoide.com`).
- **`SupportActivity` (`exported=true`)**: Tela de suporte ao usuário.
- **`UrlActivity` (`exported=false`)** e **`AdRedirectWebViewActivity` (`exported=false`)**: Tratamento interno de URLs e redirecionamento de campanhas RTB.
- **`OverlayPermissionActivity` / `UsageStatsPermissionActivity` (`exported=false`)**: Fluxos guiados de concessão de permissões para o módulo *Play and Earn* e *GameGenie*.

---

## 3. Subsistemas e Lógica de Negócio

### 3.1. Loja, Catálogo, Busca e Atualizações (`feature_apps`, `feature_updates`, `apkfy`)
- **Catálogo & Descoberta**: Módulos `home`, `gamesfeed`, `feature_apps`, `feature_categories`, `feature_search`, `feature_editorial`, `appcomingsoon` e `feature_reactions` (reações animadas via Lottie: `assets/like.json`, `love.json`, `laugh.json`, `down.json`, `thug.json` enviadas para `reactions.api.aptoide.com`).
- **Apkfy (`com.aptoide.android.aptoidegames.apkfy`, `feature_apkfy`)**: Converte intenções/URLs de lojas externas (como Play Store) para o catálogo da Aptoide.
- **Atualizações em Segundo Plano (`feature_updates`, `WifiWorker`)**: Monitora conectividade Wi-Fi via WorkManager para baixar atualizações de aplicativos instalados.

### 3.2. Motor de Download e Instalação de APKs / OBBs (`installer`, `download_view`)
- **`InstallerWorker` (`cm.aptoide.pt.installer.InstallerWorker`)**: Executa downloads e instalações via WorkManager com persistência em `cm.aptoide.pt.task_info.database`.
- **`ObbService` (`cm.aptoide.pt.installer.obb.ObbService`)**: Serviço dedicado à extração e posicionamento de arquivos `.obb` exigidos por jogos maiores.
- **Permissões Avançadas de Loja (Android 14/15)**:
  - `REQUEST_INSTALL_PACKAGES` e `REQUEST_DELETE_PACKAGES`: Instalação e desinstalação de APKs.
  - `ENFORCE_UPDATE_OWNERSHIP` e `UPDATE_PACKAGES_WITHOUT_USER_ACTION`: Permitem à loja assumir propriedade de atualização de pacotes instalados por ela e aplicar atualizações silenciosas quando autorizado pelo sistema.
  - `QUERY_ALL_PACKAGES`: Inventário completo de apps instalados para detectar atualizações disponíveis e elegibilidade de campanhas.

### 3.3. GameGenie — Overlay In-Game e Chatbot (`com.aptoide.android.aptoidegames.gamegenie` — 152 classes)
É o maior módulo funcional próprio do APK:
- **`GameGenieOverlayService`**: Serviço em overlay (`SYSTEM_ALERT_WINDOW`) que roda sobre jogos em execução.
- **Captura/Assistência**: O manifesto declara `FOREGROUND_SERVICE_MEDIA_PROJECTION`, indicando capacidade de captura de tela/quadros durante o jogo.
- **Persistência & Chatbot**: Possui banco Room próprio (`GameGenieDatabase`) e integração com `https://genie-chatbot.aptoide.com/` para assistência contextual ao jogador.

### 3.4. Play and Earn, Carteira e Gamificação (`play_and_earn`, `cm.aptoide.pt.wallet.*`)
- **Rastreamento de Sessões de Jogo**:
  - `PaEForegroundService` (`FOREGROUND_SERVICE_SPECIAL_USE`) + `UsageStatsPermissionActivity` (`PACKAGE_USAGE_STATS`) monitoram o tempo de uso dos jogos elegíveis (`SessionEndInfoJson`).
- **Carteira, Autenticação e Recompensas**:
  - `cm.aptoide.pt.wallet.authorization` (`UserAuthData`, `RefreshUserWalletResponse`) e `cm.aptoide.pt.wallet.gamification` (`GamificationResponse`, `LevelResponse`, `PromotionsResponse`, `UserStatsResponse`) comunicam-se com `https://apichain.catappult.io/` e `https://rewards.aptoide.com/`.
  - `ExchangeViewModel` (`cm.aptoide.pt.play_and_earn.exchange`) gerencia o resgate/troca de pontos acumulados.
  - Utiliza `USE_BIOMETRIC` / `USE_FINGERPRINT` para proteção de operações sensíveis da conta/carteira.

---

## 4. Monetização, RTB e Telemetria

### 4.1. Mediação e RTB Próprio
- **AppLovin MAX SDK** (`com.applovin.*` — mais de 1.390 classes entre `impl`, `shadow`, `mediation`, `sdk`): Gerencia exibição de anúncios em tela cheia (`AppLovinFullscreenActivity`), WebViews e verificação IAB OMID (`com.iab.omid`), incluindo reporter de crashes nativo (`libapplovin-native-crash-reporter.so`).
- **RTB Próprio (`feature_rtb`)**: `AdRedirectWebViewActivity` e endpoints `https://aptoide-rtb.aptoide.com`, `https://aptoide-rtb-client-collector.aptoide.com` e `https://aptoide-mmp.aptoide.com/api/v1/` (MMP — Mobile Measurement Partner próprio para atribuição de instalações).

### 4.2. Analytics, Push e Backend
| Endpoint / Serviço | Finalidade |
| :--- | :--- |
| `https://apichain.catappult.io/` | Backend de carteira, autorização e blockchain/pagamentos Catappult |
| `https://rewards.aptoide.com/` | Programa de recompensas *Play and Earn* |
| `https://genie-chatbot.aptoide.com/` | Serviço de chatbot do módulo *GameGenie* |
| `https://reactions.api.aptoide.com/echo/8.20181122/` | API de reações sociais em jogos/apps |
| `https://aptoide-rtb.aptoide.com` & `aptoide-mmp.aptoide.com` | Bidding de anúncios em tempo real e atribuição de installs |
| `https://api.indicative.com/service/event` | Telemetria de eventos de produto (Indicative) |
| **Firebase** (`Analytics`, `Crashlytics`, `RemoteConfig`, `Messaging`) | Telemetria, flags remotas e push via `AptoideGamesNotificationsService` |

---

## 5. Resumo Comparativo de Segurança e Permissões (`AndroidManifest.xml`)

Das 31 permissões declaradas, destacam-se:
- **Instalação e Controle de Pacotes**: `REQUEST_INSTALL_PACKAGES`, `REQUEST_DELETE_PACKAGES`, `UPDATE_PACKAGES_WITHOUT_USER_ACTION`, `ENFORCE_UPDATE_OWNERSHIP`, `QUERY_ALL_PACKAGES`.
- **Monitoramento e Overlay**: `PACKAGE_USAGE_STATS`, `SYSTEM_ALERT_WINDOW`, `FOREGROUND_SERVICE_MEDIA_PROJECTION`, `FOREGROUND_SERVICE_SPECIAL_USE`.
- **Identidade e Hardware**: `READ_PHONE_STATE`, `USE_BIOMETRIC`, `ACCESS_ADSERVICES_AD_ID`, `AD_ID`.

---

## 6. Limitações da Análise Estática
- Parte das classes de suporte/implementação está ofuscada com nomes curtos (`z0`, `fk`, `a0`, `f1`, `o`, etc.), embora os pacotes de domínio (`com/aptoide/android/aptoidegames/*` e `cm/aptoide/pt/*`) preservem nomes claros de *features* e *ViewModels*.
- Não houve execução dinâmica em emulador ou dispositivo; fluxos de rede em tempo real e respostas da API Catappult/RTB não foram capturados.
