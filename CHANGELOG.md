# Histórico do BYD Max

## 0.8.1 · código 50

- **Temas globais e acabamento translúcido (`ui/theme/`):** `BydThemePreferences` (`BydThemeMode`: `Automático`, `Dia` `#F2F4F7`, `Noite` `#000000`; `BydGlassLevel`: `Padrão` e `Vidro`) aplicados ao vivo em todas as telas Compose (`Início`, `Barra`, `Configurações`, `Cluster`, `CarPlay`, `Bem-vindo`).
- **Papel de parede global com blur pré-cacheado (`ui/wallpaper/` — 60 fps):** 4 imagens WebP reais em `drawable-nodpi/` (`wp_aurora.webp`, `wp_costa.webp`, `wp_estudio.webp`, `wp_praia.webp`) + `Puro` sólido + importação da galeria (`Escolher foto`), com pré-cache atômico em memória/disco de dois bitmaps borrados (`wallpaper_home_blur.jpg` e `wallpaper_deep_blur.jpg`), *Switch* `Desfoque nas telas internas` e fallback seguro sem tela preta.
- **Nova tela de Configurações em Compose (Master-Detail em 2 colunas — `ui/settings/`):**
  - Barra lateral com *squircles* coloridos (`36 dp`, raio `10 dp`) e categorias exclusivas do app (`Aparência`, `Tela e Interface`, `Cluster` oculto em painéis `5"`/`7"`, `CarPlay`, `Sobre` e `Avançado` separado por *hairline* no rodapé); opção de rotação oculta quando `EXIST_ROTATION = 0`.
  - Aposentado o XML legado de Configurações (`Personalization.java`, `dashboard_settings.xml`, `settings_row.xml`) e removidas as configurações antigas da barra de tarefas; `SettingsPlatformBridge.kt` expõe funções internas com segurança.
  - **4 famílias diferenciadas de botões (`BydControlFamilies.kt` + `UI_SPEC.md` + `AGENTS.md`):** F1 pílula cheia (`44–56 dp`), F2 linha de navegação com ícone `36 dp` e `›`, F3 botão auxiliar local (`13 dp`, `44–48 dp`), F4 destrutivo vermelho suave (sólido só no modal final), além de `Switch` `#00A86B` direto no card, Seletor Segmentado compacto elevado e Cartões Selecionáveis (`2 dp` azul `#2B82F6` + glow + check circular).
- **Redesenho de `CarPlay` e `Cluster` em Configurações:**
  - **`CarPlay`:** card `Conexão` (status + F1 `Abrir CarPlay` + 3 cartões selecionáveis `Nativo` / `Alternativo` / `Outro` + F2 `Mais ajustes do CarPlay`) e card `Tela e posição` (selo tabular, 4 miniaturas proporcionais `10,1"` / `12,8"` / `15,6"` / `Personalizada` com borda tracejada e barra lateral dinâmica, slider `200–400 mm` e seletor `Esquerda | Direita` com prévia ao vivo).
  - **`Cluster`:** card `Painel secundário` (selo `Pronto para iniciar` / `Painel ativo` + F1 verde `Iniciar painel` / F4 vermelho suave `Parar painel`, `Tela Cheia | Meia Tela` e `Iniciar ao ligar`) e card `Mostrador e tema` (selo `Minimal · Automático`, **4 mini-prévias visuais** reutilizando `ThemeMiniaturePreview` — `Minimal`, `Dual`, `CarPlay`, `Híbrido`, com `Clássico` removido dos seletores via `VISIBLE_CLUSTER_SKINS` — tema ao vivo `Automático | Claro | Escuro` e F2 `Ajustes completos do painel`).
- **Preservação permanente da barra de tarefas nativa do DiLink (`UI_SPEC.md` §7.2/§8 + `AGENTS.md`):** corrigido `MainActivity.updateSystemBars()` para nunca ocultar `WindowInsets.Type.navigationBars()` (apenas `statusBars()` quando `Tela cheia` estiver ativa), além de `navigationBarsPadding()` em `HomeShellScreen.kt` e `SettingsScreen.kt` sem padding inferior duplicado.
- **Tela "Bem-vindo ao BYD Max" (`ReleaseNotesCatalog.kt`):** atualizada para `0.8.1` (código `50`) em português claro de motorista.
- **Validação:** `.\android-dev.ps1 -Release` (testes unitários completos, Lint e checagens de branch/diff/`BydPermissionContext`) e prévias Compose verificadas em `10,1"`, `12,8"` e `15,6"` (Dia/Noite e Padrão/Vidro).

## 0.8.0 · código 49

- **Design System Base (`ui/theme/` — `UI_SPEC.md`):** `BydWindowSizeClass` (`Compact` `1024×576 dp`, `Regular` `1280×720 dp`, `Wide` `1536×864 dp`) com suporte a `EXIST_ROTATION`; `GlassCard`, `InnerSurfaceTile` e `GlassCapsule` com profundidade tonal Dia (`#F2F4F7`) / Noite OLED (`#000000`) e borda especular `1 dp`; `Modifier.coloredAmbientGlow(color)` (`drawBehind` + `Brush.radialGradient`, 60 fps); `Modifier.tactilePressScale()` (`1.0f → 0.96f` em `110 ms`, retorno interrompível `160 ms`); e `@BydCentralPreviews` em Dia e Noite OLED para `10,1"`, `12,8"`, `15,6"` e retrato.
- **Novo Shell Visual (`ui/shell/` + `HomeShellBridge.kt`):**
  - **Barra superior limpa (`40 dp`, zero pílulas):** esquerda (motorista): relógio tabular (`tnum`), marcha (`P/R/N/D`), modo (`EV`/`HEV`) e velocidade exibida apenas em `D`; direita: nome do dispositivo conectado via CarPlay/Bluetooth em pílula translúcida azul-claro (oculto quando desconectado), temperatura externa, ícones modernos em `Canvas` (`GPS`, `Wi-Fi` concêntrico 3 níveis em tempo real, `Bluetooth` neutro, `Celular` 4 barras, `Modo avião`) e energia adaptativa (**EV:** ícone de bateria + `%`; **Híbrido:** autonomia combinada `km`/`mi`, bateria verde com raio apenas quando carregando).
  - **Barra inferior em 3 cápsulas `CircleShape` flutuantes e espaçadas (`>= 56 dp`):** *Esquerda:* **Início**, **CarPlay** (aberto no shell novo) e **Apps**; *Centro:* Dual/Single Zone com `−` azul (`#2B82F6`) / `+` vermelho (`#E53935`) + 3 botões circulares (`A/C`, Desembaçador, Recirculação); *Direita:* música atual (toque abre o player ativo) + `Play/Pause` verde vivo no modo escuro + divisor + **Controles**. No **retrato (`720×1280 dp`)**, tudo em **fila única** com botão compacto de **termômetro** abrindo o A/C.
- **Tela de Início (Palco Limpo):** área central responsiva (`10,1"`–`15,6"`) pronta para receber widgets reais (`AppWidgetHost`) na `0.8.3`, sem cards fixos descartáveis.
- **Tela cheia "Bem-vindo ao BYD Max" (`ui/welcome/`):** substitui o antigo pop-up (`ReleaseNotice`), exibida 1× após atualizar `versionCode` e reabrível em **Configurações → Sobre → Novidades e o que testar**. Fonte única `ReleaseNotesCatalog.kt` em português de motorista, 2 cards limpos (*Novidades* e *O que testar*) sem caixas internas e botão primário **Continuar** (`64 dp`, `CircleShape`, glow verde único + sombra externa difusa em 3 camadas).
- **Validação:** testes unitários `com.bydmax.app.ui.*` (`BydDesignSystemTest`, `HomeShellTest`, `WelcomeScreenTest`) e prévias visuais verificadas no Android Compose Preview (`10,1"`, `12,8"`, `15,6"` e retrato).

## 0.7.9 · código 48

