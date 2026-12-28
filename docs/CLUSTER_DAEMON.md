# Daemon Privilegiado de Cluster (`app_process64`), AutoContainer & `.rcc` Clean-Room

Este documento descreve a arquitetura vigente (atualizada para **`0.7.8` · código `47`**) do **BYD Max** para controle seguro, 100% offline e idempotente do serviço nativo `AutoContainer` no DiLink 3.0+, do gatilho atômico `bydmax_mode.png` e da instalação/rollback clean-room de pacotes `.rcc` (Canal 8 / `IntercomSdk`).

---

## 1. Arquitetura do Daemon (`app_process64`)

O daemon é empacotado no pacote isolado `com.bydmax.app.cluster` e executado como processo standalone sob UID `shell` (2000), iniciado pelo app via ADB local em loopback (`127.0.0.1:5555`).

- **Entrypoint:** `com.bydmax.app.cluster.ClusterDaemonMain.main(args: Array<String>)` (`@JvmStatic`).
- **Isolamento:** 100% independente de `Application`, `Context`, `Resources` e `Jetpack Compose`. Caso o runtime precise de `Handler`/Binder, o entrypoint prepara o `Looper.prepareMainLooper()` de forma defensiva.
- **Hidden APIs:** no startup, libera acesso às APIs internas necessárias via reflexão em `dalvik.system.VMRuntime.setHiddenApiExemptions(["Landroid/", "Lcom/android/", "Ljava/lang/"])`.
- **Ciclo de inicialização (`ClusterDaemonLauncher`):**
  1. Resolve `<apkPath>` dinamicamente via `applicationInfo.sourceDir` ou `pm path com.bydmax.app`.
  2. Encerra eventual instância anterior (`pkill -f bydmax_cluster_daemon 2>/dev/null || true`) para evitar processos zumbis.
  3. Gera um token efêmero de sessão (256 bits via `SecureRandom`, codificado em 64 caracteres hex).
  4. Executa em background via ADB local:
     ```sh
     CLASSPATH=<apkPath> exec /system/bin/app_process64 /system/bin \
       --nice-name=bydmax_cluster_daemon \
       com.bydmax.app.cluster.ClusterDaemonMain \
       --port 45718 --token <session_token> --watchdog-ms 3000
     ```

---

## 2. Protocolo IPC Local (`127.0.0.1`, NDJSON)

- **Transporte:** `ServerSocket` vinculado estritamente a `127.0.0.1` (loopback IPv4, porta padrão `45718`), sem tráfego externo.
- **Formato:** 1 objeto JSON por linha (NDJSON), codificação UTF-8.
- **Autenticação:** toda requisição precisa enviar `"token":"<session_token>"`. A comparação é feita em tempo constante (`MessageDigest.isEqual`). Requisições sem token ou com token inválido são rejeitadas com `{"ok":false,"error":"unauthorized"}`.

### Comandos suportados (`ClusterIpcProtocol`)

| Comando (`cmd`) | Parâmetros opcionais | Comportamento |
|---|---|---|
| `heartbeat` | — | Renova o watchdog de 3 s e retorna estado atual + telemetria do display secundário. |
| `status` | — | Renova o watchdog e retorna estado atual, modo, disponibilidade do `AutoContainer` e display. |
| `set_mode` | `mode` (`16`, `17`, `18`), `force` (`bool`) | Executa transição idempotente no `AutoContainerController`. |
| `raw_cmd` | `rawCode` (`int`) | Valida contra a whitelist estrita (`{0, 16, 17, 18, 29, 35}`) e envia comando bruto permitido. |
| `register_callback` | — | Registra `IContainerCallback` via Binder (`onTransact`) para decodificar respostas `1001/4` e `1005`. |
| `dump_signatures` / `projection_info` | — | Diagnóstico read-only da interface `IAutoContainer`. |
| `send_info2` | `payloadHex` (`String`) | Envia consulta read-only no Canal 8 (`cmdId=2..5` bloqueados nesta porta genérica). |
| `read_navi_type` / `restore_navi_type` | `rawCode` (`int`) | Lê/restaura `INSTRUMENT_NAVI_TYPE` (`1..4`) via `autoservice 1007`. |
| `set_overlay_trigger` | `force` (`bool`: ON/OFF) | Grava atomicamente `/sdcard/.cluster/translate/bydmax_mode.png` (`2×1` ON / `1×1` OFF). |
| `rcc_status` | — | Provisiona `assets/cluster_rcc/`, lista `*.rcc` disponíveis e consulta `1001/4` (`uiVersion` e ativo). |
| `rcc_install` | `fileName` (`String`), `force` (`bool`) | Executa instalação controlada `.rcc` (`cmdId=5`) sob todas as travas fail-closed em Marcha `P`. |
| `rcc_rollback` | `force` (`bool`) | Grava gatilho `1×1` (OFF) e, se confirmado em Marcha `P`, reinstala `OEMRestore01.rcc`. |
| `shutdown` | — | Desativa gatilho, executa restauração Original BYD (`18 → 1100 ms → 0`) e encerra o daemon. |

