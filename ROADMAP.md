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

## Fase 1 — Projeção, CarPlay & Cluster Tela Cheia (`0.7.x`)

### 0.7.7 — Ecossistema CarPlay Integrado (`Byd-Max` + `CarPlay4BydMax`) · 🚧 Em andamento
- **Objetivo:** substituir o fluxo fragmentado da `0.7.6` por uma tela direta e simples de CarPlay dentro do BYD Max, conectada ao app companheiro `CarPlay4BydMax` (GPL-3.0 isolado).
- **Conexão:** evolui a ponte validada da `0.7.6` e entrega o contrato IPC (`ICarPlayBridgeV1`) + hook `setClusterTarget` que a `0.7.8` e a `0.7.9` vão usar.
- **Escopo fechado:** cliente AIDL `ICarPlayBridgeV1` (`signature`), seletor multi-provedor (`CarPlay4BydMax`, `DiPlay`, nativo ou pacote customizado), tela de acesso direto com configurações essenciais e restauração segura de `carplayserv`/BT.
- **Fora de escopo:** remoção das barras nativas Qt do cluster (`0.7.8`) e novas skins do cluster (`0.7.9`).
- **Critério de pronto no Song Pro:** abrir/conectar o `CarPlay4BydMax` direto pelo BYD Max, alternar provedor e restaurar o CarPlay nativo + Bluetooth sem reboot.

### 0.7.8 — Cluster Tela Cheia Real (`.rcc` próprio + Rollback) · ⏳ Planejada
- **Objetivo:** eliminar as barras superior e inferior nativas do Qt no painel `1280×480` do Song Pro de forma segura e reversível.
- **Conexão:** destrava o canvas `1280×480` 100% livre para a `0.7.9` e para o mapa nativo da `0.8.0`.
- **Escopo fechado:** laboratório isolado em `*.lab.*` → build/aplicação do `.rcc` próprio → backup + rollback determinístico para o `.rcc` OEM → limpeza total do `lab/`.
- **Fora de escopo:** novas skins, computador de bordo ou vídeo do CarPlay no cluster (`0.7.9`).
- **Critério de pronto no Song Pro:** projeção em `1280×480` sem barras nativas Qt e retorno garantido ao estado de fábrica após fechar ou reiniciar.

### 0.7.9 — Experiência Completa do Cluster em Tela Cheia · ⏳ Planejada
- **Objetivo:** aproveitar 100% da área livre do cluster combinando CarPlay, mostradores e computador de bordo em modos personalizados.
- **Conexão:** junta o `CarPlay4BydMax` (`0.7.7`) com a tela cheia real (`0.7.8`), fechando a linha `0.7.x`.
- **Escopo fechado:** projeção de vídeo/mapa do CarPlay no `backgroundLayer` do cluster, modos híbridos (mostradores + CarPlay juntos), retorno do Computador de Bordo no painel e novas skins/modos em tela cheia.
- **Fora de escopo:** mapa nativo sem GMS (`0.8.0`) e redesign da tela central (`0.9.0`).
- **Critério de pronto no Song Pro:** alternar em tempo real entre modos puros, híbrido (mostrador + mapa CarPlay) e Computador de Bordo em tela cheia sem piscar nem travar.

## Fase 2 — Mapa Nativo, Viagens, Launcher, Segurança & Cloud Opt-in (`0.8.x`)

### 0.8.0 — Mapa Nativo sem GMS & Navegação Integrada · ⏳ Planejada
- **Objetivo:** oferecer mapa e navegação 100% offline/sem GMS na central e no cluster, servindo também de base de localização para o resto do app.
- **Conexão:** aproveita o cluster tela cheia da `0.7.8–0.7.9` e cria a infraestrutura de mapa/traçado que `0.8.1` (Viagens) e `safe_zones` (Automações) consomem.
- **Escopo fechado:** mapa nativo sem GMS na central, projeção no cluster (Canais `20`/`21` + `backgroundLayer`), busca/seleção visual de locais para `safe_zones` das Automações e gravação do traçado real das viagens.
- **Fora de escopo:** reescrita da tela de histórico/métricas de Viagens (`0.8.1`).
- **Critério de pronto no Song Pro:** traçar rota e exibir mapa sem GMS na central/cluster, criar uma `safe_zone` pelo mapa e gravar um trajeto real sem perda de pontos.

