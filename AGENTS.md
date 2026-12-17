# BYD Max · contrato 0.6.6 (37)

Base feature/0.6.5 em a76bff8. Song Pro DM-i 2025, DiLink 3.0+, Android 10 API 29 ARM64, tela rotativa. SQLite v4 preservado (`safe_zones`, `automation_rules`, `automation_log`, `valet_sessions`). Preservar checkouts, arquivos locais e car/*. Nunca incluir BydPermissionContext em feature/*.

- A/C validado na 0.6.3. SafetyGate.climate exige gesto, modo Real, HAL da mesma geração com até 1 s e limites do firmware. Preservar restrições adicionais da AcProbe.
- VehicleCapabilities cruza EXIST_* com instância, métodos e leitura HAL. Chave desconhecida, zero e sentinelas 65535, -10011 e -10013 bloqueiam a oferta. Rotação exige EXIST_ROTATION=1 e setPadRotation(int), com orientação Android. Travas ficam ocultas com leitura negativa ou NOT_SUPPORT (-2147482648). Bancos e iluminação ambiente ficam em leitura.
- Vidros em Controles usam Abrir 1, Meio 4 (~48%), Fechar 2 e Parar 3 (validado). Inteiros 0–4 só na Sonda. Rotação em Controles usa Horizontal 1 e Vertical 2 (0–2 brutos só na Sonda) com feedback de destino `(~3 s)`; setPadRotation (1=Horizontal, 2=Vertical) é invertido em relação à telemetria setting.push.1106247692 (1=Vertical, 2=Horizontal, 0=Parado). Regeneração em Controles usa Padrão (2) e Alta (3) (faixa 2–3). e-Pedal permanece disponível na Sonda/multi-veículo e fica oculto em Controles quando sem suporte ou sem alteração de estado após retorno 0. Manter 1267728400 fora da tradução automática por colisão entre BODYWORK_WINDOW_RIGHT_FRONT_PERCENT e SET_CAR_R_VIEW.
- Automação local (`LocalAutomationEngine`) é 100% offline, subordinada ao `SafetyGate` (Real, P, velocidade HAL == 0 e leitura ≤ 1 s), com toggle mestre desligado por padrão, `dry_run = 1` em regras novas, `cooldown_sec >= 60` e histerese na saída de `safe_zones`. Modo Valet (`ValetManager`) armazena PIN (4–6 dígitos) com SHA-256 + salt, bloqueia Engenharia/Sonda, Configurações/ADB local, Automações e Controles de Carroceria/Energia quando ativo e registra métricas em `valet_sessions`.
- SafetyGate.bodywork exige Real, gesto explícito, P e velocidade HAL exatamente zero em até 1 s. Uma chamada, retorno bruto e releitura. Sonda com a mesma lista. Sem GPS substituto.
- INTERNET autorizada para ADB local 127.0.0.1:5555 via dadb. Sem tráfego externo, cleartext desativado. Permissões e brilho só sob solicitação. Preservar listeners e serviços. car-deploy.ps1 usa ADB externo no PC.
- Engenharia mantém oito entradas do ZIP e resumo-ia.txt separado. Preservar callbacks brutos, geração, validade e ordem dos sinais. Descartar resultados antigos. Listener único (`onDataEventChanged`) por padrão; escuta dual apenas atrás de flag de auditoria desligada por padrão. Assinatura seletiva `registerListener(listener, int[])` fora da Engenharia exclui `setting.push.-1728052840`. Deadband/10 Hz pré-fila em `300941320`, `300941336` e `1145045016`; auto-suspensão após 3 falhas consecutivas (`65535`, `-10011`, `-10013`); `engine.getEngineSpeed()` normaliza `8191` para `0 RPM` (modo EV). Pushes orientados a evento (`eventDriven = true`) não expiram como `DESATUALIZADO`; `sinais.csv`/`falhas.csv` garantem `flush()`/`sync()` antes do ZIP e `resumo-ia.txt` preserva linhas e JSON válido de `callbacks`.
- Camada de domínio DM-i (`DmiPowertrainMapper`) calcula `batteryPowerKw` suavizado (~1 s, isolado de `charging.push.1186988040`), detecta acoplamento em `ENERGY_STATE ∈ {8, 12}` com validação cruzada opcional e aplica debounce de 750 ms nos modos DM-i. UI exibe SOC com 1 casa decimal (`getRemainingBatteryPower() / 10.0`), card de Fluxo DM-i e TPMS reativo nas 4 rodas (`kPa`/`PSI`). `setting.push.877658160` e `energy.push.874512424` permanecem restritos ao modo Engenharia.

## Pedro, Gemini e Codex

- Pedro define prioridades, aprova o escopo, compila na branch local do carro e relata o que observou no DiLink.
- Gemini analisa os logs, separa evidências de hipóteses, planeja a solução e prepara um pedido curto com mudanças, restrições e critérios de aceite. Quando Pedro pedir revisão, avalie a proposta antes de implementar.
- Codex executa o escopo aprovado. Confira os trechos relevantes do projeto, implemente, teste, corrija regressões, atualize a documentação afetada e faça commit local apenas das mudanças da entrega. Preserve o julgamento técnico e sinalize incompatibilidades, riscos ou decisões relevantes.
- Economize contexto. Não repita o plano nem peça para reconfirmar decisões aprovadas. Resuma saídas extensas. Ao concluir, informe mudanças, validação efetiva, branch, commit, pendências para o carro e comando de push. Publique apenas com autorização explícita de Pedro.

## Fluxo por versão

- Trabalhe em C:\BYD-Max\Projeto. Confira git status -sb, a base aprovada e app/build.gradle. Preserve alterações locais e branches car/*. Nunca leve BydPermissionContext para feature/*.
- Ao iniciar uma conversa leia este guia, o topo do CHANGELOG e apenas as seções relevantes do README. Registre aqui decisões permanentes. Guarde no histórico apenas mudanças e pendências da entrega. Analise logs originais sem copiar dados pessoais.
- Quando Pedro pedir explicitamente uma nova conversa, use o projeto local e informe versão, base, escopo aprovado, pendências e critérios de aceite. Uma aprovação simples não cria conversa nem autoriza push.
- Durante a edição use .\android-dev.ps1 -Check -Test '*NomeTest'. Para entrega de código rode uma vez .\android-dev.ps1 -Validate (testes completos e Lint). Para documentação e scripts isolados valide o diff e os comandos afetados com -DryRun. Evite clean e compilações redundantes.
- Por padrão não gere APK. Pedro compila na branch do carro. Só acrescente -Apk quando solicitado. Não altere versão para manutenção de ferramentas. Informe branch, commit, verificações reais, ressalvas e comando de push quando aplicável.

## Como trabalhar

- Use uma branch por atualização. Preserve a assinatura e o APK estável. Nunca apague o histórico para corrigir uma atualização.
- Mantenha apenas três documentos de projeto. Este guia reúne regras e roadmap. README explica uso, build e compatibilidade. CHANGELOG registra entregas e limitações por versão.
- Crie pacotes, tabelas e dependências somente quando a funcionalidade entrar. Preserve interfaces existentes e injete Context nos adaptadores BYD. Use implementações simuladas nos testes.
- Mantenha minSdk 26, targetSdk 33 e compileSdk 35. Sem GMS ou Home Assistant. Use LocationManager, SQLiteOpenHelper e integrações independentes. Respeite licenças e permissões da central.
- Suporte XML e Compose, layout e layout-w720dp, ambas as orientações e uso básico offline. Serviços de viagens e barra devem rodar em primeiro plano enquanto ativos. Evite consultas repetidas, trabalho pesado na UI e consumo em repouso.

## Leitura e autorização

- VehicleCapabilities distingue desconhecido, detectado, experimental, indisponível e validado por operação, modelo e firmware. Separe leitura e escrita. Registre evidência no README e revalide ao mudar a central. Classe encontrada ou permissão declarada não comprova operação.
- Isole falhas por sinal. Preserve origem, unidade, validade e instante monotônico da coleta. Mostre indisponível para dado ausente. Identifique estimativas. Não deduza P de um código numérico sem validar o mapeamento.
- Toda escrita na HAL passa pelo VehicleCommandController e pelo SafetyGate imediatamente antes da execução. Negue por padrão. Exija operação permitida, suporte validado, origem real e dados recentes, coerentes e finitos. Negue falhas, tempo futuro, expiração ou marcha desconhecida. Cada operação precisa de política explícita.
- Vidros, bancos, porta-malas e travas exigem velocidade exatamente zero e P. Aplique a mesma restrição a novos comandos até revisão específica. Simular nunca acessa escrita física. Sem ações automáticas ao iniciar, repetição cega, alterações em ADAS/colisão ou tentativa de forçar luzes bloqueadas pela MCU.
- Mostre o motivo da recusa. Confirme o resultado por leitura quando disponível. Diferencie envio, confirmação e estado incerto. Recursos experimentais começam desligados.

## Roadmap

- 0.6.4 · Confirmar por firmware os códigos de carroceria, configuração e sinais opcionais.
- 0.6.5 · Automação segura, Valet com PIN e safe_zones com migração SQLite.
- 0.6.6 · Companheiro no celular, primeiro leitura e depois remoto.
- 0.7 · Voz e IA offline.
- 0.8 · Câmeras e sentinela com limites térmicos, proteção da bateria e prioridade da ré.
- 0.9.0 · Redesign e cluster separado em Qt/QML.
- 1.0.0 · Estabilização.

## Remoto, IA e privacidade

- Exija pareamento presencial, autenticação forte, autorização por dispositivo e ação, criptografia em trânsito, chaves protegidas, revogação, expiração curta e rejeição de mensagens repetidas. Antes de executar, reconfirme ações sensíveis e reavalie localmente todas as condições. Descarte comandos vencidos ou pendentes após desconexão.
- Voz e IA propõem intenções tipadas de uma lista permitida. Valide parâmetros e confirmação fora do modelo. Sem acesso direto à HAL, terminal ou credenciais. Rejeite ambiguidades. Priorize voz básica offline.
- Minimize registros, oculte VIN, tokens e localização. Exija consentimento para guardar trajetos e imagens. Defina retenção e exclusão. Audite recusas e resultados sem incluir segredos.

## Engenharia

Manter SongProSignalCatalog independente da interface. Diferenciar configurações e estados físicos. Não interpretar correlação como identidade, nem ausência de leitura como falta de hardware. Manter os tempos de chegada e processamento separados. Não capturar texto, buffers brutos, teclas globais ou dados de outros apps. Verificar casos ambíguos, atraso, fila cheia, privacidade e exportações sucessivas.

Indexar apenas constantes inteiras públicas estáticas finais de BYDAutoFeatureIds. Não chamar APIs com IDs descobertos. Decodificar apenas valores numéricos e booleanos por membros públicos previstos. Para formatos desconhecidos registrar assinaturas, nunca o texto do objeto. Separar por dispositivo, ID e área. Testar repetições, encerramento e isolamento dos testes individuais. Preservar o ZIP de oito arquivos e o SQLite v3.

Sem perfis manuais. Preservar o bruto, a origem push ou consulta e os motivos de indisponibilidade. Exigir remoção simétrica de listeners, recuperação em disco e proteção dos identificadores.

Manter o diagnóstico de garagem em leitura, exceto as sondas manuais autorizadas. Compartilhar o ponto de criação de dispositivos do BydVehicleRepository e manter a janela como consumidora da sessão. Não deduzir estados físicos de códigos não validados. Testar pausa, sobreposição, marcadores, comparação, privacidade e exportação ZIP em Documents. Não acionar IDs desconhecidos. A série 0.6.x prioriza funcionalidades validadas. O redesign completo fica para 0.9.0.
