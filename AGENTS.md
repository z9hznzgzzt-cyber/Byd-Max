# BYD Max • Guia de desenvolvimento

Alvo principal: Song Pro 2025, DiLink 3.0, Android 10 (API 29), tela rotativa 1920 × 1080. 0.6.3 (31) sobre feature/0.6.2 (base df474f4). Verifique a versão em `app/build.gradle` antes de começar.

## Contrato 0.6.3

A 0.6.3 corrige a escrita do A/C, simplifica Engenharia e sincroniza e verifica o ZIP no destino. O app permanece offline com SQLite v3. Pesquisa ADB exclusivamente em `lab/0.6.3-adb`.

### Evidências da 0.6.2 · Song Pro 2025

Segundo o relato de campo recebido para a 0.6.3, a confirmação de uma assinatura indica disponibilidade da API. O efeito físico exige teste por operação.

- **CONFIRMADO** em `BYDAutoAcDevice` — temperaturas por zona e MAX validados no relato. Ventilador, direção, compressor, ciclo, SYNC e desembaçadores recebem `source` primeiro (UI = 0). Alimentação por `start(int)` e `stop(int)`. A API expõe `setAcControlMode(int, int)` (0 AUTO, 1 Manual).
- **CONFIRMADO** nos eventos de A/C — `1077936164` AC_TEMPCTRL_SEPARATE_STATE (0 SYNC, 1 independente), `1314914314` AC_VENTILATION_STATE (1 ventilação, 0 desligado) e `1127219248` AC_FRONT_AC_CONFIG_FLAG (configuração frontal).
- **INDISPONÍVEL** nesta central — `setAcStartState` ausente e `BYDAutoSeatDevice` com `ClassNotFoundException`.
- **CONFIRMADO** no inventário — `BYDAutoDoorLockDevice` oferece somente leitura por `getDoorLockStatus(int)`. A escrita fica em `BYDAutoSettingDevice.setDoorLock(int)`, junto de `setPadRotation`, `setSOCTarget`, `setEPedalMode` e `setEnergyFeedback`.
- **CONFIRMADO** em `BYDAutoBodyworkDevice` — assinaturas expostas de `setBodyWindowCtrlState(int, int)`, `setAllWindowState(int, int, int, int)`, `setMoonRoofState(int)`, `setSunshadeState(int)` e `setMoonRoofAndSunshadeStop()`. A versão mantém carroceria somente em leitura.
- **CONFIRMADO** em telemetria — `statistic.getElecDrivingRangeValue()` variou com o compressor. **PROVÁVEL** que `statistic.getRemainingBatteryPower()` expresse SOC em décimos de % (953 com 95% no painel). Preservar o bruto e separar de `charging.push.1105199115`.

### Regras de execução

Este contrato prevalece sobre as versões anteriores. Apenas Climatização pode solicitar escrita de produção por VehicleCommandController e SafetyGate.climate. Exigir velocidade e marcha conhecidas da HAL com até 1 s, geração atual, limites do firmware e ação manual. Sem exigência de P ou parada para A/C. Simular nunca envia comandos. Manter carroceria e bancos em leitura, sem INTERNET, ADB ou migração do SQLite v3. Preservar a confirmação e as restrições adicionais da AcProbe. Uma chamada por gesto, retorno bruto e verificação posterior, sem repetição automática. Distinguir suporte de leitura de evidência física de escrita.

Engenharia preserva os oito arquivos do ZIP e os totais brutos de callbacks antes de filtrar oscilações. A comparação ao vivo é local à sessão.

## Histórico · contrato 0.6.1

A única exceção manual de escrita é AcProbe dentro de Engenharia com confirmação explícita, uma tentativa por sessão e validação SafetyGate.acProbe. Nunca executar na abertura, na simulação ou no dock. Não usar GPS como substituto das pré-condições da HAL. Registrar retorno, constantes disponíveis e releitura. Não ampliar a lista de produção nem contornar permissões. PM2.5 segue a ordem interno e externo. Indução 0 carregando e 3 aguardando. Limpador 3 rápido.

