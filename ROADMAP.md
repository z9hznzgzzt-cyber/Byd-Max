# ROADMAP.md — Marcos do BYD Max

Este documento organiza a evolução do **BYD Max** até a versão final **`1.0.0`** em versões curtas, focadas e conectadas por dependência técnica.

**Regra de escopo:** cada versão entrega **um foco principal**. Hotfixes (`-fix.x`) servem apenas para corrigir pequenos bugs dentro da própria versão; qualquer mudança estrutural ou novo recurso abre uma nova versão. Detalhes técnicos das entregas concluídas ficam em `CHANGELOG.md`.

## Marcos Concluídos

- **0.6.5 (código 36)** — ✅ Concluída: fechamento dos controles físicos (regeneração `2–3`, rotação `~3 s`, vidros), SQLite v4, motor de automação local offline (`SafetyGate`) e base do Modo Valet com PIN (SHA-256 + salt). Ver `CHANGELOG.md`.
- **0.6.6 (código 37)** — ✅ Concluída: otimização do pipeline HAL/polling, `DmiPowertrainMapper` (Fluxo DM-i), bateria precisa (`0,1%`), TPMS reativo (`kPa`/`PSI`) e correções de exportação na Engenharia. Ver `CHANGELOG.md`.
- **0.6.7 (código 38)** — ✅ Concluída: expansão do Modo Valet (raio `1–10 km`, limite `40–80 km/h`, SQLite v5 e tela ativa minimalista com saída por PIN). Ver `CHANGELOG.md`.
- **0.7.0 (código 39)** — ✅ Concluída: ADB Bootstrap Local (`127.0.0.1:5555`) em Kotlin + Compose com par de chaves RSA privado, permissões automáticas e controle de brilho. Ver `CHANGELOG.md`.
- **0.7.1 (código 40)** — ✅ Concluída: precisão GPS no Valet (`<= 50 m`), alerta visual de excesso de velocidade, daemon `app_process64` (`uid 2000`), IPC loopback autenticado e controlador `AutoContainer`. Ver `CHANGELOG.md`.
- **0.7.2 (código 41)** — ✅ Concluída: Automação v2 em 2º plano (Compose + SQLite v6), áudio multi-stream (`FM 11`, `BT 13`, `MUSIC 3`), MediaCenter BYD e watchdog/restauração do cluster. Ver `CHANGELOG.md`.
- **0.7.3 (código 42)** — ✅ Concluída: 4 skins Compose no cluster (`1280×480`), Grade de Calibração com Safe Area, Modo Kart, TPMS, `SecondaryDisplayScreen` e fechamento idempotente `18 → 0`. Ver `CHANGELOG.md`.
- **0.7.4 (código 43)** — ✅ Concluída: estabilização do cluster no Song Pro DM-i (whitelist `{0, 16, 17, 18, 29, 35}`, bloqueio `{1, 30, 31, 41, 86, 90, 91, 92}`, diagnóstico `IntercomSdk` e recuperação limpa do `.rcc` OEM). Ver `CHANGELOG.md`.
- **0.7.5 (código 44)** — ✅ Concluída: Suíte ADB consolidada (recuperação `Byd100fRecovery`, `BydDevToolsLauncher`, checklist de permissões e estabilidade do loopback). Ver `CHANGELOG.md`.
- **0.7.6 (código 45)** — ✅ Concluída e validada no Song Pro: base unificada `0.7.4 + 0.7.5`, ponte opcional para CarPlay (`DiPlay`), proteção de `carplayserv` e restauração segura do CarPlay original com ciclo Bluetooth de 3 s. Ver `CHANGELOG.md`.
- **0.7.7 (código 46)** — ✅ Concluída e consolidada na `main`: ecossistema CarPlay com contrato AIDL `ICarPlayBridgeV1` (`signature`), `CarPlay4BydMax` independente e seletor multi-provedor (`Nativo`, `Atualizado`, `Outros`), pop-ups de ocultar/restaurar, sync `getConfig`/`applyConfig` e gancho `setClusterTarget`. Ver `CHANGELOG.md`.
- **0.7.8 (código 47)** — ✅ Concluída e consolidada na `main`: Cluster Tela Cheia Real com `BYDMax07.rcc`, `OEMRestore01.rcc`, contrato Clean-Room e rollback seguro; `SecondaryDisplayScreen` redesenhada (`UI_SPEC.md`), **Mostrador Minimalista** definitivo como tema único e `DashboardTheme` preview-safe. Ver `CHANGELOG.md`.
- **0.7.9 (código 48)** — ✅ Concluída e consolidada na `main`: experiência completa do cluster em tela cheia com redesign `UI_SPEC.md`, 1º mostrador minimalista, modo híbrido com CarPlay (stream `111` + Turn-by-Turn ao vivo em escala nativa `100%`), retorno do Computador de Bordo pelo volante, alerta próprio de porta aberta e **Configurações do CarPlay em 2 telas** com reconexão segura sob confirmação. Ver `CHANGELOG.md`.
- **0.8.0 (código 49)** — ✅ Concluída e consolidada na `main`: Design System base (`BydWindowSizeClass`, `GlassCard`, `InnerSurfaceTile`, `GlassCapsule`, `coloredAmbientGlow`, `tactilePressScale`), novo shell responsivo (`10,1"`–`15,6"` + fila única no retrato), barra superior limpa (EV `%` vs. Híbrido autonomia combinada, bateria verde só carregando, nome do dispositivo CarPlay/BT, ícones modernos `Canvas`), barra inferior em 3 cápsulas, Início limpa para `0.8.3` e tela cheia **Bem-vindo ao BYD Max** (`ReleaseNotesCatalog.kt`). Ver `CHANGELOG.md`.
- **0.8.1 (código 50)** — ✅ Concluída: temas globais (`Automático`, `Dia`, `Noite`) + acabamento (`Padrão` / `Vidro`), 4 papéis de parede WebP reais (`Aurora`, `Costa`, `Estúdio`, `Praia`) + `Puro`/galeria com blur pré-cacheado (60 fps), nova tela **Configurações** Master-Detail em Compose aposentando o XML legado, **4 famílias diferenciadas de botões**, redesenho de `CarPlay` e `Cluster` (4 mini-prévias visuais sem `Clássico`) e preservação permanente da barra nativa do DiLink (`WindowInsets.navigationBars`). Ver `CHANGELOG.md`.

