# AGENTS.md — Guia de Arquitetura e Desenvolvimento do BYD Max (DiLink 3.0)

Este documento consolida o contexto técnico do repositório **Byd-Max**, as decisões de produto e arquitetura para a central **BYD DiLink 3.0**, a solução para telemetria nativa da BYD e as tarefas imediatas para o Codex.

## 1. Estado Atual do Projeto (`v0.4.0` — commit `b69d871`)

- **Repositório:** `https://github.com/z9hznzgzzt-cyber/Byd-Max`
- **Veículo-alvo principal:** BYD Song Pro 2025 (central **DiLink 3.0**, Android 10).
- **Configuração Gradle (`app/build.gradle`):** `namespace 'com.bydmax.app'`, `minSdk 26`, `targetSdk 33`, `compileSdk 35`, Jetpack Compose sob *feature flag* (`DashboardFeatureFlags.kt`) + layouts XML responsivos (`layout/` e `layout-w720dp/`).
- **O que já existe na `v0.4.0`:**
  - `MainActivity.java` (estendendo `ComponentActivity`): modo imersivo, velocímetro via `LocationManager`, modo demonstração, histórico local em `SharedPreferences`, catálogo de apps, diagnóstico com `manager.getDisplays()` e botão copiar relatório.
  - `BydTelemetryProbe.java`: sondagem inicial em thread separada com desembrulhamento de exceções (atualmente testando apenas `BYDAutoStatisticDevice`).
  - `dashboard_dock.xml`, `dashboard_dock_navigation.xml` e `dashboard_climate_placeholder.xml`: base visual de dock já iniciada.
  - **Itens a remover/refatorar na `v0.4.1`:** `HomeAssistantTelemetry.java`, `HomeAssistantDialog.java` (não serão usados) e o fluxo específico `openWazeWithOverlay()` / `waze_overlay.xml` (deve virar uma barra global de sistema, não acoplada ao Waze).

## 2. Regras Obrigatórias para o Ambiente BYD DiLink

1. **Zero dependência de GMS:** o DiLink roda AOSP modificado sem Google Play Services. Não adicionar FusedLocationProvider, Google Maps SDK via Play Services ou FCM. Usar `LocationManager`, SQLite (`SQLiteOpenHelper` ou Room) e APIs abertas.
2. **Telemetria 100% nativa da BYD (sem Home Assistant):** remover qualquer integração com Home Assistant. A leitura de dados do carro deve usar diretamente a HAL `android.hardware.bydauto.*` (e, se necessário no DiLink 3, *Content Providers* / SQLite locais do próprio veículo).
3. **Manter `minSdk <= 26` e `targetSdk <= 33`:** garante compatibilidade com DiLink 3.0 (Android 10) e centrais próximas.
4. **Tela rotativa motorizada e múltiplas resoluções:** nunca travar orientação em retrato; manter layouts responsivos para paisagem/retrato (de 1280×800 até 1920×1200) e preservar estado em mudanças de configuração.
5. **Sobrevivência em segundo plano:** o DiLink encerra apps em background de forma agressiva. Qualquer coleta contínua (GPS, telemetria, dock global, automação, Valet, voz, sentinela) deve rodar em `ForegroundService` (com `RECEIVE_BOOT_COMPLETED`) e orientar o usuário a desativar a restrição em *Disable background Apps* nas configurações da central.
6. **Segurança veicular obrigatória (`SafetyGate`):** todo comando de **escrita** no veículo (climatização, vidros, travas, luzes, modos) deve passar por um `SafetyGate` central que valida velocidade (`BYDAutoSpeedDevice`) e marcha/estado estacionado antes de executar.
7. **Propriedade intelectual:** implementar todas as integrações de forma independente usando apenas APIs públicas do Android, a HAL `android.hardware.bydauto.*` do próprio veículo e referências open-source. Não copiar código, ativos ou protocolos de apps comerciais proprietários.

## 3. Barra de Navegação Global (Dock Persistente)

A barra inferior do **BYD Max** substitui/sobrepõe a barra nativa do sistema de forma **global**, aparecendo sobre **qualquer** aplicativo de terceiros (Waze, Google Maps, Spotify, etc.) **sem precisar cadastrar ou interceptar cada app individualmente**.