### 0.8.1 — Nova Engenharia de Viagens · ⏳ Planejada
- **Objetivo:** refazer toda a engenharia da tela e do motor de Viagens com métricas confiáveis, desempenho estável e visualização sobre o mapa nativo.
- **Conexão:** consome diretamente o traçado gravado pelo motor da `0.8.0`.
- **Escopo fechado:** novo pipeline de gravação/resumo de viagens (EV vs. HEV, consumo, autonomia, custos), visualização do traçado no mapa nativo e histórico paginado rápido preservando SQLite aditivo.
- **Fora de escopo:** editor de apps, widgets ou redesign visual definitivo (`0.9.0`).
- **Critério de pronto no Song Pro:** gravar, encerrar e revisar viagens reais (curtas e longas) com traçado no mapa e totais coerentes com o odômetro/consumo do carro.

### 0.8.2 — Launcher: Novo Editor de Apps & Widgets de Terceiros · ⏳ Planejada
- **Objetivo:** transformar a tela inicial em um launcher completo com organização flexível de apps e suporte real a widgets Android de terceiros.
- **Conexão:** prepara a estrutura funcional da Home antes da reorganização visual da `0.9.0`.
- **Escopo fechado:** novo Editor de Apps (fixar, ordenar, ocultar, atalhos) e host de widgets de terceiros (`AppWidgetHost`) na tela inicial com redimensionamento básico e persistência.
- **Fora de escopo:** temas avançados, novos ícones e nova barra de tarefas (`0.9.0`).
- **Critério de pronto no Song Pro:** adicionar, atualizar e remover widgets de terceiros na Home e reorganizar apps mantendo tudo após reiniciar a central.

### 0.8.3 — Arquitetura Final de Configurações · ⏳ Planejada
- **Objetivo:** finalizar a organização funcional da tela de Configurações, eliminando opções soltas e separando claramente motorista de engenharia.
- **Conexão:** consolida todas as configurações acumuladas até a `0.8.2` em um mapa limpo antes das features de câmera/nuvem e do redesign.
- **Escopo fechado:** estrutura definitiva por categorias claras, controles técnicos/ADB/debug isolados em `Avançado`, busca/atalhos diretos e validação de estados reais.
- **Fora de escopo:** linguagem visual final e carro 3D (`0.9.0–0.9.1`).
- **Critério de pronto no Song Pro:** encontrar e alterar qualquer ajuste do app em até 2 toques, sem configurações duplicadas ou mortas.

### 0.8.4 — Câmeras 360° & Motor de Gravação Local (AVM / DVR) · ⏳ Planejada
- **Objetivo:** acessar as câmeras reais do veículo e construir o motor local de gravação contínua (DVR) com gerenciamento seguro de armazenamento.
- **Conexão:** cria o pipeline de vídeo/gravação que o Modo Sentinela (`0.8.5`) vai reutilizar.
- **Escopo fechado:** pesquisa isolada em `*.lab.*` → integração real com `IBYDAutoPanoService` / `bydcameramanager` / `IBYDCDRService` → visualização rápida no app + gravação em loop com limite de disco → remoção do `lab/`.
- **Fora de escopo:** detecção de eventos estacionado e alertas de intrusão (`0.8.5`).
- **Critério de pronto no Song Pro:** visualizar câmeras ao vivo e gravar/reproduzir clipes locais com rotação automática sem travar a central.

### 0.8.5 — Modo Sentinela (Segurança Estacionado) · ⏳ Planejada
- **Objetivo:** monitorar o veículo estacionado 100% offline, gravando clipes automáticos em eventos suspeitos sem drenar a bateria.
- **Conexão:** une o motor de gravação da `0.8.4` ao `LocalAutomationEngine`, `ValetManager` e sensores de porta/carroceria já validados.
- **Escopo fechado:** ativação manual/automática em `P`, gravação por gatilho (porta/impacto/movimento), corte automático por nível mínimo de bateria (HV/12V) e galeria local de eventos.
- **Fora de escopo:** envio de alertas remotos pela internet (`0.8.6`).
- **Critério de pronto no Song Pro:** disparar evento simulado em `P`, salvar clipe identificado com timestamp e encerrar automaticamente ao atingir o limite de proteção de bateria.

### 0.8.6 — Backend BYD Cloud Opt-in & Ponte para App Companheiro (iOS/Android) · ⏳ Planejada
- **Objetivo:** habilitar recursos remotos que dependem de nuvem (como travar/destravar o carro) e abrir a ponte de comunicação para um app companheiro iOS/Android, mantendo o núcleo 100% offline.
- **Conexão:** fecha a última frente funcional antes da Fase 3 de redesign e estabilização.
- **Escopo fechado:** integração **100% opt-in** com BYD Cloud (travar/destravar e comandos remotos), sincronização opcional de status/alertas do Sentinela (`0.8.5`) e contrato de API para o app companheiro iOS/Android.
- **Fora de escopo:** obrigar login ou internet para qualquer função local do BYD Max.
- **Critério de pronto no Song Pro:** executar travamento/destravamento remoto opt-in com feedback de estado e manter 100% do app funcional com Wi-Fi/dados desligados.