- **Unificação `0.7.7 + 0.7.8`:** consolidação da ponte `ICarPlayBridgeV1` (`0.7.7`) com o cluster Tela Cheia Real `.rcc` Clean-Room (`0.7.8`) preservando integralmente todas as travas fail-closed (Canal 8 restrito, `cmdId=2/3/4` bloqueados, Marcha `P`, SHA-256, anti-remoção em timeout `cmdId=1005`, `bydmax_mode.png` sem tocar em `dasharc-*.png`, whitelist `{0, 16, 17, 18, 29, 35}` e rate-limit `1100 ms`).
- **Extensão retrocompatível de `ICarPlayBridgeV1` (`CarPlay4BydMax` + `BYD Max`):** sincronização centralizada de preferências (Tela, Conexão, Áudio, Veículo e Avançado), controle de reconexão segura (`hasPendingReconnectChanges` / `reconnectSession`, sem derrubar sessão ativa ao alterar largura física/resolução/FPS/HEVC/baixa latência), stream de `Surface` (`setClusterSurface` / `clearClusterSurface`) com `safeArea` dinâmica (`safeLeftPx`/`safeTopPx`/`safeRightPx`/`safeBottomPx`) para o `backgroundLayer` do cluster e atalho profundo protegido por permissão `signature` (`com.bydmax.permission.CARPLAY_BRIDGE`) para abrir as Configurações do CarPlay direto no `BYD Max`.
- **Experiência completa do cluster em tela cheia (`ClusterExperienceStateMachine` + `ClusterFullscreenModes` + `DualClusterDial`):**
  - 5 temas unificados em **Temas** (`Minimalista`, `Clássico Digital`, `Dual`, `Híbrido` e `CarPlay`) com **ordem única na barra superior** (Esquerda: seta esq. + Eco/Sport + EV/HEV; Centro: marcha + velocidade quando promovida; Direita: porta aberta + hora + temp. externa + seta dir.) e todos os ícones essenciais preservados.
  - **Computador de Bordo interativo pelos botões do volante** nos temas **Híbrido** (7 cartões) e **Dual** (8 cartões, incluindo **Mapa CarPlay**): Principal/Energia, Consumo Gasolina (viagem + 50 km), Consumo Elétrico (viagem + 50 km), Consumo Combinado (viagem + 50 km), Mídia (capa, música, álbum, artista), Gráfico 50 km (Energia ou Gasolina) e Informações personalizáveis (até 4 métricas), promovendo automaticamente velocidade, porcentagens e autonomia para a barra superior no Híbrido.
  - **Novo tema `Dual`:** velocímetro circular `0–200 km/h` à esquerda, consumo circular à direita (`< 0 kW` verde, `0–30 kW` amarelo, `> 30 kW` vermelho) e **Modo Compacto** com dois círculos compactos na base e cards sem bordas / Mapa CarPlay em tela cheia com Safe Area lateral (`18%`).
  - **Personalização por tema (ícone de lápis):** escolha de cartões ativos (mínimo 1), *Ocultar Barra Inferior* no Minimalista (movendo bateria/gasolina/autonomia para a barra superior), *Modo Compacto* no Dual, gráfico 50 km, métricas de Informações e controle pelo volante.
  - **Turn-by-Turn e Safe Area real CarPlay:** balão de manobra (`Vire à direita`, distância, próxima via e rua atual `Em: ...`) e margens seguras dinâmicas no `CarPlay4BydMax`.
- **Seção independente Apple CarPlay, `SecondaryDisplayScreen` e `CarPlay4BydMax` (`UI_SPEC.md`):**
  - **BYD Max:** seção própria `Configurações → Apple CarPlay` em 2 telas (seletor `CarPlay Nativo` / `CarPlay Alternativo` / `Outro`, barra personalizada `200..400 mm` passo `5 mm`, banner amarelo persistente `"Fechar conexão e reconectar"`), **Aparência do mostrador** (`Automático/Escuro/Claro`) promovida para a tela principal do cluster e **Avançado** enxuto com *Desativar Mostrador Personalizado* e controles `.rcc` + rollback OEM mantidos recolhidos por padrão.
  - **CarPlay4BydMax:** identidade visual alinhada ao OLED/verde do `BYD Max`, assistente de **Configuração Inicial em 3 etapas** (Modo de conexão → Dispositivo/Parear novo → Preferências + auto-iniciar com seletor de iPhone + atalho BYD Max) e telas de **Configuração** e **Guia** em 2 colunas sem scroll na tela `12,8"`.
- **Ajustes após validação ao vivo no BYD Song Pro (`DiLink 3.0`):**
  - Velocímetro exibe `0 km/h` quando o veículo está parado (em vez de `--`) em todos os temas (`Minimalista`, `Clássico Digital`, `Dual`, `Híbrido` e `CarPlay`).
  - Safe Area superior do tema **Dual** ampliada (`topPercent = 46%` normal / `42%` compacto) para afastar o balão Turn-by-Turn da seta do carro, indicador inferior de páginas compactado ao centro e setas de direção adicionadas nos ícones `SLIGHT_RIGHT`, `SLIGHT_LEFT` e `ROUNDABOUT`.
  - Removida duplicação da opção *"Conectar ao abrir"* no `BYD Max` (mantida no `CarPlay4BydMax`; `"Conectar ao ligar o veículo"` permanece no `BYD Max`).
  - Modal de personalização de tema (lápis) migrado de `AlertDialog` para `Dialog` dedicado com cabeçalho/rodapé fixos e rolagem vertical fluida até o final.
  - Stream secundário (`111`) do CarPlay no cluster ajustado para escala nativa `100%` (`1:1`) no `CarPlay4BydMax` para eliminar borrado de upscaling.
- **Validação:** cobertura unitária completa em `BYD Max` (`Version079ClusterAndCarPlayTest`, `MinimalClusterAndScreenTest`, `ClusterCleanRoomRccTest`, `Version073ClusterTest`, `Version074ClusterEngineTest`, `Version076CarPlayBridgeTest`, `Version077CarPlayProviderTest`) e `CarPlay4BydMax` (`CarPlayBridgeContractTest`), Lint limpo e APKs assinados com a mesma chave (`2eeebb72…`) validados no BYD Song Pro DM-i (`DiLink 3.0`, stream `111` + Turn-by-Turn ao vivo).

## 0.7.8 · código 47

- **Cluster Tela Cheia Real (`.rcc` próprio + Rollback — `217d6a3`):** pacotes `BYDMax07.rcc` e `OEMRestore01.rcc` embutidos em `assets/cluster_rcc/`, provisionamento automático sem sobrescrever arquivos do usuário, seletor dinâmico de `.rcc`, trava de marcha `P`, backup SHA-256, política anti-remoção em timeout e rollback OEM determinístico.
- **Redesenho da `SecondaryDisplayScreen` (`UI_SPEC.md`):** tela simplificada com 3 blocos principais (**Iniciar/Parar Cluster**, controle segmentado **Tela Cheia / Meia Tela** e **Temas** com cartão quadrado do tema ativo em 1º lugar com borda e check verde `#00A86B`), zero jargão técnico na área principal e todos os controles técnicos (`.rcc`, Restaurar Painel Original, Grade de Calibração, Safe Area e diagnóstico) recolhidos em **Avançado**.
- **Mostrador Minimalista definitivo (tema único):** substituição do layout diagnóstico simples e remoção dos temas legados (`Sport Dual-Dial`, `Telemetria Clean` e `Modo Kart`). Fundo `#000000` (OLED) / `#FFFFFF` (Claro) seguindo `DARK`/`LIGHT`/`AUTO`, barra superior compacta (porta aberta em vermelho, hora `HH:mm`, marcha `P/R/N/D`, balão **Eco** verde com folha / **Sport** vermelho com bandeira, modo de energia `EV` verde / `EV` azul = Só EV / `HEV` amarelo, temp. externa e setas), velocidade tabular com `km/h` ao lado, barra horizontal de consumo/regeneração com marcador de zero e card vítreo inferior adaptativo (híbrido com autonomia a gasolina e galão amarelo/`< 20%` vermelho vs. 100% elétrico ocultando o bloco de combustível).
- **Compose Preview & Design System:** adição de `UI_SPEC.md` (`28d8858`), `DashboardTheme` preview-safe (`LocalInspectionMode` + `BydUiSpecColors`) e anotações `@BydCentralPreviews` (`1024×576`, `1280×720` Dark/Light, `1536×864`, `720×1280`) e `@BydClusterPreviews` (`640×240`, `960×360`).
- **Validação:** cobertura unitária adicionada em `MinimalClusterAndScreenTest` e `DashboardThemePreviewTest`, suite completa `:app:testDebugUnitTest`, `:app:lintDebug` e APK debug assinado verificados. Validação física pendente no Song Pro DM-i para o novo Mostrador Minimalista.

