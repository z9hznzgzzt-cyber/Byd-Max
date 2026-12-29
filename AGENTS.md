# AGENTS.md — Contrato de Engenharia do BYD Max

Este arquivo define o **contrato vigente e as regras permanentes** do projeto **BYD Max** (`C:\BYD-Max\Projeto`). Histórico de entregas fica em `CHANGELOG.md`; planejamento por marco fica em `ROADMAP.md`.

## 1. Stack, Branches, Escopo e Limites Arquiteturais

- **Núcleo 100% offline e zero GMS:** todas as funções essenciais rodam offline (Android 10 / API 29 / DiLink 3.0, ADB loopback `127.0.0.1:5555`), sem depender de Google Play Services, sem Home Assistant e sem desbloqueio em nuvem — mantendo compatibilidade tanto com centrais DiLink sem GMS quanto com as novas centrais com Google OS embarcado. Qualquer integração em nuvem futura (`0.8.6`) deve ser **estritamente opt-in** e não degradar o modo offline.
- **Fronteira XML vs. Jetpack Compose (Opção A):** manter telas legadas em **Java + XML** até a `0.9.0`; construir **novos módulos e telas isoladas em Kotlin + Jetpack Compose** reutilizando `ui/theme/` (`DashboardTheme`), sem misturar reescrita de telas legadas.
- **Escopo curto e disciplina de versionamento:** cada versão entrega **um foco principal claro**. Hotfixes (`-fix.x`) servem **exclusivamente** para corrigir pequenos bugs ou falhas dentro da própria versão. Qualquer nova funcionalidade relevante ou mudança estrutural abre uma nova versão.
- **Isolamento de pesquisa (`*.lab.*`):** toda engenharia reversa ou teste exploratório (`.rcc`, câmeras, novos serviços Binder) deve ficar confinado em um pacote removível `com.bydmax.app.<dominio>.lab.*`, com um único ponto de entrada discreto, e ser **removido integralmente** antes de fechar a versão.
- **Isolamento de branches e worktrees:**
  - `feature/*` (em `C:\BYD-Max\Worktrees\<X.Y.Z>`) e `main`: código limpo, multi-veículo e testável em modo Simular. **Nunca** adicionar `BydPermissionContext` em `feature/*` ou `main`, **nunca** tocar em `car/*` nem em `origin/main` sem autorização.
  - `car/*`: reservada apenas para integração local do veículo (`BydPermissionContext` e coleta em campo via `car-deploy.ps1`).
- **Multi-veículo e Matriz de Telas BYD (Brasil):** usar `VehicleCapabilities` (`EXIST_*` e motorização EV vs. DM-i/PHEV) para ativar ou ocultar recursos dinamicamente, sem hardcode de modelo único:
  - **Central `10,1"` rotativa** (Dolphin Mini): layout compacto (menos colunas simultâneas, alvo de toque `>= 56 dp`).
  - **Central `12,8"` rotativa** (Dolphin/Plus, Yuan Pro, Song Pro, King, Shark): referência `1920×1080 @ 240 dpi` (`1280×720 dp` Horizontal / `720×1280 dp` Vertical).
  - **Central `15,6"` rotativa sem GMS** (Yuan Plus orig., Song Plus até 2026, Seal, Sealion 7, Han, Tan): layout amplo em Horizontal/Vertical.
  - **Central `15,6"` fixa com Google OS** (Song Plus 2027, Atto 8 2027 e linha futura): **sem rotação elétrica** — ocultar controles de rotação e modo retrato via `EXIST_ROTATION = 0`.
  - **Clusters:** **5"** (Dolphin, Yuan Plus orig.) e **7"** (Dolphin Mini) → sem projeção; **8,8"** (Song Pro, King, Yuan Pro) → perfil compacto `1280×480 @ 320 dpi` (`640×240 dp`); **10,25"** (Shark, Seal, Sealion 7) e **12,3"** (Song Plus, Han, Tan) → perfil Wide HD `1920×720`.
