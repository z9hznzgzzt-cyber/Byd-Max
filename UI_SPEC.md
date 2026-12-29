# UI_SPEC.md — Linguagem Visual e Contrato de Interface do BYD Max

Contrato oficial de design para todas as telas novas (Compose) e para o redesign completo (`0.9.0+`). Une a estética **BYD Max UI Automotivo** (superfícies translúcidas + cápsulas flutuantes de vidro) aos princípios de **hierarquia, camadas, papel de parede com desfoque unificado e adaptabilidade 16:9** voltados para condução em telas grandes.

## 1. Pilares de Experiência (Motorista em Movimento)

1. **Legibilidade de relance (0,5 s):** fontes maiores do que em celular, **sem virar gigante** — equilibrando leitura rápida a ~70 cm de distância com aproveitamento limpo das telas grandes (`10,1"` a `15,6"` em proporção **16:9**).
2. **Toque direto, zero gestos ocultos:** proibido depender de *swipe* escondido, *long-press* obrigatório ou setas/ícones pequenos de navegação. Toda ação importante tem botão explícito, amplo e com rótulo ou ícone inequívoco.
3. **Papel de parede + desfoque contínuo em todo o app:** o papel de parede escolhido pelo usuário (ou modo **Estúdio Limpo**) vive ao fundo em todas as telas, protegido por **desfoque (*blur*) + véu translúcido guiado pelo tema** (claro no Dia, escuro no Noite OLED), enquanto cards e cápsulas flutuantes mantêm alto contraste para leitura segura.
4. **Animações fluidas, rápidas e interrompíveis:** transições suaves que dão sensação premium sem nunca segurar o motorista. Qualquer toque interrompe a animação imediatamente.
5. **Cores que falam sem precisar ler:** cor sempre carrega significado funcional (positivo, negativo, atenção, info), nunca decoração aleatória.
6. **Unificação total:** uma única família de botões, cabeçalhos, cards, barra superior e barra inferior modular em 100% do app.

## 2. Sistema de Cores, Papel de Parede e Camadas (*Blur* + Véu)

### 2.1 Superfícies, Vidro e Translucidez

| Token (`DashboardTheme`) | Modo Claro (Dia) | Modo Escuro OLED (Noite) | Uso |
| ----- | ----- | ----- | ----- |
| `surfaceCanvas` | `#F2F4F7` (Argila Fosca) | `#000000` (Preto OLED) | Base do modo **Estúdio Limpo** (sem papel de parede) |
| `surfaceElevated` | `#FFFFFF` (84–90% opaco + *blur*) | `#12161C` (84–92% opaco + *blur*) | Cards de conteúdo, widgets, listas e blocos |
| `surfaceSubtle` | `#D8DEE6` (Cinza Prata) | `#1E232B` (Grafite) | Fundos secundários, trilhas, chips inativos |
| `glassControlBg` | `#FFFFFF` @ 78% + borda `1 dp` `#FFFFFF` 70% | `#1A1F28` @ 78% + borda `1 dp` `#FFFFFF` 14% | Cápsulas flutuantes da Barra de Tarefas inferior e *toasts* |
| `textPrimary` | `#111827` | `#F3F4F6` | Títulos, valores principais, rótulos de botão |
| `textSecondary` | `#4B5563` | `#9CA3AF` | Subtítulos, unidades, metadados |
| `divider` | `#E5E7EB` | `#262C36` | Divisórias sutis (`1 dp`) |

### 2.2 Integração do Papel de Parede (Desfoque + Véu por Camada)

Quando um papel de parede está ativo, ele é mantido em **todas as telas do app** com intensidade de desfoque e véu adaptada ao tema (branco no Dia, preto no Noite OLED):

| Tela | Desfoque do Fundo | Véu Claro (Dia) | Véu Escuro (Noite OLED) | Objetivo |
| ----- | ----- | ----- | ----- | ----- |
| **Início (Home)** | Leve (`~6 dp`) | `#F2F4F7` @ `42%` | `#000000` @ `44%` | Deixar o papel de parede respirar atrás dos widgets translúcidos |
| **Aplicativos (Gaveta)** | Médio-forte (`~24 dp`) | `#F2F4F7` @ `60%` | `#000000` @ `64%` | Destacar os ícones coloridos e nomes sem ruído visual |
| **Controles, Configurações e CarPlay** | Médio-forte (`~26 dp`) | `#F2F4F7` @ `62%` | `#000000` @ `66%` | Levar a mesma atmosfera borrada a todo o app preservando contraste técnico e conforto noturno |