## 0.7.7 · código 46

- **Contrato IPC `ICarPlayBridgeV1` (`signature`):** espelho AIDL (`ICarPlayBridgeV1.aidl` e `ICarPlayBridgeCallbackV1.aidl`) em `app/src/main/aidl/com/bydmax/carplay/ipc/`, permissão `com.bydmax.permission.CARPLAY_BRIDGE` e `<queries>` para `com.bydmax.carplay`, `com.shihab.diplay`, `com.byd.carplay.ui` e action `com.bydmax.carplay.action.BIND_BRIDGE_V1` no `AndroidManifest.xml`, com `aidl = true` em `app/build.gradle`.
- **Arquitetura multi-provedor (`com.bydmax.app.carplay`):** novos `CarPlayProvider.kt` (`NATIVE`, `UPDATED`, `OTHER`), `CarPlayCompanionClient.kt` (bind com `DeathRecipient`, `StateFlow` de sessão/`Now Playing`/`TURN`/`HealthWarning`, `getConfig`/`applyConfig`, `setClusterTarget`/`releaseClusterTarget` pronto para a `0.7.8`/`0.7.9`) e `CarPlayProviderManager.kt`, além de gancho opcional `prepareHandoverToStock()` em `StockCarPlayManager.kt` (mantendo `CarPlayBluetoothInhibitor.kt` intacto e zero código GPL-3.0 no `Byd-Max`).
- **UI Compose (`CarPlayBridgeScreen.kt`):** reuso de `DashboardTheme` (alvos `>= 56 dp`, sem seção `Avançado` recolhida) com os 3 blocos (`Provedor do CarPlay`, `Status & Ação Principal` e `Configurações Avançadas do CarPlay`), os 3 pop-ups obrigatórios (`Ocultar Nativo`, explicativo com ciência e `Restaurar CarPlay Original`) e botão `Restaurar CarPlay Original` sempre visível (desabilitado no nativo intacto).
- **Testes unitários:** `Version076CarPlayBridgeTest` mantido verde e adicionado `Version077CarPlayProviderTest`.
- **Validação no Song Pro (`DiLink3.0`, `172.20.10.8:5555`):** APKs `com.bydmax.app` (`0.7.7`, code `46`) e `com.bydmax.carplay` (`0.1.0-dev`) instalados; permissão `com.bydmax.permission.CARPLAY_BRIDGE` (`prot=signature`) confirmada `granted=true` em ambos e fluxo multi-provedor/pop-ups/restauração validado pelo usuário. *Observação:* teste de sessão CarPlay ao vivo com iPhone (`connect`, `Now Playing`, `TURN`) depende de credenciais/hardware MFi configurados no app separado `CarPlay4BydMax`.

## 0.7.6 · código 45

- **Base unificada (`0.7.4` + `0.7.5`):** merge de `483d893` (`v0.7.4`) e `78c6833` (`0.7.5`) em `256db0c`.
- **Ponte CarPlay opcional (`DiPlay`) e restauração segura (`7f14996`):** novo pacote `com.bydmax.app.carplay` com `DiPlayBridgeManager`, `StockCarPlayManager`, `CarPlayBluetoothInhibitor`, `CarPlayBridgeActivity` e `CarPlayBridgeScreen` (registrada no `AndroidManifest.xml`), integrado a `SecondaryDisplayActivity`, `ClusterControlScreen`, `ClusterEngineModels`, `ClusterEngineRuntime` e `ClusterProjectionOrchestrator`.
- **Testes unitários:** cobertura adicionada em `Version076CarPlayBridgeTest`.

## 0.7.5 · código 44

- **Suíte ADB local (`9e2d36a`):** checklist verde/vermelho (`AdbBootstrapState`, `AdbBootstrapScreen`, `AdbBootstrapRepository`), `AdbdReviveManager`, `Byd100fRecovery`, `BydDevToolsLauncher`, `AdbPortDiscovery`, `AdbSession`, `AdbSetupBootstrapper`, `AdbRecoveryProvider` (UID 2000) e `AdbInternalRecoveryReceiver`, com testes em `Version075AdbSuiteTest`. (Sem tag `v0.7.5` no Git; integrada à `main` via merge `256db0c`.)
- **Guia ADB (`78c6833`):** detalhamento das opções *"Wireless adb debug switch"* e *"Debug mode when USB is connected"* em `AdbBootstrapActivity`, `AdbBootstrapRepository`, `AdbBootstrapScreen` e `AdbBootstrapState`.

## 0.7.4 · código 43

- **Unificação do motor do cluster (`3afcc9e`):** novo pacote de produção `com.bydmax.app.cluster.engine` (`ClusterAutoServiceBinder`, `ClusterControlScreen`, `ClusterDisplayTracker`, `ClusterEngineModels`, `ClusterEngineRuntime`, `ClusterPresentationHost`, `ClusterProjectionOrchestrator`, `ClusterSystemReceiver`, `ClusterTransportStrategy`, `ClusterWatchdogService`, `SecondaryClusterActivity`) e `BydMaxApplication`, com remoção do laboratório temporário (`com.bydmax.app.cluster.lab.*`), `SecondaryDisplayScreen`, `ClusterPresentationManager` e `ClusterTelemetryBridge`.
- **Transporte, temas e estabilidade (`d1eeb40`, `08eafd4`, `18d674c`):** restauração da UI de temas e seleção do `QtFissionTransport` para split-screen; cache de detecção de transporte, correção de deadlock na barreira de display e exibição do erro real de inicialização; alinhamento da sequência de wake com a `0.7.3` e fallback `35 → 16`.
- **Fechamento da `v0.7.4` (`483d893`):**
  - Gatilho atômico `bydmax_mode.png` (`ClusterOverlayTrigger`) e ciclo de vida no `ClusterProjectionOrchestrator`, além de `SimpleClusterProjection`.
  - Protocolo e instalador clean-room `cmdId=5` (`ClusterRccProtocol`, `ClusterRccInstaller`) com trava de marcha `P`, backup SHA-256 e rollback OEM.
  - Decodificação real de callbacks `IContainerCallback` via Binder `onTransact` (`1001/4` e `1005`) e aceitação de resposta `cmd=1005` estado `4` (adiado) com erro `0`.
  - Correção de envio duplicado de `18 → 0` em `restoreOriginalEmergencyAsync` e movimentação de `setType(TYPE_APPLICATION_OVERLAY)` para antes de `show()`.
  - Testes unitários em `ClusterCleanRoomRccTest` e `Version074ClusterEngineTest` (registro no commit: `testDebugUnitTest` e `assembleDebug` verdes).
- **Histórico anterior da branch (`fbcf6bc`..`5619144`):** Fases 1 e 2 do Laboratório do Cluster (depois removido em `3afcc9e`), incluindo rate-limit `1100 ms`, logcat seguro, fallback `auto_container`, header `16B` no watcher, `autoservice` Binder direto, `CMDID_5` controlado, fluxo em 2 etapas, aba 5, leitura real de marcha `P` via `BYDAutoGearboxDevice` e fallbacks numéricos no daemon.

## 0.7.3-fix.8 · código 42