## Fase 1 — Projeção, CarPlay & Cluster Tela Cheia (`0.7.x`) · ✅ Concluída e consolidada na `main`

Todas as entregas da Fase 1 estão concluídas e consolidadas na `main` (`v0.7.9`):

- **`0.7.7`:** Ecossistema CarPlay (`ICarPlayBridgeV1`, `CarPlay4BydMax` independente e seletor multi-provedor).
- **`0.7.8`:** Cluster Tela Cheia Real (`BYDMax07.rcc`, `OEMRestore01.rcc`, contrato Clean-Room e rollback seguro).
- **`0.7.9`:** Experiência Completa do Cluster (redesign `UI_SPEC.md`, 1º mostrador minimalista, modo híbrido com CarPlay, retorno do Computador de Bordo, alerta próprio de porta aberta e Configurações do CarPlay em 2 telas).

## Fase 2 — Redesign Completo em Compose, Controles do Veículo & Launcher (`0.8.x`)

### Regras Transversais da Fase 2 (desde a `0.8.0`)

- **Multi-Tela desde o dia 1:** toda tela nasce responsiva em Kotlin + Jetpack Compose (`UI_SPEC.md`) para as classes `10,1"` Compacta, `12,8"` Regular e `15,6"` Ampla, respeitando `EXIST_ROTATION` e alvos `>= 56 dp` (sem versão separada de adaptação posterior).
- **Separação de domínio:** **Controles** unifica travas, ajustes do veículo (em interface visual do carro) e climatização; **Configurações** fica exclusiva da launcher e do app (Motorista vs. `Avançado`).

### 0.8.0 — Tela de Início + Barra de Tarefas · ✅ Concluída
- **Objetivo:** estrear a linguagem visual definitiva (`UI_SPEC.md`) na tela **Início** e na navegação global do app, conectando diretamente o Cluster e o CarPlay concluídos na `0.7.9`.
- **Resumo:** entregue em `feature/v0.8.0-home-dock` (código `49`). Ver detalhes em `CHANGELOG.md`.

### 0.8.1 — Temas, Papel de Parede Global & Configurações em Compose · ✅ Concluída
- **Objetivo:** unificar a personalização visual do app com temas, acabamento translúcido, papel de parede global com blur em cache (60 fps) e nova tela de **Configurações** Master-Detail em Compose.
- **Resumo:** entregue em `feature/0.8.1` (código `50`) com 4 papéis WebP reais, 4 famílias de botões (`BydControlFamilies.kt`), redesenho de `CarPlay`/`Cluster`, remoção do XML legado de Configurações e blindagem permanente da barra nativa do DiLink (`WindowInsets.navigationBars`). Ver detalhes em `CHANGELOG.md`.

