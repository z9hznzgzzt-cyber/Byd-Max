# Daemon Privilegiado de Cluster (`app_process64`) & AutoContainer

Este documento descreve a arquitetura introduzida na versão **0.7.1 (código 40)** do **BYD Max** para controle seguro, 100% offline e idempotente do serviço nativo `AutoContainer` no DiLink 3.0+, bem como o contrato de telemetria do display secundário preparado para as skins de cluster futuras.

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

### Comandos suportados

| Comando (`cmd`) | Parâmetros opcionais | Comportamento |
|---|---|---|
| `heartbeat` | — | Renova o watchdog de 3 s e retorna estado atual + telemetria do display secundário. |
| `status` | — | Renova o watchdog e retorna estado atual, modo, disponibilidade do `AutoContainer` e display. |
| `set_mode` | `mode` (`16`, `17`, `18`), `step35` (`bool`), `force` (`bool`) | Executa transição idempotente no `AutoContainerController`. |
| `raw_cmd` | `rawCode` (`int`) | Valida contra a whitelist estrita e envia comando bruto permitido. |
| `shutdown` | — | Executa restauração Original BYD (`18 + 0`), responde ao cliente e encerra o daemon. |

---

## 3. Controlador `AutoContainer` e Tabela de Comandos

O controlador aciona `ServiceManager.getService("AutoContainer")`, transação `#2` (`sendInfo(type=1000, infoInt=<cmd>, infoStr="")`). Se a chamada via reflexão/Binder falhar, executa fallback automático via shell:

```sh
service call AutoContainer 2 i32 1000 i32 <cmd> s16 ""
```

### Whitelist Estrita e Quirks do DiLink 3.0

| Código (`infoInt`) | Permitido? | Função / Comportamento |
|---:|:---:|---|
| `16` | **Sim** | **Tela cheia (Qt standby):** coloca o cluster Qt em standby para ocupação em tela cheia. Pode ser seguido opcionalmente de `35` quando habilitado para criação sob demanda do `VirtualDisplay` no DiLink 3.0. |
| `17` | **Sim** | **Meia-tela:** **Quirk DiLink 3.0** — quando o estado atual é `18` (Original BYD) ou desconhecido, o DiLink ignora `17` isolado. O controlador envia `16`, aguarda `~1 s` (`1000 ms`) e só então envia `17`. |
| `18` | **Sim** | **Restauração Original BYD:** sempre enviada seguida de `0` (`18 -> 0`) para forçar o refresh do stream de vídeo do Qt e retomar o cluster nativo sem tela preta. |
| `0` | **Sim** | **Refresh Qt:** acompanha o comando `18` na restauração do cluster nativo. |
| `35` | **Sim** | **Passo opcional VirtualDisplay:** suportado de forma controlada e configurável no modo `16`. |
| `1` | **PROIBIDO** | **Bloqueado explicitamente:** desconecta o processo Qt e destrói o display do cluster. Nunca permitido pela whitelist. |
| Qualquer outro | **PROIBIDO** | Rejeitado imediatamente antes de tocar Binder ou shell (`blocked_command`). |

### Idempotência e Degradação Graciosa

- Solicitar um modo em que o controlador já se encontra (com `force=false`) retorna sucesso sem reenviar comandos redundantes.
- Em dispositivos/veículos sem `AutoContainer` ou sem display secundário, o controlador reporta `serviceAvailable=false` e `displayAvailable=false` de forma limpa, sem crash (princípio multi-veículo).

---

## 4. Segurança (`SafetyGate`) e Watchdog

- **`SafetyGate.clusterMode`:**
  - Modos `16` e `17`: **bloqueados** com `speed > 0` (`STOP_REQUIRED`) ou em modo Simular (`SIMULATION`).
  - Modo `18` (Original BYD): **NUNCA é bloqueado**, mesmo em movimento, garantindo recuperação imediata do painel nativo em qualquer situação.
- **Watchdog de segurança (`ClusterWatchdog`):**
  - No fechamento normal da atividade principal, o cliente envia `shutdown` imediatamente. Uma troca de orientação não encerra o daemon.
  - O cliente no app (`ClusterDaemonControllerClient`) envia `heartbeat` autenticado a cada **`1 s`**.
  - Se o daemon ficar **`3 s`** sem receber heartbeat (app fechado, travado ou morto), ou ao receber `shutdown` ou sinal de término do processo (`Runtime.getRuntime().addShutdownHook`), executa automaticamente `restoreOriginal(force = true)` (**`18 + 0`**) e encerra o processo de forma limpa.

---

## 5. Contrato de Telemetria do Display Secundário (Preparação para skins)

O daemon inspeciona displays secundários (`displayId != 0`, priorizando nomes contendo `fission` ou `VirtualSurface`, como `fission_bg_xdjaVirtualSurface`) via `DisplayManagerGlobal` com fallback em `dumpsys display`, expondo o seguinte contrato em toda resposta IPC e no `ClusterDaemonSnapshot`:

| Campo IPC | Campo Kotlin (`SecondaryDisplayInfo`) | Tipo | Descrição |
|---|---|---|---|
| `displayAvailable` | `available` | `Boolean` | Indica se um display secundário ativo foi detectado. |
| `displayId` | `displayId` | `Int?` | ID lógico do display Android (ex.: `2`), usado pela `Presentation` em versões futuras. |
| `displayName` | `name` | `String?` | Nome do display virtual (ex.: `fission_bg_xdjaVirtualSurface`). |
| `displayWidth` | `width` | `Int?` | Largura em pixels (ex.: `1920`). |
| `displayHeight` | `height` | `Int?` | Altura em pixels (ex.: `720`). |
| `displayDpi` | `dpi` | `Int?` | Densidade lógica em DPI (ex.: `160`). |
| `displayDetail` | `detail` | `String?` | Motivo de indisponibilidade quando `available=false`. |