- **Fechamento limpo da 0.7.3 (remoção de código morto e experimental):** removidos `ClusterSkinsControlPanel.kt`, `ClusterDaemonPanel.kt`, `ClusterHostActivity.kt` (e declaração no `AndroidManifest.xml`), `Perfil 8.8" (29)` e o modo experimental `Tela cheia real (ocultar barras BYD)` com zeramento automático da Safe Area; `ClusterPresentation` permanece como único caminho de renderização no display secundário.
- **Montagem, fechamento idempotente e whitelist estrita:** montagem exclusiva `16 → 1100 ms → 35` (ou `16`/`17` direto quando o display `fission_*` já existe); corrigida a duplicação de `cmd=18` em `STEP_80_CLOSE_SEQUENCE` com trava idempotente no fechamento, na desmontagem e no watchdog anti-tela-preta (`18 → 1100 ms → 0` exatamente uma vez); whitelist `sendInfo(1000, cmd, "")` blindada exclusivamente para `{0, 16, 17, 18, 35}` no controlador e no transporte.
- **IntercomSdk inativa para 0.7.4:** `IntercomFlatBufferCodec` alinhado às constantes reais da IntercomSdk v20250425 (`CMD_QUERY=1` / `SUBID_QUERY_*` `0..4`, `CMD_SET_*=2..5`, `CMD_*_RESPOND=1001..1005`), removendo helpers incorretos de `cmdId=1001`; encanamento genérico `sendInfo2` preservado sem ser chamado na montagem ou fechamento da 0.7.3.
- **Safe Area no Card 3 (`SecondaryDisplayScreen`):** padrão restaurado para `60/70/0/0 dp` com dois atalhos rápidos claros (**Padrão Song Pro (60/70/0/0)** e **Margem zero (0/0/0/0)**).

## 0.7.3-fix.7 · código 42

- **Modo Tela Cheia Real (ocultar barras nativas BYD via Intercom canal 8):**
  - Novo codec FlatBuffer puro Kotlin `IntercomFlatBufferCodec` compatível byte a byte com o schema oficial `com.byd.fbs.cluster.skin.PadToClusterReq` (13 slots, `cmdId` offset 4, `subId` offset 6) extraído da ROM do Song Pro DM-i 2025.
  - Suporte a `AutoContainer.sendInfo2(int, byte[])` via reflexão no daemon `uid 2000` (`app_process64`) com registro prévio de `IContainerCallback` e log completo de canal, `cmdId`, `subId`, hex do payload e `rc` no `ClusterDiagnosticLog`.
  - Detecção automática de Dual-OS (`ro.build.system.fission_single_os != "1"`): em Dual-OS com o toggle **"Tela cheia real (ocultar barras BYD)"** ativo, envia `sendInfo2(8, cmdId=1001, subId=4)` → `~450 ms` → `16 → 1100 ms → 35` e aplica Safe Area `0/0/0/0`; em Single-OS ou falha (`rc != 0`), faz fallback transparente para `16 → 35` + Safe Area `60/70/0/0`. No fechamento e watchdog, restaura canal `8` (`cmdId=1001, subId=0`) + `18 → 1100 ms → 0`.
  - Whitelist `sendInfo` mantida em `{0, 16, 17, 18, 35}` com bloqueio permanente de `1` e `30`.

## 0.7.3-fix.6 · código 42

- **Reescrita limpa da camada de ativação (`AutoContainerController` + `ClusterMountStateMachine`):**
  - Whitelist estrita atualizada para `{16, 17, 18, 0, 35, 29}` com bloqueio permanente de `1` (disconnect Qt) e `30` (layout 12.3" que trava o painel 8.8").
  - Sequência validada fisicamente no Song Pro DM-i 2025: display ausente envia `16 → 1100 ms → 35` (criando `fission_*` sem travar; com `Perfil 8.8" (29)` envia `29 → 1100 ms → 16 → 1100 ms → 35`); display já existente envia apenas `16`; Modo `17` garante `16 → 35` se ausente e envia `17` após `1000 ms`; fechamento e fallback restauram com `18 → 1100 ms → 0`.
  - Removidos os presets `ClusterWakeSequence` das preferências, da state machine e do Card 1 de `SecondaryDisplayScreen.kt`, mantendo detecção dinâmica de qualquer display virtual com prefixo `fission_` (`fission_bg_xdjaVirtualSurface`, `fission_magicsentry`, etc.) ou `FLAG_PRESENTATION`.

## 0.7.3-fix.5 · código 42

- **Seletor de sequência de abertura (`ClusterWakeSequence`):** presets validados pela whitelist `{16, 17, 18, 0, 29}` (`16 → 16 → 16`, `18 → 0 → 16`, `29 → 16 → 16`, `18 → 16 → 16`) persistidos em `ClusterPreferencesRepository`, expostos de forma compacta no Card 1 (`1. Status & Ações`) de `SecondaryDisplayScreen.kt` e registrados integralmente no log de `STEP_03_WAKE_SEQUENCE`.
- **Log completo de `sendInfo` e diagnóstico de `getProjectionDisplayInfo`:** `AutoContainerTransport.kt` passa a logar o 3º argumento `data` em `sendInfo(type, cmd, data)` e tenta invocar `getProjectionDisplayInfo(ProjectionDisplayInfoParcel)` via reflexão no daemon (`app_process64`) antes de `STEP_03_WAKE_SEQUENCE`, gravando `rc` e campos não nulos no `ClusterDiagnosticLog`.

## 0.7.3-fix.4 · código 42

- **Diagnóstico `IAutoContainer` & Callback Binder (`app_process64`):** checagem prévia de disponibilidade via `ServiceManager`, dump de assinaturas de `android.os.IAutoContainer` por reflexão, registro de callback Binder (`checkCallbackPermission`) e registro de retornos brutos (`0`, `-4`, etc.) no `ClusterDiagnosticLog`.
- **Máquina de Estados Anti-Tela-Preta (`ClusterMountStateMachine` / `ClusterMountStep`):** ordem explícita `STEP_01_CHECK_CAPABILITY` → `STEP_02_REGISTER_CALLBACK` → `STEP_03_WAKE_SEQUENCE` (`3× ~1080 ms`) → `STEP_04_WAIT_VIRTUAL_DISPLAY` (`250 ms` / timeout `6000 ms`) → `STEP_05_SETTLE_DISPLAY` (`250 ms`) → `STEP_06_LAUNCH_HOST_ACTIVITY` (`0x18008000`) → `STEP_07_VERIFY_FULLSCREEN` (`3000 ms`, `SHORT_EDGES`, imersivo) → `CLUSTER_ACTIVE`, com mutex anti-concorrência, `STEP_80_CLOSE_SEQUENCE` (`2× 1080 ms`), `STEP_90_FALLBACK_RESTORE` (`18 → 0` somente se houve envio prévio ou queda do display virtual) e `STEP_99_ABORTED_ERROR`.
- **Nova Categoria / Tela "Display Secundário":** controles de cluster removidos de `AdbBootstrapScreen.kt` e migrados para `SecondaryDisplayActivity` / `SecondaryDisplayScreen` (Kotlin + Compose, `ui/theme/`), acessível como categoria própria no menu principal em 4 cards limpos (Status & Ações, Aparência & Skins, Projeção & Calibração, e Log ao Vivo `ClusterDiagnosticLog` com Copiar e Limpar).

## 0.7.3-fix.3 · código 42

- **Segurança AutoContainer e Restauração sempre disponível:** removido o perfil `30 → 16 → 35` e o passo `35` (causavam travamento no DiLink 3.0), mantido bloqueio absoluto do comando `1`, adicionado botão sempre clicável **"Restaurar painel BYD (18 → 0)"** (`18 → ~1,09 s → 0` via uid 2000 mesmo sem sessão ativa) e perfil experimental opt-in **"Perfil 8.8\" (29)"** (`29 → ~1,08 s → 16` / `29 → 16 → 17`).
- **Display dinâmico e layout responsivo (`640×240 dp` / `640×360 dp`):** detecção dinâmica de `fission_bg_xdjaVirtualSurface` (`DisplayManager.displays` com fallback `FLAG_PRESENTATION`, sem assumir `displayId = 2`), leitura real de resolução/DPI refletida na `CalibrationGridOverlay`, adaptação responsiva de `ClusterSkinHost` e das 4 skins para `1280×480` e `1280×720`, Safe Area padrão calibrada (`top = 60 dp`, `bottom = 70 dp`, `left/right = 0 dp`) com preset rápido `Fullscreen (0 dp)` e toggle visível **"Ocultar barras duplicadas (BYD Max)"**.
- **Modo experimental opt-in "Activity no display do cluster":** `ClusterHostActivity` dedicada (`singleTask`, `#000000`, `FLAG_KEEP_SCREEN_ON`) lançada via `am start --display <id> -f 0x18008000` sob uid 2000 reutilizando `ClusterSkinHost` + `StateFlow` e restaurando `18 → 0` ao fechar.
- **Modo Kart & TPMS:** ticker reativo em Compose (`40 ms`) mantendo o cronômetro do Modo Kart ao vivo em execução; `ClusterTelemetryBridge` mantendo assinatura ativa do `VehicleFeed` enquanto o cluster/controle estão abertos e suporte TPMS a kPa, PSI e bar.