- **Como implementar corretamente:**
  - Criar um **`ForegroundService` (`DockOverlayService`)** que anexa a view da barra ao `WindowManager` usando o contexto do serviço (`TYPE_APPLICATION_OVERLAY`, `FLAG_NOT_FOCUSABLE`, `FLAG_LAYOUT_IN_SCREEN`, largura `MATCH_PARENT`, altura fixa ~`56dp`–`72dp`, `Gravity.BOTTOM`).
  - **Não** vincular o overlay à `MainActivity` (se a Activity for encerrada em background pelo DiLink, a barra não pode sumir).
  - Para os botões **Voltar**, **Home** e **Recentes** da barra funcionarem dentro de apps de terceiros, criar um `AccessibilityService` mínimo (`DockAccessibilityService`) disparando `performGlobalAction(GLOBAL_ACTION_BACK / GLOBAL_ACTION_HOME / GLOBAL_ACTION_RECENTS)`.
  - **Componentes planejados na barra:** Voltar, Home, Ajustes, temperatura motorista (`< T° >`), A/C ON/OFF, desembaçadores dianteiro/traseiro, ventilação (`< N >`), recirculação, mini-player de mídia, temperatura passageiro (`< T° >`) e botão de gaveta de apps.
  - **Exceções automáticas (futuro):** em vez de listar apps onde mostrar, ocultar a barra automaticamente apenas quando a câmera 360° ou a marcha ré estiverem ativas (via `BYDAutoGearboxDevice` / `BYDAutoPanoramaDevice`).

## 4. Telemetria Nativa no DiLink 3.0 (Causa da Recusa e Solução)

Quando a leitura de `android.hardware.bydauto.*` falha com `SecurityException` ou retorna `-1` / `null` no DiLink 3.0:

1. **Permissões no `AndroidManifest.xml`:** declarar todas as permissões necessárias com prefixo `android.permission.BYDAUTO_<DOMINIO>_COMMON` (e `_GET` onde aplicável).
2. **`protectionLevel="dangerous"` sem `permissionGroup`:** as permissões `BYDAUTO_*_COMMON` principais (`AC`, `BODYWORK`, `DOOR_LOCK`, `INSTRUMENT`, `PANORAMA`, `SETTING`) podem não exibir o diálogo padrão de `requestPermissions()`. O app deve checar `checkSelfPermission()` e orientar o usuário a ativá-las em **Configurações da BYD → Apps → BYD Max → Permissões** (ou `adb shell pm grant`).
3. **Checagem dupla (*client-side* vs. *server-side*):** alguns domínios validam permissão no `Context` do cliente e também no serviço IPC (`autoservice`). Sempre desembrulhar `InvocationTargetException.getCause()` para registrar a causa exata.
4. **Evitar serviços "isca":** `getSystemService("airconditioning")` (`AirConditioningManager`) pode ser inerte; usar diretamente `android.hardware.bydauto.ac.BYDAutoAcDevice` e as demais classes `android.hardware.bydauto.*`.

## 5. Tarefa Imediata para o Codex — `v0.4.1`

Executar estas 4 entregas de forma limpa e mantendo os testes passando:

1. **Remover Home Assistant completamente:**
   - Excluir `HomeAssistantTelemetry.java`, `HomeAssistantDialog.java` e remover referências em `MainActivity.java` e `DashboardView.java` (incluindo o botão "Home Assistant" no diálogo de Diagnóstico).
2. **Expandir `AndroidManifest.xml` e `BydTelemetryProbe.java`:**
   - Manter `BYDAUTO_STATISTIC_COMMON` / `BYDAUTO_STATISTIC_GET` e `BYDAutoStatisticDevice`, adicionando também:
     - Permissões: `BYDAUTO_BODYWORK_COMMON`, `BYDAUTO_SPEED_COMMON`, `BYDAUTO_ENERGY_COMMON`, `BYDAUTO_CHARGING_COMMON`, `BYDAUTO_GEARBOX_COMMON`, `BYDAUTO_INSTRUMENT_COMMON`, `BYDAUTO_AC_COMMON`, `BYDAUTO_DOOR_LOCK_COMMON`, `BYDAUTO_SETTING_COMMON`, `BYDAUTO_PANORAMA_COMMON`.
     - Sondagem no `BydTelemetryProbe`: além de `BYDAutoStatisticDevice`, sondar `BYDAutoSpeedDevice` (`getCurrentSpeed`), `BYDAutoEnergyDevice` (`getElecPercentageValue`), `BYDAutoChargingDevice` (`getChargingState`), `BYDAutoGearboxDevice` (`getGearboxAutoModeType`), `BYDAutoBodyworkDevice` (`getAutoVIN`), `BYDAutoAcDevice` (`getAcStartState`) e `BYDAutoInstrumentDevice` (`getBacklightBrightness`), mantendo o relatório copiável.
3. **Substituir o overlay específico do Waze por `DockOverlayService` global:**
   - Remover o menu especial do Waze (`openWazeWithOverlay`, `waze_overlay.xml`) para que o Waze abra normalmente pelo catálogo como os demais apps.
   - Criar `DockOverlayService` (`ForegroundService` com `FOREGROUND_SERVICE_SPECIAL_USE` / notificação persistente) exibindo a barra inferior global (`dashboard_dock.xml`) sobre qualquer app quando ativada pelo usuário, com botão para ligar/desligar a barra global na interface principal e fluxo de permissão `Settings.canDrawOverlays()`.
   - Preparar `DockAccessibilityService` opcional para os botões Voltar e Home da barra global.
