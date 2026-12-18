# ROADMAP.md — Marcos do BYD Max

Este arquivo acompanha o status dos marcos principais do **BYD Max**. Detalhes técnicos de cada entrega concluída ficam registrados em [`CHANGELOG.md`](CHANGELOG.md).

## Marcos Concluídos

- **0.6.5 (código 36)** — ✅ Concluída: fechamento dos controles físicos (regeneração 2–3, ocultação adaptativa de e-Pedal, rotação com feedback `~3 s`), SQLite v4, motor de automação local offline subordinado ao `SafetyGate` e base do Modo Valet com PIN local (SHA-256 + salt). Ver [`CHANGELOG.md`](CHANGELOG.md).
- **0.6.6 (código 37)** — ✅ Concluída: otimização do pipeline HAL e polling com base nos logs reais do Song Pro, `DmiPowertrainMapper` com card de Fluxo DM-i, bateria precisa (`0,1%`), TPMS reativo (`kPa`/`PSI`) e correções de exportação na Engenharia. Ver [`CHANGELOG.md`](CHANGELOG.md).
- **0.6.7 (código 38)** — ✅ Concluída: expansão enxuta do Modo Valet com raio da Safe Zone (1–10 km e alertas ≤ 2 km / ≥ 8 km), limite de velocidade (40–80 km/h, 60 km/h recomendado) com registro de picos/excedentes em migração aditiva SQLite v5 e tela ativa minimalista dedicada (tema preto/branco) com saída protegida por PIN. Ver [`CHANGELOG.md`](CHANGELOG.md).
- **0.7.0 (código 39)** — ✅ Concluída: ADB Bootstrap Local (`127.0.0.1:5555`) em Kotlin + Compose com par de chaves RSA privado, backoff exponencial e `SafetyGate`, além de refinamentos em recarga AC DM-i e rótulos do Modo Valet. Ver [`CHANGELOG.md`](CHANGELOG.md).
- **0.7.1 (código 40)** — ✅ Concluída: ajustes de precisão GPS (≤ 50 m), pré-requisitos de localização e alerta visual de excesso de velocidade no Modo Valet; daemon privilegiado `app_process64`, IPC local autenticado por token efêmero, controlador idempotente `AutoContainer` (16/17/18 + whitelist estrita + watchdog 6 s) e painel Kotlin + Compose. Ver [`CHANGELOG.md`](CHANGELOG.md) e [`docs/CLUSTER_DAEMON.md`](docs/CLUSTER_DAEMON.md).

- **0.7.2 (código 41)** — ✅ Concluída com Automação v2, SQLite v6 e restauração do cluster. Ver [`CHANGELOG.md`](CHANGELOG.md).
- **0.7.3 (código 42)** — ✅ Concluída: sistema completo de Skins do Cluster Secundário (`displayId = 2`, 640×360 dp), Grade de Calibração com Safe Area ao vivo, Modo Kart (`0–100 km/h` / Força G) e painel de controle Compose com hot-swap sem reiniciar o daemon. Ver [`CHANGELOG.md`](CHANGELOG.md).

## Próximos Marcos

- **0.7.6 / 0.8.1** — ⏳ Planejadas camadas de fundo no `ClusterSkinHost` para CarPlay (`0.7.6`) e Mapa (`0.8.1`).
- **1.2.0** — ⏳ Planejada: Modo Sentinela, gravação de câmera e gravação de microfone interno (fora do escopo da linha 0.7.x).
