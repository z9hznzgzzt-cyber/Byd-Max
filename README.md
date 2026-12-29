# BYD Max (`v0.8.1` · code `50`)

Painel automotivo, telemetria em tempo real, automações locais, suíte ADB e projeção no cluster secundário 100% offline para centrais BYD DiLink 3.0.
Validado fisicamente no BYD Song Pro DM-i 2025 (Android 10 / API 29, ARM64), sem GMS e sem dependências em nuvem.

## O que já funciona na 0.8.1

- **Temas Globais, Papel de Parede & Configurações em Compose (`0.8.1`):** temas `Automático`, `Dia` e `Noite` com acabamento `Padrão` / `Vidro`, 4 papéis de parede WebP reais (`Aurora`, `Costa`, `Estúdio`, `Praia`) + `Puro` e galeria com blur pré-cacheado em 60 fps, nova tela **Configurações** Master-Detail em 2 colunas (aposentando o XML legado), **4 famílias diferenciadas de botões**, telas `CarPlay` e `Cluster` redesenhadas com miniaturas visuais (`Minimal`, `Dual`, `CarPlay`, `Híbrido`) e preservação permanente da barra nativa do DiLink (`WindowInsets.navigationBars`).

- **Design System Compose (`UI_SPEC.md`) e Novo Shell:** `BydWindowSizeClass` (`10,1"`–`15,6"` + `EXIST_ROTATION`), `GlassCard`/`InnerSurfaceTile`/`GlassCapsule`, `coloredAmbientGlow`, `tactilePressScale`, barra superior limpa (EV `%` vs. Híbrido autonomia combinada, ícone de bateria verde só carregando, nome do dispositivo CarPlay/BT, ícones modernos em `Canvas`), barra inferior flutuante em 3 cápsulas (fila única no retrato com termômetro), Início limpa pronta para widgets (`0.8.3`) e tela cheia **Bem-vindo ao BYD Max**.

- **Telemetria BYDAuto:** fluxo DM-i, bateria precisa (`XX,X%`), autonomias, consumo, TPMS reativo (`kPa`/`PSI`), Energy Center e histórico local de viagens.
- **Controles adaptativos:** climatização (A/C), vidros, luz interna, rotação da central e nível de regeneração subordinados ao `SafetyGate`.
- **Suíte ADB local (`127.0.0.1:5555`):** bootstrap RSA em Kotlin + Compose, permissões automáticas, controle de brilho, recuperação `100f` e checklist de diagnóstico.
- **Automação v2 em 2º plano + Modo Valet:** regras offline com gatilhos/condições E/OU, GPS local em SQLite v6 e Valet com PIN (SHA-256 + salt) e Safe Zone.
- **Áudio e MediaCenter BYD:** controle de volume por stream e seleção/reprodução de fontes nativas (rádio, Bluetooth e USB).
- **Cluster secundário (`1280×480` / `1920×720`):** Tela Cheia Real com `.rcc` próprio (`BYDMax07.rcc` + `OEMRestore01.rcc` e rollback OEM), 5 temas unificados (`Minimalista`, `Clássico Digital`, `Dual` normal/compacto, `Híbrido` e `CarPlay`), Computador de Bordo pelos botões do volante, projeção de vídeo/mapa do CarPlay (`stream 111` em escala `100%`) + Turn-by-Turn no `backgroundLayer`, personalização por tema, whitelist blindada e retorno idempotente `18 → 0`.
- **Ecossistema Apple CarPlay (`ICarPlayBridgeV1`):** seção própria de Apple CarPlay em 2 telas (`UI_SPEC.md`) integrada ao app companheiro `CarPlay4BydMax` (`com.bydmax.carplay`, IPC `signature`), sincronização de preferências com reconexão segura sob confirmação, proteção de `carplayserv` e restauração segura do CarPlay original + Bluetooth (zero código GPL-3.0 no `Byd-Max`).
- **Diagnóstico de garagem:** modo Engenharia local com captura de eventos, sondas controladas e exportação em ZIP.

## Ecossistema e próximos passos

O planejamento detalhado em versões curtas até a **`1.0.0`** está em `ROADMAP.md`:

- **Fase 1 (`0.7.9` concluída → `0.7.10` em andamento):** cluster completo em tela cheia (5 temas + CarPlay `backgroundLayer` + Computador de Bordo + seção Apple CarPlay dedicada) seguido pelo polimento em campo e integração ADB no `CarPlay4BydMax`.
- **Fase 2 (`0.8.0` → `0.8.6`):** Mapa nativo sem GMS, nova engenharia de Viagens, Editor de Apps + Widgets de terceiros, Configurações finais, Câmeras 360°/DVR, Modo Sentinela e BYD Cloud opt-in.
- **Fase 3 (`0.9.0` → `1.0.0`):** Redesign total em Compose, Carro em 3D, multi-tela, Diagnóstico/Feedback, Auto-Update, Release Candidate (`0.9.5`) e versão estável **`1.0.0`**.

## Build, validação e links

Iteração rápida (testes focados no módulo alterado):

```powershell
.\gradlew.bat :app:compileDebugKotlin :app:testDebugUnitTest --tests "com.bydmax.app.<modulo>.*"
```

Fechamento completo de versão (branch, versão, diff, ausência de `BydPermissionContext`, suite completa de testes e Lint):

```powershell
.\android-dev.ps1 -Release
```

- Histórico completo de versões: `CHANGELOG.md`
- Marcos e escopo até a 1.0.0: `ROADMAP.md`
- Contrato de engenharia e regras permanentes: `AGENTS.md`