## Contrato 0.6.0

Manter SafetyGate fechado, app offline sem permissão INTERNET, SQLite v3, repositório como fábrica de dispositivos e fluxo compartilhado VehicleFeed. Registrar sinais em VehicleSignalCatalog com dispositivo, ID, área e prazo. Rejeitar gerações antigas e consultas iniciadas antes de eventos mais recentes. Manter o diagnóstico de garagem exclusivo. Publicar somente leituras com tradução conhecida. Preservar os dois callbacks para auditoria.

Reservar ao Laboratório o sinal 1267728400, inclinação do retrovisor, pedal, cinto/trava ambígua, radar, bateria bruta e modos de iluminação inconclusivos. Não inferir posição da chave a partir do DRL. Conferir ReleaseNotice e o roteiro de testes a cada mudança de versão. Esta seção prevalece sobre o roadmap histórico.

## Pedro, Gemini e Codex

- Pedro define prioridades, aprova o escopo, compila na branch local do carro e relata o que observou no DiLink.
- Gemini analisa os logs, separa evidências de hipóteses, planeja a solução e prepara um pedido curto com mudanças, restrições e critérios de aceite. Quando Pedro pedir revisão, avalie a proposta antes de implementar.
- Codex executa o escopo aprovado. Confira os trechos relevantes do projeto, implemente, teste, corrija regressões, atualize a documentação afetada e faça commit local apenas das mudanças da entrega. Preserve o julgamento técnico e sinalize incompatibilidades, riscos ou decisões relevantes.
- Economize contexto. Não repita o plano nem peça para reconfirmar decisões aprovadas. Resuma saídas extensas. Ao concluir, informe mudanças, validação efetiva, branch, commit, pendências para o carro e comando de push. Publique apenas com autorização explícita de Pedro.

## Fluxo por versão

