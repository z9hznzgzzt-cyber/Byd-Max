# BYD Max

Aplicativo independente para o BYD Song Pro 2025 com DiLink 3.0 e Android 10. **0.6.3 · Climatização e Engenharia**, código 31. Em Controles, farol baixo e lanterna mostram os sinais recebidos durante a conexão. Eles podem variar juntos.

## Primeira abertura e teste no DiLink

Confira versão, código e data de instalação no aviso. Toque em **Entendi** para dispensar até a próxima instalação. Para rever, abra **Configurações → Sobre → Novidades e o que testar**. A instalação preserva o SQLite v3 e as preferências. A versão funciona offline e permite atuação física apenas no A/C pela tela de Climatização ou pela sonda manual de Engenharia. Simular usa dados separados.

Com o veículo estacionado, compare o painel original com os valores do app. Confira a origem BYD · HAL ou GPS, marcha, EPB, SOC inteiro e autonomia sem desconto adicional pelo ar. Ajuste o A/C no sistema nativo e observe Clima e Barra de Tarefas. Compare SYNC (0 sincronizado, 1 separado), os dois lados, ventilação e desembaçadores. Gire a tela e retorne após a suspensão da central.

Em Controles confira abertura dos quatro vidros em percentual bruto, intensidade informada dos DRLs e equalizador. O seletor é lido separadamente das luzes efetivas. As mudanças conjuntas dos sinais de lanterna e farol baixo não identificam três posições distintas. Sem leitura válida, o app mostra um traço ou oculta o recurso. A integração física ainda precisa ser verificada na central.

No resumo, abra **Mais ▾ → Filtros** e escolha **Domínio** ou digite @ac, @light ou @gearbox. A prévia resume oscilações de ângulo e corrente. Marque mais de 32 eventos e verifique duas exportações sucessivas com sessões diferentes. Não digite informações pessoais nos marcadores.

## Climatização e Engenharia

A 0.6.3 corrige a escrita do A/C, simplifica Engenharia e sincroniza e verifica o ZIP no destino. O app permanece offline com SQLite v3. Pesquisa ADB exclusivamente em `lab/0.6.3-adb`.

### Evidências da 0.6.2 · Song Pro 2025

Segundo o relato de campo recebido para a 0.6.3, a confirmação de uma assinatura indica disponibilidade da API. O efeito físico exige teste por operação.

- **CONFIRMADO** em `BYDAutoAcDevice` — temperaturas por zona e MAX validados no relato. Ventilador, direção, compressor, ciclo, SYNC e desembaçadores recebem `source` primeiro (UI = 0). Alimentação por `start(int)` e `stop(int)`. A API expõe `setAcControlMode(int, int)` (0 AUTO, 1 Manual).
- **CONFIRMADO** nos eventos de A/C — `1077936164` AC_TEMPCTRL_SEPARATE_STATE (0 SYNC, 1 independente), `1314914314` AC_VENTILATION_STATE (1 ventilação, 0 desligado) e `1127219248` AC_FRONT_AC_CONFIG_FLAG (configuração frontal).
- **INDISPONÍVEL** nesta central — `setAcStartState` ausente e `BYDAutoSeatDevice` com `ClassNotFoundException`.
- **CONFIRMADO** no inventário — `BYDAutoDoorLockDevice` oferece somente leitura por `getDoorLockStatus(int)`. A escrita fica em `BYDAutoSettingDevice.setDoorLock(int)`, junto de `setPadRotation`, `setSOCTarget`, `setEPedalMode` e `setEnergyFeedback`.
- **CONFIRMADO** em `BYDAutoBodyworkDevice` — assinaturas expostas de `setBodyWindowCtrlState(int, int)`, `setAllWindowState(int, int, int, int)`, `setMoonRoofState(int)`, `setSunshadeState(int)` e `setMoonRoofAndSunshadeStop()`. A versão mantém carroceria somente em leitura.
- **CONFIRMADO** em telemetria — `statistic.getElecDrivingRangeValue()` variou com o compressor. **PROVÁVEL** que `statistic.getRemainingBatteryPower()` expresse SOC em décimos de % (953 com 95% no painel). Preservar o bruto e separar de `charging.push.1105199115`.

### Roteiro no carro

