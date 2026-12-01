# DESIGN.md — Sistema Visual Oficial do BaixaTube

Este documento define os tokens de cor, geometria, tipografia, iconografia e padrões de estado da interface do **BaixaTube**, baseados na implementação real de [`Theme.kt`](app/src/main/java/com/baixatube/app/ui/theme/Theme.kt).

---

## 1. Paleta de Cores (Dark-First)

O aplicativo utiliza exclusivamente o tema escuro (`darkColorScheme`) com alto contraste para legibilidade e destaque de ações primárias.

| Token | Hex | Papel no `MaterialTheme.colorScheme` | Uso Principal |
| :--- | :--- | :--- | :--- |
| `PrimaryRed` | `#FF2E54` | `primary` (`onPrimary = #FFFFFF`) | Ações principais, botões primários, estados de erro (`FAILED`, `extractError`) |
| `SecondaryAmber` | `#FFB300` | `secondary` (`onSecondary = #000000`) | Estados em andamento (`QUEUED`, `EXTRACTING`, `DOWNLOADING_VIDEO`, `CONVERTING_MP3`) |
| `AccentTeal` | `#00D4AA` | `tertiary` | Conclusão (`COMPLETED`), badges de formato (`MP4 + MP3`, `MP3`, `CORTE`), destaques positivos |
| `BgDark` | `#0D0E14` | `background` (`onBackground = TextPrimary`) | Fundo raiz das telas e `Scaffold` |
| `SurfaceDark` | `#171923` | `surface` (`onSurface = TextPrimary`) | Superfície de cards principais e contêineres de conteúdo |
| `SurfaceVariantDark` | `#222533` | `surfaceVariant` (`onSurfaceVariant = TextSecondary`) | Superfícies elevadas/secundárias, banners contextuais e chips |
| `TextPrimary` | `#F5F6FA` | `onBackground`, `onSurface` | Títulos, rótulos principais e textos de conteúdo |
| `TextSecondary` | `#9EA4B8` | `onSurfaceVariant` | Subtítulos, metadados, textos auxiliares e estado `CANCELLED` |

---

## 2. Geometria, Raios e Espaçamento

A geometria segue cantos arredondados consistentes entre `12.dp` e `14.dp` para os componentes principais:

- **Cards e Campos de Texto (`Card`, `OutlinedTextField`)**: `RoundedCornerShape(14.dp)`
- **Botões (`Button`, `OutlinedButton`) e Banners Compactos / Alertas**: `RoundedCornerShape(12.dp)`
- **Thumbnails de Mídia**: `RoundedCornerShape(10.dp)`
- **Badges de Formato / Status**: `RoundedCornerShape(6.dp)` com fundo translúcido (`alpha = 0.14f`)
- **Indicador de Progresso Linear (`LinearProgressIndicator`)**: altura de `6.dp` com `clip(RoundedCornerShape(3.dp))`
- **Espaçamentos Padrão**:
  - Margem horizontal de tela: `16.dp`
  - Espaçamento vertical entre blocos em `LazyColumn`: `12.dp`
  - Padding interno padrão de cards: `12.dp`
  - Espaçamento entre botões/chips em linha: `6.dp` a `8.dp`

---

## 3. Iconografia

- **Uso exclusivo de Material Icons (`Icons.Default.*`)** via `androidx.compose.material.icons.Icons`.
- **Proibido o uso de emojis** em textos, botões, badges, notificações ou títulos de UI.
- Exemplos canônicos no app:
  - Download: `Icons.Default.Download`
  - Análise / Busca: `Icons.Default.Search`
  - Colar / Clipboard: `Icons.Default.ContentPaste`
  - Limpar campo: `Icons.Default.Clear`
  - Cancelar tarefa: `Icons.Default.Close`
  - Cortar MP3: `Icons.Default.ContentCut`
  - Biblioteca: `Icons.Default.LibraryMusic`

---

## 4. Padrões de Progresso, Estados e Erro

### 4.1 Estados de Tarefa (`DownloadStatus`)
- **`QUEUED` / `EXTRACTING` / `DOWNLOADING_VIDEO` / `CONVERTING_MP3`**:
  - Texto de status em `SecondaryAmber` (`#FFB300`).
  - `LinearProgressIndicator` determinada exibindo o percentual real (`0f..1f`).
  - Botão discreto de cancelamento (`Icons.Default.Close`) alinhado ao cabeçalho do card.
- **`COMPLETED`**:
  - Texto de status `"Concluído"` em `AccentTeal` (`#00D4AA`).
  - Sem barra de progresso; exibe ação rápida `"Cortar este MP3"` quando houver áudio disponível.
- **`CANCELLED`**:
  - Texto de status `"Cancelado"` em `TextSecondary` (`MaterialTheme.colorScheme.onSurfaceVariant`).
  - Sem barra de progresso e sem botão de cancelamento.
- **`FAILED`**:
  - Texto de status `"Falhou: ..."` em `PrimaryRed` (`#FF2E54`).
  - Sem barra de progresso.

### 4.2 Banners de Erro e Colagem Rápida
- **Erro de Extração (`extractError`)**:
  - `Card` com `RoundedCornerShape(12.dp)` e fundo `PrimaryRed.copy(alpha = 0.16f)`, texto em `PrimaryRed`.
- **Banner de Colagem Rápida (`clipboardSuggestion`)**:
  - `Card` compacto com `RoundedCornerShape(12.dp)` e fundo `SurfaceVariantDark` (`MaterialTheme.colorScheme.surfaceVariant`).
  - Ícone `Icons.Default.ContentPaste` em `AccentTeal`, URL truncada em 1 linha (`TextOverflow.Ellipsis`), e ações diretas **"Analisar"** e **"Dispensar"**.