> **Regra de performance (DiLink / Android):** nunca recalcular *blur* pesado do papel de parede em tempo real a cada frame. Ao trocar o papel de parede, gerar **uma única vez** em cache dois bitmaps pré-borrados (`wallpaper_home_blur` e `wallpaper_deep_blur`) e aplicar apenas o véu translúcido por cima — garantindo **60 fps constantes** mesmo em centrais mais antigas.

### 2.3 Cores Semânticas (Leitura Instantânea)

| Significado | Token | Hex | Exemplos no BYD Max |
| ----- | ----- | ----- | ----- |
| **Positivo / Ativo / Seguro** | `semanticPositive` | `#00A86B` (Verde Esmeralda) | Modo EV, regeneração, conectado, A/C/recurso ligado, economia, status OK |
| **Negativo / Alerta / Crítico** | `semanticNegative` | `#E53935` (Vermelho Térmico) | Erro, desconectado, porta/alerta aberto, consumo alto, parada/ação destrutiva, temperatura quente |
| **Atenção / Transição** | `semanticWarning` | `#F59E0B` (Âmbar) | Modo HEV / motor a combustão ativo, bateria baixa, ação que exige marcha `P` |
| **Informativo / Conectividade / Frio** | `semanticInfo` | `#2B82F6` (Azul Fluxo) | CarPlay, navegação, Bluetooth/ADB, fluxo de ar frio, seleção neutra |

> **Regra:** evitar neon saturado fora desses 4 indicadores semânticos. Em alertas críticos, combinar **cor + ícone + texto curto** (nunca depender só da cor).

### 2.4 Textura, Volume e Camadas Tonais

Criar profundidade física por diferença de tons entre fundo, cards vítreos e mini-tiles internos — sem depender de bordas pesadas:

* **Dia (Claro):** tons de branco e cinza-gelo em camadas, com sombra suave projetada e **borda especular superior de `1 dp`** simulando vidro iluminado por cima.
* **Noite OLED (Escuro):** fundo `#000000`, cards em grafite translúcido (`surfaceElevated`) e mini-tiles internos com elevação tonal leve + sombreamento sutil.

### 2.5 Reflexo Colorido Difuso (*Colored Ambient Glow*)

* Botões primários e estados ativos (ex.: azul `#2B82F6`, verde `#00A86B`, âmbar `#F59E0B`) devem projetar um **halo/brilho colorido suave ao redor**, como se iluminassem a superfície do card.
* **Implementação leve para 60 fps em Compose:** usar `drawBehind` com `Brush.radialGradient` de baixa opacidade somado a uma sombra colorida sutil (sem `RenderEffect`/blur dinâmico por botão).

## 3. Tipografia Automotiva (`Inter` — Maior, Não Gigante)

Usar `Inter` com `fontFeatureSettings = "tnum"` (números tabulares) em todo dado numérico para evitar que velocímetro, kW, temperatura ou autonomia "pulem" lateralmente.

