# BYD Max · 0.7.2 (41)

Aplicativo independente para BYD com DiLink 3.0+. Referência Song Pro DM-i 2025, Android 10 ARM64. A/C integralmente validado no veículo na 0.6.3. Dados locais em SQLite v6 (preservando `safe_zones`, `automation_rules`, `automation_log` e `valet_sessions`). Pipeline HAL otimizado, camada DM-i (`DmiPowertrainMapper`), bateria com 1 casa decimal (`XX,X%`), TPMS reativo (`kPa`/`PSI`), ADB Bootstrap local (`127.0.0.1:5555`) e Daemon Privilegiado de Cluster (`app_process64` + `AutoContainer`).

## Controles adaptativos

Em modo Real, entre em Controles e abra Carroceria e energia em **Carroceria e acesso**. A lista depende das flags EXIST_*, da API disponível e de leitura válida. Uma chave desconhecida pode ocultar equipamento presente. Travas, vidros individuais ou em conjunto, teto, persiana, rotação, regeneração, meta de SOC e e-Pedal dependem da central. Bancos e iluminação ambiente têm apenas detecção e leitura quando disponíveis.

Escolha um vidro ou todos e toque em **Abrir** (1), **Meio** (4, ~48%), **Fechar** (2) ou **Parar** (3, validado). Confira percentual e estado (0 fechado, 1 aberto), quando disponíveis. O envio bruto 0–4 dos vidros fica só na Sonda. Regeneração oferece **Padrão** (2) e **Alta** (3) em Controles (envio bruto apenas na Sonda). e-Pedal fica oculto em Controles quando indisponível ou sem alteração após envio, preservando a Sonda multi-veículo. Mantenha os vãos livres. Cada gesto exige P, 0 km/h e leituras HAL de até 1 s. Simular bloqueia a escrita. Compare retorno e releitura com o efeito físico.

Rotação usa a orientação do Android, mesmo sem getPadRotation(), e oferece **Horizontal** (1) e **Vertical** (2) em Controles (envio bruto 0–2 só na Sonda), exibindo o destino solicitado com indicação `(~3 s)`. No Song Pro 2025, `setPadRotation` (1=Horizontal, 2=Vertical) é invertido em relação à telemetria `setting.push.1106247692` (1=Vertical, 2=Horizontal, 0=Parado). Travas ficam ocultas com leitura negativa ou sentinela e, após NOT_SUPPORT, até o processo reiniciar. No Song Pro 2025, 1267728400 colide entre BODYWORK_WINDOW_RIGHT_FRONT_PERCENT e SET_CAR_R_VIEW. A leitura setting.getRightViewMirrorFlipAngle() reflete o percentual do vidro dianteiro direito, sem indicar o ângulo do retrovisor.

## Automação local e Modo Valet

Em **Configurações → Veículo → Automação**, toque em **Nova automação**, dê um nome único e escolha um gatilho em **Ao...**. Combine as condições opcionais de **Se...** com E ou OU. Adicione os efeitos de **Fazer...** na ordem desejada. A fila espera 2 segundos após cada efeito. Para usar localização, capture o GPS atual no modo Real e escolha um raio de 10 a 100 m. A saída usa uma margem para evitar oscilações.

O mestre começa desligado. Regras novas começam habilitadas. Use o interruptor da lista para desativá-las. O cooldown mínimo é de 60 s. **Perguntar antes de ativar** aguarda até 15 s. Sem resposta, a regra é ignorada. Permita notificações e, para o banner sobre outros apps, a sobreposição pelo ADB local. Em modo Real, o monitor mantém GPS e telemetria em segundo plano enquanto o mestre e alguma regra estiverem ligados ou o Valet estiver ativo. Permita localização para usar o GPS. O monitor aparece nas notificações e para em Simular. No editor, **Permitir no Modo Valet** autoriza individualmente uma regra habilitada. Por padrão nenhuma é autorizada. O Valet mostra a contagem.