## 0.7.3 · código 42

- **Skins do Cluster Secundário (`displayId = 2`, 640×360 dp) em Kotlin + Jetpack Compose:**
  - Novo estado persistente em `SharedPreferences` (`ClusterAppearanceConfig` / `ClusterPreferencesRepository`) exposto via `StateFlow` com hot-swap ao vivo (sem reiniciar `app_process64`, sem enviar `18 + 0` e sem piscar a superfície do display secundário).
  - Host extensível `ClusterSkinHost` com suporte a `safeAreaInsetsDp`, adaptação responsiva entre Modo `16` (tela cheia) e Modo `17` (meia tela), slot opcional `backgroundLayer` para futuros CarPlay (`0.7.6`) e Mapa (`0.8.1`), algarismos tabulares (`tnum`), animações curtas (`100 ms`) e faixa discreta de alerta condicional no Modo `16`.
  - Quatro skins completas: **Minimalista**, **Sport Dual-Dial** (dois arcos Canvas com ticks e RPM ICE oculto em BEV), **Telemetria Clean** (3 blocos lado a lado no Modo `16` e 3 blocos empilhados verticalmente no Modo `17` com grade de Sistema sem caixas) e **Modo Kart** (Shift-Lights 16/12 LEDs, Radar Força G com fallback para Picos de Potência/Regen, cronômetro de volta, `0–100 km/h` com parcial `0–60` e rearme automático em `0 km/h`).
  - Componentes compartilhados: faixa inferior fixa de energia sem caixas (ícones vetoriais limpos, ocultação do combustível e centralização da bateria em BEV) e Tela Central intercambiável (`ClusterCenterWidget`) com 5 páginas (`Autonomias`, `Consumo Médio`, `Instantâneo`, `Trip A / B` e `TPMS` omitido automaticamente quando ausente).
  - **Grade de Calibração (`CalibrationGridOverlay`)** ao vivo (`Desligada`, `Sobre a Skin`, `Fundo Preto`) com malha `20/40 dp`, quadrantes `A1..H4`, moldura vermelha `2 dp` com diagonais, retângulo verde tracejado de Safe Area, mira central `(320, 180)` e carimbo técnico.
  - **Painel de Controle no App Principal** (`ClusterSkinsControlPanel` integrado ao fluxo de Cluster/ADB) com prévia 16:9 ao vivo, seletor de skins/tema/cores, controles da Tela Central, Trip A/B, Kart, sliders de Safe Area, Sonda opt-in de botões do volante e cópia do resumo de calibração.
  - Ponte reativa `ClusterTelemetryBridge` consumindo o `VehicleFeed` existente (zero polling duplicado) e `ClusterPresentationManager` preservando integralmente o protocolo `AutoContainer` (`16 / 17 / 18 + 0`, watchdog `1 s / 3 s`, comando `1` proibido) e SQLite v6.

## 0.7.2-fix.4 · código 41

- Volume verificado por fonte na DiLink, com desativação do mudo e ADB local restrito aos streams 3, 11 e 13. Rádio, Bluetooth e USB usam as telas específicas do MediaCenter quando disponíveis.

## 0.7.2-fix.3 · código 41

- Ativar verifica condições E/OU e registra as falhas. A localização manual aceita GPS válido de até 60 segundos. Os avisos de efeitos usam Toast e a confirmação interativa aceita sobreposição em segundo plano.
- Monitor local em primeiro plano mantém GPS e telemetria quando o app está pausado. O Valet conta e permite apenas automações habilitadas e autorizadas. A coluna `allow_in_valet` é aditiva e inicia em zero inclusive em bancos v6 existentes.
- Alterar fonte tenta sessão e receptor de mídia antes de abrir o player e voltar ao BYD Max.

## 0.7.2-fix.2 · código 41

- Contraste dos botões, avisos visuais de efeitos, validação de condições repetidas e localização com raio de 10 a 100 m.
- Grupos de vidros e portas, porta-malas com alternância, luzes internas e leitura alternativa dos faróis.
- Mídia com alteração de fonte, abertura de apps, Play/Pause e confirmação do volume via HAL, Android ou ADB local. Conversão de ações anteriores na leitura.

## 0.7.2-fix.1 · código 41

- Luz interna via `setting.turnOffInsideLight(int)` com 1 ou 2 e fallback para a assinatura sem argumentos. A abertura de apps, rádio e Bluetooth usa o gate local. Rádio e Bluetooth enviam Play também no modo direto.
- Captura GPS com idade e precisão, validade de 60 s e atualização ativa se necessário.
- Novas automações habilitadas com Dry-run desligado. O mestre continua desligado por padrão e as regras salvas mantêm suas opções.

## 0.7.2 · código 41

- Automação v2 em Kotlin e Compose com lista, editor, categorias por capacidade, GPS local, testes manuais e histórico. O motor combina um gatilho com condições E/OU, confirmação opcional de 15 s e fila única com pausa fixa de 2 s. Cada efeito passa novamente pelo SafetyGate.
- SQLite v6 acrescenta `trigger_json`, `conditions_json`, `condition_logic`, `actions_json` e `ask_before_run`. A leitura aceita o formato anterior. Novas gravações validam nomes na transação sem apagar duplicatas antigas.
- Notificações locais por efeito, controle de mídia e apps, ADB restrito ao loopback. Comandos opcionais exigem suporte do firmware. Sem validação física no veículo nesta entrega.
- Cluster com heartbeat de 1 s, watchdog de 3 s e restauração 18 + 0 por IPC ao encerrar normalmente. Lista de comandos permitidos preservada.

## 0.7.1 · código 40

- **Modo Valet (Java/XML):**
  - Alerta visual de excesso de velocidade em tela cheia na `ValetUi.ActiveScreen` enquanto `speed > limite configurado`, desaparecendo automaticamente quando `speed <= limite` (sem alerta sonoro por enquanto), preservando contagem de violações e velocidade máxima no resumo de saída por PIN.
  - Pré-requisito de localização antes de ativar o Modo Valet via `ACCESS_FINE_LOCATION` e `android.location.LocationManager` (zero GMS), bloqueando ativação e orientando o usuário (solicitação de permissão em runtime ou atalho para `Settings.ACTION_LOCATION_SOURCE_SETTINGS`).
  - Âncora e monitoramento contínuo da Safe Zone: gravação da âncora somente com fix válido (`hasAccuracy() && accuracy <= 50 m` e `lastKnownLocation <= 60 s`; caso contrário aguarda o primeiro fix válido `<= 50 m`), atualizações contínuas via `LocationManager.requestLocationUpdates` descartando leituras sem acurácia ou `> 50 m`, e `removeUpdates()` garantido ao desativar ou encerrar o ciclo de vida.