| Papel | Peso | Tamanho (Central) | Tamanho (Cluster 8,8") | Uso |
| ----- | ----- | ----- | ----- | ----- |
| `displayMetric` | SemiBold (`600`) | `40–44 sp` | `44–52 sp` | Velocidade, temperatura principal, SOC destaque |
| `screenTitle` | SemiBold (`600`) | `26 sp` | `20 sp` | Título da tela no cabeçalho unificado |
| `sectionTitle` | SemiBold (`600`) | `20 sp` | `16 sp` | Títulos de cards e grupos |
| `buttonLabel` | SemiBold (`600`) | `17–18 sp` | `14–15 sp` | Texto de todos os botões e abas |
| `bodyPrimary` | Regular (`400`) | `17 sp` | `14 sp` | Descrições, listas, itens de configuração |
| `bodySecondary` | Regular (`400`) | `15 sp` | `12–13 sp` | Legendas, unidades (`km/h`, `kWh`), horários |
| **Piso mínimo absoluto** | — | **`14 sp`** | **`12 sp`** | Nunca usar texto menor que `14 sp` na central |

## 4. Grade, Espaçamento e Ergonomia de Toque

* **Grade base:** múltiplos de **`8 dp`** (`8 / 16 / 24 / 32 dp`); usar `4 dp` apenas para ajustes finos internos.
* **Alvos de toque (invioláveis):**
  * Mínimo absoluto em qualquer botão: **`56 × 56 dp`** (`50–52 dp` aceito apenas nos botões internos da cápsula de temperatura da barra inferior quando em Dual Zone).
  * Padrão para botões primários e navegação: **`56–64 dp`** de altura.
  * Espaçamento mínimo entre botões adjacentes: **`12–16 dp`**.
* **Hierarquia perto do motorista:** colocar os controles mais usados, a cápsula principal de navegação e os dados críticos de status (relógio, marcha/modo) no **lado esquerdo** (mais perto do volante no Brasil).
* **Safe Areas:** respeitar sempre o recorte superior (`80 px` no DiLink 3.0) e a altura reservada da Barra de Tarefas inferior, sem nunca cortar texto ou botão.
* **Revelação progressiva:** máximo de **2 a 3 ações principais por linha/bloco**; opções técnicas, ADB e diagnóstico ficam recolhidas em `Avançado`.

## 5. Adaptabilidade por *Size Classes* (Proporção 16:9 em Todas as Telas BYD)

O layout decide colunas e disposição pelo **espaço útil em `dp`** em proporção **16:9**, nunca por nome do modelo de carro:

| Classe | Telas BYD Alvo | Referência Lógica (16:9) | Disposição Padrão |
| ----- | ----- | ----- | ----- |
| **Central Compacta** | Dolphin Mini `10,1"` ou Modo Retrato | `1024×576 dp` (`< 1120 dp`) | 2 colunas compactas na Home; 4 colunas na gaveta de Apps; barra inferior sem rótulos secundários se necessário |
| **Central Regular** *(Ref.)* | Song Pro / King / Dolphin / Yuan Pro / Shark `12,8"` | `1280×720 dp` (`1120–1400 dp`) | Home em 2 zonas preenchendo 100% da altura (Esquerda: veículo 3D + telemetria; Direita: Mídia + Navegação lado a lado, Apps Fixados e Acesso Rápido); 5 colunas em Apps |
| **Central Ampla** | Song Plus / Seal / Sealion 7 / Han / Tan / Atto 8 `15,6"` (giratória ou fixa) | `1536×864 dp` (`> 1400 dp`) | Home em **3 colunas** (Veículo 3D | Navegação + Mídia + Viagem | Apps Fixados + Acesso Rápido); **6 colunas** em Apps |
| **Cluster Compacto** | Song Pro / King / Yuan Pro `8,8"` | `1280×480` (`640×240 dp`) | Foco em 1 dado central + 2 laterais enxutos |
| **Cluster Wide HD** | Shark / Seal / Song Plus / Han / Tan `10,25"`–`12,3"` | `1920×720` (`>= 960 dp`) | Mesmo núcleo central + módulos laterais expandidos |

> **Regra de rotação:** quando `EXIST_ROTATION = 0` (novas `15,6"` fixas com Google OS), ocultar qualquer botão de rotação de tela.
>
> **Multi-Tela desde o Dia 1:** toda tela nova já nasce responsiva em Compose para `10,1"` Compacta, `12,8"` Regular e `15,6"` Ampla (`EXIST_ROTATION`), sem depender de uma versão separada de adaptação posterior.

## 6. Movimento e Animações (Fluido, Curto e Nunca Bloqueante)

| Tipo de Interação | Duração | Curva | Regra |
| ----- | ----- | ----- | ----- |
| **Feedback de toque (`tactilePressScale`)** | `100–120 ms` (ida) / `150–180 ms` (volta) | Escala `1.0f → 0.96f` + recolhimento sutil de sombra/brilho | Botão, tile ou cápsula "afunda" na perspectiva; retorno **sempre interrompível** |
| **Troca de estado (toggle, chip, cor semântica)** | `180 ms` | `FastOutSlowIn` | Transição de cor e posição limpa |
| **Troca de tela / abertura de painel** | `200–220 ms` | *Crossfade* + leve deslize (`12–16 dp`) | **Sempre interrompível** se o motorista tocar em outro botão |
| **Transição de valores (barras, medidores)** | `250 ms` | *Spring* sem quique (`dampingRatio = 1.0f`) | Suave sem oscilar |
| **Proibido** | `> 300 ms` | *Bounce* exagerado, *parallax* pesado ou animações em loop contínuo | Não atrasar navegação nem gastar GPU na DiLink 3.0 (meta 60 fps) |

## 7. Arquitetura de Telas e Componentes Unificados

### 7.1 Barra Superior de Status (Limpa e Sem Pílulas)

* **Faixa horizontal fina no topo (`~36–40 dp`), sem caixas/pílulas em volta dos itens**, mantendo o visual leve e alinhado ao Android/DiLink.
* **Lado do motorista (esquerdo):** relógio tabular (`tnum`), indicador de marcha/modo (`P · EV` / `D · HEV`) e alertas prioritários (ex.: Modo Valet).
* **Lado direito:** status discreto do CarPlay, temperatura externa e nível de bateria.
* Quando há papel de parede na Home, aplica-se apenas um **degradê sutil no topo** (sem borda) para garantir leitura limpa em qualquer foto.

### 7.2 Barra de Tarefas Inferior Modular (3 Cápsulas Arredondadas e Espaçadas)

Em vez de uma barra fixa contínua, a base usa **3 cápsulas totalmente arredondadas (`CircleShape`)** com espaçamento visível entre elas sobre o fundo borrado:

1. **Bloco 1 — Esquerdo (Navegação):** **Início**, **CarPlay** (ou **Android Auto**) e **Apps**.
2. **Bloco 2 — Central (Climatização + 3 Atalhos Circulares):**
   * **Single Zone e Dual Zone:** controle `− temp +` com **`−` em azul (`#2B82F6`)** e **`+` em vermelho (`#E53935`)** + **3 atalhos circulares** personalizáveis (ex.: A/C, Desembaçador, Recirculação). Em **Dual Zone**, exibe temperatura do motorista à esquerda, os 3 atalhos ao centro e temperatura do passageiro à direita.
3. **Bloco 3 — Direito (Mídia & Controles):** **nome da música** atual (com ícone de play/pause) e botão **Controles** (acesso direto aos controles do veículo).

> **Regra permanente — Barra de Tarefas nativa do DiLink (`WindowInsets.navigationBars`):**
> **Nunca** ocultar a barra de tarefas nativa do DiLink (`hide(WindowInsets.Type.navigationBars())`, `hide(WindowInsetsCompat.Type.systemBars())`, `SYSTEM_UI_FLAG_HIDE_NAVIGATION` ou modo imersivo) em **Início**, **Apps**, **Controles** e **Configurações**. Toda tela Compose deve aplicar `WindowInsets.navigationBars` (`navigationBarsPadding()`) na camada de conteúdo (mantendo o fundo/papel de parede *edge-to-edge*) para que nenhum cartão ou botão fique cortado atrás da barra nas telas `10,1"`, `12,8"` e `15,6"`.

### 7.3 Tela Início + Gaveta de Aplicativos em Tela Cheia

* **Início (Home unificada):** reúne o carro 3D, telemetria essencial, mídia, navegação, **Apps Fixados** (sincronizados com a gaveta) e atalhos rápidos — sem precisar arrastar páginas horizontais dirigindo.
* **Aplicativos (Gaveta em tela cheia — não pop-up):** grade ampla com ícones grandes (`60–68 dp`), filtros por categoria (`Todos`, `Fixados`, `Navegação`, `Mídia`, `Veículo`) e botão **Gerenciar**.
* **Modo Gerenciar (protegido por *SafetyGate* em Marcha `P`):** exibe botões explícitos de 1 toque para **Fixar na Home** e **Ocultar/Restaurar** apps nativos do DiLink — eliminando *long-press* oculto.

### 7.4 Hierarquia Única das 4 Famílias de Botões e Cards

Proibido usar um botão retangular genérico para tudo — cada intenção usa sua própria família visual:

1. **Família 1 — Executar / Lançar agora (Ação Principal):** pílula cheia (`RoundedCornerShape(50)`), altura **`44–56 dp`** (`44 dp` no cabeçalho do card; `52–60 dp` em destaque), preenchimento semântico (**`#2563EB`** lançar/conectar; **`#00A86B`** confirmar/ativar), ícone à esquerda, texto branco SemiBold e *glow* suave. **Máx. 1 por bloco**; proibido usar para submenus.
2. **Família 2 — Ir para outra tela / Submenu (Navegação):** linha limpa em largura total dentro do card (separada por *hairline* `1 dp`), altura **`>= 56 dp`**, com ícone em container `36 dp` (`RoundedCornerShape(10 dp)`) + título + subtítulo de 1 linha à esquerda e seta **`›`** (*chevron*) à direita. **Proibido** usar botão retangular genérico para abrir subtela.
3. **Família 3 — Ação auxiliar local (No próprio card):** botão retangular compacto (`RoundedCornerShape(13 dp)`, altura **`44–48 dp`**), fundo `surfaceSubtle`, borda `1 dp` e ícone à esquerda (ex.: *Escolher foto*, *Testar agora*).
4. **Família 4 — Parar / Restaurar / Destrutivo:** fundo vermelho suave (`#E53935` @ `14–18%`), borda vermelha sutil e ícone/texto `#E53935` (ex.: *Desconectar*, *Restaurar painel original*). Vermelho sólido (`#E53935` + texto branco) **apenas** no botão final de confirmação dentro do modal.
5. **Card Padrão:** raio `24 dp`, *padding* interno `16–24 dp`, espaçamento entre cards `14–16 dp`, fundo translúcido de alto contraste sobre o papel de parede borrado (zero caixas cinzas aninhadas; separar linhas com *hairline* `1 dp`).

### 7.5 Quando Usar Cada Controle (Tabela de Decisão para IA)

| Situação | Componente Obrigatório | Proibido |
| ----- | ----- | ----- |
| Opção binária que liga/desliga na hora (ex.: *Trava automática*, *Desfoque nas telas internas*) | **Switch `#00A86B`** direto no card (separado por *hairline* `1 dp`) | Caixas cinzas aninhadas ou dois botões *"Ligar / Desligar"* |
| Escolha exclusiva entre **2 a 4 opções simples** (ex.: `Padrão \| Vidro`, `Esquerda \| Direita`) | **Seletor Segmentado compacto (`~248 dp`)** com pílula ativa elevada | Esticar a `100%` da largura ou usar *radio buttons* pequenos |
| Escolha exclusiva entre **2 a 4 modos ricos** (ex.: *Tema*, *Provedor/Largura CarPlay*) | **Cartões Selecionáveis** (anel azul `2 dp` + *glow* suave + *check* circular) | Lista plana de botões retangulares ou pílulas genéricas |
| Executar / lançar agora (ex.: *Abrir CarPlay*, *Iniciar painel*) | **Família 1 — Pílula cheia** (`44–56 dp`, `#2563EB` ou `#00A86B`, ícone + *glow*, máx. 1 por bloco) | Vários botões primários competindo ou usar para submenu |
| Ir para outra tela / submenu (ex.: *Mais ajustes do CarPlay*, *Ver novidades*) | **Família 2 — Linha com `›`** (`>= 56 dp`, ícone `36 dp` + título/subtítulo + *chevron*) | Botão retangular genérico para abrir subtela |
| Ação auxiliar local no card (ex.: *Escolher foto*, *Consultar*) | **Família 3 — Botão `13 dp`** (`44–48 dp`, `surfaceSubtle`, borda `1 dp`, ícone à esquerda) | Pílula primária concorrente |
| Parar, restaurar ou ação irreversível (ex.: *Restaurar painel original*) | **Família 4 — Destrutivo suave** (`#E53935` @ `14–18%` + borda/ícone/texto vermelhos; sólido só no modal final) | Executar ação destrutiva em 1 toque sem aviso |

### 7.6 Linguagem Humana na Interface (Zero Texto de Engenharia)

* **Proibido na UI principal:** caminhos de arquivo (`.rcc`, `/storage/...`), comandos ADB/shell, nomes de pacote (`com.byd...`), siglas/termos internos (`daemon`, `bridge`, `socket`, `IPC`, `PID`, `fallback`, `watchdog`) ou logs crus.
* **Usar português natural de motorista:** ex.: **"Tela cheia do painel"** e **"Restaurar painel original"** (em vez de *"Aplicar overlay .rcc / Rollback daemon"*).
* Tudo que for técnico, diagnóstico ou depuração fica recolhido em **Configurações → Avançado**.

### 7.7 Anatomia Padrão de Página (para sair limpa na v1)

* **Agrupamento:** organizar por assunto em **2 a 4 cards limpos** (`raio 24 dp`, *padding* `20 dp`, espaço `16 dp` entre cards) — nunca jogar 10+ controles soltos numa lista plana.
* **Cabeçalho de subtela:** altura `72 dp`, botão **Voltar** explícito à esquerda (`64×56 dp`, ícone + texto), título curto (`26 sp`) e no máximo **1 ação** à direita.
* **Textos curtos e escaneáveis:** rótulos de botão com **1 a 3 palavras** e subtítulos em **no máximo 1 linha**; máximo de **3 controles por linha**.

### 7.8 Tela Cheia "Bem-vindo ao BYD Max" (Obrigatória em Toda Atualização)

* Exibida **uma única vez** após atualizar o app (e sempre reabrível em **Configurações → Sobre**).
* Segue o mesmo acabamento vítreo em camadas tonais do `UI_SPEC.md`, dividida em **2 cards**: **Novidades** e **O que testar**.
* Escrita em **português de motorista** (zero texto de engenharia) e **atualizada obrigatoriamente** no fechamento de cada versão.

### 7.9 Separação de Domínio (Controles vs. Configurações)

* **Controles:** concentra **tudo do veículo** (travas, ajustes do carro e climatização).
* **Configurações:** fica exclusiva da **launcher e do app** (opções de Motorista separadas de `Avançado`).

## 8. Checklist de Aceite Visual (para toda tela nova e `0.9.0+`)

* [ ] Nenhum texto menor que `14 sp` na central (`12 sp` no cluster).
* [ ] Nenhum botão ou item clicável fora do padrão de toque seguro e nenhum gesto escondido obrigatório.
* [ ] Profundidade por camadas tonais (Dia com borda especular superior `1 dp` + sombra leve; Noite OLED com `#000000`, grafite translúcido e elevação tonal sutil).
* [ ] Reflexo colorido difuso (`drawBehind` + `Brush.radialGradient`) aplicado em botões primários e estados ativos (60 fps).
* [ ] Micro-animação tátil `tactilePressScale` (`1.0f → 0.96f` em `100–120 ms`, retorno interrompível em `150–180 ms`) em botões, tiles e cápsulas.
* [ ] Barra superior limpa (sem pílulas) e barra inferior em **3 cápsulas `CircleShape` espaçadas** (`−` azul `#2B82F6` / `+` vermelho `#E53935` no A/C, Single e Dual Zone).
* [ ] Barra de tarefas nativa do DiLink **nunca ocultada** (proibido `hide(navigationBars())` / `SYSTEM_UI_FLAG_HIDE_NAVIGATION` / modo imersivo) e `WindowInsets.navigationBars` (`navigationBarsPadding()`) respeitado sem cortes em `10,1"`, `12,8"` e `15,6"`.
* [ ] Papel de parede borrado com véu claro/escuro aplicado de forma coesa em **Início**, **Apps**, **Controles**, **Configurações** e **CarPlay** (com bitmaps pré-borrados em cache no Android).
* [ ] Cores semânticas consistentes (`#00A86B` positivo, `#E53935` negativo, `#F59E0B` atenção, `#2B82F6` info).
* [ ] Animações `<= 250 ms` e 100% interrompíveis.
* [ ] Controles diferenciados pelas **4 famílias** (F1 pílula cheia `44–56 dp` com ícone; F2 linha com ícone `36 dp` + `›` para subtelas; F3 botão local `13 dp` `44–48 dp`; F4 destrutivo vermelho suave, sólido só no modal final), além de Switch `#00A86B` direto no card (sem caixa cinza aninhada), Seletor Segmentado compacto (`~248 dp`) e Cartões Selecionáveis (`2 dp` azul + *glow* + *check*).
* [ ] Separação de domínio respeitada (**Controles** = veículo; **Configurações** = launcher/app) e tela **Bem-vindo ao BYD Max** atualizada na versão.
* [ ] Zero texto de engenharia na UI principal (sem `.rcc`, ADB, nomes de pacote, `daemon`, `IPC` ou logs crus).
* [ ] `@Preview` validado em **10,1" Compacta (`1024×576`)**, **12,8" Regular (`1280×720`)** e **15,6" Ampla (`1536×864`)** (além de `640×240 dp` / `1920×720` no cluster).