**Ativar** verifica as condições E/OU antes de executar os efeitos atuais, inclusive antes de salvar. Ignora o gatilho, o cooldown e a confirmação. Fora do Valet, também ignora o mestre e o interruptor da regra. Condições não atendidas aparecem no histórico e em aviso breve. Em Ao, escolha chegar ou sair. Em Se, escolha se está ou não no local. **Dry-run** começa desligado. Ative-o para simular e registrar no histórico. Com ele desligado a ativação pode comandar o carro. SafetyGate e Valet permanecem ativos. Ações físicas exigem modo Real, P, velocidade zero e leitura HAL de até 1 s. A disponibilidade depende dos sinais e métodos da central. Em Mídia, Alterar tenta a sessão ativa e o receptor de mídia do aplicativo. Se necessário, abre o player, envia Play e volta ao BYD Max. Use Abrir para iniciar o aplicativo e enviar Play. O volume exige confirmação por leitura. Em Portas, Todas exige as quatro fechadas ou detecta qualquer uma aberta, sem contar o porta-malas. O GPS aceita posições de até 60 s e mostra precisão e idade. Fechar apps requer ADB local e só aceita apps de usuário com ícone de inicialização.


Em **Configurações → Veículo → Modo Valet**, defina um PIN local (4–6 dígitos, armazenado com SHA-256 + salt). A ativação exige permissão `ACCESS_FINE_LOCATION` e GPS ativo (sem GMS), ancora a Safe Zone apenas com fix válido (≤ 50 m) e monitora continuamente enquanto ativo. Na tela minimalista ativa, um alerta visual destaca excesso de velocidade acima do limite configurado; ao desativar com o PIN, o app exibe o resumo da sessão (`valet_sessions`).

## ADB Local e Daemon de Cluster (`AutoContainer`)

Em **Configurações → ADB Local**, acompanhe o status do ADB loopback (`127.0.0.1:5555`) e gerencie o **Daemon de Cluster (`app_process64`)**, com autenticação IPC por token efêmero, heartbeat de 1 s, restauração ao fechar e watchdog de 3 s (restaurando `18 + 0` em caso de desconexão) e testes idempotentes dos modos `16` (tela cheia), `17` (meia-tela) e `18` (Original BYD, nunca bloqueado pelo `SafetyGate`). Detalhes técnicos em [`docs/CLUSTER_DAEMON.md`](docs/CLUSTER_DAEMON.md).

## Fluxo DM-i, Bateria Precisa e TPMS

O painel principal exibe a bateria com 1 casa decimal (`XX,X%`) via `statistic.getRemainingBatteryPower() / 10.0` (com fallback para `getSOCBatteryPercentage()`), o card **Fluxo DM-i** (`DmiPowertrainMapper` com debounce de 750 ms nos modos EV, Regen EV, HEV Série, Regen HEV, HEV Paralelo, HEV Direto + Carga e Transição, potência total, potência HV suavizada em ~1 s e motor térmico com RPM e kW mecânico quando acoplado) e o card **TPMS · Pneus** reativo via push nas 4 rodas com alternância `kPa` / `PSI`.

## Configurações e ADB local

Os atalhos Android ficam como alternativa e somem quando o respectivo acesso está ativo. Na página da Barra de Tarefas, prefira **Permissões automáticas (ADB local)**. O botão solicita acesso às notificações de mídia, acessibilidade, sobreposição e escrita de configurações seguras. Acessibilidade e notificações dão acesso a dados de outros apps. Autorize a chave somente em central própria e confiável. Confira os quatro indicadores após a tentativa. A central precisa oferecer ADB local e pode negar permissões. **Brilho da tela** consulta o valor e permite aplicar de 1 a 255.

O cliente usa INTERNET para 127.0.0.1:5555. O funcionamento básico continua offline. A conexão do PC abaixo é independente.

## Teste e coleta

