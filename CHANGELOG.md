# Histórico do BYD Max

## 0.6.2 · código 30

- Pedro confirmou no carro que a sonda da 0.6.1-fix-1 (29) alterou a temperatura do A/C. A confirmação se limita a essa alteração.
- Climatização envia comandos manuais com validação de telemetria, uma chamada e releitura. Validar no DiLink as zonas, SYNC, alimentação, compressor, ventilação, fluxo, recirculação, MAX e desembaçadores, além do isolamento de Simular.
- Engenharia compara sinais ao vivo, filtra a lista e reduz oscilações legacy. Catálogo atualizado para pneus, odômetros e combustível. Conferir os oito arquivos do ZIP no carro.

## Ferramentas de desenvolvimento • antes da 0.6.2

- Fluxo por versão e validação offline pelo android-dev.ps1. Testes focados, Lint, conferência de entrega e APK opcional com verificação de assinatura.
- Sem mudanças no aplicativo. Mantidos 0.6.1-fix-1 e código 29.

## 0.6.1-fix-1 • código 29

- Indução 0 carregando e 3 aguardando. Perfil musical preservado por até 10 segundos após soltar a tecla de voz.
- Fila e validade das leituras do A/C separadas. Diagnóstico em seis categorias e uma chamada física por sessão.
- Versão, build e data da instalação no aviso e em Sobre.

## 0.6.1 • código 28

- Portas, atuadores da tampa, conforto, seletor, limpador, PM2.5 e ajustes do A/C.
- Recarga AC, tempo restante, potência estimada e indução. Volume Android e estabilização do equalizador durante voz.
- Engenharia com sonda física opcional de +1 °C, registro de constantes, retorno e releitura. Monitoramento passivo de onAutoSystemStateChanged quando exposto pelo listener. Redução de ruído legacy.
- SQLite v3 preservado. Validação no veículo pendente.

## 0.6.0-fix-1 • código 27

- Farol baixo e lanterna em Controles. Sinais exclusivos de eventos permanecem válidos até a troca de conexão.
- Reutilização do snapshot até nova leitura, expiração ou reinício. Áreas extras do firmware aceitas apenas para sinais sem zona.
- Exportação com movimentação convencional e verificação do ZIP quando o volume não aceita movimentação atômica.

## 0.6.0 • Telemetria compartilhada • código 26

- Aviso de instalação com versão, mudanças e testes, acessível em Sobre.
- Leituras compartilhadas entre Painel, Clima, Controles e Barra de Tarefas. Reconciliação temporal, expiração e geração por conexão. Simulação isolada e nenhuma atuação física.
- SOC inteiro, origem da velocidade, marcha e EPB separados, zonas de temperatura, quatro vidros, DRL, equalizador e rádio. SYNC e iluminação requerem conferência no DiLink.
- Monitor por domínio, resumo de variações analógicas, persistência de marcadores acima de 32 e publicação atômica de ZIP.
- Operação offline com temperatura externa do veículo e trajetos em Canvas. Sem migração do SQLite v3. Testes de replay sintéticos baseados nos registros da 0.5.13.

## 0.5.13 • Diagnóstico e consolidação • código 25

- Contagem por callback e por causa de descarte, latência, correlação temporal e sinais exclusivos candidatos.
- Catálogo do Song Pro reutilizável com confiança, natureza e disponibilidade separadas. O valor 8191 é tratado como sentinela apenas para RPM.
- Eventos de teclas autorizadas em primeiro plano, sem capturar texto. O ZIP mantém os oito arquivos e inclui cobertura e taxas de sucesso.
- Interface e SQLite v3 preservados. Sem comandos físicos. Validação em veículo pendente.

## 0.5.12 • Correções de engenharia • código 24

- Fila de 4.096 eventos, contagem separada de timestamps, filtros de variação, valores compactos e traduções do Song Pro.
- Filtro Todos / Só novos. Exportações consecutivas usam diretórios separados e exigem leituras no CSV do ZIP final.

## 0.5.12 • Engenharia por ação • código 23