Com o carro estacionado, teste ligar e desligar, compressor, temperaturas com SYNC ligado e desligado, ventilação 1–7, sete combinações de fluxo, recirculação, MAX e ambos os desembaçadores. Confira o efeito na central. Retorno 0 indica envio. A confirmação exige observar o alvo após a chamada. Acesso restrito, assinatura ausente ou telemetria vencida impedem a confirmação. Revalide as chamadas corrigidas na 0.6.3. Repita em Simular e confira que o carro não muda.

Em Engenharia, inicie a sessão, toque em **Mais ▾ → Comparar A/B → Ao vivo**, faça uma ação física e observe as diferenças, inclusive sinais desconhecidos. Toque novamente para redefinir a referência ou em **Limpar** para sair. Use **Mais ▾ → Catálogo de sinais** para filtrar mudanças, desconhecidos disponíveis ou indisponíveis/restritos. Capturar A e Capturar B continuam disponíveis para o ZIP. Confira os oito arquivos, os eventos e os totais brutos no resumo.

## Sonda opcional de A/C

**Esta ação pode alterar a temperatura real.** Pedro confirmou a alteração de temperatura pela sonda na 0.6.1-fix-1 (29). Na tela de Engenharia, com uma sessão ativa, **Mais ▾ → A/C +1 °C** pede confirmação. O app exige leitura direta e recente de P, velocidade zero, A/C ligado e ajuste inteiro entre 17 e 32 °C. O modo Simulação bloqueia o teste. A fila admite até 5 segundos. As leituras continuam limitadas a 1 segundo. Antes do envio, uma falha permite nova confirmação manual. Após a chamada, inclusive em caso de recusa, a sessão não permite nova tentativa.

O ajuste é direcionado ao motorista. Com SYNC, o passageiro também pode mudar. Não há reversão automática. Aguarde a releitura de ambas as zonas antes de encerrar. Confira os campos sondaAC em capacidades.json e os marcadores no ZIP. Retorno bruto e mudança observada são evidências distintas. Uma exceção de permissão isolada não identifica necessariamente onde a chamada foi bloqueada.

## Leituras da 0.6.1

Em Controles, compare as portas, os vidros, o porta-malas e os três estados do limpador com a central. A página de carga mostra o estado AC e a indução separadamente. A potência estimada é V × A / 1000 com sinal negativo durante carga e exige amostras próximas. O tempo [255,255] fica indisponível. A temperatura, a qualidade do ar interno/externo e as configurações do A/C dependem das APIs disponíveis. O volume exibido é o da mídia Android.

## Engenharia · diagnóstico de garagem

Com o carro estacionado, entre em **Configurações → Diagnóstico → Engenharia → Iniciar**. A barra fixa reúne Voltar, Iniciar/Encerrar, Marcar, Exportar ZIP e Mais ▾. O resumo mostra as mudanças ao vivo. Mais ▾ reúne pausa, janela flutuante, congelamento, comparação e visões. A coleta é manual e local. Apenas a confirmação da sonda de A/C pode alterar o carro. Não há seletor de perfil. A busca filtra apenas a exibição.

1. Aguarde a captura inicial. Abra **Mais ▾ → Flutuante**, use as funções originais e observe as mudanças. O título permite mover a janela. A identificação de telas prioritárias depende da Acessibilidade.
2. Use **Marcar** para registrar o que fez. Se algo não apareceu, use **Não detectou** e acrescente uma observação sem dados pessoais. O histórico associa mudanças até 15 s antes e 10 s depois, conforme disponíveis.
3. Para investigar uma ação isolada, capture A, aguarde a confirmação, altere uma função original e capture B. O comparador manual é separado da comparação automática inicial e final. As leituras são sequenciais.
4. Aguarde 10 segundos após o último marcador, encerre e aguarde o fim da coleta. **Exportar ZIP** usa a mesma pasta do TXT em Android/data/com.bydmax.app/files/Documents. Após interrupção do processo use **Exportar ZIP** antes de iniciar outra sessão para recuperar a última gravação em disco. O trecho mais recente ainda em buffer pode se perder.
5. Compare o tamanho em KB exibido após salvar com a cópia transferida. O ZIP contém resumo, sinais, eventos, comparações, capacidades, observações, falhas e desempenho. A sequência de sinais inclui o primeiro valor, mudanças e amostras periódicas em torno de 30 s. Os tempos são relativos ao início. O arquivo de eventos registra a primeira leitura nativa legível e mudanças. Repetições são contadas por sinal em desempenho.json. O SHA-256 identifica o APK exportador.

