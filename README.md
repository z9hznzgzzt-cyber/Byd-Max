# BYD Max

Aplicativo independente para o BYD Song Pro 2025 com DiLink 3.0 e Android 10. **0.5.2 · Personalização**, código 13. A 0.5.1 foi encerrada na R3.

## Personalizar o painel

Abra **Painel → Velocidade → Personalização**. Cada escolha é salva no dispositivo e aparece imediatamente. O mostrador de 72 km/h é apenas uma prévia. Toque em **Concluir** para fechar.

- **Aparência** — Automático acompanha o modo dia/noite do Android no DiLink. Claro, Escuro e OLED são manuais. Para preto puro (#000000), use OLED com fundo sólido.
- **Destaque** — Azul BYD, Ciano Elétrico, Âmbar Esportivo ou Esmeralda Eco.
- **Velocímetro** — Digital, Analógico ou Minimalista.
- **Fundo** — Sólido, Oceano, Crepúsculo ou Imagem local. Escolha uma imagem pelo seletor do Android. O app guarda acesso de leitura ao documento e aplica uma camada de contraste. Se o arquivo ficar inacessível, o fundo volta ao sólido.
- **Restaurar padrão** — volta a Automático, Ciano Elétrico, Digital e Sólido. Remove a referência à imagem sem excluir o arquivo ou alterar as viagens.

Para validar na central estacionada, alterne o modo dia/noite em Automático, gire a tela com a prévia aberta, reabra o app após escolher uma foto e confira a restauração. A disponibilidade da telemetria continua a mesma da R3.

## Uso e compatibilidade

- Use Simular para testar a interface sem atuar no veículo. O histórico local usa SQLite com recuperação de viagens interrompidas.
- No DiLink, abra o BYD Max antes de ativar **BYD Max • Navegação** em Acessibilidade, inclusive após atualizar. A barra atual requer autorização de sobreposição.
- Leituras de velocidade, energia, carga, marcha e climatização dependem do firmware e das permissões. A sondagem de pneus, motor, áudio e luzes identifica interfaces disponíveis. A consulta de metadados das câmeras não captura imagens.
- A versão 0.5.2 não habilita novos comandos físicos. Os campos adicionais de viagens ficam vazios até haver coleta confiável. A migração é para frente. Não reinstale uma versão antiga sobre o banco v2 sem um plano de restauração.

## Compilar e testar no Windows

Abra o projeto no Android Studio com SDK 35 e execute na raiz do repositório:

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug
```

O APK de teste fica em `app/build/outputs/apk/debug/app-debug.apk`. Confira a assinatura antes de atualizar uma instalação existente. Use o emulador para a interface e testes simulados. Valide a compatibilidade física no carro estacionado.

## Editar no Layout Editor

No Android Studio, abra **app → res → layout → activity_dashboard.xml** e selecione **Design** ou **Split**, no canto superior direito. Para visualizar a central, selecione o dispositivo virtual BYD e a orientação horizontal na barra de prévia. O Android usa os layouts de `layout-w720dp` quando a largura disponível é de pelo menos 720 dp.

- `dashboard_speed.xml` e `dashboard_telemetry.xml` editam os cartões do Painel.
- `dashboard_trips.xml` e `dashboard_trip_item.xml` editam a aba Viagens e suas linhas.
- `dashboard_apps.xml` edita os atalhos de Apps.
- `values/dashboard_colors.xml` edita a paleta compartilhada, inclusive a do velocímetro.

## Diagnóstico de leitura

Com o carro estacionado, desative Simular e abra Diagnóstico → Teste DiLink. A solicitação pelo aplicativo só se aplica a permissões de execução. Se recusar, o diagnóstico prossegue com o acesso existente. Confira SPEED e STATISTIC no relatório e os resultados dos métodos de leitura. A indicação GPS identifica a fonte alternativa de velocidade.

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