---

## 3. Controlador `AutoContainer` e Tabela de Comandos (`type = 1000`)

O controlador aciona `ServiceManager.getService("AutoContainer")`, transação `#2` (`sendInfo(type=1000, infoInt=<cmd>, infoStr="")`), respeitando **rate-limit mínimo de `1100 ms`** entre comandos de transição. Se a chamada via reflexão/Binder falhar, executa fallback via shell:

```sh
service call AutoContainer 2 i32 1000 i32 <cmd> s16 ""
```

### Whitelist Estrita e Quirks do DiLink 3.0

| Código (`infoInt`) | Permitido? | Função / Comportamento |
|---:|:---:|---|
| `0` | **Sim** | **Refresh Qt:** acompanha o comando `18` (`18 → 1100 ms → 0`) na restauração do cluster nativo. |
| `16` | **Sim** | **Tela cheia (Qt standby):** coloca o cluster Qt em standby para ocupação em tela cheia. |
| `17` | **Sim** | **Meia-tela:** **Quirk DiLink 3.0** — partindo de `18`/desconhecido, exige `16 → ~1100 ms → 17`. |
| `18` | **Sim** | **Restauração Original BYD:** sempre seguida de `0` (`18 → 1100 ms → 0`, idempotente, nunca duplicada). |
| `29` | **Sim** | **Perfil 8,8" (Song Pro):** enviado antes de `16 → 35` quando o display secundário ainda não existe (`29 → 16 → 35`). |
| `35` | **Sim** | **Passo VirtualDisplay:** cria o display virtual `fission_*` sob demanda no DiLink 3.0 (fallback `29 → 35 → 16`). |
| `1, 30, 31, 41, 86, 90, 91, 92` | **PROIBIDO** | **Bloqueio permanente:** `1` desconecta o processo Qt e destrói o display; `30`/`31` travam painéis 8,8". |
| Qualquer outro | **PROIBIDO** | Rejeitado imediatamente antes de tocar Binder ou shell (`blocked_command`). |

---

## 4. Segurança (`SafetyGate`) e Watchdog

- **`SafetyGate.clusterMode`:**
  - Modos `16` e `17`: **bloqueados** com `speed > 0` (`STOP_REQUIRED`) ou em modo Simular (`SIMULATION`).
  - Modo `18` (Original BYD): **NUNCA é bloqueado**, mesmo em movimento, garantindo recuperação imediata do painel nativo em qualquer situação.
- **Watchdog de segurança (`ClusterWatchdog`):**
  - O cliente no app (`ClusterDaemonControllerClient`) envia `heartbeat` autenticado a cada **`1 s`**.
  - Se o daemon ficar **`3 s`** sem receber heartbeat (app fechado, travado ou morto), ou ao receber `shutdown` / término do processo, desliga o gatilho `bydmax_mode.png` (`1×1`), executa `restoreOriginal(force = true)` (**`18 → 1100 ms → 0`**) e encerra o processo de forma limpa.

---

## 5. Contrato `.rcc` Clean-Room (Canal 8 / `IntercomSdk`) — Regras Invioláveis

Implementado em `ClusterRccProtocol`, `ClusterRccInstaller` e `ClusterOverlayTrigger` (sempre recolhido em **Avançado** na UI):