### Conferir a qualidade da coleta

No ZIP, abra `resumo.txt` e confira `callbacks` e `qualidade` em `capacidades.json`. Fila cheia, ausência de identificação, erro do SDK e exceção têm contadores separados. O pico indica a ocupação observada da fila de 4.096 posições. Eventos publicados incluem sequência, tempos monotônicos relativos em nanossegundos e latência até o processamento.

O aplicativo compara os dois callbacks antes do filtro. Um par provável exige mesmo grupo, valor compatível, diferença de até 20 ms e correspondência única nos dois sentidos. A análise mantém até 512 ocorrências recentes. Ambiguidades e amostras tardias são contabilizadas à parte. Os exclusivos são candidatos para revisão. Um evento identificado por dispositivo e tipo mantém a chave `legacy`, sem equiparar o tipo ao ID de funcionalidade. Cada chave legacy tem limite de oito mudanças por segundo. Buffers binários fornecem somente tamanho.

Para testar botões, mantenha uma tela do BYD Max em foco, fora de campos de texto. A janela flutuante não captura teclas de outros aplicativos. A coleta observa somente teclas de mídia, voz, telefone e navegação entregues pelo Android, sem consumi-las. Compare os horários com o histórico de foco do relatório.

A confiança descreve a interpretação do sinal. A disponibilidade considera a última leitura, com referência de 30 segundos. Um sinal sem atualização recente pode apenas ter permanecido estável. A corrente, os canais de PM2.5, o estado do veículo e a autonomia experimental exigem confirmação. Normal e ECO compartilham um código observado. A posição física da tampa não é inferida pela altura configurada.

### Testar uma ação

Em **Flutuante**, escolha a ação com ‹ e ›, toque em **Iniciar teste**, faça uma alteração na interface original e aguarde a leitura antes de **Finalizar**. Confira **Testes** ou o início de `observacoes.txt` no ZIP. O relatório agrupa os registros pelo intervalo de coleta, sem atribuir causa. Pausar interrompe o teste. **Congelar** mantém a tela estável sem pausar a coleta. Há até 100 testes por sessão, com resumo limitado a 48 mil caracteres por teste e linha do tempo separada.

Toque em uma linha do monitor para conferir o método, a origem e os valores brutos. O monitor traduz sinais conhecidos. **[NOVO]** indica constante pública com nome oficial e interpretação pendente. **[DESCONHECIDO]** identifica sinais sem mapeamento. O sufixo @ separa áreas. Campos numéricos ambíguos aparecem juntos, sem adivinhar a unidade. Eventos ilegíveis ficam nos contadores e no inventário de classes em `capacidades.json`. Confira IDs, métodos e valores brutos em `eventos.json` e `sinais.csv`. As traduções de marcha, SYNC e iluminação são para diagnóstico e exigem confirmação no firmware.

**Todos / Só novos** filtra a lista do monitor. Só novos inclui sinais sem tradução, com ou sem nome oficial. O relógio interno da central conta apenas em desempenho.json. Variações abaixo de 1° no volante, 10 unidades na velocidade do volante e 0,5 unidade bruta na corrente de recarga ficam nas estatísticas, comparadas ao último valor publicado. Campos numéricos nativos são apresentados com até duas casas decimais.

Aguarde a confirmação do ZIP antes de iniciar outra sessão. A exportação confere se sinais.csv contém leituras. Se não houve mudanças, eventos.json pode ser uma lista vazia. A recuperação usa a sessão mais recente com leituras.

O monitor mede intervalos e latência por sinal. O agendamento usa prazos de 250 ms a 15 s conforme o sinal, reduz a frequência com latência e suspende chamadas restritas ou repetidamente lentas. As metas dependem do firmware. O limite de segurança da sessão é de aproximadamente 128 MiB, com reserva de espaço. Dados internos são privados do aplicativo. Exclua cópias externas quando terminar a análise.