4. **Atualizar versão para `0.4.1`** (`versionCode 9`) e versionar este `AGENTS.md` na raiz do repositório.

## 6. Roadmap de Arquitetura por Fases

| Fase / Versão | Escopo Principal | Motivação Arquitetural |
| :--- | :--- | :--- |
| **v0.4.1 — Limpeza + Sondagem Completa + Dock Global** | Remoção do Home Assistant; `BydTelemetryProbe` multi-domínio; `DockOverlayService` global (independente do Waze) + `DockAccessibilityService`. | Corrige o escopo do dock, remove dependência desnecessária e mapeia todas as APIs abertas no Song Pro 2025. |
| **v0.4.2 — Fundação em Background** | `VehicleRepository` (`BydVehicleRepository` + `MockVehicleRepository`); `TelemetryService` (`ForegroundService` + `BOOT_COMPLETED`); `SafetyGate`; migração de histórico para SQLite (`trips`, `charges`, `safe_zones`). | Desacopla `MainActivity` (hoje `onPause()` encerra GPS e viagem) e cria base segura para escrita. |
| **v0.5.0 — Personalização + Telemetria Real** | Temas dinâmicos (cores, papéis de parede, layout) e barra inferior alimentada por dados/controles reais do Song Pro (velocidade, SoC, combustível, clima, mídia). | Entrega o visual completo da central e valida estabilidade diária no carro. |
| **v0.6.0 — Controle Remoto + Automação/Valet** | Canal carro ↔ backend próprio ↔ celular via MQTT/WebSocket + REST (sem GMS); geofencing com `LocationManager` (Haversine) para Locais Seguros; Modo Valet com PIN e alertas remotos; comandos remotos via `SafetyGate`. | Reaproveita GPS, SQLite e `VehicleRepository`; trata a desconexão de Wi-Fi após ~9 min estacionado. |
| **v0.7.0 — Assistente de Voz / IA** | Captura do botão de microfone no volante (`MEDIA_VOICE`); pipeline híbrido (Vosk offline para comandos rápidos + LLM com *tool calling* em allowlist quando online) controlando A/C, vidros, luzes e som do motor via `SafetyGate`. | Só pluga IA depois que todos os comandos do carro estiverem validados e protegidos. |
| **v0.8.0 — Dashcam, Sentinela e Cluster** | Gravação em loop 360° (quadrantes, limite de disco, proteção térmica e corte de bateria 12V), streaming WebRTC sob demanda para o celular e módulo plugável de skins no cluster (`Presentation` / display secundário). | Módulos mais sensíveis a calor, CPU e firmware específico; isolados por último com base já madura. |

## 7. Referências Open-Source para Consulta

- **Stubs `bydauto` e telemetria (DiLink 3 e 5):** [angoikon/byd-trip-stats](https://www.google.com/search?q=https%3A%2F%2Fgithub.com%2Fangoikon%2Fbyd-trip-stats)
- **Documentação da BYD HAL (`BYD_HAL_COMPLETE_GUIDE.md`):** [Maheidem/byd-seat-memory](https://www.google.com/search?q=https%3A%2F%2Fgithub.com%2FMaheidem%2Fbyd-seat-memory)
- **Voz offline (Vosk) + `MEDIA_VOICE` + `BYDAutoAcDevice` via reflection:** [homeo26/byd-dashvoice](https://github.com/homeo26/byd-dashvoice)
- **Engenharia reversa DiLink 3 (permissões `BYDAUTO_*`, `CarStatusProvider`, CAN):** [wheregoes/byd-dolphin-hacking](https://github.com/wheregoes/byd-dolphin-hacking) e [wheregoes/byd-apps](https://www.google.com/search?q=https%3A%2F%2Fgithub.com%2Fwheregoes%2Fbyd-apps)
- **Telemetria, SQLite e Wi-Fi estacionado:** [sunlixWhyNotAvailable/byd-collector](https://github.com/sunlixWhyNotAvailable/byd-collector) e [AndyShaman/BYDMate (`HOW_IT_WORKS.md`)](https://github.com/scroodge/BYDMate-own/blob/main/docs/HOW_IT_WORKS.md)
- **Dashcam e Modo Sentinela open-source (DiLink 3):** [yash-srivastava/Overdrive-release](https://github.com/yash-srivastava/Overdrive-release)
- **Projeção no cluster (`Presentation`) e simulador multi-display:** [LeeeMooo/diplay (`BYD_NAVIGATION.md`)](https://github.com/LeeeMooo/diplay/blob/main/docs/BYD_NAVIGATION.md) e [i99dash/dilink5-sim](https://github.com/i99dash/dilink5-sim)
- **Otimizações para DiLink 3/4 (documentação em PT-BR):** [andersonlucasg3/dilink-auto-android](https://github.com/andersonlucasg3/dilink-auto-android)