1. Confira o A/C e a ausência de escrita em Simular. No Song Pro, confira que persiana, aquecimento, ventilação dos bancos e luz ambiente não aparecem em Real.
2. Em Engenharia, inicie a sessão, toque em **Sonda**, escolha a operação, digite o parâmetro e confirme. Verifique os bloqueios sem marcha válida, fora de P e com telemetria vencida. Registre o efeito na central.
3. Encerre e use **Exportar ZIP**. Os oito arquivos permanecem dentro do ZIP. resumo-ia.txt ao lado dele resume a última exportação, hardware, comandos recentes do processo, comparações e falhas. A cópia seguinte substitui o resumo. Prefira adb pull. Ejete o USB com segurança para evitar arquivos de zero bytes.

### No PC

Use uma rede de confiança e substitua o endereço de exemplo pelo IPv4 do veículo. Desative ADB remoto após a coleta.

    .\car-deploy.ps1 -CarIp 192.0.2.1 -Build
    .\car-deploy.ps1 -CarIp 192.0.2.1 -PullLogs

Sem opções, instala o APK debug existente e abre o app. -Build compila antes. -PullLogs sozinho apenas coleta em logs/. -DryRun mostra os comandos.

## Sonda opcional de A/C

**Esta ação pode alterar a temperatura real.** Pedro confirmou a alteração de temperatura pela sonda na 0.6.1-fix-1 (29). Na tela de Engenharia, com uma sessão ativa, **Mais ▾ → Sonda A/C** pede confirmação. O app exige leitura direta e recente de P, velocidade zero, A/C ligado e ajuste inteiro entre 17 e 32 °C. O modo Simulação bloqueia o teste. A fila admite até 5 segundos. As leituras continuam limitadas a 1 segundo. Antes do envio, uma falha permite nova confirmação manual. Após a chamada, inclusive em caso de recusa, a sessão não permite nova tentativa.

O ajuste é direcionado ao motorista. Com SYNC, o passageiro também pode mudar. Não há reversão automática. Aguarde a releitura de ambas as zonas antes de encerrar. Confira os campos sondaAC em capacidades.json e os marcadores no ZIP. Retorno bruto e mudança observada são evidências distintas. Uma exceção de permissão isolada não identifica necessariamente onde a chamada foi bloqueada.

## Engenharia · diagnóstico de garagem

Com o carro estacionado, entre em **Configurações → Diagnóstico → Engenharia → Iniciar**. A barra reúne Voltar, Iniciar/Encerrar, Marcar, Exportar ZIP, Sonda e Mais ▾. O resumo mostra as mudanças ao vivo. Mais ▾ reúne pausa, janela flutuante, comparação A/B e a sonda de A/C. A coleta é manual e local. As duas sondas podem alterar o veículo após confirmação.

1. Aguarde a captura inicial. Abra **Mais ▾ → Flutuante**, use as funções originais e observe as mudanças. O título permite mover a janela. A identificação de telas prioritárias depende da Acessibilidade.
2. Use **Marcar** para registrar o que fez. Se algo não apareceu, use **Não detectou** e acrescente uma observação sem dados pessoais. O histórico associa mudanças até 15 s antes e 10 s depois, conforme disponíveis.
3. Para investigar uma ação isolada, capture A, aguarde a confirmação, altere uma função original e capture B. O comparador manual é separado da comparação automática inicial e final. As leituras são sequenciais.
4. Aguarde 10 segundos após o último marcador, encerre e aguarde o fim da coleta. **Exportar ZIP** usa a mesma pasta do TXT em Android/data/com.bydmax.app/files/Documents. Após interrupção do processo use **Exportar ZIP** antes de iniciar outra sessão para recuperar a última gravação em disco. O trecho mais recente ainda em buffer pode se perder.
5. Compare o tamanho em KB exibido após salvar com a cópia transferida. O ZIP contém resumo, sinais, eventos, comparações, capacidades, observações, falhas e desempenho. A sequência de sinais inclui o primeiro valor, mudanças e amostras periódicas em torno de 30 s. Os tempos são relativos ao início. O arquivo de eventos registra a primeira leitura nativa legível e mudanças. Repetições são contadas por sinal em desempenho.json. O SHA-256 identifica o APK exportador.

