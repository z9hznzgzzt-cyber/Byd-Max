# AGENTS.md — Contrato de Engenharia do BYD Max

Este arquivo define apenas o **contrato vigente e as regras permanentes** do projeto **BYD Max** (`C:\BYD-Max\Projeto`). Histórico de mudanças fica em `CHANGELOG.md`; planejamento futuro fica em `ROADMAP.md`.

---

## 1. Stack, Branches e Limites Arquiteturais

- **Stack e Fronteira XML vs. Jetpack Compose (Opção A):**
  - **Zero GMS** (sem Google Play Services) e **offline-first** para todas as funções essenciais (Android 10 / API 29 / DiLink 3.0).
  - **Opção A (fronteira oficial):** manter telas e fluxos legados em **Java + XML** até o redesign dedicado; construir **novos módulos e telas isoladas em Kotlin + Jetpack Compose** (com tema `DashboardTheme` compartilhado e sem misturar reescrita de telas legadas).
- **Isolamento de branches:**
  - `feature/*`: código limpo, multi-veículo e testável em modo Simular. **Nunca** adicionar `BydPermissionContext` em `feature/*`, **nunca** tocar em branches `car/*` e **não** gerar APK por padrão.
  - `car/*`: reservada para integração específica do veículo (`BydPermissionContext`, deploy e coleta em campo via `car-deploy.ps1`).
- **Multi-veículo e Universalidade:**
  - Usar `VehicleCapabilities` (`EXIST_*` e tipo de motorização EV vs. DM-i/PHEV) para ativar ou ocultar recursos dinamicamente. Nunca introduzir hardcodes exclusivos de um único modelo BYD.
  - Preservar compatibilidade com orientações **Horizontal e Vertical** e diferentes tamanhos de tela (`10,1"` a `15,6"`).
- **Segurança de repositório:** nunca commitar credenciais, chaves privadas ou certificados MFi (`.p7b`/`.pk8`).

---

## 2. Segurança, Automação e Modo Valet

- **`SafetyGate` (inviolável):** ações físicas de carroceria, vidros e rotação exigem modo Real, marcha `P` e velocidade HAL `== 0` com leitura recente (`<= 1 s`). Nunca disparar em movimento ou em modo Simular.
- **`LocalAutomationEngine`:**
  - 100% offline e sempre subordinado ao `SafetyGate`.
  - Guardrails obrigatórios: toggle mestre desligado por padrão, `enabled = 1` e `dry_run = 0` por padrão em novas AutomationPlan, `cooldown_sec >= 60`, histerese Haversine em `safe_zones` e auditoria em `automation_log`.
- **`ValetManager`:**
  - PIN (4–6 dígitos) armazenado exclusivamente com hash **SHA-256 + salt de 16 bytes** (nunca texto puro).
  - Quando ativo, bloqueia Engenharia/Sonda, Configurações/ADB, edição de Automações e Controles de Carroceria/Energia. Só executa regras habilitadas e autorizadas explicitamente no Valet, registrando métricas da sessão em `valet_sessions`.

---

## 3. Persistência (SQLite)

- **Schema atual:** versão **6** (`safe_zones`, `automation_rules`, `automation_log`, `valet_sessions` com limites e excedentes).
- Toda migração futura deve ser **estritamente aditiva** (`CREATE TABLE IF NOT EXISTS` / `ALTER TABLE`), preservando 100% dos dados existentes e coberta por teste unitário de migração.

---

## 4. Pipeline HAL, Modelo DM-i e Engenharia

- **Barramento único:** UI, widgets, cluster, automações e viagens devem observar o estado reativo compartilhado (evitar polling duplicado por tela/widget).
- **Callbacks:**
  - Usar `onDataEventChanged` como fonte única no fluxo padrão; manter `onDataChanged` apenas atrás de flag de auditoria desligada por padrão.
  - Usar `registerListener(listener, int[])` nos devices suportados, excluindo `setting.push.-1728052840` fora do modo engenharia.
  - Aplicar *coalescing/deadband* pré-fila nos sinais de alta taxa: `bodywork.push.300941320` (`Δ >= 1,0°` ou `<= 10 Hz`), `bodywork.push.300941336` (`Δ >= 4` ou `<= 10 Hz`) e `charging.push.1145045016` (`Δ >= 1,0 A` ou `<= 10 Hz`).
- **Polling:**
  - Auto-suspender na sessão qualquer getter após **3 falhas consecutivas** de sentinela (`65535`) ou erro SDK (`-10011`, `-10013`).
  - Manter getters estáticos/cobertos por push em `<= 0,5 Hz` (sem atrasar leituras sob demanda do `SafetyGate`).
  - Usar `gearbox.getCurrentGear()` apenas como fallback de `gearbox.getGearboxAutoModeType()`.
- **Normalização e Domínio DM-i (`DmiPowertrainMapper`):**
  - `engine.getEngineSpeed()`: normalizar sentinela `8191` (`0x1FFF`) para `0 RPM (EV)`, sem contabilizar falha nem marcar `INDISPONIVEL`.
  - `statistic.getRemainingBatteryPower() / 10.0`: fonte preferencial de SOC com 1 casa decimal (`fallback`: `getSOCBatteryPercentage()`).
  - `batteryPowerKw = (hvVolt * hvCurrent) / 1000.0` (janela ~1 s); `charging.push.1186988040` (corrente motor de tração) deve ficar isolada dessa conta.
  - `iceWheelPowerKw = max(0, enginePowerKw - batteryPowerKw)` quando acoplado (`ENERGY_STATE ∈ {8, 12}`); `0` em EV/desacoplado.
  - `ENERGY_STATE (873463832)`: `2` EV, `5` Regen EV, `30` HEV Série, `15` Regen HEV, `8` HEV Paralelo, `12` HEV Direto + Carga, `32` Transição (debounce `750 ms`).
- **Engenharia e Exportação ZIP:**
  - Pushes orientados a evento (`tyre.*`, `light.*`, `audio.*`, `ac.*`, `gearbox.692060194`, `setting.606076973`, `energy.{555745294,874512420,874512424}`) têm `eventDriven = true` e nunca expiram como `DESATUALIZADO`.
  - Garantir `flush()`/`close()` antes de compactar `sinais.csv` e `falhas.csv` (`> 0 bytes`) e truncamento seguro por seção em `resumo-ia.txt` preservando linhas completas e JSON de `callbacks` válido.

---

## 5. Governança de Documentação e Validação

- **`ROADMAP.md`:** ao iniciar um marco, marcar como `🚧 Em andamento`; ao concluir, mudar para `✅ Concluída` em formato resumido (sem apagar) e apontar para o `CHANGELOG.md`. Não adicionar hotfixes (`-fix.x`) ao roadmap.
- **`CHANGELOG.md`:** registrar todas as entregas, correções, hotfixes e validações em campo.
- **`README.md`:** manter focado na usabilidade atual, recursos ativos e uso de `android-dev.ps1` / `car-deploy.ps1`.
- **`AGENTS.md`:** manter enxuto; atualizar apenas quando mudar uma regra permanente ou contrato de arquitetura.
- **Validação obrigatória antes de concluir qualquer tarefa:**
  - Executar `.\android-dev.ps1 -Release` (sem `-Apk`) como fechamento padrão pré-commit, garantindo verificação de branch/versão, `git diff --check`, ausência de `BydPermissionContext` em `feature/*`, **testes unitários + Lint 100% verdes**.
  - Entregar commits limpos, resumo objetivo dos arquivos alterados e comando de push.