1. **Canal 8 estritamente restrito (`ClusterRccProtocol`):**
   - `sendInfo2` genérico aceita apenas consulta read-only `cmdId=1, subId=4` (`1001/4`).
   - Apenas **`cmdId=5, subId=0` (`CMD_SET_TRANSLATE`)** é aceito pela porta dedicada `sendSetTranslateControlled`.
   - **`cmdId=2` (`SET_SKIN`), `cmdId=3` (`SET_CARBODY`) e `cmdId=4` (`SET_NFC`) são permanentemente bloqueados.**
2. **Travas fail-closed de instalação (`ClusterRccInstaller`):**
   - **Manual obrigatório:** exige `manualConfirmed = true` com diálogo explícito (nunca automático).
   - **Marcha `P` independente no daemon:** revalidada direto via `autoservice` Txn 5 (`1011/0x21200038 == 1`).
   - **Isolamento de diretório e arquivos do usuário:** lê exclusivamente `/sdcard/BYDMax/cluster_rcc/` (bloqueia *path traversal* `/`, `\`, `..`). O provisionamento de `assets/cluster_rcc/` (`BYDMax07.rcc` e `OEMRestore01.rcc`) **nunca apaga nem sobrescreve** arquivos já presentes do usuário.
   - **Integridade e compatibilidade:** exige header magic `"qres"` (`71 72 65 73`), tamanho `> 0`, prefixo compatível com `uiVersion` de `1001/4` e normalização de sufixo `.rcc` para `DiLink100FZK*`.
   - **Backup e cópia verificada SHA-256:** cria backup SHA-256 de `/sdcard/.cluster/translate` (`*.rcc` + `bydmax_mode.png`) em `/sdcard/BYDMax/cluster_rcc_backups/` antes de copiar atomicamente (`temp → fsync → renameTo`) validando hash SHA-256 origem == destino.
   - **Anti-remoção em timeout:** se houver timeout aguardando `cmdId=1005`, o arquivo copiado em `/sdcard/.cluster/translate` **nunca é apagado** (o cluster pode já ter aceito/enfileirado o `.rcc`). Aceita `estado=2` (sucesso) ou `estado=4` (adiado) com `erro=0`, além de `erro=9008` (idempotente já ativo).
3. **Gatilho atômico `bydmax_mode.png` (`ClusterOverlayTrigger`):**
   - Arquivo único `/sdcard/.cluster/translate/bydmax_mode.png` gravado atomicamente (`temp → fsync → renameTo`): PNG `2×1` (ON) somente em Tela Cheia ativa; PNG `1×1` (OFF) em Meia Tela, parada, `ACC_OFF`, erro ou rollback.
   - **Isolamento de terceiros:** **nunca** ler, gravar ou apagar arquivos `dasharc-*.png`.
4. **Rollback OEM determinístico (`rollbackToOem`):**
   - Grava imediatamente `bydmax_mode.png` como `1×1` (OFF) e permite reinstalar `OEMRestore01.rcc` em Marcha `P`.

---

## 6. Contrato de Telemetria do Display Secundário

O daemon e o app inspecionam displays secundários (`displayId != 0`, priorizando `fission_*` / `FLAG_PRESENTATION`), expondo o contrato em toda resposta IPC e no `ClusterDaemonSnapshot`:

| Campo IPC | Campo Kotlin (`SecondaryDisplayInfo`) | Tipo | Descrição |
|---|---|---|---|
| `displayAvailable` | `available` | `Boolean` | Indica se um display secundário ativo foi detectado. |
| `displayId` | `displayId` | `Int?` | ID lógico do display Android (resolvido dinamicamente, nunca fixo). |
| `displayName` | `name` | `String?` | Nome do display virtual (ex.: `fission_bg_xdjaVirtualSurface`). |
| `displayWidth` | `width` | `Int?` | Largura em pixels (`1280` no 8,8", `1920` no Wide HD). |
| `displayHeight` | `height` | `Int?` | Altura em pixels (`480` no 8,8", `720` no Wide HD). |
| `displayDpi` | `dpi` | `Int?` | Densidade lógica em DPI (`320` / `240` / `160`). |
| `displayDetail` | `detail` | `String?` | Motivo de indisponibilidade quando `available=false`. |