## Controles e Climatização

No Painel, toque em **Simular**. Abra o quinto ícone da Barra de Status e escolha uma seção. Para testar travas, vidros, retrovisores, porta-malas e bancos, use **Simular estacionamento em P**. A simulação atua somente na interface e não grava viagens.

O ventilador da Barra de Tarefas abre Climatização. Também é possível entrar pela aba Controles. Em Configurações → Barra de Status, escolha o atalho de seção ou oculte-o. O atalho abre a tela sem executar um comando.

- Arraste nas escalas de temperatura e nas sete barras do ventilador. SYNC vincula as duas zonas. AUTO regula a ventilação simulada. Rosto, pés e para-brisa são combináveis.
- Na cápsula de cada banco, toque acima para aquecer, abaixo para ventilar ou no centro para desligar. O modo real depende da detecção individual de cada função.
- As leituras reais são experimentais. Ausência de leitura, permissão negada ou operação sem validação impedem atuação. A sonda manual de Engenharia também exige confirmação. A agenda e os perfis da simulação não são enviados ao veículo. O diagnóstico registra resultados locais sem parâmetros pessoais.

## Tela inicial e abertura

Tela cheia e Barra de Tarefas começam habilitadas. A barra só inicia com acessibilidade conectada ou sobreposição autorizada. Desative em Configurações ou na notificação. A escolha permanece após reiniciar. Em **Unidades**, toque diretamente na opção desejada.

Em **Configurações → Aplicativos → Tela inicial (Launcher)**, habilite o BYD Max como opção e toque em **Escolher tela inicial do sistema**. A central decide quais opções aceita. O aplicativo instalado continua disponível no menu de apps. Quando aberto como HOME, Voltar mantém o painel disponível. Para desfazer, use **Restaurar launcher original** e selecione a tela original nos ajustes do Android. Uma atualização não ativa o modo HOME por conta própria.

## Dados locais e manutenção

O manifesto desativa o backup do app. No Android 12 ou superior, as regras de extração também excluem banco, preferências e arquivos do backup em nuvem e da transferência entre dispositivos. Não conte com a restauração automática do histórico após uma reinstalação. Para preservar os dados, atualize o APK com a mesma assinatura.

O relógio acompanha o fuso configurado no sistema. Para gravar viagens, permita localização precisa. Sem essa autorização o serviço de gravação é encerrado antes de abrir o histórico.

## Primeira viagem

Em **Configurações → Veículo → Viagens e Consumo**, escolha o modo manual ou automático. No manual, permita GPS e toque em Gravar viagem. O automático precisa que o app seja aberto com localização autorizada. O serviço aguarda movimento por 10 s a partir de 5 km/h ou deslocamento confirmado de pelo menos 30 m. Encerra após 3, 5 ou 10 minutos de parada observada, ou ao encerrar a central. A opção de desligamento depende do ciclo de vida do Android. Se o processo for interrompido, o app recupera o último checkpoint válido na próxima abertura.

Em **Privacidade**, a gravação de trajetos começa desligada. O resumo funciona sem gravar coordenadas. Com consentimento, o GPS salva pontos no banco privado a cada 5 s ou 20 m, evitando duplicatas e separando perdas de sinal. Escolha retenção de 30, 90, 180 ou 365 dias ou guarde até apagar. A limpeza ocorre ao acessar o histórico ou iniciar o serviço. Apague um trajeto nos detalhes ou todos em Privacidade. Os resumos permanecem.

Abra uma viagem para ver o traçado local em Canvas. A opção de mapa externo permanece inativa na versão offline.

## Energy Center