### 0.8.2 — Controles do Veículo + Climatização · 🚧 Em andamento
- **Objetivo:** dedicar uma versão inteira aos comandos sensíveis do carro, unificando travas, ajustes do veículo e climatização sob a nova UI visual e o `SafetyGate`.
- **Conexão:** separa definitivamente o domínio do veículo (Controles) das opções da launcher/app (Configurações, `0.8.4`).
- **Escopo fechado:** travas e ajustes do veículo unificados em interface visual interativa do carro (hotspots subordinados ao `SafetyGate`) + redesenho completo da tela de **Climatização** (Single/Dual Zone).
- **Fora de escopo:** widgets e gaveta de apps (`0.8.3`), modelo 3D interativo (`0.8.5`).
- **Critério de pronto no Song Pro:** acionar travas, ajustes e funções de A/C com feedback real de estado e bloqueio correto fora de `P` quando exigido pelo `SafetyGate`.

### 0.8.3 — Widgets (`AppWidgetHost`) + Gaveta de Apps · ⏳ Planejada
- **Objetivo:** transformar a Início em uma launcher completa com widgets Android de terceiros e gaveta de aplicativos em tela cheia.
- **Conexão:** expande a tela **Início** da `0.8.0` sem depender do antigo editor XML.
- **Escopo fechado:** suporte a widgets de terceiros (`AppWidgetHost`) na Início (prevendo permissão `BIND_APPWIDGET` no DiLink) com persistência, e tela cheia de **Apps** com categorias e modo *Gerenciar* em Marcha `P` (fixar, ocultar/restaurar).
- **Fora de escopo:** Configurações finais (`0.8.4`) e mapa nativo (`0.9.0`).
- **Critério de pronto no Song Pro:** adicionar, atualizar e remover widgets de terceiros na Início, gerenciar apps em `P` e preservar a organização após reiniciar a central.

### 0.8.4 — Configurações Finais (Launcher/App) + Fim do XML Legado · ⏳ Planejada
- **Objetivo:** concluir a migração total para Jetpack Compose com uma tela de **Configurações** limpa e exclusiva do app/launcher, eliminando definitivamente o legado XML.
- **Conexão:** fecha a reestruturação visual iniciada na `0.8.0`, garantindo uma base 100% Compose antes do carro 3D (`0.8.5`) e da Fase 3 (`0.9.x`).
- **Escopo fechado:** tela de **Configurações** 100% exclusiva do app/launcher (separação clara entre Motorista e `Avançado` com ADB/diagnóstico) e remoção definitiva das telas XML legadas.
- **Fora de escopo:** carro 3D interativo (`0.8.5`) e novas integrações de hardware (`0.9.x`).
- **Critério de pronto no Song Pro:** encontrar qualquer ajuste do app em até 2 toques, com 0 telas XML legadas visíveis e opções técnicas isoladas em `Avançado`.

### 0.8.5 — Carro 3D Interativo · ⏳ Planejada
- **Objetivo:** evoluir a representação visual do veículo na tela de Controles e na Início para um modelo 3D interativo com resposta real ao estado do carro.
- **Conexão:** fecha a Fase 2 sobre a base definitiva em Compose e os temas/cores da `0.8.1`.
- **Escopo fechado:** evolução do render visual da tela de **Controles/Início** para modelo 3D interativo do veículo + refinamento de mostradores e temas.
- **Fora de escopo:** mapa nativo sem GMS (`0.9.0`) e alterações estruturais de HAL.
- **Critério de pronto no Song Pro:** modelo 3D fluido com resposta real ao estado de portas/vidros/luzes/clima e troca instantânea de temas, cores e mostradores.

## Fase 3 — Mapa Nativo, Engenharia Pesada & Backend (`0.9.x` → `1.0.0`)

Construída inteiramente sobre a interface definitiva em Compose multi-tela concluída na Fase 2 (`0.8.x`).

### 0.9.0 — Mapa Nativo sem GMS · ⏳ Planejada
- **Objetivo:** oferecer mapa e navegação 100% offline/sem GMS na central e no cluster, servindo também de base de localização para o restante do app.
- **Conexão:** aproveita o cluster tela cheia da `0.7.8–0.7.9` e cria a infraestrutura de mapa/traçado que Viagens (`0.9.1`) e `safe_zones` (Automações) consomem.
- **Escopo fechado:** mapa nativo sem GMS na central, projeção no cluster, seleção visual de locais para `safe_zones` e base de automações por localização com gravação do traçado real das viagens.
- **Fora de escopo:** reescrita da tela de histórico/métricas de Viagens (`0.9.1`).
- **Critério de pronto no Song Pro:** traçar rota e exibir mapa sem GMS na central e no cluster, criar uma `safe_zone` pelo mapa e gravar um trajeto real sem perda de pontos.