- **Daemon Privilegiado (`app_process64`) & Controlador `AutoContainer` (Kotlin + Jetpack Compose):**
  - Novo módulo isolado `com.bydmax.app.cluster` com entrypoint `ClusterDaemonMain` independente de `Application`/`Resources`/`Compose`, iniciado sob UID `shell` (2000) via ADB local (`127.0.0.1:5555`) com resolução dinâmica do APK e limpeza prévia de processos zumbis (`bydmax_cluster_daemon`).
  - IPC local em `127.0.0.1` (NDJSON sobre `ServerSocket` loopback) autenticado por token efêmero de sessão gerado via `SecureRandom` a cada subida.
  - Controlador idempotente `AutoContainerController` (Binder transação `#2` com `VMRuntime.setHiddenApiExemptions` e fallback automático para `service call AutoContainer 2 i32 1000 i32 <cmd> s16 ""`), whitelist estrita `{16, 17, 18, 0, 35}` bloqueando explicitamente `cmd=1`, contorno do quirk `18 -> 16 -> ~1 s -> 17`, restauração `18 + 0`, passo opcional `35` no modo `16` e inspeção do display secundário (`displayId`, nome, resolução, DPI) com degradação graciosa.
  - Watchdog de segurança (~2 s heartbeat do app / ~6 s timeout no daemon + `Runtime.addShutdownHook`) restaurando automaticamente `18 + 0` (Original BYD) e encerrando o processo.
  - Painel Kotlin + Jetpack Compose (`ClusterDaemonPanel`) reutilizando `ui/theme/` e integrado ao fluxo de ADB Bootstrap (`AdbBootstrapScreen`) sem inflar `MainActivity.java`, subordinado ao `SafetyGate.clusterMode` (modos 16 e 17 bloqueados com `speed > 0`; modo 18 NUNCA bloqueado).
  - SQLite v5 preservado sem migração e documentação técnica criada em `docs/CLUSTER_DAEMON.md`.

## 0.6.7 · código 38

- Expansão enxuta do Modo Valet: controle deslizante de raio da Safe Zone (1–10 km) com alertas visuais claros para raio muito pequeno (≤ 2 km: risco de oscilação de GPS) e muito grande (≥ 8 km: área ampla), além de ajuste de limite de velocidade máxima permitida (40–80 km/h, com 60 km/h marcado como padrão/recomendado).
- Migração aditiva SQLite v4 → v5 preservando 100% dos dados existentes e adicionando `safe_radius_km`, `speed_limit_kmh`, `speed_exceed_count` e `max_speed_excess_kmh` em `valet_sessions`, registrando picos e excedentes de velocidade na sessão ativa e no resumo final.
- Tela ativa minimalista dedicada para o Modo Valet respeitando o tema escolhido pelo usuário (preto ou branco), exibindo apenas título centralizado ("Modo Valet"), raio e velocidade máxima configurados, aviso sobre uso ideal como launcher principal e botão grande inferior para saída com validação de PIN (SHA-256 + salt) e resumo da sessão.

## 0.6.6 · código 37

- Pipeline HAL e polling otimizados com base nos logs reais do Song Pro: listener único (`onDataEventChanged`) por padrão com escuta dual atrás de flag de auditoria; assinatura seletiva `registerListener(listener, int[])` excluindo `setting.push.-1728052840` fora da Engenharia; coalescing/deadband pré-fila (`HotPushFilter`) em `bodywork.push.300941320` (Δ ≥ 1,0° / 10 Hz), `bodywork.push.300941336` (Δ ≥ 4 / 10 Hz) e `charging.push.1145045016` (Δ ≥ 1,0 A / 10 Hz, preservando fidelidade no cálculo de potência).
- Auto-suspensão na sessão após 3 falhas consecutivas com `65535`, `-10011` ou `-10013`; remoção do polling de `speed.getFuelAccelerateDeepness()`; rebaixamento para ≤ 0,5 Hz de `audio.getVolume()`, `doorlock.getDoorLockStatus(1..4)`, `bodywork.getWindowOpenPercent(1..4)` e `ac.getAcWindMode()`; `gearbox.getCurrentGear()` restrito a fallback de `gearbox.getGearboxAutoModeType()`.
- Normalização de `8191` (`0x1FFF`) em `engine.getEngineSpeed()` para `0 RPM` (modo EV) sem falha/indisponibilidade; promoções no catálogo (`speed`, `engine`, `energy`, `sensor.getSlope()`, `statistic.getRemainingBatteryPower()`, `charging.push.{1145045000,1145045016,1186988040}` e 4 pushes TPMS em `kPa`); `setting.push.877658160` e `energy.push.874512424` mantidos restritos à Engenharia.
- Nova camada `DmiPowertrainMapper` (potência HV suavizada em ~1 s, detecção de acoplamento em `ENERGY_STATE ∈ {8, 12}` com validação cruzada e debounce de 750 ms nos 7 modos DM-i) integrada na UI com card de Fluxo DM-i, bateria precisa (`XX,X%`) e card TPMS reativo nas 4 rodas com alternância `kPa`/`PSI`.
- Correções de Engenharia: marcação `eventDriven = true` evitando falso `DESATUALIZADO`, `flush()`/`sync()` antes da compactação eliminando `sinais.csv`/`falhas.csv` com `0 bytes`, e `resumo-ia.txt` com limite por seção preservando fins de linha e JSON de `callbacks` 100% válido.

## 0.6.5 · código 36

- Fechamento de controles físicos da 0.6.4: regeneração (`setEnergyFeedback`) ajustada para faixa `2–3` com botões **Padrão** (2) e **Alta** (3) em Controles e prévia legível; e-Pedal oculto em Controles quando indisponível ou sem alteração após retorno `0` (mantido na Sonda multi-veículo); feedback de rotação informando destino solicitado com transição `(~3 s)`; `Parar (3)` dos vidros consolidado como validado em `ReleaseNotice` e docs.
- Migração aditiva SQLite v3 → v4 preservando integralmente os dados v3 e criando `safe_zones`, `automation_rules`, `automation_log` e `valet_sessions`.
- Motor de automação local 100% offline (`LocalAutomationEngine` + UI) subordinado ao `SafetyGate` (Real, P, 0 km/h, leitura ≤ 1 s), com gatilhos de P, início de sessão em P e entrada/saída de `safe_zones` (com histerese), ações de vidros, rotação, regeneração, meta SOC e brilho via ADB local, toggle mestre desligado por padrão, `dry_run = 1`, cooldown ≥ 60 s e log auditável.
- Modo Valet (`ValetManager` + UI) com PIN local (4–6 dígitos em SHA-256 + salt), banner **Modo Valet ativo**, bloqueio por PIN em Engenharia/Sonda, Configurações/ADB local, Automações e Controles de Carroceria/Energia, e resumo de sessão ao desativar.

## 0.6.4-fix.3 · código 35

- Corrigido crash (`ClassCastException`) ao girar a tela adicionando `android:saveEnabled="false"` em `@+id/driver_rail` nos layouts retrato (`HorizontalScrollView`) e paisagem (`ScrollView`).
- Botão **Parar** dos vidros em Controles alterado para `3` para validação física em movimento no Song Pro 2025 (após `0` retornar `bruto=0` sem interromper o curso); envio bruto `0–4` mantido na Sonda.

## 0.6.4-fix.2 · código 34

- Vidros em Controles atualizados para o mapeamento físico validado: Abrir (1), Meio (4, ~48%), Fechar (2) e Parar (0); envio bruto 0–4 mantido apenas na Sonda.
- Rotação da tela em Controles com botões Horizontal (1) e Vertical (2), exibição da orientação atual e retorno no diálogo (invertido em relação à telemetria `setting.push.1106247692`); envio bruto 0–2 apenas na Sonda.
- Atalho "Alternativa Android · Permitir sobreposição" ocultado quando a sobreposição já está concedida.

## 0.6.4-fix.1 · código 33

- Vidros individuais e em conjunto com Abrir (1), Fechar (4) e Parar (0). Percentual e estado binário. Rotação sem getter HAL e ocultação de travas incompatíveis.
- Rótulos neutros da voz, colisão 1267728400 documentada, atalhos Android secundários e coleta de logs tolerante a CR no Windows.

## 0.6.4 · código 32

- Controles adaptativos, SafetyGate.bodywork e sonda parametrizada. Mapeamentos físicos pendentes. Bancos e iluminação em leitura.
- ADB local para permissões e brilho. Engenharia simplificada, resumo-ia.txt externo ao ZIP e car-deploy.ps1. SQLite v3 preservado.

## 0.6.3 · código 31

Pedro confirmou 100% dos controles reais de A/C no Song Pro DM-i 2025. As sondas de carroceria foram adiadas.