Em paisagem, Viagens mostra Energy Center e viagens recentes lado a lado. Em retrato, os dois ficam empilhados. Toque numa viagem para ver os detalhes. Na aba **Viagens**, registre recargas e abastecimentos. Informe o odômetro, marque cada tanque cheio e registre o nível final das recargas. Um total informado tem prioridade sobre a tarifa. Deixe o total vazio para recalcular. Tarifas futuras não alteram registros antigos. Em Registros, toque num lançamento para corrigir ou excluir.

- Hoje, 7 dias, 30 dias e Tudo filtram desembolsos e distância GPS. O custo por distância divide os gastos registrados pela distância do período. Uma viagem que atravessa o início do período tem a distância proporcional ao tempo.
- A referência de consumo é independente do período. O cálculo soma volumes entre dois tanques cheios ou energia entre cargas com nível final igual, incluindo registros intermediários. A distância do odômetro inclui a propulsão híbrida. São estimativas, com perdas de recarga e sensíveis a registros incompletos. Sem par comparável aparece —. Redefinir o marco mantém viagens e registros.
- Unidades alteram apenas a apresentação. A pressão selecionada é reservada para leituras TPMS disponíveis. Telemetria permite escolher cards e ocultar leituras ausentes. O símbolo ≈ indica sinal experimental dependente do firmware.

Em **Sistema → Conectividade**, os atalhos continuam disponíveis mesmo com indicadores ocultos. Em Barra de Tarefas, autorize mídia apenas se desejar. A atuação de climatização está disponível em Simular. O diagnóstico de mídia verifica acesso e sessão sem incluir o conteúdo de notificações.

## Aplicativos instalados

Abra **Apps** para ver os componentes lançáveis que a central disponibiliza ao Android. O BYD Max não aparece na própria grade. Toque em um ícone para abrir o app. Com o veículo estacionado, mantenha o dedo sobre um ícone por cerca de 700 ms. Toque no ícone com × para fixar ou desafixar, ocultar, abrir informações ou solicitar a desinstalação. A confirmação é do Android. Apps de sistema, inclusive atualizados, não oferecem desinstalação. Para mudar a ordem, mantenha o ícone pressionado novamente e arraste até outro do mesmo grupo. Toque no ✓ verde para sair. Feche a dica com **Entendi** para dispensá-la permanentemente.

Uma leitura real recente acima de zero encerra a edição e bloqueia as ações. Sem velocidade disponível, a edição continua acessível. A simulação não comanda esse bloqueio. Ocultar afeta só esta grade. Em **Configurações → Aplicativos**, restaure um app ou todos. A preferência de favorito é preservada.

Os favoritos aparecem primeiro, marcados com uma estrela. Cada grupo começa em ordem alfabética e guarda a organização personalizada no aparelho.

A lista atualiza ao voltar ao BYD Max e quando o Android informa instalação, atualização ou remoção. Os favoritos ficam no dispositivo. Se a central bloquear a abertura, o painel informa a falha e consulta a lista novamente. A aba não troca o aplicativo de início padrão do DiLink.

## Navegação e clima

Em paisagem, a pílula fica à esquerda. Em retrato, fica no topo. Entrar e sair da tela cheia preserva sua posição e a página selecionada. No centro, toque nos ícones de **Painel**, **Viagens**, **Apps** e **Configurações**. A engrenagem reúne Personalização, Apps ocultos, tela cheia, Barra de Tarefas e Diagnóstico. Voltar fecha primeiro a subpágina e depois o modo imersivo.

- Ajuste a transparência da pílula separadamente da Barra de Tarefas. O padrão é Suave e passa a Opaca no OLED se ainda não houver escolha explícita. A opção Vidro usa 50% de opacidade ou 60% em OLED.
- Toque em Wi-Fi para abrir o painel ou as configurações do sistema. Bluetooth mostra dispositivos pareados quando autorizado. O estado dos perfis de áudio e viva-voz é geral. Para conectar um dispositivo ou desligar o Bluetooth, use **Gerenciar no sistema**. Alguns firmwares restringem essas telas.

