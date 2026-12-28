# BYD Max (`v0.7.8` · code `47`)

Painel automotivo, telemetria em tempo real, automações locais, suíte ADB e projeção no cluster secundário 100% offline para centrais BYD DiLink 3.0.
Validado fisicamente no BYD Song Pro DM-i 2025 (Android 10 / API 29, ARM64), sem GMS e sem dependências em nuvem.

## O que já funciona na 0.7.8

- **Telemetria BYDAuto:** fluxo DM-i, bateria precisa (`XX,X%`), autonomias, consumo, TPMS reativo (`kPa`/`PSI`), Energy Center e histórico local de viagens.
- **Controles adaptativos:** climatização (A/C), vidros, luz interna, rotação da central e nível de regeneração subordinados ao `SafetyGate`.
- **Suíte ADB local (`127.0.0.1:5555`):** bootstrap RSA em Kotlin + Compose, permissões automáticas, controle de brilho, recuperação `100f` e checklist de diagnóstico.
- **Automação v2 em 2º plano + Modo Valet:** regras offline com gatilhos/condições E/OU, GPS local em SQLite v6 e Valet com PIN (SHA-256 + salt) e Safe Zone.
- **Áudio e MediaCenter BYD:** controle de volume por stream e seleção/reprodução de fontes nativas (rádio, Bluetooth e USB).
- **Cluster secundário (`1280×480` / `1920×720`):** Tela Cheia Real com `.rcc` próprio (`BYDMax07.rcc` + `OEMRestore01.rcc` e rollback OEM), tela `SecondaryDisplayScreen` simplificada no padrão `UI_SPEC.md`, **Mostrador Minimalista** definitivo (barra superior com porta aberta, marcha, Eco/Sport, EV/Só EV/HEV, temperatura e setas; velocidade tabular com `km/h` ao lado; barra de energia com marcador do zero; card vítreo adaptativo híbrido/elétrico), Grade de Calibração com Safe Area, whitelist blindada e retorno idempotente `18 → 0`.
- **Ponte CarPlay opcional:** integração inicial para provedor externo (`DiPlay`) com proteção de `carplayserv` e restauração segura do CarPlay original + Bluetooth (sem código GPL-3.0 no `Byd-Max`).
- **Diagnóstico de garagem:** modo Engenharia local com captura de eventos, sondas controladas e exportação em ZIP.

## Ecossistema e próximos passos

O planejamento detalhado em versões curtas até a **`1.0.0`** está em `ROADMAP.md`:

- **Fase 1 (`0.7.7` e `0.7.9`):** integração com o app companheiro [`CarPlay4BydMax`](https://github.com/z9hznzgzzt-cyber/CarPlay4BydMax) via IPC (`ICarPlayBridgeV1` — `0.7.7`) e modos híbridos em tela cheia (Mostradores + CarPlay + Computador de Bordo — `0.7.9`).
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