Laboratório lab/0.6.3-adb concluído (024b7cd..0e8ba21). dadb 1.2.10 conectou em 127.0.0.1:5555 com uid=2000(shell), u:r:shell:s0. Brilho reversível 255 → 245 → 255. Display Android único 0, 1920×1080 a 60 Hz, app 1920×990 e recorte superior 80 px. Cluster separado. volume_voice_speaker=30 explica o salto de 9 para 30.

- EXIST_* = 1 para AC, AC_DEFROST, CAR_SETTINGS, CAR_WINDOW, FAN, LOOP, RAPID_PURIFICATION, READING_LIGHT, ROTATION e SPEED_LEVEL.
- EXIST_* = 0 para SUNSHADE, CAR_DORMANT_WINDOW, DRIVER_SEAT_HEATING, SEAT_VENTILATION, PASSENGER_SEAT_VENTILATION, ATMOSPHERE_LIGHT e MULTICOLOR_LIGHT.
- Serviços ativos IBYDAutoPanoService, bydcameramanager, bmmcameraserver, IBYDCDRService sem saída de dumpsys e byd_car_service. Para builds paralelas no AGP 9.5.3 usar applicationId explícito. Preferir adb pull à cópia USB sem ejeção segura.

A 0.6.3 corrige a escrita do A/C, simplifica Engenharia e sincroniza e verifica o ZIP no destino. O app permanece offline com SQLite v3. Pesquisa ADB exclusivamente em `lab/0.6.3-adb`.

- A barra reúne Voltar, Iniciar/Encerrar, Marcar, Exportar ZIP e Mais ▾. Não detectou fica em Marcar. A comparação, os filtros e a sonda manual ficam em Mais.
- A exportação remove arquivos finais inválidos, solicita indexação e informa o tamanho em KB. Conferir a integridade dos oito arquivos no destino.

### Evidências da 0.6.2 · Song Pro 2025

Segundo o relato de campo recebido para a 0.6.3, a confirmação de uma assinatura indica disponibilidade da API. O efeito físico exige teste por operação.

- **CONFIRMADO** em `BYDAutoAcDevice` — temperaturas por zona e MAX validados no relato. Ventilador, direção, compressor, ciclo, SYNC e desembaçadores recebem `source` primeiro (UI = 0). Alimentação por `start(int)` e `stop(int)`. A API expõe `setAcControlMode(int, int)` (0 AUTO, 1 Manual).
- **CONFIRMADO** nos eventos de A/C — `1077936164` AC_TEMPCTRL_SEPARATE_STATE (0 SYNC, 1 independente), `1314914314` AC_VENTILATION_STATE (1 ventilação, 0 desligado) e `1127219248` AC_FRONT_AC_CONFIG_FLAG (configuração frontal).
- **INDISPONÍVEL** nesta central — `setAcStartState` ausente e `BYDAutoSeatDevice` com `ClassNotFoundException`.
- **CONFIRMADO** no inventário — `BYDAutoDoorLockDevice` oferece somente leitura por `getDoorLockStatus(int)`. A escrita fica em `BYDAutoSettingDevice.setDoorLock(int)`, junto de `setPadRotation`, `setSOCTarget`, `setEPedalMode` e `setEnergyFeedback`.
- **CONFIRMADO** em `BYDAutoBodyworkDevice` — assinaturas expostas de `setBodyWindowCtrlState(int, int)`, `setAllWindowState(int, int, int, int)`, `setMoonRoofState(int)`, `setSunshadeState(int)` e `setMoonRoofAndSunshadeStop()`. A versão mantém carroceria somente em leitura.
- **CONFIRMADO** em telemetria — `statistic.getElecDrivingRangeValue()` variou com o compressor. **PROVÁVEL** que `statistic.getRemainingBatteryPower()` expresse SOC em décimos de % (953 com 95% no painel). Preservar o bruto e separar de `charging.push.1105199115`.

## 0.6.2 · código 30

- Pedro confirmou no carro que a sonda da 0.6.1-fix-1 (29) alterou a temperatura do A/C. A confirmação se limita a essa alteração.
- Climatização envia comandos manuais com validação de telemetria, uma chamada e releitura. Validar no DiLink as zonas, SYNC, alimentação, compressor, ventilação, fluxo, recirculação, MAX e desembaçadores, além do isolamento de Simular.
- Engenharia compara sinais ao vivo, filtra a lista e reduz oscilações legacy. Catálogo atualizado para pneus, odômetros e combustível. Conferir os oito arquivos do ZIP no carro.

## Ferramentas de desenvolvimento • antes da 0.6.2

- Fluxo por versão e validação offline pelo android-dev.ps1. Testes focados, Lint, conferência de entrega e APK opcional com verificação de assinatura.
- Sem mudanças no aplicativo. Mantidos 0.6.1-fix-1 e código 29.

## 0.6.1-fix-1 • código 29

- Indução 0 carregando e 3 aguardando. Perfil musical preservado por até 10 segundos após soltar a tecla de voz.
- Fila e validade das leituras do A/C separadas. Diagnóstico em seis categorias e uma chamada física por sessão.
- Versão, build e data da instalação no aviso e em Sobre.

## 0.6.1 • código 28

- Portas, atuadores da tampa, conforto, seletor, limpador, PM2.5 e ajustes do A/C.
- Recarga AC, tempo restante, potência estimada e indução. Volume Android e estabilização do equalizador durante voz.
- Engenharia com sonda física opcional de +1 °C, registro de constantes, retorno e releitura. Monitoramento passivo de onAutoSystemStateChanged quando exposto pelo listener. Redução de ruído legacy.
- SQLite v3 preservado. Validação no veículo pendente.

## 0.6.0-fix-1 • código 27

- Farol baixo e lanterna em Controles. Sinais exclusivos de eventos permanecem válidos até a troca de conexão.
- Reutilização do snapshot até nova leitura, expiração ou reinício. Áreas extras do firmware aceitas apenas para sinais sem zona.
- Exportação com movimentação convencional e verificação do ZIP quando o volume não aceita movimentação atômica.

## 0.6.0 • Telemetria compartilhada • código 26

- Aviso de instalação com versão, mudanças e testes, acessível em Sobre.
- Leituras compartilhadas entre Painel, Clima, Controles e Barra de Tarefas. Reconciliação temporal, expiração e geração por conexão. Simulação isolada e nenhuma atuação física.
- SOC inteiro, origem da velocidade, marcha e EPB separados, zonas de temperatura, quatro vidros, DRL, equalizador e rádio. SYNC e iluminação requerem conferência no DiLink.
- Monitor por domínio, resumo de variações analógicas, persistência de marcadores acima de 32 e publicação atômica de ZIP.
- Operação offline com temperatura externa do veículo e trajetos em Canvas. Sem migração do SQLite v3. Testes de replay sintéticos baseados nos registros da 0.5.13.

## 0.5.13 • Diagnóstico e consolidação • código 25

- Contagem por callback e por causa de descarte, latência, correlação temporal e sinais exclusivos candidatos.
- Catálogo do Song Pro reutilizável com confiança, natureza e disponibilidade separadas. O valor 8191 é tratado como sentinela apenas para RPM.
- Eventos de teclas autorizadas em primeiro plano, sem capturar texto. O ZIP mantém os oito arquivos e inclui cobertura e taxas de sucesso.
- Interface e SQLite v3 preservados. Sem comandos físicos. Validação em veículo pendente.

## 0.5.12 • Correções de engenharia • código 24

- Fila de 4.096 eventos, contagem separada de timestamps, filtros de variação, valores compactos e traduções do Song Pro.
- Filtro Todos / Só novos. Exportações consecutivas usam diretórios separados e exigem leituras no CSV do ZIP final.

## 0.5.12 • Engenharia por ação • código 23

- Janela com seleção de ação e delimitação do teste. Relatos por intervalo e linha do tempo em observacoes.txt.
- Índice reverso de IDs públicos, leitura de campos e getters de eventos e inventário de formatos desconhecidos.
- Tradução diagnóstica, nomes oficiais, IDs desconhecidos e contagem de repetições. O monitor pode ser congelado sem parar a coleta.
- Somente leitura. Validação de eventos reais e da sobreposição no DiLink pendente.

