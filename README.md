# BYD Max

Projeto Android independente para testar uma interface de central multimídia no BYD Song Pro 2025.

## Versão 0.3.1

- Interface de painel única com velocímetro por GPS e abas Painel, Viagens e Apps.
- Modo de demonstração com velocidade ajustável, telemetria híbrida de exemplo, viagens com kWh, litros e custos ilustrativos e som de motor sintetizado.
- Histórico local de trechos GPS acionados pelo usuário, com duração, distância estimada e velocidade máxima. A gravação termina ao sair da tela. São guardados até 30 resumos, sem salvar coordenadas.
- Catálogo que abre Waze, Google Maps, ABRP e Spotify quando instalados ou oferece a versão web no navegador.
- Diagnóstico do Android, versão de build, GPS e telas de apresentação.

## Editar no Layout Editor

No Android Studio, abra **app → res → layout → activity_dashboard.xml** e selecione **Design** ou **Split**, no canto superior direito. Para visualizar a central, selecione o dispositivo virtual BYD e a orientação horizontal na barra de prévia. O Android usa os layouts de `layout-w720dp` quando a largura disponível é de pelo menos 720 dp.

- `dashboard_speed.xml` e `dashboard_telemetry.xml` editam os cartões do Painel.
- `dashboard_trips.xml` e `dashboard_trip_item.xml` editam a aba Viagens e suas linhas.
- `dashboard_apps.xml` edita os atalhos de Apps.
- `values/dashboard_colors.xml` edita a paleta compartilhada, inclusive a do velocímetro.

A prévia usa exemplos visuais. No APK, os dados continuam vindo do GPS ou da demonstração selecionada no app.

## Desenvolvimento no Windows

Abra esta pasta como projeto no Android Studio. O projeto usa Android SDK 35. Deixe o Android Studio sincronizar o Gradle e o JDK configurados nesta cópia. O aplicativo aceita Android 8.0 ou superior.

Com as ferramentas portáteis em `../.android-dev`, execute no PowerShell:

```powershell
.\android-dev.ps1 build
.\android-dev.ps1 devices
.\android-dev.ps1 studio
```

O APK sai em `app/build/outputs/apk/debug/app-debug.apk`. Para abrir o dispositivo virtual local `BydMaxApi35`, execute `.\android-dev.ps1 emulator`. Em outro PC, crie o dispositivo no Device Manager ou selecione um celular conectado com depuração USB. Abra **Simular** para revisar o painel e mova o controle da velocidade. Confira a rotação de exemplo, ouça o som e abra **Viagens** para ver os dados simulados. Ao sair da simulação, confira o retorno ao GPS e ao histórico local.

Para diagnosticar a central do Song Pro, abra **Diagnóstico** no BYD Max e compare o campo **Build** com a versão completa da multimídia no menu do carro. O Android Emulator serve para a interface e o GPS simulado. A integração física precisa de validação no veículo.

## Integrações com o veículo

O projeto acompanha como frentes separadas o painel de instrumentos e a navegação CarPlay, câmeras e sentinela, telemetria de combustível e recarga, climatização, launcher, automações, voz, portal remoto e funções de chave. A investigação usa interfaces disponibilizadas e documentadas para a central, o veículo e o CarPlay. O diagnóstico da versão instalada e das telas disponíveis é a primeira verificação para o Song Pro.