### 0.9.1 — Nova Engenharia de Viagens · ⏳ Planejada
- **Objetivo:** refazer toda a engenharia da tela e do motor de Viagens com métricas confiáveis, desempenho estável e visualização sobre o mapa nativo.
- **Conexão:** consome diretamente o traçado gravado pelo motor da `0.9.0`.
- **Escopo fechado:** novo pipeline de gravação/resumo de viagens (EV/HEV, consumo, custos), visualização do traçado no mapa nativo e histórico paginado rápido preservando SQLite aditivo.
- **Fora de escopo:** câmeras e gravação de vídeo (`0.9.2`).
- **Critério de pronto no Song Pro:** gravar, encerrar e revisar viagens reais (curtas e longas) com traçado no mapa e totais coerentes com o odômetro/consumo do carro.

### 0.9.2 — Câmeras 360° & Motor de Gravação Local (AVM / DVR) · ⏳ Planejada
- **Objetivo:** acessar as câmeras reais do veículo e construir o motor local de gravação contínua (DVR) em loop com gerenciamento seguro de armazenamento.
- **Conexão:** cria o pipeline de vídeo/gravação que o Modo Sentinela (`0.9.3`) vai reutilizar.
- **Escopo fechado:** pesquisa isolada em `*.lab.*` → integração real com `IBYDAutoPanoService` / `bydcameramanager` / `IBYDCDRService` → visualização rápida no app + gravação em loop com limite de disco → remoção do `lab/`.
- **Fora de escopo:** detecção de eventos estacionado e corte por bateria (`0.9.3`).
- **Critério de pronto no Song Pro:** visualizar câmeras ao vivo e gravar/reproduzir clipes locais com rotação automática sem travar a central.

### 0.9.3 — Modo Sentinela · ⏳ Planejada
- **Objetivo:** monitorar o veículo estacionado 100% offline, gravando clipes automáticos em eventos suspeitos sem drenar a bateria.
- **Conexão:** une o motor de gravação da `0.9.2` ao `LocalAutomationEngine`, `ValetManager` e sensores de porta/carroceria já validados.
- **Escopo fechado:** ativação manual/automática em `P`, gravação por gatilho (porta/impacto/movimento), corte automático por nível mínimo de bateria (HV/12V) e galeria local de eventos.
- **Fora de escopo:** envio de alertas remotos pela internet (`0.9.4`).
- **Critério de pronto no Song Pro:** disparar evento simulado em `P`, salvar clipe identificado com timestamp e encerrar automaticamente ao atingir o limite de proteção de bateria.

### 0.9.4 — BYD Cloud Opt-in, Ponte App Companheiro, Diagnóstico & Auto-Update · ⏳ Planejada
- **Objetivo:** habilitar recursos remotos opcionais em nuvem (travar/destravar remoto), abrir a ponte para app companheiro e entregar infraestrutura de diagnóstico e atualização in-app.
- **Conexão:** fecha a última frente funcional antes da Release Candidate (`0.9.5`), mantendo o núcleo 100% offline.
- **Escopo fechado:** integração **100% opt-in** com BYD Cloud (travar/destravar remoto), **Ponte App Companheiro** (iOS/Android), botão de **Diagnóstico/Feedback** para envio limpo de logs e **Auto-Update** dentro do próprio app.
- **Fora de escopo:** obrigar login ou internet para qualquer função local do BYD Max.
- **Critério de pronto no Song Pro:** executar travamento/destravamento remoto opt-in com feedback de estado, gerar pacote de feedback sem dados sensíveis, detectar/baixar uma release de teste e manter 100% do app funcional offline.

### 0.9.5 — Release Candidate (Estabilização & Polimento de Campo) · ⏳ Planejada
- **Objetivo:** validar o aplicativo completo no uso diário real com zero features novas, focando exclusivamente em estabilidade, performance e correção de bugs.
- **Conexão:** garante que a `1.0.0` saia sem regressões das linhas `0.8.x` e `0.9.x`.
- **Escopo fechado:** correção de bugs de campo, otimização para **60 fps** constantes, estabilidade de sleep/wake (ACC OFF/ON), Bluetooth, cluster e memória em viagens longas.
- **Fora de escopo:** qualquer funcionalidade nova.
- **Critério de pronto no Song Pro:** uso contínuo em viagens reais sem crashes, sem tela preta no cluster e com recuperação limpa após sleep/wake e chamadas.

### 1.0.0 — Versão Final Estável · ⏳ Planejada
- **Objetivo:** entregar a versão final estável pronta para uso diário e distribuição, com código limpo, documentação completa e Manual Técnico fechado.
- **Conexão:** fechamento oficial da jornada `0.5.0 → 1.0.0`.
- **Escopo fechado:** revisão final de documentação (`README.md`, `CHANGELOG.md`, Manual Técnico), build release verificado e tag `v1.0.0`.

## Pós-1.0

### 1.1.0 — IA no Carro & Evolução do App Companheiro (iOS/Android) · ⏳ Planejada
- **Objetivo:** adicionar assistente de IA no carro (voz/telemetria/rotinas) e expandir a experiência do app companheiro móvel sobre a base estável da `1.0.0`.