- No primeiro grupo, o relógio usa a hora da central. Selecione **Configurações → Barra de Status → Relógio** para alternar entre 24h e 12h AM/PM.
- A temperatura externa vem da leitura do carro. A versão offline não envia a localização a um serviço de clima.
- No último grupo, os ícones indicam provedor GPS habilitado, rede Wi-Fi, Bluetooth ligado e rede celular. Somente indicadores ativos aparecem. No modo avião, o avião substitui a rede celular. Em demonstração, o Bluetooth aparece simulado fora do modo avião. A presença de rede não garante internet. O GPS habilitado não garante posição válida.

## Personalizar o painel

Abra **Configurações → Tela e Tema**. Em paisagem ou com largura de pelo menos 720 dp, o menu e a seção aberta rolam separadamente sob os títulos. Em retrato estreito, use Voltar para retornar ao menu. Cada escolha é salva no dispositivo e aparece imediatamente. Em **Painel e Velocímetro**, o mostrador de 72 km/h é uma prévia. **Sistema** reúne Tela cheia, Diagnóstico e Sobre.

- **Aparência** — Automático acompanha o modo dia/noite do Android no DiLink. Claro, Escuro e OLED são manuais. Para preto puro (#000000), use OLED com fundo sólido.
- **Destaque** — Azul BYD, Ciano Elétrico, Âmbar Esportivo, Esmeralda Eco, Vermelho Performance, Roxo Aurora, Grafite Prata ou Rosa Coral.
- **Velocímetro** — Digital, Analógico ou Minimalista.
- **Fundo** — Sólido, Oceano, Crepúsculo ou Imagem local. Escolha uma imagem pela galeria da central. Se não houver galeria compatível, o app abre o seletor local do Android. O app importa a foto uma vez e aplica uma camada de contraste. A cópia privada em filesDir/wallpaper.jpg tem até 1280 px no maior lado, em JPEG com qualidade 85. O original pode ser removido após a importação. Se a cópia estiver ausente ou inválida, o app avisa e aplica o fundo sólido. Ao atualizar da 0.5.2, escolha a foto novamente.

Para validar na central estacionada, alterne o modo dia/noite em Automático, gire a tela com a prévia aberta, reabra o app após escolher uma foto e confira a restauração. A disponibilidade da telemetria continua a mesma da R3.

## Barra de Tarefas

1. Após instalar ou atualizar o APK, abra o BYD Max antes de reativar **BYD Max • Navegação** em Acessibilidade. Entre em **Configurações → Barra de Tarefas → Acessibilidade** e volte ao app. Se a barra estiver desativada, toque em Ativar.
2. Com o serviço conectado, Voltar, Início e Recentes usam ações do Android e a janela de acessibilidade dispensa ADB. Sem ele, autorize a sobreposição comum. Essa alternativa não fornece navegação nem eventos de tela prioritária.
3. Escolha Opaca, Suave ou Vidro em **Barra de Tarefas**. A faixa horizontal tem navegação, simulação do clima e mídia. Em telas estreitas, deslize horizontalmente. Os desembaçadores frontal e traseiro têm símbolos distintos.
4. Em Simular, toque em OFF ou nos sinais para ativar AUTO. Toque na temperatura para desligar. O ventilador abre a cabine e os desembaçadores têm um seletor próprio.
5. Toque na capa ou no título para abrir o painel com progresso e cinco controles. Play/Pause também fica disponível na faixa compacta de 56 dp. Anterior, reprodução e próxima usam a sessão disponível ou as teclas de mídia do Android. Para permitir título, artista e capa, use **Gerenciar acesso à mídia** e escolha **BYD Max • Mídia**. A autorização de notificações dá acesso amplo no Android. O app consulta as sessões de mídia e não lê o conteúdo das notificações. Revogue o acesso na mesma tela. Repetir e Aleatório dependem das ações oferecidas pelo player.
6. Use **Configurações → Barra de Tarefas → Desativar** ou toque em **Desligar** na notificação para encerrar a barra. A exibição da notificação depende das permissões do Android.

A detecção de câmera e AVM é experimental. Usa somente pacote e classe dos eventos de janela, sem consultar o conteúdo da tela. Os nomes e os eventos variam com o firmware. Se a barra cobrir a câmera, desative-a. Verifique na central, com o carro estacionado, o desligamento nas duas orientações, a reconexão do serviço e a entrada e saída da tela AVM. Não presuma ocultação garantida.

## Uso e compatibilidade

- Use Simular para testar a interface sem atuar no veículo. O histórico local usa SQLite com recuperação de viagens interrompidas.
- Leituras de velocidade, energia, carga, marcha e climatização dependem do firmware e das permissões. A sondagem de pneus, motor, áudio e luzes identifica interfaces disponíveis. A consulta de metadados das câmeras não captura imagens.
- Os campos adicionais de viagens ficam vazios até haver coleta confiável. A migração é para frente. Não reinstale uma versão antiga sobre o banco v3 sem um plano de restauração.

## Desenvolvimento no Windows

Abra C:\BYD-Max\Projeto no Codex ou Android Studio. O script usa o Gradle Wrapper, cache local e modo offline. A instalação padrão fica em C:\BYD-Max\Android com JDK, SDK 35, dependências e ferramentas já instalados.

| PowerShell na raiz do projeto | Resultado |
|---|---|
| `.\android-dev.ps1 -Check -Test '*Version61Test'` | Executa uma classe de testes |
| `.\android-dev.ps1 -Check` | Todos os testes unitários, também padrão sem argumentos |
| `.\android-dev.ps1 -Validate` | Testes unitários e Android Lint |
| `.\android-dev.ps1 -Release` | Confere branch, versão e diff, verifica ausência de BydPermissionContext em feature/*, executa Validate e resume alterações |
| `.\android-dev.ps1 -Release -DryRun` | Faz as conferências Git e mostra os comandos sem executar o Gradle |

Testes e Lint podem compilar código intermediário. A geração de APK é opcional. Para gerar na branch car/* já selecionada, use `.\android-dev.ps1 -Release -Apk`. O script verifica a assinatura do APK debug, mostra SHA-256 e copia o pacote para `app/build/entregas`. O nome inclui família da branch, versão e código. Uma nova execução para a mesma versão substitui essa cópia. Guarde versões estáveis fora de build.

O modo Release prepara a revisão local sem trocar de branch, adicionar arquivos ao índice, criar commits ou publicar. Também é possível usar -Validate -Apk. Os comandos posicionais build (gera APK debug), devices, studio e emulator continuam disponíveis. O atalho externo Compilar e testar.cmd continua gerando APK. Confira a assinatura antes de atualizar e valide a integração física separadamente no veículo estacionado.

## Editar no Layout Editor

No Android Studio, abra **app → res → layout → activity_dashboard.xml** e selecione **Design** ou **Split**, no canto superior direito. Para visualizar a central, selecione o dispositivo virtual BYD e a orientação horizontal na barra de prévia. O Android usa os layouts de `layout-w720dp` quando a largura disponível é de pelo menos 720 dp.

- `dashboard_speed.xml` e `dashboard_telemetry.xml` editam os cartões do Painel.
- `dashboard_trips.xml` e `dashboard_trip_item.xml` editam a aba Viagens e suas linhas.
- `dashboard_apps.xml` contém a grade preenchida por `AppLauncher.kt`. Os layouts de paisagem usam `layout-land` e `layout-w720dp-land`.
- `values/dashboard_colors.xml` edita a paleta compartilhada, inclusive a do velocímetro.

## Diagnóstico de leitura

Com o carro estacionado, desative Simular e abra Configurações → Diagnóstico / Teste DiLink → Teste DiLink. A solicitação pelo aplicativo só se aplica a permissões de execução. Se recusar, o diagnóstico prossegue com o acesso existente. Confira SPEED e STATISTIC no relatório e os resultados dos métodos de leitura. A indicação GPS identifica a fonte alternativa de velocidade.