## 0.5.11 • Engenharia avançada • código 22

- Coleta automática sem perfis, prioridade por prazo e sinais Android de mídia. Registro e remoção do listener nativo público quando compatível.
- Primeira leitura, diferenças e amostras periódicas em disco. Comparações automáticas e manuais, marcador de ação sem resposta, recuperação e ZIP de oito arquivos.
- Corrigidos os fluxos 6 e 7. Leituras brutas preservadas junto de interpretações provisórias. Sem escrita física ou migração do SQLite.

## 0.5.10 • Engenharia • código 21

- Monitor de alterações, extremos observados, perfis, marcadores, janela flutuante e comparação A/B.
- Coleta serial, quarentena de leituras, inventário e callbacks compatíveis. Diagnóstico ZIP na pasta dos relatórios TXT.
- Sem mudanças no SQLite v3 ou autorização de escritas físicas. Validação de desempenho e callbacks na DiLink pendente.

## 0.5.9 • Controles e Climatização • código 20

- Quinta aba e atalho configurável, com carroceria, luzes configuráveis, condução, som e recarga em simulação.
- Climatização com as imagens da cabine, fluxo animado, duas zonas, níveis térmicos dos bancos e integração com a Barra de Tarefas.
- Políticas por operação, tratamento dos códigos de hardware ausente, diagnóstico e verificação de retorno sem retentativa automática. Escritas físicas desativadas. SQLite v3 preservado.
- Corrigidos os sete modos de ventilação, as leituras por área e as configurações de bancos, espelhos, vidros, luzes e recarga. A sondagem inclui oito domínios adicionais e os nomes dos grupos de recursos.
- Adaptador de comandos com lista de validação vazia e verificação de permissão dos vidros. Nenhuma assinatura descoberta habilita escrita.
- Validação da HAL na DiLink física pendente. Redesign geral reprogramado para a 0.9.0.

## 0.5.8 • Viagens e tela inicial • código 19

- Viagens com quatro indicadores, período compacto, gravação junto ao histórico e horários de 12 ou 24 horas.
- Barra de Status e Barra de Tarefas com nomenclatura unificada. Desembaçadores simulados com símbolos distintos. Desligamento pela notificação ou nas Configurações.
- Tela cheia e Barra de Tarefas ativas por padrão, respeitando preferências e autorizações. Unidades com seleção direta.
- HOME opcional por alias inicialmente desativado. Escolha pelo sistema e restauração em Aplicativos. SQLite v3 preservado.

### Manutenção da 0.5.8

- Textos compartilhados em recursos Android, tema de janela centralizado e remoção dos layouts e desenhos antigos do dock.
- Reuso de métodos de leitura BYD e referências de tela, com menos atualizações repetidas de telemetria, mídia e velocímetro.
- O relógio acompanha mudanças de fuso. O diagnóstico no Android 8.0 compara o serviço de mídia exato. A gravação verifica localização precisa antes de iniciar.
- Regras explícitas de exclusão de backup e transferência no Android 12 ou superior. Limpeza dos arquivos temporários do papel de parede.

## 0.5.7 • Viagens e Energy Center • código 18

- SQLite v3 com migração incremental, pontos em segmentos, lançamentos e marcos. Gravação automática opcional, checkpoints de 15 s e retenção configurável.
- Histórico paginado, indicadores calculados sobre o período completo e preços históricos em micros de real por unidade. Totais em centavos.
- Traçado local e mapa OpenFreeMap opcional. As duas permissões de privacidade começam desativadas.
- Configurações por Aparência, Veículo e Sistema, conversões de unidades, telemetria configurável, atalhos e diagnóstico de mídia.
- Balões térmicos simulados com limiar de 25 °C e destaque dos controles ativos. HAL somente leitura.

## 0.5.6 • Personalização e launcher • código 17

- Configurações por categoria, oito cores e relógio de 12 horas com sufixo reduzido.
- Barra Global de 56 dp com resposta ao toque, climatização simulada, sete níveis de ventilação e miniplayer expansível com progresso da sessão de mídia.

- Pílula adaptativa com transparência independente, conectividade alinhada e atalhos de Wi-Fi e Bluetooth.
- Personalização e Apps ocultos em duas colunas nas telas largas, com títulos fixos e contraste revisado. Em retrato estreito, use Voltar.
- Vidro com 50% de opacidade (60% em OLED). Indicadores ativos e modo avião na pílula.
- Ícones de 76 dp e edição por toque longo. Fixar, desafixar, ocultar, consultar informações e solicitar desinstalação pelo Android. Arraste para reorganizar dentro de cada grupo. Dica dispensável, ícones animados e confirmação verde.
- Edição disponível com velocidade desconhecida. Leitura positiva recente interrompe a edição. Ações do sistema dependem da DiLink.
- Mantidos SQLite v2, preferências e bloqueio de comandos físicos. Mapa e energia previstos para 0.5.7 e HOME para 0.5.8.

## 0.5.5 • Navegação adaptativa e Apps • código 16

- Pílula à esquerda em paisagem e no topo em retrato, inclusive na central larga em modo imersivo.
- Aba Apps com grade responsiva, nomes e ícones carregados em segundo plano, abertura direta e atualização após mudanças de pacotes.
- Toque longo para fixar ou desafixar. Favoritos locais primeiro, com ordenação alfabética em cada grupo.
- Sem mudanças no SQLite v2 ou comandos físicos. Energy Center, mapa de trajetos e SQLite v3 foram adiados para a 0.5.7.

## 0.5.4 • Barra lateral e Configurações • código 15

- Navegação vertical fixa com quatro páginas, relógio 24h ou 12h AM/PM, clima e indicadores de conectividade. Substitui as abas superiores e o dock interno.
- Configurações reúne personalização, tela cheia, barra global e diagnóstico. A barra global continua independente.
- Clima do Open-Meteo com coordenadas aproximadas, cache offline e atualização por tempo ou distância.
- Galeria nativa como primeira opção. Mantida a cópia JPEG privada do papel de parede.
- SQLite v2 preservado e nenhum comando físico habilitado.

## 0.5.3 • Barra global e imagem local • código 14

- Importação local única em segundo plano, JPEG privado, cache durante rotação e recorte do contraste aos limites da imagem. Selecione novamente o fundo antigo ao atualizar da 0.5.2.
- Barra com uma janela por vez, preferência pela Acessibilidade e alternativa pela sobreposição autorizada. Navegação, mídia, atalho e indicador de clima somente leitura.
- Paleta compartilhada, duas densidades e três transparências. Ocultação experimental para câmera e AVM com retorno ao sair.
- SQLite v2 e comandos físicos inalterados.

## 0.5.2 • Personalização • código 13

- Prévia imediata e preferências locais compartilhadas pelo painel XML e pelos componentes Compose.
- Quatro aparências, quatro cores, dois gradientes, imagem local com contraste e retorno seguro ao fundo sólido.
- Velocímetros Digital, Analógico e Minimalista, com restauração dos padrões do painel.
- Sem alteração no SQLite v2 ou habilitação de comandos físicos.

## 0.5.1 • encerrada na R3 • código 12

- R3 · Teste no Song Pro confirmou exportação legível e acesso negado à velocidade e às estatísticas da BYD. O painel continua usando GPS.
- R3 · Salvar .txt confere os bytes após fechar e reler o arquivo e mostra tamanho e caminho na central. Não substitui arquivos anteriores.
- Teste DiLink solicita as permissões de execução disponíveis para velocidade e estatísticas, sem pedir escrita.
- Migração SQLite v1 → v2 com cinco métricas opcionais por viagem. Checkpoints atualizam a linha existente sem substituir os demais campos.
- Segurança por padrão fechado e estados de capacidade por operação. Sem acionamento físico ou mapeamento de marcha homologado.
- Diagnóstico de disponibilidade das interfaces de pneus, motor, luzes e áudio.
- Testes de migração, preservação de métricas, autorização e recusa com telemetria inválida.

## 0.5.0 • código 11

Base com telemetria, histórico SQLite v1 e barra global.