- **Segurança de repositório:** nunca commitar credenciais, chaves privadas, certificados MFi (`.p7b`/`.pk8`) ou APKs extraídos da ROM (`C:\BYD-Max\Lab\`).

## 2. Cluster Secundário (`AutoContainer`), Contrato `.rcc` Clean-Room e Fronteira CarPlay

- **Whitelist estrita do `AutoContainer` (`type = 1000`):** aceitar somente `{0, 16, 17, 18, 29, 35}` com intervalo `>= 1100 ms` entre comandos de transição. **Estritamente bloqueados:** `{1, 30, 31, 41, 86, 90, 91, 92}`.
- **Fechamento idempotente e segurança de painel:** toda desmontagem, erro ou watchdog deve enviar **exatamente uma** sequência `18 → 1100 ms → 0` (nunca `cmd=18` duplicado) e nunca bloquear o retorno ao painel original BYD.
- **Contrato `.rcc` Clean-Room (Canal 8 / `IntercomSdk`) — Inviolável:**
  - **Restrição permanente do Canal 8 (`sendInfo2`):** permitir apenas consulta read-only `1/4` (`1001/4`) e instalação controlada **`cmdId=5, subId=0` (`CMD_SET_TRANSLATE`)** exclusivamente via `sendSetTranslateControlled`. **`cmdId=2` (`SET_SKIN`), `cmdId=3` (`SET_CARBODY`) e `cmdId=4` (`SET_NFC`) são permanentemente bloqueados.**
  - **Travas fail-closed (`ClusterRccInstaller`):** (1) acionamento **100% manual** com confirmação explícita; (2) revalidação independente de **Marcha `P`** no daemon (`autoservice` Txn 5 `1011/0x21200038 == 1`); (3) leitura exclusiva de `/sdcard/BYDMax/cluster_rcc/` (bloqueio de *path traversal*; provisionamento de `assets/cluster_rcc/` — `BYDMax07.rcc` e `OEMRestore01.rcc` — sem nunca apagar ou sobrescrever arquivos do usuário); (4) validação obrigatória de magic `"qres"` (`71 72 65 73`), tamanho `> 0`, prefixo compatível com `uiVersion` de `1001/4` e normalização de sufixo `.rcc` em `DiLink100FZK*`; (5) **backup SHA-256** de `/sdcard/.cluster/translate` (`*.rcc` + `bydmax_mode.png`) antes da cópia atômica verificada por SHA-256.
  - **Anti-remoção em timeout:** nunca apagar o `.rcc` copiado em `/sdcard/.cluster/translate` quando houver timeout aguardando `cmdId=1005` (o cluster pode ter aceito/enfileirado o pacote); aceitar `estado=2` (sucesso) ou `estado=4` (adiado) com `erro=0`, além de `erro=9008` (idempotente já ativo).
  - **Gatilho atômico `bydmax_mode.png` (`ClusterOverlayTrigger`):** gravar atomicamente (`temp → fsync → renameTo`) em `/sdcard/.cluster/translate/bydmax_mode.png` (`2×1` ON apenas em Tela Cheia ativa; `1×1` OFF em Meia Tela, parada, `ACC_OFF`, erro ou rollback). **Nunca** ler, gravar ou apagar arquivos `dasharc-*.png` de terceiros.
  - **Rollback OEM obrigatório e higiene de UI:** manter sempre disponível a restauração imediata do gatilho `1×1` + reinstalação de `OEMRestore01.rcc` em Marcha `P`, e manter todos os controles `.rcc` recolhidos em **Avançado** (zero exposição na UI principal do motorista).
- **Independência de licença (`Byd-Max` × `CarPlay4BydMax`):**
  - `com.bydmax.app` (`Byd-Max`) permanece **100% livre de código GPL-3.0**, sem chaves MFi não certificadas, sem dongle USB obrigatório e sem download de APK em nuvem.
  - O receptor CarPlay próprio vive no repositório/APK separado `CarPlay4BydMax` (`com.bydmax.carplay`, GPL-3.0 puro) e integra-se ao BYD Max exclusivamente via contrato IPC versionado (`ICarPlayBridgeV1`, permissão `com.bydmax.permission.CARPLAY_BRIDGE`, nível `signature`), mantendo fallback simples para provedores externos (`DiPlay`, nativo ou pacote escolhido).
  - **Proteção de `carplayserv` e Bluetooth:** nunca pausar/desativar `com.byd.carplay.ui` sem `am force-stop` prévio, snapshot de estado, confirmação explícita e ação direta de **Restaurar CarPlay original** com ciclo de Bluetooth de 3 s (sem apagar pareamentos).

## 3. Segurança, Automação e Modo Valet

- **`SafetyGate` (inviolável):** ações físicas de carroceria, vidros e rotação exigem modo Real, marcha `P` e velocidade HAL `== 0` com leitura recente (`<= 1 s`). Nunca disparar em movimento ou em modo Simular.
- **`LocalAutomationEngine`:** 100% offline e subordinado ao `SafetyGate`. Guardrails obrigatórios: toggle mestre desligado por padrão, `enabled = 1` e `dry_run = 0` por padrão em novas regras, `cooldown_sec >= 60`, histerese Haversine em `safe_zones` e auditoria em `automation_log`.
- **`ValetManager`:** PIN (4–6 dígitos) salvo exclusivamente com hash **SHA-256 + salt de 16 bytes**. Quando ativo, bloqueia Engenharia/Sonda, Configurações/ADB, edição de Automações e Controles de Carroceria/Energia; executa apenas regras autorizadas (`allow_in_valet = 1`) e registra a sessão em `valet_sessions`.

## 4. Persistência (SQLite)

- **Schema atual:** versão **6** (`safe_zones`, `automation_rules`, `automation_log`, `valet_sessions`).
- Toda migração futura deve ser **estritamente aditiva** (`CREATE TABLE IF NOT EXISTS` / `ALTER TABLE`), preservando 100% dos dados existentes e coberta por teste unitário de migração.

## 5. Pipeline HAL, Modelo DM-i e Engenharia

- **Barramento único:** UI, widgets, cluster, automações e viagens observam o estado reativo compartilhado (zero polling duplicado).
- **Callbacks:** usar `onDataEventChanged` como fonte única padrão (`onDataChanged` somente atrás de flag de auditoria desligada); usar `registerListener(listener, int[])` excluindo `setting.push.-1728052840` fora da Engenharia; aplicar *coalescing/deadband* pré-fila em `bodywork.push.300941320` (`Δ >= 1,0°` ou `<= 10 Hz`), `bodywork.push.300941336` (`Δ >= 4` ou `<= 10 Hz`) e `charging.push.1145045016` (`Δ >= 1,0 A` ou `<= 10 Hz`).
- **Polling:** auto-suspender na sessão qualquer getter após **3 falhas consecutivas** (`65535`, `-10011`, `-10013`); manter getters estáticos/cobertos por push em `<= 0,5 Hz` (sem atrasar leituras sob demanda do `SafetyGate`); usar `gearbox.getCurrentGear()` apenas como fallback de `gearbox.getGearboxAutoModeType()`.
- **Domínio DM-i (`DmiPowertrainMapper`):**
  - `engine.getEngineSpeed()`: normalizar `8191` (`0x1FFF`) para `0 RPM (EV)`, sem contabilizar falha.
  - `statistic.getRemainingBatteryPower() / 10.0`: fonte preferencial de SOC com 1 casa decimal (fallback `getSOCBatteryPercentage()`).
  - `batteryPowerKw = (hvVolt * hvCurrent) / 1000.0` (janela ~1 s), isolando `charging.push.1186988040`.
  - `iceWheelPowerKw = max(0, enginePowerKw - batteryPowerKw)` quando `ENERGY_STATE ∈ {8, 12}`; `0` em EV/desacoplado.
  - `ENERGY_STATE (873463832)`: `2` EV, `5` Regen EV, `30` HEV Série, `15` Regen HEV, `8` HEV Paralelo, `12` HEV Direto + Carga, `32` Transição (debounce `750 ms`).
- **Engenharia e ZIP:** pushes orientados a evento têm `eventDriven = true` e nunca expiram como `DESATUALIZADO`. Garantir `flush()`/`close()` antes de compactar `sinais.csv` e `falhas.csv` (`> 0 bytes`) e truncamento seguro por seção em `resumo-ia.txt`.

## 6. Experiência de Uso, UI e Contrato de Saída do Executor

- **Ponto de entrada explícito:** nunca improvisar onde uma nova tela ou botão será colocado. Seguir exatamente o caminho de cliques e os rótulos definidos no prompt aprovado.
- **Higiene visual automotiva:** separar controles de uso diário (motorista) de opções técnicas/ADB/debug (sempre recolhidas em `Avançado` ou isoladas em `*.lab.*`).
- **Fase de Redesign (`0.9.0+`):** toda tela nova ou migrada segue o contrato visual `UI_SPEC.md`, ficha de anatomia do mockup em `dp` e validação com `@Preview` nas dimensões alvo (`1280×720 dp` central / `640×240 dp` e `1920×720` cluster).
- **Relatório obrigatório ao concluir qualquer tarefa:** fechar sempre com 3 linhas objetivas:
  1. **Onde abrir no app:** caminho exato de cliques;
  2. **Como testar em 30 s:** passos práticos de verificação;
  3. **Arquivos alterados:** lista enxuta + resumo dos testes executados.

## Linguagem Visual & Regras Rápidas de UI (Invioláveis)

Para ajustes pequenos em telas existentes, siga estas regras diretas. Para **criar telas novas ou redesenhar módulos** (Cluster, Home, Apps, Controles, Configurações), consulte o contrato completo em `UI_SPEC.md`.

- **Tipografia e toque:** `Inter` com `tnum` em números; piso **`14 sp`** na central (**`12 sp`** no cluster). Grade `8 dp`, alvos de toque **`>= 56 dp`** (`64 dp` em botões primários), espaçamento `12–16 dp` e **zero gestos ocultos** (sem swipe ou long-press obrigatórios).
- **Cores (Dia / Noite OLED):** fundo `#F2F4F7` / `#000000`; semânticas fixas — `#00A86B` (positivo/ativo), `#E53935` (negativo/alerta/destrutivo), `#F59E0B` (atenção/HEV/exige marcha P) e `#2B82F6` (info/CarPlay/frio).
- **Volume, brilho e toque tátil:** profundidade por camadas tonais + borda especular superior `1 dp` + sombra leve (Dia e Noite OLED); **reflexo colorido difuso** em botões primários/ativos (`drawBehind` + `Brush.radialGradient`, 60 fps); animação tátil de "afundar" (`1.0f -> 0.96f` em `100–120 ms`, retorno interrompível em `150–180 ms`).
- **4 famílias de botões e controles (inviolável):**
  - **F1 — Executar / Lançar agora:** pílula cheia (`RoundedCornerShape(50)`), `44–56 dp` (`44 dp` no header), `#2563EB` ou `#00A86B`, ícone à esquerda + texto branco SemiBold + *glow* suave (máx. 1 por bloco; proibido para submenu).
  - **F2 — Submenu / Outra tela:** linha limpa (`>= 56 dp`, *hairline* `1 dp`) com ícone `36 dp` (`10 dp` raio) + título/subtítulo + seta `›` à direita (proibido botão retangular genérico).
  - **F3 — Ação auxiliar local:** botão compacto (`RoundedCornerShape(13 dp)`, `44–48 dp`), `surfaceSubtle`, borda `1 dp` e ícone à esquerda.
  - **F4 — Parar / Restaurar / Destrutivo:** `#E53935` @ `14–18%` + borda/ícone/texto vermelhos (sólido `#E53935` apenas na confirmação final dentro do modal).
  - **Estado/seleção:** Switch `#00A86B` direto no card; Seletor Segmentado compacto (`~248 dp`, pílula elevada); Cartões Selecionáveis (anel azul `2 dp` + *glow* + *check*).
- **Português de motorista (zero texto de engenharia na UI):** proibido expor `.rcc`, `/storage/...`, comandos ADB, nomes de pacote (`com.byd...`), `daemon`, `IPC`, `bridge`, `socket` ou logs crus fora de **Configurações → Avançado**. Botões com **1–3 palavras** e subtítulos em **1 linha**.
- **Anatomia, barras e domínio:** agrupar em **2 a 4 cards** (`raio 24 dp`, padding `20 dp`, gap `16 dp`), máx. 3 controles por linha. Barra superior limpa (**sem pílulas**), barra inferior em **3 cápsulas arredondadas e espaçadas** (`CircleShape`; A/C Single/Dual Zone com **`−` azul `#2B82F6` / `+` vermelho `#E53935`**), papel de parede com blur pré-cacheado em todas as telas (**60 fps**). **Controles** = carro / **Configurações** = app/launcher.
- **Multi-tela, barra do DiLink, animações e boas-vindas:** **multi-tela `10,1"`–`15,6"` desde o dia 1** (`EXIST_ROTATION`) e cluster (`8,8"` `640×240 dp` / `1920×720`); **nunca ocultar a barra de tarefas nativa do DiLink** (proibido `hide(navigationBars())` / `SYSTEM_UI_FLAG_HIDE_NAVIGATION` / imersivo em `Início`, `Apps`, `Controles`, `Configurações`) e sempre respeitar `WindowInsets.navigationBars` (`navigationBarsPadding()`); animações `100–250 ms` interrompíveis (proibido `> 300 ms`); atualizar obrigatoriamente a tela **Bem-vindo ao BYD Max** em todo fechamento de versão (2 cards: *Novidades* e *O que testar*).

## 7. Validação em 2 Marchas e Governança de Documentação

- **Marcha rápida (iterações de desenvolvimento e `-fix.x`):** compilar e rodar **apenas os testes unitários do módulo alterado** (ex.: `.\gradlew.bat :app:compileDebugKotlin :app:testDebugUnitTest --tests "com.bydmax.app.<modulo>.*"`), evitando rodar a suite inteira e o Lint global a cada ajuste pequeno.
- **Marcha completa (1× no fechamento da versão, antes de merge/tag):** executar `.\android-dev.ps1 -Release` garantindo branch/versão, `git diff --check`, zero `BydPermissionContext` em `feature/*`/`main`, **suite completa de testes + Lint 100% verdes**.
- **Documentação sempre sincronizada no fechamento de cada versão:**
  - `CHANGELOG.md`: registrar a versão, hotfixes relevantes e resultado da validação física no Song Pro.
  - `ROADMAP.md`: mover a versão concluída para `Marcos Concluídos` em resumo de 1–2 linhas apontando para o `CHANGELOG.md` e marcar a próxima como `🚧 Em andamento`.
  - `README.md`: atualizar versão/code e recursos ativos.
  - `AGENTS.md`: alterar apenas quando mudar uma regra permanente ou contrato de arquitetura.