- Janela com seleção de ação e delimitação do teste. Relatos por intervalo e linha do tempo em observacoes.txt.
- Índice reverso de IDs públicos, leitura de campos e getters de eventos e inventário de formatos desconhecidos.
- Tradução diagnóstica, nomes oficiais, IDs desconhecidos e contagem de repetições. O monitor pode ser congelado sem parar a coleta.
- Somente leitura. Validação de eventos reais e da sobreposição no DiLink pendente.

## 0.5.11 • Engenharia avançada • código 22

- Coleta automática sem perfis, prioridade por prazo e sinais Android de mídia. Registro e remoção do listener nativo público quando compatível.
- Primeira leitura, diferenças e amostras periódicas em disco. Comparações automáticas e manuais, marcador de ação sem resposta, recuperação e ZIP de oito arquivos.
- Corrigidos os fluxos 6 e 7. Leituras brutas preservadas junto de interpretações provisórias. Sem escrita física ou migração do SQLite.

## 0.5.10 • Engenharia • código 21

- Monitor de alterações, extremos observados, perfis, marcadores, janela flutuante e comparação A/B.
- Coleta serial, quarentena de leituras, inventário e callbacks compatíveis. Diagnóstico ZIP na pasta dos relatórios TXT.
- Sem mudanças no SQLite v3 ou autorização de escritas físicas. Validação de desempenho e callbacks na DiLink pendente.

## 0.5.9 • Controles e Climatização • código 20

- Quinta aba e atalho configurável, com carroceria, luzes configuráveis, condução, som e recarga em simulação.
- Climatização com as imagens da cabine, fluxo animado, duas zonas, níveis térmicos dos bancos e integração com a Barra de Tarefas.
- Políticas por operação, tratamento dos códigos de hardware ausente, diagnóstico e verificação de retorno sem retentativa automática. Escritas físicas desativadas. SQLite v3 preservado.
- Corrigidos os sete modos de ventilação, as leituras por área e as configurações de bancos, espelhos, vidros, luzes e recarga. A sondagem inclui oito domínios adicionais e os nomes dos grupos de recursos.
- Adaptador de comandos com lista de validação vazia e verificação de permissão dos vidros. Nenhuma assinatura descoberta habilita escrita.
- Validação da HAL na DiLink física pendente. Redesign geral reprogramado para a 0.9.0.

## 0.5.8 • Viagens e tela inicial • código 19

- Viagens com quatro indicadores, período compacto, gravação junto ao histórico e horários de 12 ou 24 horas.
- Barra de Status e Barra de Tarefas com nomenclatura unificada. Desembaçadores simulados com símbolos distintos. Desligamento pela notificação ou nas Configurações.
- Tela cheia e Barra de Tarefas ativas por padrão, respeitando preferências e autorizações. Unidades com seleção direta.
- HOME opcional por alias inicialmente desativado. Escolha pelo sistema e restauração em Aplicativos. SQLite v3 preservado.

### Manutenção da 0.5.8

- Textos compartilhados em recursos Android, tema de janela centralizado e remoção dos layouts e desenhos antigos do dock.
- Reuso de métodos de leitura BYD e referências de tela, com menos atualizações repetidas de telemetria, mídia e velocímetro.
- O relógio acompanha mudanças de fuso. O diagnóstico no Android 8.0 compara o serviço de mídia exato. A gravação verifica localização precisa antes de iniciar.
- Regras explícitas de exclusão de backup e transferência no Android 12 ou superior. Limpeza dos arquivos temporários do papel de parede.

## 0.5.7 • Viagens e Energy Center • código 18

- SQLite v3 com migração incremental, pontos em segmentos, lançamentos e marcos. Gravação automática opcional, checkpoints de 15 s e retenção configurável.
- Histórico paginado, indicadores calculados sobre o período completo e preços históricos em micros de real por unidade. Totais em centavos.
- Traçado local e mapa OpenFreeMap opcional. As duas permissões de privacidade começam desativadas.
- Configurações por Aparência, Veículo e Sistema, conversões de unidades, telemetria configurável, atalhos e diagnóstico de mídia.
- Balões térmicos simulados com limiar de 25 °C e destaque dos controles ativos. HAL somente leitura.

## 0.5.6 • Personalização e launcher • código 17

- Configurações por categoria, oito cores e relógio de 12 horas com sufixo reduzido.
- Barra Global de 56 dp com resposta ao toque, climatização simulada, sete níveis de ventilação e miniplayer expansível com progresso da sessão de mídia.

