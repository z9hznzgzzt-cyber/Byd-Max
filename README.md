# BYD Max (`v0.7.3` · code `42`)

Painel automotivo, telemetria em tempo real, automações locais e projeção no cluster secundário 100% offline para centrais BYD DiLink 3.0.
Validado fisicamente no BYD Song Pro DM-i 2025 (Android 10 / API 29, ARM64), sem GMS e sem dependências em nuvem.

## O que já funciona na 0.7.3

- **Telemetria BYDAuto:** fluxo DM-i, bateria precisa (`XX,X%`), autonomias, consumo, TPMS reativo (`kPa`/`PSI`), Energy Center e histórico local de viagens.
- **Controles adaptativos:** climatização (A/C), vidros, luz interna, rotação da central e nível de regeneração subordinados ao `SafetyGate`.
- **ADB local (`127.0.0.1:5555`):** bootstrap em Kotlin + Compose com par de chaves RSA privado para permissões, brilho e daemon local.
- **Automação v2 em 2º plano + Modo Valet:** regras offline com gatilhos/condições E/OU, GPS local em SQLite v6 e Valet com PIN (SHA-256 + salt) e Safe Zone.
- **Áudio e MediaCenter BYD:** controle de volume por stream e seleção/reprodução de fontes nativas (rádio, Bluetooth e USB).
- **Cluster secundário (`1280×480`):** 4 skins Compose (Minimalista, Sport Dual-Dial, Telemetria Clean e Modo Kart), TPMS, troca de página pelo volante (`87`/`88`), Grade de Calibração com Safe Area e retorno seguro `18 → 0`.
- **Diagnóstico de garagem:** modo Engenharia local com captura de eventos, sondas controladas e exportação em ZIP.

## Próximos passos

A evolução planejada está detalhada em [`ROADMAP.md`](ROADMAP.md):

- **`0.7.4`** Lab do Cluster (IntercomSdk / canal 8) → **`0.7.5–0.7.6`** CarPlay (camada de fundo no cluster)
- **`0.8.x`** Câmeras e Mapa → **`0.9.0`** migração total para Jetpack Compose → **`1.0.0`** consolidação

## Build e links

Validação padrão de release (branch, versão, diff, ausência de `BydPermissionContext`, testes unitários e Lint):

```powershell
.\android-dev.ps1 -Release
```

- Histórico completo de versões: [`CHANGELOG.md`](CHANGELOG.md)
- Marcos e planejamento: [`ROADMAP.md`](ROADMAP.md)
- Contrato de engenharia e regras do projeto: [`AGENTS.md`](AGENTS.md)