No Song Pro testado, os quatro vidros chegaram a 98%. A direção 6 corresponde às três saídas e 7 a rosto e para-brisa. As hipóteses de marcha, energia e unidade de pressão permanecem provisórias. A assinatura de um método não comprova seu suporte no veículo. O relatório de capacidades indica quais listeners realmente abriram. Eventos sem representação numérica segura são sinalizados.

## Controles e Climatização

No Painel, toque em **Simular**. Abra o quinto ícone da Barra de Status e escolha uma seção. Para testar travas, vidros, retrovisores, porta-malas e bancos, use **Simular estacionamento em P**. A simulação atua somente na interface e não grava viagens.

O ventilador da Barra de Tarefas abre Climatização. Também é possível entrar pela aba Controles. Em Configurações → Barra de Status, escolha o atalho de seção ou oculte-o. O atalho abre a tela sem executar um comando.

- Arraste nas escalas de temperatura e nas sete barras do ventilador. SYNC vincula as duas zonas. AUTO regula a ventilação simulada. Rosto, pés e para-brisa são combináveis.
- Na cápsula de cada banco, toque acima para aquecer, abaixo para ventilar ou no centro para desligar. O modo real depende da detecção individual de cada função.
- As leituras reais são experimentais. Ausência de leitura, permissão negada ou operação sem validação impedem atuação. A sonda manual de Engenharia também exige confirmação. A agenda e os perfis da simulação não são enviados ao veículo. O diagnóstico registra resultados locais sem parâmetros pessoais.

### Diagnóstico do Song Pro

Em **Teste DiLink**, a sondagem lista assinaturas sem executar setters, testa getters públicos e consulta áreas específicas de pneus, vidros, portas e climatização. O limite é de 12 segundos e 192 getters sem parâmetros por dispositivo. Uma chamada bloqueada pode deixar o relatório parcial. O app omite texto livre, VIN, MAC e códigos de ausência.

O diagnóstico de 14/12/2026 confirmou temperatura externa de 35 °C na área 4, fluxo 1 e efeito de áudio 11. O recuo do banco, o rebatimento e o modo elétrico do porta-malas são configurações. A posição física não pode ser deduzida delas. O horário só é interpretado com dois números compatíveis com hora e minuto. A unidade de tensão e a estrutura do horário ainda precisam de conferência na central.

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
- A versão 0.5.9 não habilita novos comandos físicos. Os campos adicionais de viagens ficam vazios até haver coleta confiável. A migração é para frente. Não reinstale uma versão antiga sobre o banco v3 sem um plano de restauração.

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

### Resultado da R3 no Song Pro 2025 • 11/12/2026

O relatório de 7.535 bytes chegou legível. A causa do arquivo anterior vazio continua indeterminada. No DiLink 3.0 com Android 10 testado, o GPS estava disponível e a sobreposição autorizada. A acessibilidade estava desativada e a bateria com restrições. Essas condições são independentes das recusas de leitura.

| Consulta | Resultado observado |
|---|---|
| SPEED_GET | A central negou a inicialização do dispositivo. O painel usou GPS. |
| STATISTIC_GET | A inicialização funcionou. As cinco leituras de bateria, combustível, autonomias e odômetro retornaram SecurityException. |
| CHARGING, GEARBOX, BODYWORK, AC e INSTRUMENT | A central negou acesso a recarga, marcha, carroceria, climatização e brilho. |
| Energia, motor, pneus, luzes, áudio, portas, configurações e panorama | Inicialização confirmada. O relatório não comprova leituras válidas nem controle. |
| android.hardware.BmmCameraInfo | ClassNotFoundException nesta instalação. |

As permissões GET listadas na seção de proteção eram do tipo signature e não foram concedidas. O diálogo comum de permissões não libera esse acesso. As permissões SET listadas também estavam negadas, exceto GEARBOX_SET, que apareceu como não definida. Nenhuma escrita foi testada.

Na revisão R3, aguarde o aviso **Arquivo verificado na central** depois de tocar em **Salvar .txt**. Compare o total de bytes informado com o campo **Tamanho** nas propriedades da cópia no computador. A conferência do aplicativo vale apenas para o arquivo local. Se falhar, use **Copiar relatório** antes de fechar a tela.