- Pílula adaptativa com transparência independente, conectividade alinhada e atalhos de Wi-Fi e Bluetooth.
- Personalização e Apps ocultos em duas colunas nas telas largas, com títulos fixos e contraste revisado. Em retrato estreito, use Voltar.
- Vidro com 50% de opacidade (60% em OLED). Indicadores ativos e modo avião na pílula.
- Ícones de 76 dp e edição por toque longo. Fixar, desafixar, ocultar, consultar informações e solicitar desinstalação pelo Android. Arraste para reorganizar dentro de cada grupo. Dica dispensável, ícones animados e confirmação verde.
- Edição disponível com velocidade desconhecida. Leitura positiva recente interrompe a edição. Ações do sistema dependem da DiLink.
- Mantidos SQLite v2, preferências e bloqueio de comandos físicos. Mapa e energia previstos para 0.5.7 e HOME para 0.5.8.

## 0.5.5 • Navegação adaptativa e Apps • código 16

- Pílula à esquerda em paisagem e no topo em retrato, inclusive na central larga em modo imersivo.
- Aba Apps com grade responsiva, nomes e ícones carregados em segundo plano, abertura direta e atualização após mudanças de pacotes.
- Toque longo para fixar ou desafixar. Favoritos locais primeiro, com ordenação alfabética em cada grupo.
- Sem mudanças no SQLite v2 ou comandos físicos. Energy Center, mapa de trajetos e SQLite v3 foram adiados para a 0.5.7.

## 0.5.4 • Barra lateral e Configurações • código 15

- Navegação vertical fixa com quatro páginas, relógio 24h ou 12h AM/PM, clima e indicadores de conectividade. Substitui as abas superiores e o dock interno.
- Configurações reúne personalização, tela cheia, barra global e diagnóstico. A barra global continua independente.
- Clima do Open-Meteo com coordenadas aproximadas, cache offline e atualização por tempo ou distância.
- Galeria nativa como primeira opção. Mantida a cópia JPEG privada do papel de parede.
- SQLite v2 preservado e nenhum comando físico habilitado.

## 0.5.3 • Barra global e imagem local • código 14

- Importação local única em segundo plano, JPEG privado, cache durante rotação e recorte do contraste aos limites da imagem. Selecione novamente o fundo antigo ao atualizar da 0.5.2.
- Barra com uma janela por vez, preferência pela Acessibilidade e alternativa pela sobreposição autorizada. Navegação, mídia, atalho e indicador de clima somente leitura.
- Paleta compartilhada, duas densidades e três transparências. Ocultação experimental para câmera e AVM com retorno ao sair.
- SQLite v2 e comandos físicos inalterados.

## 0.5.2 • Personalização • código 13

- Prévia imediata e preferências locais compartilhadas pelo painel XML e pelos componentes Compose.
- Quatro aparências, quatro cores, dois gradientes, imagem local com contraste e retorno seguro ao fundo sólido.
- Velocímetros Digital, Analógico e Minimalista, com restauração dos padrões do painel.
- Sem alteração no SQLite v2 ou habilitação de comandos físicos.

## 0.5.1 • encerrada na R3 • código 12

- R3 · Teste no Song Pro confirmou exportação legível e acesso negado à velocidade e às estatísticas da BYD. O painel continua usando GPS.
- R3 · Salvar .txt confere os bytes após fechar e reler o arquivo e mostra tamanho e caminho na central. Não substitui arquivos anteriores.
- Teste DiLink solicita as permissões de execução disponíveis para velocidade e estatísticas, sem pedir escrita.
- Migração SQLite v1 → v2 com cinco métricas opcionais por viagem. Checkpoints atualizam a linha existente sem substituir os demais campos.
- Segurança por padrão fechado e estados de capacidade por operação. Sem acionamento físico ou mapeamento de marcha homologado.
- Diagnóstico de disponibilidade das interfaces de pneus, motor, luzes e áudio.
- Testes de migração, preservação de métricas, autorização e recusa com telemetria inválida.

## 0.5.0 • código 11

Base com telemetria, histórico SQLite v1 e barra global.