## Fase 3 — Linguagem de Design, 3D, Multi-Tela & Produto Final (`0.9.x` → `1.0.0`)

### 0.9.0 — Redesign Total em Jetpack Compose & Linguagem de Design · ⏳ Planejada
- **Objetivo:** unificar todo o aplicativo na linguagem de design automotiva definitiva, eliminando o legado XML/Java e toda a desorganização acumulada.
- **Conexão:** parte de 100% das funcionalidades prontas (`0.7.x` e `0.8.x`) para redesenhar uma única vez sem retrabalho.
- **Escopo fechado:** congelamento do `UI_SPEC.md` + mockups aprovados com ficha em `dp`, migração total para Compose, **nova barra de tarefas**, **novos ícones**, Splash Screen e onboarding ADB não-bloqueante, com validação visual prévia no `BYD_12_8.avd`.
- **Fora de escopo:** novas integrações de hardware/HAL e modelo 3D (`0.9.1`).
- **Critério de pronto no Song Pro:** todas as telas migradas em Compose coerentes com os mockups, 0 telas legadas XML visíveis e navegação limpa dirigindo.

### 0.9.1 — Carro em 3D & Personalização Avançada · ⏳ Planejada
- **Objetivo:** elevar a experiência visual com controles/configurações sobre o modelo 3D do carro e personalização profunda de aparência.
- **Conexão:** constrói diretamente sobre o Design System Compose congelado na `0.9.0`.
- **Escopo fechado:** tela interativa de configuração/controles com o **carro em 3D**, mais temas, mais cores e novos mostradores (velocímetros/painéis).
- **Fora de escopo:** alterações estruturais de HAL ou novas automações.
- **Critério de pronto no Song Pro:** modelo 3D fluido com resposta real ao estado de portas/vidros/luzes/clima e troca instantânea de temas, cores e mostradores.

### 0.9.2 — Multi-Tela, Diagnóstico de Comunidade & Auto-Update · ⏳ Planejada
- **Objetivo:** preparar o BYD Max para outros motoristas e outros modelos BYD, com suporte a diferentes telas, envio fácil de logs e atualização dentro do próprio app.
- **Conexão:** entrega a infraestrutura de distribuição e suporte antes da Release Candidate.
- **Escopo fechado:** testes e ajustes em outros tamanhos de tela e orientações (`10,1"` a `15,6"`, Horizontal/Vertical, EV e DM-i), **botão de Diagnóstico/Feedback** para motoristas enviarem logs com 1 toque e **botão de Atualização dentro do próprio app** (verificação de release + download/instalação segura).
- **Fora de escopo:** novas features de cabine ou cluster.
- **Critério de pronto no Song Pro:** validar rotação Horizontal/Vertical sem cortes, gerar pacote de feedback limpo (sem dados sensíveis) e detectar/baixar uma release de teste pelo updater in-app.

### 0.9.5 — Release Candidate (Estabilização & Polimento de Campo) · ⏳ Planejada
- **Objetivo:** validar o aplicativo completo no uso diário real com zero features novas, focando exclusivamente em estabilidade, performance e correção de bugs.
- **Conexão:** garante que a `1.0.0` saia sem regressões da linha `0.9.x`.
- **Escopo fechado:** correção de bugs de campo, otimização para 60 fps constantes, estabilidade de sleep/wake (ACC OFF/ON), Bluetooth, cluster e memória em viagens longas.
- **Fora de escopo:** qualquer funcionalidade nova.
- **Critério de pronto no Song Pro:** uso contínuo em viagens reais sem crashes, sem tela preta no cluster e com recuperação limpa após sleep/wake e chamadas.

### 1.0.0 — BYD Max 1.0 (Versão Final Estável) · ⏳ Planejada
- **Objetivo:** entregar a versão final estável pronta para uso diário e distribuição, com código limpo, documentação completa e Manual Técnico consolidado.
- **Conexão:** fechamento oficial da jornada `0.5.0 → 1.0.0`.
- **Escopo fechado:** revisão final de documentação (`README.md`, `CHANGELOG.md`, Manual Técnico), build release verificado e tag `v1.0.0`.

## Pós-1.0

### 1.1.0 — IA no Carro & Evolução do App Companheiro (iOS/Android) · ⏳ Planejada
- **Objetivo:** adicionar assistente de IA no carro (voz/telemetria/rotinas) e expandir a experiência do app companheiro móvel sobre a base estável da `1.0.0`.