- Trabalhe em C:\BYD-Max\Projeto. Confira git status -sb, a base aprovada e app/build.gradle. Preserve alterações locais e branches car/*. Nunca leve BydPermissionContext para feature/*.
- Ao iniciar uma conversa leia este guia, o topo do CHANGELOG e apenas as seções relevantes do README. Registre aqui decisões permanentes. Guarde no histórico apenas mudanças e pendências da entrega. Analise logs originais sem copiar dados pessoais.
- Quando Pedro pedir explicitamente uma nova conversa, use o projeto local e informe versão, base, escopo aprovado, pendências e critérios de aceite. Uma aprovação simples não cria conversa nem autoriza push.
- Durante a edição use .\android-dev.ps1 -Check -Test '*NomeTest'. Para entrega de código rode uma vez .\android-dev.ps1 -Release (testes completos e Lint). Para documentação e scripts isolados valide o diff e os comandos afetados com -DryRun. Evite clean e compilações redundantes.
- Por padrão não gere APK. Pedro compila na branch do carro. Só acrescente -Apk quando solicitado. Não altere versão para manutenção de ferramentas. Informe branch, commit, verificações reais, ressalvas e comando de push quando aplicável.

## Como trabalhar

- Use uma branch por atualização. Preserve a assinatura e o APK estável. Nunca apague o histórico para corrigir uma atualização.
- Mantenha apenas três documentos de projeto. Este guia reúne regras e roadmap. README explica uso, build e compatibilidade. CHANGELOG registra entregas e limitações por versão.
- Crie pacotes, tabelas e dependências somente quando a funcionalidade entrar. Preserve interfaces existentes e injete Context nos adaptadores BYD. Use implementações simuladas nos testes.
- Mantenha minSdk 26, targetSdk 33 e compileSdk 35. Sem GMS ou Home Assistant. Use LocationManager, SQLiteOpenHelper e integrações independentes. Respeite licenças e permissões da central.
- Suporte XML e Compose, layout e layout-w720dp, ambas as orientações e uso básico offline. Serviços de viagens e barra devem rodar em primeiro plano enquanto ativos. Evite consultas repetidas, trabalho pesado na UI e consumo em repouso.

## Revisão da 0.5.8

- Confira a orientação e o tamanho da tela antes de remover IDs de layouts alternativos.
- Preserve as regras de privacidade do manifesto e de `data_extraction_rules.xml`. Não publique `local.properties`, arquivos de assinatura nem dados reais do histórico.
- Ao otimizar leituras, preserve a detecção de permissões restritas, a expiração dos dados e a troca de fuso sem reiniciar. Nunca armazene uma leitura anterior como valor atual.

## Leitura e autorização

- VehicleCapabilities distingue desconhecido, detectado, experimental, indisponível e validado por operação, modelo e firmware. Separe leitura e escrita. Registre evidência no README e revalide ao mudar a central. Classe encontrada ou permissão declarada não comprova operação.
- Isole falhas por sinal. Preserve origem, unidade, validade e instante monotônico da coleta. Mostre indisponível para dado ausente. Identifique estimativas. Não deduza P de um código numérico sem validar o mapeamento.
- Toda escrita passa pelo VehicleCommandController e pelo SafetyGate imediatamente antes da execução. Negue por padrão. Exija operação permitida, suporte validado, origem real e dados recentes, coerentes e finitos. Negue falhas, tempo futuro, expiração ou marcha desconhecida. Cada operação precisa de política explícita.
- Vidros, bancos, porta-malas e travas exigem velocidade exatamente zero e P. Aplique a mesma restrição a novos comandos até revisão específica. Simular nunca acessa escrita física. Sem ações automáticas ao iniciar, repetição cega, alterações em ADAS/colisão ou tentativa de forçar luzes bloqueadas pela MCU.
- Mostre o motivo da recusa. Confirme o resultado por leitura quando disponível. Diferencie envio, confirmação e estado incerto. Recursos experimentais começam desligados.

### Diagnóstico 0.5.1 no Song Pro 2025

No diagnóstico R3 de 11/12/2026, foram detectados `BYDAutoEngineDevice` (métodos `getEngineSpeed`, `getEnginePower`, `getOilLevel` e `getEngineVoiceSimulatorState`), `BYDAutoTyreDevice`, `BYDAutoLightDevice` e `BYDAutoAudioDevice`. Classificar como detectados até confirmar valores, unidades e permissões. A busca por `android.hardware.BmmCameraInfo` retornou `ClassNotFoundException` nessa instalação. Não inferir ausência de câmeras físicas. Reavaliar a integração antes da 0.8.

A R3 confirmou recusas por assinatura em SPEED_GET e STATISTIC_GET. Consulte a matriz do README. A 0.5.1 foi encerrada na R3. Preservar GPS e a verificação dos arquivos da R3. Não simular concessão de permissões.

## Entregas e critérios de aceite

1. **0.5.1 · Fundação (code 12)**. SQLite v2 em instalações novas e migração v1, com start_soc, end_soc, start_fuel, end_fuel e odometer_delta anuláveis em trips. Atualize por id e insira apenas se ausente na mesma transação. Preserve legacy_import, viagens pendentes e campos não enviados. Teste migração, checkpoints repetidos e recuperação. Introduza SafetyGate e VehicleCapabilities sem escrita real. Diagnostique pneus, motor, luzes, áudio e metadados 360° somente em leitura, sem duplicar o relatório de permissões.
2. **0.5.2 · Personalização (code 13)**. ThemeManager centraliza a paleta XML e Compose. Use SharedPreferences, uiMode para Automático e importação local a partir da 0.5.3. Validar Claro, Escuro e OLED, quatro destaques, fundos sólidos, gradientes e imagens, e velocímetro digital, analógico ou minimalista. Testar rotação com prévia aberta, restauração, contraste e remoção do arquivo. Preservar SQLite v2 e os bloqueios de comandos físicos.
3. **0.5.3 · Barra global e imagem local (code 14)**. Importar uma vez em background via EXTRA_LOCAL_ONLY, RGB_565, máximo 1280 px e JPEG 85 privado. Reutilizar a foto entre retorno e rotação. Conferir os limites do shader e o fallback sólido. Manter uma janela global com proprietário único, acessibilidade prioritária e alternativa autorizada. Preservar Fechar ≥ 48 dp, navegação, mídia, A/C somente leitura, paleta, transparência e modos compacto/expandido. Abrir BYD Max antes de reativar BYD Max • Navegação após atualizar. Validar rotação, reconexão, Waze, Spotify, CarPlay e Android Auto. Ajustar DockVisibility.priority com evidências locais antes de considerar a ocultação da câmera validada.
4. **0.5.4 · Barra lateral e Configurações (code 15)**. Preservar a pílula de 76 dp e os três grupos nas duas orientações e em modo imersivo. Configurações concentra personalização, relógio, tela cheia, barra global e diagnóstico. Usar a galeria via ACTION_PICK e somente na ausência dela ACTION_OPEN_DOCUMENT. O clima usa localização válida, Open-Meteo, cache e limite de 20 min ou mais de 5 km. Conectividade somente leitura. Manter SQLite v2. Reservar os atalhos físicos para a entrega futura de Controles, sem ações ou permissões de escrita.
5. **0.5.5 · Navegação adaptativa e Apps (code 16)**. Pílula vertical à esquerda em paisagem e horizontal no topo em retrato. Manter três grupos, IDs, alvos de 48 dp e posição no modo imersivo. Testar ambas as orientações acima e abaixo de 720 dp. Consultar MAIN/LAUNCHER, nomes e ícones fora da thread principal. Excluir o próprio pacote, ordenar por favoritos e nome, persistir favoritos por componente e reagir a mudanças de pacote. Preservar SQLite v2 e ausência de comandos físicos.
6. **0.5.6 · Personalização e launcher (code 17)**. Mantenha transparência da pílula independente da Barra global. Teste subpáginas, rotação, Wi-Fi e Bluetooth com permissões restritas. Preserve favoritos e ocultos por componente. Edição após 700 ms. Arraste dentro do grupo de favoritos ou do grupo comum. Salve a ordem por componente sem apagar ocultos. Em telas largas use dois painéis com cabeçalhos fixos. Teste oito destaques, relógio de 12 horas e Barra Global em faixa única. Climatização apenas simulada, sem acesso à HAL. Use as sessões de mídia autorizadas sem processar notificações. Bloqueie edição e ações apenas com velocidade real positiva recente. Não altere SafetyGate. Desinstalação pelo sistema, excluindo apps de sistema e atualizados. Preserve SQLite v2.
7. **0.5.7 · Energy Center e SQLite v3 (code 18)**. Validar instalação limpa e atualização incremental de v1 e v2 com dados pendentes. Preservar legacy_import e chaves estrangeiras. Serializar operações de viagem fora da UI. Testar recuperação, checkpoints de 15 s, consentimento revogado, retenção, segmentos GPS e exclusão sem perder resumos.
   - Manter trajetos e mapas online desligados por padrão. Não incluir coordenadas no diagnóstico. Canvas local deve funcionar sem rede nem MapLibre. Conferir atribuição e retorno ao Canvas na central.
   - Testar períodos com mais de 30 viagens, estimativas por tanque cheio e nível de carga equivalente, tarifas em micros, totais em centavos e marcos após edição ou exclusão. Nunca converter dados armazenados ao trocar unidades.
   - Preservar sinais experimentais identificados e restrições do firmware. Reusar MediaAccess e DockMedia. Testar atalhos bloqueados, rotação e climatização apenas simulada.
8. **0.5.8 · Viagens e HOME opcional (code 19)**. Verificar Viagens em ambas as orientações, quatro indicadores sem texto agregado, período e referência independentes, unidades inline e relógio de 12/24 horas. Testar abertura imersiva e Barra de Tarefas autorizada, preferências desligadas e parada pela notificação. A barra não tem botão de fechar nesta versão. Manter a HAL somente leitura e o SQLite v3. Usar activity-alias desativado por padrão, escolha e reversão pelo Android. Preservar o launcher original, câmera de ré e telas prioritárias da central.

9. **0.5.9 · Controles e Climatização (code 20)**. Manter a Barra de Status e a Barra de Tarefas atuais. O quinto ícone abre Controles. Testar cabine clara e escura, zonas, bancos, direção combinada, atalho e rotação. Usar BYDAutoAcDevice nas sondagens. Os nomes opcionais dependem do firmware. Não conceder permissões artificialmente.
   - O controlador compartilhado de produção não possui operações de escrita validadas. O adaptador de envio e retorno é injetado nos testes. Não converter presença de método ou resultado de simulação em autorização. Não mapear códigos de marcha sem evidência local.
   - Em operações físicas, exigir amostra monotônica de até 1 s, velocidade válida e marcha conhecida. Carroceria, espelhos e bancos de posição exigem P e zero exato. DRL, ADB, direção e agendamento exigem zero sem exigir P. Clima, conforto térmico, som e redução do ventilador não exigem P. Validar operação e parâmetros em todos os casos.
   - Tratar 65535, -10011 e -10013 como indisponíveis. Separar calor e ventilação de cada banco. Registrar envio, confirmação, incerteza e bloqueio sem repetir automaticamente. Diagnóstico limitado aos 24 últimos eventos em memória.
10. **0.5.10 · Engenharia e diagnóstico (code 21)**. Priorizar observação e comparação de sinais em sessão local.

## Roadmap

- 0.6.2 · Climatização real e Diagnóstico 2.0.
- 0.6.3 · A/C, Engenharia e ZIP. Sondas de carroceria adiadas, sujeitas a P e 0,0 km/h.
- 0.6.4 · Controles validados de carroceria e telemetria ampliada na interface.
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

## Engenharia 0.5.13 · código 25

Manter SongProSignalCatalog independente da interface. Diferenciar configurações e estados físicos. Não interpretar correlação como identidade, nem ausência de leitura como falta de hardware. Manter os tempos de chegada e processamento separados. Não capturar texto, buffers brutos, teclas globais ou dados de outros apps. Verificar casos ambíguos, atraso, fila cheia, privacidade e exportações sucessivas.

Indexar apenas constantes inteiras públicas estáticas finais de BYDAutoFeatureIds. Não chamar APIs com IDs descobertos. Decodificar apenas valores numéricos e booleanos por membros públicos previstos. Para formatos desconhecidos registrar assinaturas, nunca o texto do objeto. Separar por dispositivo, ID e área. Testar repetições, encerramento e isolamento dos testes individuais. Preservar o ZIP de oito arquivos e o SQLite v3.

Sem perfis manuais. Preservar o bruto, a origem push ou consulta e os motivos de indisponibilidade. Exigir remoção simétrica de listeners, recuperação em disco e proteção dos identificadores.

Manter sessões manuais de garagem em leitura. Compartilhar o ponto de criação de dispositivos do BydVehicleRepository e manter a janela como consumidora da sessão. Não deduzir estados físicos de códigos não validados. Testar pausa, sobreposição, marcadores, comparação, privacidade e exportação ZIP em Documents. Não acionar IDs desconhecidos. A série 0.6.x prioriza funcionalidades validadas. O redesign completo fica para 0.9.0.

## Antes de liberar

Siga o fluxo por versão. Teste ausência de hardware, falhas de permissão, simulação, migração e recuperação após interrupção. Verifique no DiLink parado as funções dependentes da central. Registre separadamente testes automatizados, evidências no carro e pendências. Não publique se houver regressão de segurança ou perda de dados.
