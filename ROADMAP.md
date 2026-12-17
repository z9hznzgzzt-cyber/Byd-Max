# ROADMAP.md — Marcos do BYD Max

Este arquivo acompanha o status dos marcos principais do **BYD Max**. Detalhes técnicos de cada entrega concluída ficam registrados em [`CHANGELOG.md`](CHANGELOG.md).

## Marcos Concluídos

- **0.6.5 (código 36)** — ✅ Concluída: fechamento dos controles físicos (regeneração 2–3, ocultação adaptativa de e-Pedal, rotação com feedback `~3 s`), SQLite v4, motor de automação local offline subordinado ao `SafetyGate` e base do Modo Valet com PIN local (SHA-256 + salt). Ver [`CHANGELOG.md`](CHANGELOG.md).
- **0.6.6 (código 37)** — ✅ Concluída: otimização do pipeline HAL e polling com base nos logs reais do Song Pro, `DmiPowertrainMapper` com card de Fluxo DM-i, bateria precisa (`0,1%`), TPMS reativo (`kPa`/`PSI`) e correções de exportação na Engenharia. Ver [`CHANGELOG.md`](CHANGELOG.md).
- **0.6.7 (código 38)** — ✅ Concluída: expansão enxuta do Modo Valet com raio da Safe Zone (1–10 km e alertas ≤ 2 km / ≥ 8 km), limite de velocidade (40–80 km/h, 60 km/h recomendado) com registro de picos/excedentes em migração aditiva SQLite v5 e tela ativa minimalista dedicada (tema preto/branco) com saída protegida por PIN. Ver [`CHANGELOG.md`](CHANGELOG.md).

## Próximos Marcos

- **1.2.0** — ⏳ Planejada: Modo Sentinela, gravação de câmera e gravação de microfone interno (fora do escopo da linha 0.6.x).
